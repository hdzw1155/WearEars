package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import static com.hdz.wearcontrol.Controls.*;

/** NC9 Pro B612 notifications and B611 writes from the owner's September 25 bridge log. */
public final class TozoChecks {
    private static int checks;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }
    private static byte[] hex(String str) {
        String clean = str.replace(" ", "");
        byte[] out = new byte[clean.length()/2];
        for (int i=0;i<out.length;i++) out[i] = (byte)Integer.parseInt(clean.substring(i*2,i*2+2),16);
        return out;
    }
    private static final class Rig implements WireDriver.Port, Controls.Listener {
        final WireDriver driver = new TozoClient.Module().create();
        final CoreChecks.Clock clock = new CoreChecks.Clock();
        final List<byte[]> sent = new ArrayList<>();
        int mode=-1, level=-1, reports, connections, fails, left, right, box, flags, batteries;
        Runnable completion;
        UUID service, notify, write;
        Rig() { driver.bind("TOZO NC9 Pro",this,this); driver.openFallback(); driver.onOpen(); }
        void rx(String frame) { driver.received(hex(frame)); }
        void last(String frame) { check(Arrays.equals(sent.get(sent.size()-1),hex(frame)),"expected "+frame); }
        public void send(byte[] bytes,Runnable flushed) { sent.add(bytes.clone()); completion=flushed; }
        public void after(Runnable work,long ms) { clock.after(work,ms); }
        public void cancel(Runnable work) { clock.cancel(work); }
        public void useBle(UUID s,UUID n,UUID w,long delay,long timeout) { service=s; notify=n; write=w; }
        public void fail(String reason) { fails++; }
        public long millis() { return clock.now; }
        public void trace(String tag,String msg) { }
        public void onConnected(String name) { connections++; }
        public void onDisconnected(String reason) { }
        public void onError(String msg) { }
        public void onBattery(int l,int r,int b,int f) { batteries++; left=l;right=r;box=b;flags=f; }
        public void onNoiseMode(int value) { mode=value; reports++; }
        public void onSpatial(Boolean value) { }
        public void onDeepX(Integer value) { }
        public void onFeatureValue(FeatureId id,int value) { if (id==FeatureId.ANC_LEVEL) level=value; }
    }
    private static void routingAndDatagrams() {
        DriverModule module = new TozoClient.Module();
        check(module.matches("TOZO NC9 Pro") && module.matches("tozo nc9 pro"),"NC9 Pro only");
        for (String name : new String[]{null,"TOZO NC9 Pro Box","TOZO NC9","TOZO NC9 Pro Max"})
            check(!module.matches(name),"exclude "+name);
        Rig r=new Rig();
        check(r.driver.services(null).length==0 && r.driver.channels().length==0,"no arbitrary serial channel");
        check("0000b610-0000-1000-8000-00805f9b34fb".equals(r.service.toString())
                && "0000b612-0000-1000-8000-00805f9b34fb".equals(r.notify.toString())
                && "0000b611-0000-1000-8000-00805f9b34fb".equals(r.write.toString()),"earbud GATT UUIDs");
        r.last("00300000"); r.clock.tick(150); r.last("00020000");
        r.driver.setNoiseMode(MODE_ANC); check(r.sent.size()==2,"discovery cannot write settings");
        for (String bad : new String[]{"003001","0202","00300102020030010000","0030020101","0030010203",
                "0030010505","1004010000","0102016464","0002026465c9","0002026464c7","0002016464"})
            r.rx(bad);
        check(r.connections==0 && r.reports==0 && r.batteries==0 && r.driver.caps()==0,
                "fragments, coalesced frames, unsupported scenes, impossible charge and case telemetry rejected");
        r.rx("0002026464c8");
        check(r.connections==1 && r.left==100 && r.right==100 && r.box==255 && r.flags==-1
                && r.driver.caps()==CAP_BATTERY,"captured two-ear battery, no inferred case or charging flags");
        r.rx("0002021e4664"); check(r.left==30 && r.right==70,"asymmetric ear positions");
        r.driver.setNoiseMode(MODE_TRANS); check(r.sent.size()==2,"battery does not authorize noise writes");
        r.rx("0030010202"); check(r.mode==MODE_TRANS && r.driver.caps()==(CAP_NOISE|CAP_BATTERY),"noise now confirmed separately");
        r.rx("0102016464"); check(r.batteries==2,"case has a separate peer");
        int count=r.sent.size(); r.rx("10ff010000"); r.driver.queryNoise();
        check(r.sent.size()==count+1,"unrelated acknowledgement cannot delay the next query");
    }
    private static void sixModes() {
        Rig r=new Rig(); r.clock.tick(150);
        // Each scene is written from a valid UI parent. Senders select ANC before its four submodes.
        String[][] samples = {
                {"0030010202","1004010000","1004010000","0030010000"},
                {"0030010000","1004010101","1004010000","0030010101"},
                {"0030010101","1005010101","1005010000","0030010202"},
                {"0030010101","1007010101","1007010000","0030010303"},
                {"0030010303","1008010101","1008010000","0030010404"},
                {"0030010404","1011010101","1011010000","0030010606"}};
        int[] expected = {MODE_OFF, MODE_ANC, MODE_TRANS, MODE_ANC, MODE_ANC, MODE_ANC};
        int[] levels = {0,1,2,3,4,6};
        for (int i=0;i<samples.length;i++) {
            String[] sample=samples[i]; r.rx(sample[0]); int reports=r.reports;
            if (i<3) r.driver.setNoiseMode(expected[i]); else r.driver.writeFeature(FeatureId.ANC_LEVEL,levels[i],null);
            r.last(sample[1]); int sent=r.sent.size(); Runnable flush=r.completion;
            r.clock.tick(120); r.driver.queryNoise();
            check(sent==r.sent.size(),"wait for transport confirmation "+i);
            flush.run(); r.clock.tick(130); r.rx(sample[2]); r.rx(sample[3]);
            check(reports==r.reports,"ack and intermediate replies cannot settle scene "+i);
            r.clock.tick(1400); r.driver.queryNoise();
            check(sent==r.sent.size(),"settling gate follows ACK, including external polling "+i);
            r.clock.tick(100); r.last("00300000"); r.rx(sample[3]);
            check(r.mode==expected[i] && (r.mode!=MODE_ANC || r.level==levels[i]),"settled reply "+i);
        }
        int before=r.sent.size();
        r.driver.writeFeature(FeatureId.ANC_LEVEL,5,null);
        r.rx("0030010202"); r.driver.writeFeature(FeatureId.ANC_LEVEL,3,null);
        check(r.sent.size()==before,"unknown or wrong-parent submode refused");
        r.rx("200d02010304");
        int reports=r.reports; r.clock.tick(1499);
        check(r.reports==reports && r.sent.size()==before,"physical notification does not assert a scene");
        r.clock.tick(1); r.last("00300000");
        before=r.sent.size(); r.rx("200d02020204"); r.clock.tick(1600);
        check(before==r.sent.size(),"unrecognized change event ignored");
    }
    private static void lifecycle() {
        Rig r=new Rig(); r.clock.tick(150); r.rx("0030010101");
        r.driver.setNoiseMode(MODE_TRANS); Runnable stale=r.completion;
        r.driver.onClose(); r.driver.onOpen(); stale.run(); r.clock.tick(1500);
        check(r.driver.caps()==0 && r.driver.featureDescriptors().length==0 && r.sent.size()==5,
                "old write completion does not trigger reads after reconnect");
        r.clock.tick(4500); check(r.fails==1,"bounded handshake timeout");
    }
    public static void main(String[] args) {
        routingAndDatagrams(); sixModes(); lifecycle();
        System.out.println("PASS "+checks+" TOZO NC9 Pro checks");
    }
}
