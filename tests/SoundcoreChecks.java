package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import static com.hdz.wearcontrol.Controls.*;

public final class SoundcoreChecks {
    private SoundcoreChecks() { }
    private static byte[] hex(String s) {
        byte[] result = new byte[s.length() / 2];
        for (int i = 0; i < result.length; i++) result[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return result;
    }
    // Omarchy Q30 capture and Space 2 regression pin, OpenSCQ30 status fixtures for other models.
    // Q35 and Q20i are schema examples constructed locally. Serial suffixes are anonymized.
    private static byte[] body(SoundcoreProtocol.Model model) {
        switch (model) {
            case Q30: return hex(
                    "0100FEFE9D93949FAA8D8F7800000000000000000000000000000000000000000000010002000030352E3234"
                    + "3330323830303030303030303030303000010101000001030407");
            case LIBERTY_4_NC: return hex(
                    "01010204000030352E383830352E38383339343730303030303030303030303030302E3030FEFE7878787878"
                    + "7878787878FFFFFFFFFFFFFFFFFFFF000170758C94968E86833C3C70758C94968E86833C3C68642240007075"
                    + "8C94968E86833C3C70758C94968E86833C3C0000121166116511321133114411440021002035005001000101"
                    + "0300000000FF0102310100000100000100015001000001010101FF");
            case LIBERTY_5: return hex(
                    "00010808000030332E393030332E39303339353730303030303030303030303030302E303002000078787878"
                    + "787878787878FFFFFFFFFFFFFFFFFFFF0001918273778B938F960000918273778B938F960000000000000091"
                    + "8273778B938F960000918273778B938F96000000000A66663233FFFF44443300500000000000330101000101"
                    + "02005A0000010000FF01000001010001FFFFFF03FFFF");
            case P40I: return hex(
                    "00010505000130312E363130312E363133393535303030303030303030303030302E312E38030800968C648C"
                    + "828C96967800FFFFFFFFFFFFFFFFFFFFFF00FFFFFFFFFFFFFFFFFF00FFFFFFFFFFFFFFFFFF000000000000FF"
                    + "FFFFFFFFFFFFFFFF00FFFFFFFFFFFFFFFFFF0000000AFFFF6366F4FF4444350051010201FF0100000000FFFF"
                    + "016F0001015F0001020201FFFFFFFFFFFFFFFFFFFF6789");
            case SPACE_Q45: return hex(
                    "03FF30322E3334333034303030303030303030303030301100968C6E6E8296A0AA78007A7A7677797A7A7E78"
                    + "0004040707005000010005FF0000FF00310001FF000100005A0001010100113201018F8F808A96968F8F3C3C"
                    + "8F8F808A96968F8F3C3C64988CCD008F8F808A96968F8F3C3C000000000000000000007A7A77797A7A797B72"
                    + "00110000000000000000");
            case SPACE_ONE: return hex(
                    "05FF30362E3837333033353030303030303030303030300000787878787878787878001EFF00FFFFFFFFFFFF"
                    + "FFFFFF000000000000FFFFFFFFFFFFFFFFFF0000000404070300500000010500010000003101000100010200"
                    + "5A000101000000");
            case P20I: return hex(
                    "00010304000031342E343331342E343333393439303030303030303030303030000078787878787878787800"
                    + "000000000000000000000E010001110122013301550166FFFFFF610001FFFFFFFFFFFFFFFFFFFFFFFFFFFFFF");
            case P30I: return hex(
                    "01010506FFFF30312E363430312E363433393539303030303030303030303030FEFE6578A1ABAB9890B37878"
                    + "000000000000000000000AF1F06666F2F34444330055000001FF013101010001000100000000000000000000"
                    + "000000");
            case P31I: return hex(
                    "01010909000030312E383330312E38333132303230303030303030303030303030312E383303000078787878"
                    + "787878787878FFFFFFFFFFFFFFFFFFFF00007878787878787878787878787878787878787878000000000278"
                    + "7878787878787878787878787878787878787800000AFFFF6366FFFF44443300500002000000003201010001"
                    + "0102005A0000000000000000000000FFFFFFFFFF");
            case SPACE_A40: return hex(
                    "01010505010130342E313930342E31393339333630303030303030303030303000007878787878787878783C"
                    + "7878787878787878783C010078787878787878783C3C78787878787878783C3C65268DAF0278787878787878"
                    + "783C3C78787878787878783C3C00000E011101001163116611491144070232000100000004310001010000FF"
                    + "FFFFFFFFFFFFFFFFFFFFFF");
            case SPACE_ONE_PRO: return hex(
                    "04FF30332E33373330363230303030303030303030303005005A8CA0A0968C786478001EFF00FFFFFFFFFFFF"
                    + "FFFFFF000000000000FFFFFFFFFFFFFFFFFF0000000404070301500101000531010100010101005A00000100"
                    + "00000000000000");
            case SPACE_2: return hex(
                    "3131313131313131313131313131313131313131313131313131313131313131313131313131313131313131"
                    + "313131313131313131313131313131313131313131313131313131011FFF0000033131313131313131313131"
                    + "313131313131313131313131313131");
            case Q35: return hex(
                    "03010000000000000000000000000000000000000000000000000000000000000000000201000030312E3233"
                    + "3330323730303030303030303030303000");
            case Q20I: return hex(
                    "030130312E32333330303430303030303030303030303000000000000000000000000002010000");
            default: throw new AssertionError(model);
        }
    }
    private static byte[] inbound(int command, byte[] body) {
        byte[] wire = new byte[body.length + 10];
        wire[0] = 9;
        wire[1] = (byte) 255;
        wire[4] = 1;
        wire[5] = (byte) (command >> 8);
        wire[6] = (byte) command;
        wire[7] = (byte) wire.length;
        wire[8] = (byte) (wire.length >> 8);
        System.arraycopy(body, 0, wire, 9, body.length);
        for (int i = 0; i < wire.length - 1; i++) wire[wire.length - 1] += wire[i];
        return wire;
    }
    static byte[] q30Capture() { return inbound(0x0101, body(SoundcoreProtocol.Model.Q30)); }
    private static final class Rig implements WireDriver.Port, Controls.Listener {
        final SoundcoreClient driver = new SoundcoreClient();
        final List<byte[]> sent = new ArrayList<>();
        int mode = -1, preset = -1, scene = -1, ready, flushes;
        int[] battery = {255,255,255,-1};
        Rig(String name) { driver.bind(name, this, this); driver.onOpen(); }
        public void send(byte[] bytes, Runnable done) { sent.add(bytes); if (done != null) done.run(); }
        public void after(Runnable work, long ms) { }
        public void cancel(Runnable work) { }
        public void useBle(UUID s, UUID n, UUID w, long d, long t) { throw new AssertionError(); }
        public void fail(String reason) { throw new AssertionError(reason); }
        public long millis() { return 0; }
        public void trace(String tag, String message) { }
        public void onConnected(String name) { ready++; }
        public void onDisconnected(String reason) { }
        public void onError(String reason) { throw new AssertionError(reason); }
        public void onBattery(int l, int r, int c, int f) { battery = new int[]{l, r, c, f}; }
        public void onNoiseMode(int value) { mode = value; }
        public void onSpatial(Boolean v) { }
        public void onDeepX(Integer v) { }
        public void onEqualizer(Integer v) { preset = v; }
        public void onFeatureValue(FeatureId id, int v) { if (id == FeatureId.ANC_LEVEL) scene = v; }
    }
    private static void check(boolean passed, String label) { if (!passed) throw new AssertionError(label); }
    private static void fixture(SoundcoreProtocol.Model model, int left, int right, int box, int flags,
                                int mode, String offPayload) {
        Rig rig = new Rig("Anker Soundcore " + model.names[0]);
        check(Arrays.equals(rig.sent.get(0), hex("08EE00000001010A0002")), "initial status request");
        rig.driver.changeNoise(MODE_TRANS, () -> rig.flushes++);
        rig.driver.setEqualizer(5);
        byte[] good = inbound(0x0101, body(model));
        byte[] bad = good.clone();
        bad[bad.length - 1]++;
        rig.driver.received(bad);
        rig.driver.received(inbound(0x0601, hex("00020000")));
        check(rig.ready == 0 && rig.sent.size() == 1 && rig.flushes == 0, "failed validation " + model);
        for (byte b : good) rig.driver.received(new byte[]{b});
        check(rig.ready == 1 && rig.mode == mode && rig.driver.verifLevel() == VERIF_UNTESTED, "mode " + model);
        check(Arrays.equals(rig.battery, new int[]{left,right,box,flags}), "battery " + model);
        rig.driver.changeNoise(MODE_OFF, () -> rig.flushes++);
        if (offPayload != null) {
            byte[] packet = rig.sent.get(1), expected = hex(offPayload);
            check(packet[5] == 6 && packet[6] == (byte) 0x81 &&
                    Arrays.equals(expected, Arrays.copyOfRange(packet, 9, packet.length - 1)),
                    "preserve model-specific mode bytes " + model);
            rig.driver.received(hex("09FF00000106810A009A"));
            check(rig.mode == mode, "ACK contains no effective setting");
            rig.driver.received(inbound(0x0601, expected));
            check(rig.mode == MODE_OFF && rig.flushes == 1, "device confirmation");
        } else check(rig.sent.size() == 1 && rig.flushes == 0, "battery-only " + model);
        if (!model.nativeEq()) {
            int sent = rig.sent.size();
            rig.driver.setEqualizer(0);
            check(rig.sent.size() == sent && rig.driver.equalizerPresets().length == 0, "EQ scope " + model);
        }
        rig.driver.onClose();
        int sent = rig.sent.size();
        rig.driver.received(good);
        rig.driver.changeNoise(MODE_TRANS, () -> rig.flushes++);
        check(rig.driver.caps() == 0 && rig.sent.size() == sent && rig.ready == 1, "closed session");
    }
    private static void equalizerAndScenes() {
        Rig r = new Rig("Soundcore Life Q30");
        r.driver.received(inbound(0x0101, body(SoundcoreProtocol.Model.Q35)));
        check(!r.driver.isConnected(), "sibling identity");
        byte[] buffer = q30Capture();
        for (byte b : buffer) r.driver.received(new byte[]{b});
        check(r.preset == 0xfefe && r.scene == 2 && r.driver.equalizerPresets().length == 22, "custom EQ + scene");
        r.driver.setEqualizer(0);
        r.driver.setEqualizer(21);
        check(Arrays.equals(r.sent.get(1), hex("08EE00000002811400000078787878787878784D")), "Signature reference");
        check(Arrays.equals(r.sent.get(2), hex("08EE000000028114001500787878645A50503CA4")), "Treble Reducer reference");
        r.driver.writeFeature(FeatureId.ANC_LEVEL, 1, () -> r.flushes++);
        check(Arrays.equals(Arrays.copyOfRange(r.sent.get(3),9,13), hex("00010000")), "Outdoor setting");
        byte[] update = body(SoundcoreProtocol.Model.Q30);
        update[2] = 21; update[3] = 0; update[35] = 1;
        r.driver.received(inbound(0x0101, update));
        check(r.preset == 21 && r.mode == MODE_TRANS, "device readback");
        r.driver.writeFeature(FeatureId.ANC_LEVEL, 0, () -> r.flushes++);
        r.driver.setEqualizer(22);
        r.driver.changeNoise(3, () -> r.flushes++);
        check(r.sent.size() == 4 && r.flushes == 1, "writes outside active mode and preset range");
        r.driver.received(inbound(0x0101, Arrays.copyOf(update, update.length - 1)));
        r.driver.received(inbound(0x0601, hex("00020000")));
        r.driver.setEqualizer(0);
        r.driver.setNoiseMode(MODE_OFF);
        check(r.sent.size() == 4 && r.driver.caps() == 0, "changed layout revokes write authority");
    }
    private static void variants() {
        Rig pro = new Rig("Soundcore Space One Pro");
        pro.driver.received(pro.sent.get(0));
        check(pro.ready == 0, "reflected empty request");
        pro.driver.received(inbound(0x0101, body(SoundcoreProtocol.Model.SPACE_ONE_PRO)));
        pro.driver.received(hex("08EE0000000601100002500101000566"));
        check(pro.mode == MODE_OFF, "Space One Pro alternate report prefix");
        Rig tws = new Rig("soundcore P40i");
        byte[] d = body(SoundcoreProtocol.Model.P40I);
        d[0] = 1; d[1] = 0; d[37] = (byte) 255;
        tws.driver.received(inbound(0x0101, d));
        check(Arrays.equals(tws.battery, new int[]{255,100,255,2}), "single bud and unavailable case");
        UUID custom = UUID.fromString("0cf12d31-fac3-4553-bd80-d6832e7b3955");
        UUID spp = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
        check(Arrays.equals(tws.driver.services(new UUID[]{spp,custom,custom}), new UUID[]{custom,spp}),
                "advertised vendor UUID priority over shared SPP");
    }
    public static void main(String[] args) {
        SoundcoreClient.Module module = new SoundcoreClient.Module();
        for (String wrong : new String[]{"", "Soundcore", "Q30", "Soundcore Q30 Pro", "Soundcore Liberty 4",
                "Soundcore Space One Ultra", "Other Soundcore P40i", "Soundcore R50i Plus"})
            check(!module.matches(wrong), "strict match " + wrong);
        for (SoundcoreProtocol.Model m : SoundcoreProtocol.Model.values())
            for (String alias : m.names) check(module.matches("soundcore " + alias), "alias " + alias);
        fixture(SoundcoreProtocol.Model.Q30,20,255,255,0,MODE_ANC,"02020000");
        fixture(SoundcoreProtocol.Model.Q35,60,255,255,1,MODE_OFF,"02010000");
        fixture(SoundcoreProtocol.Model.Q20I,60,255,255,1,MODE_OFF,"02010000");
        fixture(SoundcoreProtocol.Model.SPACE_ONE,100,255,255,-1,MODE_ANC,"025000000105");
        fixture(SoundcoreProtocol.Model.SPACE_ONE_PRO,50,255,255,-1,MODE_TRANS,"025001010005");
        fixture(SoundcoreProtocol.Model.SPACE_2,255,255,255,-1,MODE_TRANS,"021FFF000003");
        fixture(SoundcoreProtocol.Model.SPACE_Q45,60,255,255,-1,MODE_ANC,"025000010005");
        fixture(SoundcoreProtocol.Model.SPACE_A40,100,100,40,3,MODE_OFF,"023200010000");
        fixture(SoundcoreProtocol.Model.LIBERTY_4_NC,40,80,40,0,MODE_ANC,"02500100010103");
        fixture(SoundcoreProtocol.Model.LIBERTY_5,90,90,30,0,MODE_ANC,"02500000000000");
        fixture(SoundcoreProtocol.Model.P40I,100,100,60,2,MODE_ANC,"0251010201FF01");
        fixture(SoundcoreProtocol.Model.P30I,50,60,255,-1,MODE_ANC,"0255000001FF01");
        fixture(SoundcoreProtocol.Model.P20I,60,80,255,0,-1,null);
        fixture(SoundcoreProtocol.Model.P31I,100,100,40,0,-1,null);
        equalizerAndScenes();
        variants();
        System.out.println("SoundcoreChecks OK (14 model families)");
    }
}
