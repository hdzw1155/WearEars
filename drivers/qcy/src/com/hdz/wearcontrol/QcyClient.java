package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** A002 GATT control for the QCY H3 and MeloBuds N65. Model binding includes the classic MAC in the LE advert. */
final class QcyClient extends WireDriver {
    private static final UUID SERVICE = uuid("0000a002"), RX = uuid("00000002"), TX = uuid("00000001");
    private static UUID uuid(String id) { return UUID.fromString(id + "-0000-1000-8000-00805f9b34fb"); }
    private static final int TARGET = 0x103, ADV = 0x1c1, VERSION = 0x30, BATTERY = 0x2f,
            MODE = 0x17, EQ = 0x22, GAME = 0x4a;
    // Display-only value. QCY can keep a factory preset number after another app rewrites the bands.
    static final int CURRENT_CURVE = 0x7f;
    private static final FeatureDescriptor FW = FeatureDescriptor.readOnly(FeatureId.FIRMWARE_INFO, VERIF_UNTESTED, false);
    private static final FeatureDescriptor GAME_READ = FeatureDescriptor.readOnly(FeatureId.LOW_LATENCY, VERIF_UNTESTED, false);
    private static final FeatureDescriptor GAME_WRITE = FeatureDescriptor.toggle(FeatureId.LOW_LATENCY, VERIF_UNTESTED,
            FeatureDescriptor.SAFETY_NONE, 0, false, "切换后耳机会重新建立蓝牙连接。", "Changing game mode restarts the Bluetooth link.");
    private static final SoundPreset[] PRESETS = {
            new SoundPreset(1,"默认","Default"), new SoundPreset(2,"流行","Pop"), new SoundPreset(3,"低音","Bass"),
            new SoundPreset(4,"摇滚","Rock"), new SoundPreset(5,"柔和","Soft"), new SoundPreset(6,"古典","Classical")};
    private static final SoundPreset[] N65_EXTRA = {
            new SoundPreset(0x13,"高品质","Superior quality"), new SoundPreset(0x11,"纯净人声","Pure vocals"),
            new SoundPreset(0x10,"原声","Original sound"), new SoundPreset(0x0f,"柔和沉浸","Soft immersion"),
            new SoundPreset(0x0d,"游戏","Game"), new SoundPreset(0x81,"自定义","Custom")};
    private QcyProtocol.Model model;
    private QcyProtocol.Decoder decoder;
    private int nextSeq;
    private long lastNoiseWrite;
    private Runnable pendingNoise;
    private final int[] requests = new int[256];
    private final long[] sentAt = new long[256];
    private final int[] eqReadEpoch = new int[256];
    private int eqEpoch;
    private byte[] pendingCurve;
    private boolean curveFlushed;
    private Runnable curveTimeout;
    private volatile boolean hasBattery, hasMode, hasGame, writableEq;
    private volatile String version = "";
    private volatile FeatureDescriptor eqRead;

    @Override protected void prepare() { model = QcyProtocol.model(deviceName()); }
    @Override protected UUID[] services(UUID[] advertised) { return new UUID[0]; }
    @Override public boolean requiresBlePeerScan() { return true; }
    @Override public int blePeerManufacturerId() { return 0x521c; }
    @Override public boolean matchesBlePeer(String address, int company, byte[] data) {
        return QcyProtocol.matchesPeer(model, address, company, data);
    }
    @Override protected void openFallback() {
        if (model == null) fail("Unsupported QCY model"); else openBle(SERVICE, RX, TX, 0, 10000);
    }
    @Override protected void opened() {
        if (model == null) { fail("Unsupported QCY model"); return; }
        decoder = new QcyProtocol.Decoder();
        version = "";
        eqRead = null;
        hasBattery = hasMode = hasGame = writableEq = curveFlushed = false;
        pendingCurve = null;
        curveTimeout = null;
        Arrays.fill(requests, -1);
        nextSeq = h3() ? 0 : 0x23;
        lastNoiseWrite = clockMillis() - 3000;
        pendingNoise = null;
        identify();
        schedule(() -> { if (!isConnected()) identify(); }, 1800);
        schedule(() -> { if (!isConnected()) fail("QCY identity timed out"); }, 4500);
    }
    @Override protected void closed() {
        decoder = null;
        pendingNoise = null;
        version = "";
        eqRead = null;
        hasBattery = hasMode = hasGame = writableEq = curveFlushed = false;
        pendingCurve = null;
        curveTimeout = null;
        Arrays.fill(requests, -1);
    }
    private boolean h3() { return model == QcyProtocol.Model.H3; }
    private boolean knownFirmware() { return model != null && model.version.equals(version); }
    private void identify() { read(h3() ? TARGET : VERSION); }
    private void read(int kind) {
        if (decoder == null) return;
        int seq = nextSeq++ & 255;
        requests[seq] = kind;
        sentAt[seq] = clockMillis();
        eqReadEpoch[seq] = kind == EQ && (pendingCurve == null || curveFlushed) ? eqEpoch : -2;
        if (kind == TARGET) write(QcyProtocol.request(3, seq, 255,255,255,255,0));
        else if (kind == ADV) write(QcyProtocol.request(0xc1, seq, 0,0,13,0x21));
        else write(QcyProtocol.request(0xff, seq, 0xfe,1,kind));
    }
    @Override protected void received(byte[] bytes) {
        if (transportOpen() && decoder != null && bytes != null) decoder.feed(bytes, this::receive);
    }
    private void receive(int flag, int opcode, byte[] body) {
        if (decoder == null) return;
        if (flag == 0x80) {
            if (isConnected() && opcode == 0xff && body.length >= 4) qcyBlock(body[1] & 255, body, 1, -1);
            return;
        }
        if (body[0] != 0) return;
        int seq = body[1] & 255, kind = requests[seq];
        if (kind < 0 || clockMillis() - sentAt[seq] > 4500) return;
        if (opcode != (kind == TARGET ? 3 : kind == ADV ? 0xc1 : 0xff)) return;
        if (kind != TARGET && kind != ADV && (body.length < 5 || (body[2] & 255) != kind)) return;
        requests[seq] = -1;
        if (kind == TARGET || kind == ADV) nativeFields(kind, body);
        else qcyBlock(kind, body, 2, eqReadEpoch[seq]);
    }
    private void nativeFields(int kind, byte[] body) {
        int product = -1, fw = -1, battery = -1, game = -1;
        for (int i = 2; i < body.length;) {
            int len = body[i++] & 255;
            if (len < 1 || len > body.length - i) return;
            int type = body[i] & 255;
            if (kind == TARGET && type == 10) {
                if (len != 5 || QcyProtocol.u16(body, i+1) != 0x1c52 || product != -1) return;
                product = QcyProtocol.u16(body,i+3);
            }
            if (kind == TARGET && type == 5) {
                if (len != 3 || fw != -1) return;
                fw = QcyProtocol.u16(body,i+1);
            }
            if (kind == ADV && type == 0 && len == 4) battery = body[i+1] & 255;
            if (kind == ADV && type == 5 && len == 2) game = body[i+1] & 255;
            i += len;
        }
        if (kind == TARGET && product == model.product && fw >= 0) {
            identified((fw >> 12) + "." + ((fw >> 8)&15) + "." + ((fw >> 4)&15) + "." + (fw&15));
        }
        if (kind == ADV && isConnected()) {
            if (battery >= 0 && (battery & 127) <= 100) {
                hasBattery = true;
                events().onBattery(battery & 127,255,255,battery >>> 7);
            }
            if (game == 1 || game == 2) game(game == 2 ? 1 : 0);
        }
    }
    private void identified(String fw) {
        if (isConnected()) return;
        version = fw;
        ready();
        confirmFeature(FW);
        reportFeatureText(FeatureId.FIRMWARE_INFO, fw);
        queryBattery();
        read(EQ);
        queryNoise();
        if (!h3()) read(GAME);
    }
    private void qcyBlock(int id, byte[] body, int at, int readEpoch) {
        int len = body[at+1] & 255;
        if (len < 1 || body.length - at - 2 != len) return;
        int off = at+2, first = body[off] & 255;
        if (id == VERSION && !h3() && len == 3 && !isConnected()) {
            identified(first + "." + (body[off+1]&255) + "." + (body[off+2]&255));
            return;
        }
        if (!isConnected()) return;
        if (id == BATTERY && !h3() && (len == 2 || len == 3)) {
            int right = body[off+1]&255, box = len == 3 ? body[off+2]&255 : 0;
            int leftLevel = first & 127, rightLevel = right & 127, boxLevel = box & 127;
            if (leftLevel > 100 || rightLevel > 100 || boxLevel > 100) return;
            hasBattery = true;
            int flags = (first >>> 7) | ((right >>> 7) << 1) | ((box >>> 7) << 2);
            events().onBattery(leftLevel,rightLevel,boxLevel == 0 ? 255 : boxLevel,flags);
        } else if (id == MODE && len == 3) {
            int scene = body[off+1]&255, level = body[off+2]&255;
            boolean anc = first == 1 && (scene >= 1 && scene <= 3 && level <= 2 || scene >= 4 && scene <= 5 && level == 0);
            if (!(anc || first == 2 && scene == 0 && level == 0 || first == 3 && scene == 1 && level == 4)) return;
            hasMode = true;
            events().onNoiseMode(first == 1 ? MODE_ANC : first == 2 ? MODE_OFF : MODE_TRANS);
        } else if (id == GAME && !h3() && first <= 1 && (len == 1 || len == 2 && body[off+1] == 0)) {
            game(first);
        } else if (id == EQ && len >= 10 && (len - 3) % 7 == 0 && len <= 73 && (!h3() || len == 73)) {
            if (readEpoch != -1 && readEpoch != eqEpoch) return;
            for (int band = off + 3; band < body.length; band += 7) {
                int hz = (body[band]&255) | ((body[band+1]&255) << 8);
                int q = (body[band+4]&255) | ((body[band+5]&255) << 8);
                if (hz == 0 || hz > 24000 || q == 0 || (body[band+6]&255) > 5) return;
            }
            if (pendingCurve != null) {
                if (!curveFlushed || readEpoch != eqEpoch || !Arrays.equals(pendingCurve, Arrays.copyOfRange(body,off,body.length))) return;
                cancel(curveTimeout);
                curveTimeout = null;
                pendingCurve = null;
                curveFlushed = false;
            }
            publishEq(first, Arrays.copyOfRange(body,off,body.length));
        }
    }
    private boolean fits(byte[] curve) {
        return curve != null && knownFirmware() && QcyEqualizer.frameLength(curve) <= maxAtomicBleWrite();
    }
    private void publishEq(int reported, byte[] raw) {
        List<SoundPreset> all = new ArrayList<>(Arrays.asList(PRESETS));
        if (h3()) all.add(new SoundPreset(0x80,"自定义","Custom")); else all.addAll(Arrays.asList(N65_EXTRA));
        byte[] recorded = QcyEqualizer.curve(model,reported);
        int current = reported;
        if (recorded != null && !Arrays.equals(raw, recorded)) {
            current = CURRENT_CURVE;
            all.add(new SoundPreset(current,"耳机当前曲线","Current headset curve"));
        }
        List<SoundPreset> choices = new ArrayList<>();
        boolean recognized = false, canWrite = false;
        for (SoundPreset preset : all) {
            boolean available = fits(QcyEqualizer.curve(model,preset.id));
            recognized |= preset.id == current;
            canWrite |= available;
            if (preset.id == current || available) choices.add(preset);
        }
        if (!recognized) return;
        writableEq = canWrite;
        OptionItem[] options = OptionItem.fromPresets((canWrite ? choices : all).toArray(new SoundPreset[0]));
        eqRead = new FeatureDescriptor(FeatureId.EQUALIZER, canWrite ? FeatureDescriptor.Kind.CHOICE : FeatureDescriptor.Kind.READ_ONLY,
                VERIF_UNTESTED, canWrite ? FeatureDescriptor.SAFETY_AUDIO_WARN : FeatureDescriptor.SAFETY_NONE,
                0, false, options, 0, 0, canWrite ? "所选曲线会替换当前耳机硬件均衡设置。" : "耳机当前的均衡器预设。",
                canWrite ? "The selected curve replaces the current hardware EQ." : "Current headset EQ preset.");
        confirmFeature(eqRead);
        events().onEqualizer(current);
    }
    private void changeEq(int value, Runnable flushed) {
        byte[] curve = QcyEqualizer.curve(model,value);
        if (!isConnected() || !writableEq || pendingCurve != null || !fits(curve)) return;
        int seq = nextSeq++ & 255;
        requests[seq] = -1;
        pendingCurve = curve;
        curveFlushed = false;
        int epoch = ++eqEpoch;
        curveTimeout = () -> {
            if (pendingCurve == null || eqEpoch != epoch) return;
            pendingCurve = null;
            curveFlushed = false;
            events().onEqualizer(null);
            read(EQ);
        };
        schedule(curveTimeout, 8000);
        writeThen(QcyEqualizer.setFrame(seq,curve), () -> {
            if (pendingCurve == null || eqEpoch != epoch) return;
            curveFlushed = true;
            if (flushed != null) flushed.run();
            schedule(() -> { if (pendingCurve != null && eqEpoch == epoch) read(EQ); }, 350);
        });
    }
    private void game(int value) {
        hasGame = true;
        confirmFeature(!h3() && knownFirmware() ? GAME_WRITE : GAME_READ, value);
    }
    @Override public void queryBattery() { if (isConnected()) read(h3() ? ADV : BATTERY); }
    @Override public void queryNoise() { if (isConnected()) read(MODE); }
    @Override public void queryEqualizer() { if (isConnected()) read(EQ); }
    @Override public void queryFeature(FeatureId id) {
        if (!isConnected()) return;
        if (id == FeatureId.LOW_LATENCY) read(h3() ? ADV : GAME);
        if (id == FeatureId.NOISE_MODE) queryNoise();
        if (id == FeatureId.EQUALIZER) queryEqualizer();
        if (id == FeatureId.FIRMWARE_INFO) reportFeatureText(id, version);
    }
    private void writeSetting(int id, Runnable flushed, int... payload) {
        int seq = nextSeq++ & 255;
        requests[seq] = -1; // Empty ACK is never a state readback.
        writeThen(QcyProtocol.request(0xff, seq, payload), () -> {
            if (flushed != null) flushed.run();
            schedule(() -> read(id), id == MODE && !h3() ? 1150 : 300);
        });
    }
    @Override public void changeNoise(int mode, Runnable flushed) {
        if (!isConnected() || !knownFirmware() || !hasMode || mode < MODE_ANC || mode > MODE_TRANS) return;
        if (!h3()) {
            cancel(pendingNoise);
            // N65 successfully ACKs, then ignores, a second mode change during its 2–3 s transition.
            long delay = 3000 - (clockMillis() - lastNoiseWrite);
            if (delay > 0) {
                pendingNoise = () -> { pendingNoise = null; sendMode(mode, flushed); };
                schedule(pendingNoise, delay);
                return;
            }
        }
        sendMode(mode, flushed);
    }
    private void sendMode(int mode, Runnable flushed) {
        lastNoiseWrite = clockMillis();
        switch (mode) {
            case MODE_ANC: writeSetting(MODE, flushed, MODE,3,1,h3()?1:5,h3()?2:0); break;
            case MODE_OFF: writeSetting(MODE, flushed, MODE,3,2,0,0); break;
            case MODE_TRANS: writeSetting(MODE, flushed, MODE,3,3,1,4); break;
            default: break;
        }
    }
    @Override public void writeFeature(FeatureId id, int value, Runnable flushed) {
        if (id == FeatureId.NOISE_MODE) changeNoise(value, flushed);
        if (id == FeatureId.EQUALIZER) changeEq(value, flushed);
        if (id == FeatureId.LOW_LATENCY && !h3() && isConnected() && knownFirmware() && hasGame && (value == 0 || value == 1))
            writeSetting(GAME, flushed, GAME,2,value,0);
    }
    @Override public void setEqualizer(int id) { changeEq(id,null); }
    @Override public FeatureDescriptor[] featureDescriptors() {
        List<FeatureDescriptor> known = new ArrayList<>();
        if (!version.isEmpty()) known.add(FW);
        if (hasGame) known.add(!h3() && knownFirmware() ? GAME_WRITE : GAME_READ);
        if (eqRead != null) known.add(eqRead);
        return known.toArray(new FeatureDescriptor[0]);
    }
    @Override public int caps() {
        return (hasBattery ? CAP_BATTERY | (h3() ? CAP_BATTERY_SINGLE : 0) : 0) |
                (hasMode && knownFirmware() ? CAP_NOISE : 0) | (writableEq ? CAP_EQUALIZER : 0);
    }
    @Override public int potentialCaps() { return CAP_BATTERY | CAP_NOISE | CAP_EQUALIZER | (h3() ? CAP_BATTERY_SINGLE : 0); }
    @Override public String brandName() { return "QCY"; }
    public static final class Module implements DriverModule {
        @Override public boolean matches(String name) { return QcyProtocol.model(name) != null; }
        @Override public WireDriver create() { return new QcyClient(); }
    }
}
