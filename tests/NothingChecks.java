package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import static com.hdz.wearcontrol.Controls.*;

/** NT Link hardware transcripts from omarchy-headphones, plus model- and session-boundary checks. */
public final class NothingChecks {
    private static byte[] hex(String s) {
        byte[] data = new byte[s.length() / 2];
        for (int i = 0; i < data.length; i++) data[i] = (byte)Integer.parseInt(s.substring(2*i,2*i+2),16);
        return data;
    }
    private static void check(boolean ok,String what) { if (!ok) throw new AssertionError(what); }
    private static final class Rig implements WireDriver.Port, Controls.Listener {
        final NothingClient driver = new NothingClient();
        final List<byte[]> sent = new ArrayList<>();
        int ready, mode = -1, level = -1, eq = -1, latency = -1, flushed;
        int[] battery;
        Rig(String name) { driver.bind(name,this,this); driver.onOpen(); }
        void feed(String hex) { for (byte b : hex(hex)) driver.received(new byte[]{b}); }
        void last(String hex) { check(Arrays.equals(sent.get(sent.size()-1),hex(hex)), "outbound " + hex); }
        public void send(byte[] bytes,Runnable done) { sent.add(bytes); if (done != null) done.run(); }
        public void after(Runnable work,long ms) { }
        public void cancel(Runnable work) { }
        public void useBle(UUID s,UUID n,UUID w,long d,long t) { throw new AssertionError(); }
        public void fail(String reason) { throw new AssertionError(reason); }
        public long millis() { return 0; }
        public void trace(String tag,String message) { }
        public void onConnected(String name) { ready++; }
        public void onDisconnected(String reason) { }
        public void onError(String reason) { throw new AssertionError(reason); }
        public void onBattery(int l,int r,int c,int f) { battery = new int[]{l,r,c,f}; }
        public void onNoiseMode(int m) { mode = m; }
        public void onSpatial(Boolean v) { }
        public void onDeepX(Integer v) { }
        public void onEqualizer(Integer v) { eq = v; }
        public void onFeatureValue(FeatureId id,int value) {
            if (id == FeatureId.LOW_LATENCY) latency = value;
            if (id == FeatureId.ANC_LEVEL) level = value;
        }
    }
    private static void cmfEarbuds() {
        Rig r = new Rig("CMF Buds 2");
        r.last("55600106C0000001911F");
        r.feed("556001074005000102026403643299"); // Corrupt the captured battery CRC.
        r.driver.setNoiseMode(MODE_ANC);
        r.driver.setEqualizer(1);
        check(r.ready == 0 && r.sent.size() == 1, "no mutations before accepted reports");
        r.feed("556001074005000102026403643289");
        r.feed("5560011E40060001010500020100B62A");
        r.feed("5560014140010001025038");
        check(r.ready == 1 && Arrays.equals(r.battery,new int[]{100,100,255,0}), "buds and absent case");
        check(r.mode == MODE_OFF && r.level == 1 && r.latency == 0, "captured mode, strength and latency");
        r.driver.writeFeature(FeatureId.ANC_LEVEL,3,() -> r.flushed++);
        check(r.sent.size() == 1, "inactive parent mode");
        r.driver.changeNoise(MODE_TRANS,() -> r.flushed++);
        r.last("5560010FF0030001010700FA77");
        r.feed("5560010F70010001009E13");
        check(r.mode == MODE_OFF && r.flushed == 1, "ack alone has no actual setting");
        r.feed("55200103E00600000107000201004804");
        check(r.mode == MODE_TRANS, "headset reports transparency");
        r.feed("55200103E00600000104000204000F54");
        r.driver.writeFeature(FeatureId.ANC_LEVEL,3,() -> r.flushed++);
        r.last("5560010FF0030001010300F8B7");
        r.driver.writeFeature(FeatureId.LOW_LATENCY,0,() -> r.flushed++);
        r.last("55600140F0010001021033");
        r.feed("55200101E0070000030264036404552D75");
        check(Arrays.equals(r.battery,new int[]{100,100,85,0}), "case battery event");
        r.driver.received(NothingProtocol.frame(0x4050,(byte)3));
        check(r.eq == 3 && r.driver.equalizerPresets().length == 5, "CMF factory profiles");
        r.driver.setEqualizer(4);
        byte[] next = r.sent.get(r.sent.size()-1);
        check(next[3] == 0x1d && next[4] == (byte)0xf0 && next[8] == 4, "listening mode opcode");
        int sent = r.sent.size();
        r.driver.setEqualizer(0);
        r.driver.onClose();
        r.driver.received(NothingProtocol.frame(0x4050,(byte)1));
        r.driver.setNoiseMode(MODE_TRANS);
        check(r.sent.size() == sent && r.driver.caps() == 0, "reserved presets and closed session");
    }
    private static void headphones() {
        Rig r = new Rig("CMF Headphone Pro");
        r.feed("556001074003000101060F0B8E");
        r.feed("5560011E4006000101040002040088BA");
        check(Arrays.equals(r.battery,new int[]{15,255,255,0}) && r.mode == MODE_ANC && r.level == 4, "over-ear capture");
        r.feed("55000303E0060000010700020400");
        check(r.mode == MODE_TRANS && r.level == 4, "model-specific event without trailer");
        r.feed("55000301E003000001060F");
        check((r.driver.caps() & CAP_BATTERY_SINGLE) != 0 && Arrays.equals(r.driver.channels(),new int[]{28}), "single battery and channel");
        Rig buds = new Rig("Nothing Ear (2)");
        buds.feed("55000303E0060000010700020400");
        check(buds.ready == 0, "plain event only accepted on observed model");
    }
    private static void modelProfiles() {
        NothingClient.Module module = new NothingClient.Module();
        for (String name : new String[]{"Nothing", "Nothing Ear (2) Plus", "CMF Buds Mini", "Buds Pro", "Ear", "Nothing Phone (2)"})
            check(!module.matches(name), "exclude " + name);
        check(module.matches("Ear (2)") && module.matches("cmf by nothing buds pro 2"), "known retail aliases");
        for (NothingProtocol.Model m : NothingProtocol.Model.values()) {
            Rig r = new Rig(m.name);
            check(module.matches(m.name) && r.driver.verifLevel() == VERIF_UNTESTED &&
                    Arrays.equals(r.driver.services(null),new UUID[]{NothingProtocol.NT_LINK}), "transport " + m);
            r.driver.received(NothingProtocol.frame(0x401f,(byte)1));
            r.driver.received(NothingProtocol.frame(0x4050,(byte)3));
            r.driver.received(NothingProtocol.frame(0x401e,(byte)1,(byte)1,(byte)0));
            check(r.eq == (m.basicEq() ? 1 : m.listeningEq() ? 3 : -1), "EQ reply type " + m);
            check(r.mode == (m.hasNoise() ? MODE_ANC : -1), "noise capability " + m);
            if (m.basicEq()) {
                r.driver.setEqualizer(2);
                byte[] f = r.sent.get(r.sent.size()-1);
                check(f[3] == 0x10 && f[4] == (byte)0xf0 && f[8] == 2 && f[9] == 0, "normal EQ packet " + m);
            }
        }
    }
    public static void main(String[] args) {
        cmfEarbuds();
        headphones();
        modelProfiles();
        System.out.println("NothingChecks OK (16 model profiles)");
    }
}
