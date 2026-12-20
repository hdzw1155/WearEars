package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static com.hdz.wearcontrol.SoundPeatsProtocol.*;

/** Experimental RFCOMM support for the H3. Only a captured firmware enables writes. */
final class SoundPeatsClient extends WireDriver {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    private static final int[] SNAPSHOT = {FIRMWARE, LEFT, RIGHT, CASE, MODE, SCENE, GAME, MULTIPOINT};
    private static final int[] WIRE_MODES = {1, 0, 2};
    private static final SoundPreset[] BASS_PRESETS = {
            new SoundPreset(0, "100 Hz · 0 dB", "100 Hz · 0 dB"),
            new SoundPreset(6, "100 Hz · +6 dB", "100 Hz · +6 dB")
    };
    private static final FeatureDescriptor EQ = FeatureDescriptor.choice(FeatureId.EQUALIZER, VERIF_UNTESTED,
            FeatureDescriptor.SAFETY_AUDIO_WARN, 0, false, OptionItem.fromPresets(BASS_PRESETS),
            "写入单段硬件均衡曲线。耳机仅确认本次写入，原曲线无法读回。",
            "Replaces the hardware EQ with a single band. The earbuds confirm writes and cannot report the prior curve.");
    private static final OptionItem[] SCENES = {
            new OptionItem(0x11, "自适应", "Adaptive", OptionItem.ROLE_ADAPTIVE),
            new OptionItem(0x12, "室内", "Indoor"), new OptionItem(0x13, "室外", "Outdoor"),
            new OptionItem(0x14, "交通", "Traffic")
    };
    private static final FeatureDescriptor FW_INFO = FeatureDescriptor.readOnly(FeatureId.FIRMWARE_INFO, VERIF_UNTESTED, false);
    private static final FeatureDescriptor GAME_INFO = FeatureDescriptor.readOnly(FeatureId.LOW_LATENCY, VERIF_UNTESTED, false);
    private static final FeatureDescriptor MULTI_INFO = FeatureDescriptor.readOnly(FeatureId.MULTIPOINT, VERIF_UNTESTED, false);

    private final int[] battery = new int[3];
    private final boolean[] seen = new boolean[256];
    private SoundPeatsProtocol.Decoder decoder;
    private boolean settled, bassFlushed;
    private int pendingBass, mode, sceneMask, activeScene;
    private volatile String firmware = "";
    private volatile boolean batteryKnown, noiseKnown, gameKnown, multiKnown;
    private volatile FeatureDescriptor scenes;

    @Override protected UUID[] services(UUID[] advertised) { return new UUID[]{SPP}; }
    @Override protected int[] channels() { return new int[]{11, 12}; }
    @Override protected void opened() {
        if (!new Module().matches(deviceName())) { fail("Unsupported SoundPEATS model"); return; }
        decoder = new SoundPeatsProtocol.Decoder();
        Arrays.fill(battery, 255);
        Arrays.fill(seen, false);
        settled = bassFlushed = batteryKnown = noiseKnown = gameKnown = multiKnown = false;
        firmware = "";
        scenes = null;
        sceneMask = 0;
        pendingBass = mode = activeScene = -1;
        // H3 drops early requests. Space the initial reads and retry only missing replies.
        schedule(() -> { settled = true; readMissing(); }, 600);
        schedule(this::readMissing, 1300);
        schedule(this::readMissing, 2600);
        schedule(() -> { if (!isConnected()) fail("SoundPEATS H3 status timed out"); }, 5500);
    }
    private void readMissing() {
        for (int i = 0; i < SNAPSHOT.length; i++) {
            final int id = SNAPSHOT[i];
            if (!seen[id]) schedule(() -> { if (!seen[id]) read(id); }, 30L * i);
        }
    }
    private void read(int id) { if (settled && decoder != null && transportOpen()) write(get(id)); }
    @Override protected void closed() {
        decoder = null;
        settled = bassFlushed = batteryKnown = noiseKnown = gameKnown = multiKnown = false;
        firmware = "";
        scenes = null;
        pendingBass = -1;
    }
    @Override protected void received(byte[] bytes) {
        if (transportOpen() && decoder != null && bytes != null) decoder.feed(bytes, this::report);
    }

    private void report(int id, byte[] data) {
        if (decoder == null) return;
        if (id == EQ_ACK) {
            if (pendingBass >= 0 && bassFlushed && data[0] == 1 && writableFirmware()) {
                int applied = pendingBass;
                pendingBass = -1;
                bassFlushed = false;
                events().onEqualizer(applied);
            }
            return;
        }
        if (data[0] != 0) return;
        int value = data[1] & 255;
        switch (id) {
            case LEFT: case RIGHT: case CASE:
                if (value > 100) return;
                battery[id == LEFT ? 0 : id == RIGHT ? 1 : 2] = value;
                batteryKnown = true;
                ready();
                events().onBattery(battery[0], battery[1], battery[2], -1);
                break;
            case FIRMWARE:
                String version = SoundPeatsProtocol.firmware(data);
                if (version.isEmpty()) return;
                if (!firmware.isEmpty() && !firmware.equals(version)) {
                    settled = false;
                    decoder = null;
                    firmware = "";
                    pendingBass = -1;
                    fail("SoundPEATS firmware changed during the session");
                    return;
                }
                boolean firstFirmware = firmware.isEmpty();
                firmware = version;
                ready();
                confirmFeature(FW_INFO);
                reportFeatureText(FeatureId.FIRMWARE_INFO, version);
                if (writableFirmware()) {
                    confirmFeature(EQ);
                    if (firstFirmware) events().onEqualizer(null);
                    if (mode >= 0) events().onNoiseMode(mode);
                    if (activeScene >= 0) publishScenes();
                }
                break;
            case MODE:
                if (value > 2) return;
                mode = WIRE_MODES[value]; // Mapping swaps 0 and 1 in both directions.
                noiseKnown = true;
                ready();
                events().onNoiseMode(mode);
                break;
            case SCENE:
                if (!parseScenes(data)) return;
                ready();
                if (writableFirmware()) publishScenes();
                break;
            case GAME: case MULTIPOINT:
                if (value > 1) return;
                if (id == GAME) gameKnown = true; else multiKnown = true;
                ready();
                confirmFeature(id == GAME ? GAME_INFO : MULTI_INFO, value);
                break;
            default: return;
        }
        seen[id] = true;
    }

    private boolean parseScenes(byte[] data) {
        int mask = 0, selected = -1;
        for (int i = 1; i < data.length; i += 2) {
            int code = data[i] & 255, active = data[i + 1] & 255;
            if (code < 0x11 || code > 0x14 || active > 1) return false;
            int bit = 1 << (code - 0x11);
            if ((mask & bit) != 0 || (active == 1 && selected != -1)) return false;
            mask |= bit;
            if (active == 1) selected = code;
        }
        if (selected < 0) return false;
        sceneMask = mask;
        activeScene = selected;
        return true;
    }

    private void publishScenes() {
        List<OptionItem> options = new ArrayList<>();
        for (OptionItem item : SCENES) if (allowsScene(item.id)) options.add(item);
        scenes = FeatureDescriptor.choice(FeatureId.ANC_LEVEL, VERIF_UNTESTED,
                FeatureDescriptor.SAFETY_AUDIO_WARN, 1 << MODE_ANC, false, options.toArray(new OptionItem[0]));
        confirmFeature(scenes, activeScene);
    }
    private boolean allowsScene(int value) {
        return value >= 0x11 && value <= 0x14 && (sceneMask & (1 << (value - 0x11))) != 0;
    }
    private boolean writableFirmware() { return H3_FIRMWARE.equals(firmware); }
    @Override public void queryBattery() { read(LEFT); read(RIGHT); read(CASE); }
    @Override public void queryNoise() { read(MODE); }
    @Override public void queryFeature(FeatureId id) {
        if (id == FeatureId.NOISE_MODE) queryNoise();
        if (id == FeatureId.FIRMWARE_INFO) read(FIRMWARE);
        if (id == FeatureId.ANC_LEVEL) read(SCENE);
        if (id == FeatureId.LOW_LATENCY) read(GAME);
        if (id == FeatureId.MULTIPOINT) read(MULTIPOINT);
    }
    private void setAndRead(int getId, int value, Runnable flushed) {
        writeThen(set(getId + 1, value), () -> {
            if (flushed != null) flushed.run();
            schedule(() -> read(getId), 400);
        });
    }
    @Override public void changeNoise(int requested, Runnable flushed) {
        if (settled && writableFirmware() && noiseKnown && requested >= MODE_ANC && requested <= MODE_TRANS)
            setAndRead(MODE, WIRE_MODES[requested], flushed);
    }
    @Override public void writeFeature(FeatureId id, int value, Runnable flushed) {
        if (!settled || !writableFirmware() || !isConnected()) return;
        if (id == FeatureId.NOISE_MODE) changeNoise(value, flushed);
        if (id == FeatureId.ANC_LEVEL && mode == MODE_ANC && scenes != null && allowsScene(value))
            setAndRead(SCENE, value, flushed);
        if (id == FeatureId.EQUALIZER) {
            byte[] frame = bass(value);
            // EQ acknowledgements have no sequence number or gain. Keep one pending until
            // confirmed or disconnected, including after a UI timeout, so a late ACK stays attributable.
            if (frame != null && pendingBass < 0) {
                pendingBass = value;
                bassFlushed = false;
                writeThen(frame, () -> {
                    bassFlushed = true;
                    if (flushed != null) flushed.run();
                });
            }
        }
    }
    @Override public void setEqualizer(int value) { writeFeature(FeatureId.EQUALIZER, value, null); }
    @Override public SoundPreset[] equalizerPresets() { return writableFirmware() ? BASS_PRESETS.clone() : new SoundPreset[0]; }
    @Override public FeatureDescriptor[] featureDescriptors() {
        List<FeatureDescriptor> known = new ArrayList<>();
        if (!firmware.isEmpty()) known.add(FW_INFO);
        if (gameKnown) known.add(GAME_INFO);
        if (multiKnown) known.add(MULTI_INFO);
        if (writableFirmware()) {
            known.add(EQ);
            if (scenes != null) known.add(scenes);
        }
        return known.toArray(new FeatureDescriptor[0]);
    }
    @Override public int caps() {
        return (batteryKnown ? CAP_BATTERY : 0) | (writableFirmware() ? CAP_EQUALIZER | (noiseKnown ? CAP_NOISE : 0) : 0);
    }
    @Override public int potentialCaps() { return CAP_BATTERY | CAP_NOISE | CAP_EQUALIZER; }
    @Override public String brandName() { return "SoundPEATS"; }
    public static final class Module implements DriverModule {
        @Override public boolean matches(String name) { return name != null && "SOUNDPEATS H3".equalsIgnoreCase(name.trim()); }
        @Override public WireDriver create() { return new SoundPeatsClient(); }
    }
}
