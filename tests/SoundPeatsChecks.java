package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;

import static com.hdz.wearcontrol.Controls.*;

/** Captures from Wasabules/OpenPeats@3d029db5cfc3c5ba86aaf18653fd27cfc94d40af,
 * PROTOCOL.md section 7 and testvectors/protocol.json. */
public final class SoundPeatsChecks {
    private static final String FIRMWARE = "FF030013000A83090053355F32303235303630355F56302E342E39";
    private static final String LEFT = "FF030002000A83060064", RIGHT = "FF030002000A83070064";
    private static final String BOX = "FF030002000A8323005F", TRANS = "FF030002000A83100002";
    private static final String ANC = "FF030002000A83100001", SCENES = "FF030009000A8324001100120113001400";
    private static final String GAMING = "FF030002000A830E0000", MULTI = "FF030002000A83140000";
    private static final String EQ_ACK = "FF030001001D0F8201";
    private static int checks;
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }
    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(2*i, 2*i+2), 16);
        return out;
    }

    private static final class Rig implements WireDriver.Port, Controls.Listener {
        final WireDriver driver = new SoundPeatsClient.Module().create();
        final CoreChecks.Clock clock = new CoreChecks.Clock();
        final List<byte[]> frames = new ArrayList<>();
        final EnumMap<FeatureId, Integer> values = new EnumMap<>(FeatureId.class);
        int connects, failures, completions, mode = -1, bass = -1;
        boolean holdFlush;
        Runnable deferred;
        int[] battery;
        String version;
        Rig() { driver.bind("SOUNDPEATS H3", this, this); driver.onOpen(); }
        int count(String frame) {
            return (int) frames.stream().filter(f -> Arrays.equals(hex(frame), f)).count();
        }
        void feed(String stream) { driver.received(hex(stream)); }
        public void send(byte[] bytes, Runnable done) {
            frames.add(bytes);
            if (done == null) return;
            if (holdFlush) deferred = done; else done.run();
        }
        public void after(Runnable r, long ms) { clock.after(r, ms); }
        public void cancel(Runnable r) { clock.cancel(r); }
        public void useBle(UUID s, UUID n, UUID w, long delay, long timeout) { throw new AssertionError(); }
        public void fail(String reason) { failures++; }
        public long millis() { return clock.now; }
        public void trace(String tag, String message) { }
        public void onConnected(String name) { connects++; }
        public void onDisconnected(String reason) { }
        public void onError(String reason) { throw new AssertionError(reason); }
        public void onNoiseMode(int v) { mode = v; }
        public void onBattery(int l, int r, int b, int flags) { battery = new int[]{l,r,b,flags}; }
        public void onDeepX(Integer v) { throw new AssertionError(); }
        public void onSpatial(Boolean v) { throw new AssertionError(); }
        public void onEqualizer(Integer v) { bass = v == null ? -1 : v; }
        public void onFeatureText(FeatureId id, String text) { if (id == FeatureId.FIRMWARE_INFO) version = text; }
        public void onFeatureValue(FeatureId id, int v) { values.put(id, v); }
        FeatureDescriptor feature(FeatureId id) {
            for (FeatureDescriptor spec : driver.featureDescriptors()) if (spec.id == id) return spec;
            return null;
        }
    }

    private static void readsAndFraming() {
        Rig rig = new Rig();
        rig.driver.queryBattery();
        rig.clock.tick(599);
        check(rig.frames.isEmpty(), "wait for H3 to settle");
        rig.clock.tick(100);
        check(rig.count("FF040000000A0306") == 1, "captured left battery read");
        rig.clock.tick(1000);
        check(rig.count("FF040000000A0306") == 2, "missing read retried");
        check(rig.connects == 0, "requires meaningful response");
        rig.feed("FF040002000A83060064FF030002001D83060064FF030002000A83060164");
        rig.feed("FF030002000A83060065FF030001000A831002FF030001001D0F8201");
        check(rig.connects == 0, "reject foreign version, vendor, bad status, battery, scalar and unsolicited EQ ack");
        byte[] data = hex(LEFT + RIGHT + BOX + TRANS + FIRMWARE + GAMING + MULTI);
        for (int cut = 0; cut <= data.length; cut++) {
            Rig split = new Rig();
            split.feed("0012FFFF03002F000A830900");
            split.driver.received(Arrays.copyOf(data, cut));
            split.driver.received(Arrays.copyOfRange(data, cut, data.length));
            check(split.connects == 1 && Arrays.equals(split.battery, new int[]{100,100,95,-1}), "three batteries split " + cut);
            check(split.mode == MODE_TRANS && SoundPeatsProtocol.H3_FIRMWARE.equals(split.version), "mode / firmware split " + cut);
            check(split.values.get(FeatureId.LOW_LATENCY) == 0 && split.values.get(FeatureId.MULTIPOINT) == 0,
                    "auxiliary flags split " + cut);
            check(split.feature(FeatureId.MULTIPOINT).kind == FeatureDescriptor.Kind.READ_ONLY && split.bass == -1,
                    "read-only multipoint and initial EQ unknown");
            split.driver.onClose();
        }
        rig.feed(LEFT);
        rig.clock.tick(5000);
        check(rig.count("FF040000000A0306") == 2 && rig.failures == 0, "received field stops retrying");
        Rig silent = new Rig();
        silent.clock.tick(6000);
        check(silent.failures == 1 && silent.count("FF040000000A0306") == 3, "silent transport deadline");
    }

    private static void gatedWrites() {
        Rig rig = new Rig();
        rig.clock.tick(1000);
        rig.feed(ANC + SCENES + LEFT);
        int before = rig.frames.size();
        rig.driver.changeNoise(MODE_TRANS, () -> rig.completions++);
        rig.driver.setEqualizer(6);
        check(rig.frames.size() == before && rig.driver.caps() == CAP_BATTERY, "unidentified firmware stays read-only");
        rig.feed(FIRMWARE);
        check(rig.feature(FeatureId.ANC_LEVEL).options.length == 4 && rig.values.get(FeatureId.ANC_LEVEL) == 0x12,
                "reported scene options and active indoor");
        check(rig.driver.caps() == (CAP_BATTERY | CAP_NOISE | CAP_EQUALIZER), "captured firmware capabilities");
        rig.driver.writeFeature(FeatureId.ANC_LEVEL, 0x14, () -> rig.completions++);
        rig.driver.changeNoise(MODE_TRANS, () -> rig.completions++);
        check(rig.completions == 2 && rig.count("FF040001000A032514") == 1 && rig.count("FF040001000A031102") == 1,
                "traffic scene and transparency write once");
        check(rig.mode == MODE_ANC && rig.values.get(FeatureId.ANC_LEVEL) == 0x12, "no optimistic state");
        rig.clock.tick(5500);
        check(rig.count("FF040001000A031102") == 1 && rig.count("FF040000000A0310") >= 2,
                "missing acknowledgement triggers readback only");
        rig.feed(TRANS);
        before = rig.frames.size();
        rig.driver.writeFeature(FeatureId.ANC_LEVEL, 0x12, null);
        rig.driver.writeFeature(FeatureId.LOW_LATENCY, 1, null);
        rig.driver.writeFeature(FeatureId.MULTIPOINT, 1, null);
        rig.driver.changeNoise(3, null);
        check(rig.frames.size() == before, "parent mode, read-only controls, invalid mode gates");
        rig.feed(ANC + "FF030005000A83240011001201");
        rig.driver.writeFeature(FeatureId.ANC_LEVEL, 0x13, null);
        check(rig.frames.size() == before && rig.feature(FeatureId.ANC_LEVEL).options.length == 2, "require advertised scene");
        rig.feed("FF030005000A83240011011100FF030005000A83240011011201FF030005000A83240011001200");
        check(rig.values.get(FeatureId.ANC_LEVEL) == 0x12 && rig.feature(FeatureId.ANC_LEVEL).options.length == 2,
                "ignore duplicate entries, multiple or absent active options");
        rig.driver.changeNoise(MODE_ANC, null);
        rig.driver.changeNoise(MODE_OFF, null);
        check(rig.count("FF040001000A031101") == 1 && rig.count("FF040001000A031100") == 1, "ANC and off mapping");
        rig.holdFlush = true;
        rig.driver.setEqualizer(6);
        rig.driver.setEqualizer(0);
        check(rig.count("FF04000A001D0E0201010000012C01681000") == 1 && rig.bass == -1,
                "captured +6 dB bass, only one unconfirmed EQ write");
        rig.feed(EQ_ACK);
        check(rig.bass == -1, "ack before local write completion cannot confirm EQ");
        rig.deferred.run();
        rig.holdFlush = false;
        rig.feed("FF030001001D8E0201FF030001001D0F8200");
        check(rig.bass == -1, "wrong acknowledgement ignored");
        rig.feed(EQ_ACK);
        check(rig.bass == 6, "hardware confirms gain");
        rig.driver.setEqualizer(0);
        check(rig.count("FF04000A001D0E0201010000012C00001000") == 1, "captured flat 100 Hz band");
        rig.feed(EQ_ACK);
        check(rig.bass == 0, "hardware confirms flat");
        before = rig.frames.size();
        rig.driver.setEqualizer(12);
        rig.driver.writeFeature(FeatureId.FIND_MY_BUDS, 1, null);
        check(before == rig.frames.size(), "unsupported gain and ringing never written");
        rig.driver.onClose();
        rig.feed(FIRMWARE + LEFT + EQ_ACK);
        rig.clock.tick(15000);
        check(before == rig.frames.size() && rig.driver.caps() == 0, "late data and timers");
        rig.driver.onOpen();
        rig.clock.tick(1000);
        rig.feed(LEFT + FIRMWARE.substring(0, FIRMWARE.length() - 2) + "38" + TRANS + SCENES);
        before = rig.frames.size();
        rig.driver.setEqualizer(6);
        rig.driver.changeNoise(MODE_TRANS, null);
        rig.driver.writeFeature(FeatureId.ANC_LEVEL, 0x12, null);
        check(rig.driver.caps() == CAP_BATTERY && rig.frames.size() == before && rig.feature(FeatureId.ANC_LEVEL) == null,
                "different firmware is read only in a fresh session");
        rig.feed(FIRMWARE + ANC);
        rig.driver.changeNoise(MODE_OFF, null);
        check(rig.failures == 1 && rig.frames.size() == before, "contradictory firmware cannot re-enable writes");
        rig.driver.onClose();
        rig.driver.onOpen();
        rig.feed(FIRMWARE);
        check(rig.bass == -1, "new session clears cached EQ because hardware cannot report the prior curve");
    }

    public static void main(String[] args) {
        SoundPeatsClient.Module module = new SoundPeatsClient.Module();
        check(module.matches(" SoundPEATS H3 ") && !module.matches("SOUNDPEATS H3 Pro") && !module.matches("H3")
                && !module.matches("SOUNDPEATS Air5") && !module.matches(null), "exact released model");
        UUID spp = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
        check(!module.identifiesService(spp) && Arrays.equals(module.create().channels(), new int[]{11,12})
                && Arrays.equals(module.create().services(null), new UUID[]{spp}), "SPP routing and known channels");
        readsAndFraming();
        gatedWrites();
        System.out.println("SoundPeatsChecks: " + checks + " passed");
    }
}
