package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import static com.hdz.wearcontrol.Controls.*;

public final class SamsungChecks {
    private static int checks;
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }
    // Source: timschneeb/GalaxyBudsClient at da9da2783f865b97c560e78c5153bc0228c72674
    // GalaxyBudsClient.Tests test data, ExtendedStatusUpdate/Buds2_rev10.bin and Buds2Pro_rev13.bin.
    static byte[] capture(boolean pro) {
        return ProtocolChecks.hex(pro
                ? "FD3100610D046464010033580001BF220001460146010000033500030010010101013203010101000CAE0100030001000101B637DD"
                : "FD2810610A0364640101113300033F2201003C013C0102000366000100100000000011020101000000BEA3DD");
    }
    private static final class Rig implements WireDriver.Port, Controls.Listener {
        final WireDriver driver = new SamsungBudsClient.Module().create();
        final List<byte[]> sent = new ArrayList<>();
        final CoreChecks.Clock clock = new CoreChecks.Clock();
        int[] battery;
        int mode = -1, eq = -1, wear = -1, ancLevel = -1, connected, failures, completed;
        Boolean spatial;
        Rig(String name) { driver.bind(name, this, this); driver.onOpen(); }
        void sendSnapshot(boolean pro) {
            for (byte b : capture(pro)) driver.received(new byte[]{b});
        }
        public void send(byte[] bytes, Runnable done) { sent.add(bytes); if (done != null) done.run(); }
        public void after(Runnable r, long ms) { clock.after(r, ms); }
        public void cancel(Runnable r) { clock.cancel(r); }
        public void useBle(UUID s, UUID n, UUID w, long d, long t) { throw new AssertionError(); }
        public void fail(String reason) { failures++; }
        public long millis() { return clock.now; }
        public void trace(String tag, String message) { }
        public void onConnected(String name) { connected++; }
        public void onDisconnected(String reason) { }
        public void onError(String msg) { throw new AssertionError(msg); }
        public void onBattery(int l, int r, int c, int flags) { battery = new int[]{l, r, c, flags}; }
        public void onNoiseMode(int value) { mode = value; }
        public void onSpatial(Boolean value) { spatial = value; }
        public void onDeepX(Integer v) { }
        public void onEqualizer(Integer v) { eq = v; }
        public void onFeatureValue(FeatureId id, int v) {
            if (id == FeatureId.WEAR_STATUS) wear = v;
            if (id == FeatureId.ANC_LEVEL) ancLevel = v;
        }
    }

    // Additional captures from the same pinned upstream ExtendedStatusUpdate fixture directory.
    private static final String[][] MORE = {
        {"Galaxy Buds", "FE0112610300465F0100000000020107002201A575EE"},
        {"Galaxy Buds+", "FD1B10610D00575401001165000000030022010401040100000003001E55DD"},
        {"Galaxy Buds Live", "FD1C106109010F610100116400000022010017011701000003001000000281DD"},
        {"Galaxy Buds Pro", "FD290C610A02595E010113640001002200002A012A0101000355000201000002001000010000220200009D24DD"},
        {"Galaxy Buds FE", "FD31106102063A590100110000008F3300004A014A01030004650001001000000101110300000000E80300009D0E1D005000C2CFDD"},
        {"Galaxy Buds4 Pro", "FD411061040D4659010111000000FF220100670167010700049A00020410000000001102000000000000000000000000000000000101000000FF01010000000C00013825DD"}
    };
    private static byte[] edited(byte[] capture, int at, int value) {
        byte[] frame = capture.clone();
        frame[4 + at] = (byte) value;
        int checksum = 0;
        for (int i = 3; i < frame.length - 3; i++) {
            checksum ^= (frame[i] & 255) << 8;
            for (int b = 0; b < 8; b++)
                checksum = ((checksum & 0x8000) != 0 ? 0x1021 : 0) ^ ((checksum << 1) & 0xffff);
        }
        frame[frame.length - 3] = (byte) checksum;
        frame[frame.length - 2] = (byte) (checksum >> 8);
        return frame;
    }
    private static void moreCaptures() {
        int[][] expected = {
            {70,95,255,-1,3,DeviceState.WEAR_NONE,-1}, {87,84,255,-1,3,DeviceState.WEAR_BOTH,-1},
            {15,97,100,-1,0,DeviceState.WEAR_BOTH,-1}, {89,94,100,MODE_OFF,1,DeviceState.WEAR_LEFT,-1},
            {58,89,0,MODE_OFF,0,DeviceState.WEAR_BOTH,0}, {70,89,0,MODE_ANC,0,DeviceState.WEAR_BOTH,0}
        };
        for (int i = 0; i < MORE.length; i++) {
            String name = MORE[i][0];
            byte[] frame = ProtocolChecks.hex(MORE[i][1]);
            Rig rig = new Rig(name + " (A13B)");
            String service = i == 0 ? "00001102-0000-1000-8000-00805f9b34fd"
                    : i < 4 ? "00001101-0000-1000-8000-00805f9b34fb" : "2e73a4ad-332d-41fc-90e2-16bef06523f2";
            check(Arrays.equals(rig.driver.services(null), new UUID[]{UUID.fromString(service)}), name + " service");
            for (int j = 0; j < MORE.length; j++) {
                if (j != i) rig.driver.received(ProtocolChecks.hex(MORE[j][1]));
            }
            check(rig.connected == 0 && rig.sent.isEmpty(), name + " foreign model or legacy header");
            for (byte b : frame) rig.driver.received(new byte[]{b});
            int[] e = expected[i];
            check(rig.connected == 1 && rig.sent.size() == 1, name + " captured handshake");
            check(Arrays.equals(rig.battery, new int[]{e[0],e[1],e[2],e[6]}), name + " battery from capture");
            check(rig.mode == e[3] && rig.eq == e[4] && rig.wear == e[5], name + " mode / EQ / wearing");
            check((i < 2 ? rig.spatial == null : Boolean.FALSE.equals(rig.spatial)), name + " spatial arbitration");
            check(((rig.driver.caps() & CAP_NOISE) != 0) == (i >= 3), name + " three-mode availability");
            check(rig.ancLevel == (i == 3 ? 1 : i == 4 ? 0 : -1), name + " ANC strength availability");
            rig.driver.writeFeature(FeatureId.EQUALIZER, 5, () -> {});
            byte[] eq = rig.sent.get(1);
            check((eq[3] & 255) == 0x86 && (i == 0
                    ? eq[0] == (byte) 0xfe && eq[4] == 1 && eq[5] == 9
                    : eq[0] == (byte) 0xfd && eq[4] == 5), name + " correct generation EQ write");
            rig.driver.changeNoise(MODE_TRANS, () -> {});
            check(rig.sent.size() == (i >= 3 ? 3 : 2), name + " no fabricated three-mode controls");
            if (i == 3 || i == 4) {
                rig.driver.writeFeature(FeatureId.ANC_LEVEL, 0, () -> {});
                check(rig.sent.size() == 3, name + " inactive ANC cannot change strength");
                rig.driver.received(edited(frame,12,1));
                rig.driver.writeFeature(FeatureId.ANC_LEVEL, 0, () -> {});
                rig.driver.writeFeature(FeatureId.ANC_LEVEL, 2, () -> {});
                check(rig.sent.size() == 4 && (rig.sent.get(3)[3] & 255) == 0x83, name + " valid ANC strength");
            }
            rig.driver.received(edited(frame, 0, 255));
            int limit = rig.sent.size();
            rig.driver.writeFeature(FeatureId.EQUALIZER, 1, () -> {});
            rig.driver.changeNoise(MODE_OFF, () -> {});
            rig.driver.writeFeature(FeatureId.ANC_LEVEL, 1, () -> {});
            check(rig.sent.size() == limit && (rig.driver.caps() & (CAP_NOISE | CAP_EQUALIZER)) == 0,
                    name + " unknown revision retains only reads");
        }
    }
    private static void snapshot(boolean pro) {
        Rig r = new Rig(pro ? "Galaxy Buds2 Pro (12AB)" : "Galaxy Buds2");
        r.driver.changeNoise(MODE_TRANS, () -> r.completed++);
        r.driver.writeFeature(FeatureId.EQUALIZER, 4, () -> r.completed++);
        check(r.sent.isEmpty() && r.completed == 0 && r.driver.caps() == 0, "no writes before live data");
        r.sendSnapshot(!pro);
        check(r.connected == 0, "other model snapshot cannot authorize writes");
        r.sendSnapshot(pro);
        check(r.connected == 1 && r.driver.verifLevel() == VERIF_UNTESTED, "experimental handshake");
        check(Arrays.equals(r.battery, new int[]{100,100,pro ? 88 : 51,0}), "captured battery and charge bits");
        check(r.mode == (pro ? MODE_OFF : MODE_ANC) && r.eq == (pro ? 1 : 3), "captured noise and EQ");
        check(r.wear == (pro ? DeviceState.WEAR_NONE : DeviceState.WEAR_BOTH), "captured placement");
        check(Boolean.FALSE.equals(r.spatial), "captured hardware spatial state for DSP arbitration");
        check(r.sent.size() == 1 && r.sent.get(0)[3] == (byte) SamsungProtocol.MANAGER_INFO, "single manager response");
        r.clock.tick(6000);
        check(r.failures == 0 && r.driver.equalizerPresets().length == 6, "confirmed bindings");
        r.driver.changeNoise(MODE_TRANS, () -> r.completed++);
        r.driver.writeFeature(FeatureId.EQUALIZER, 5, () -> r.completed++);
        check(r.completed == 2 && r.sent.size() == 3 && (r.sent.get(1)[3] & 255) == 0x78 && r.sent.get(1)[4] == 2
                && (r.sent.get(2)[3] & 255) == 0x86 && r.sent.get(2)[4] == 5, "wire mode/EQ encodings");
        check(r.mode != MODE_TRANS && r.eq != 5, "write completion alone does not confirm settings");
        check(Arrays.equals(r.sent.get(1), ProtocolChecks.hex("FD04007802B2A1DD"))
                && Arrays.equals(r.sent.get(2), ProtocolChecks.hex("FD040086059BE1DD")), "full write length and CRC");
        r.driver.received(ProtocolChecks.hex("FD05004278027FD2DD"));
        r.driver.received(ProtocolChecks.hex("FD05004286055692DD"));
        check(r.mode == MODE_TRANS && r.eq == 5, "device acknowledgment carries the effective value");
        r.driver.changeNoise(-1, () -> r.completed++);
        r.driver.writeFeature(FeatureId.EQUALIZER, 6, () -> r.completed++);
        r.driver.writeFeature(FeatureId.FIND_MY_BUDS, 1, () -> r.completed++);
        r.driver.onClose();
        r.sendSnapshot(pro);
        check(r.sent.size() == 3 && r.completed == 2 && !r.driver.isConnected(), "bounds and stale reports");
    }
    public static void main(String[] args) {
        for (String name : new String[]{"Galaxy Buds2", "Samsung Galaxy Buds 2", "Galaxy Buds2 (a123)",
                "Galaxy Buds2 Pro", "Galaxy Buds2 Pro_123a"})
            check(SamsungProtocol.model(name) != null, "recognize " + name);
        for (String name : new String[]{"Galaxy Buds Mini", "Galaxy Buds3 Pro", "Galaxy Buds3 FE", "Galaxy Buds3",
                "Galaxy Buds2 Lite", "Galaxy Buds2 Pro Max", "Galaxy Buds2 Pro (12)", "Galaxy Buds20"})
            check(SamsungProtocol.model(name) == null, "exclude " + name);
        byte[] snapshot = capture(false);
        for (int i = 3; i < snapshot.length; i++) {
            byte[] damaged = snapshot.clone();
            damaged[i] ^= 1;
            check(new SamsungProtocol.Decoder().feed(damaged).isEmpty(), "corrupt packet " + i);
        }
        byte[] fragment = snapshot.clone();
        fragment[2] |= 0x20;
        check(new SamsungProtocol.Decoder().feed(fragment).isEmpty(), "ignore segmented payload");
        Rig timeout = new Rig("Galaxy Buds2");
        timeout.clock.tick(6000);
        check(timeout.failures == 1 && !timeout.driver.isConnected(), "unresponsive private service fails handshake");
        snapshot(false); snapshot(true);
        moreCaptures();
        System.out.println("PASS " + checks + " Galaxy Buds protocol checks");
    }
}
