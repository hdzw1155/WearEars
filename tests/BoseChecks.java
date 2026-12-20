package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import static com.hdz.wearcontrol.Controls.*;

/** BMAP protocol and restricted noise-mode regression fixtures. */
public final class BoseChecks {
    private static int checks;
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }
    private static byte[] hex(String str) {
        String clean = str.replace(" ", "");
        byte[] bytes = new byte[clean.length() / 2];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) Integer.parseInt(clean.substring(i*2,i*2+2),16);
        return bytes;
    }
    private static final class Rig implements WireDriver.Port, Controls.Listener {
        final WireDriver driver = new BoseClient();
        final CoreChecks.Clock clock = new CoreChecks.Clock();
        final List<byte[]> sent = new ArrayList<>();
        Runnable completion;
        int mode = -1, reports, connections, failures, left, right, box, flags, batteryReports, level = -1;
        String firmware;
        Rig(String name) { driver.bind(name,this,this); driver.onOpen(); }
        void rx(String str) { driver.received(hex(str)); }
        void identity(String id) { rx("00010305312e302e3400030303" + id + "01"); }
        void expectLast(String str) { check(Arrays.equals(sent.get(sent.size()-1),hex(str)), "expected TX " + str); }
        public void send(byte[] bytes, Runnable done) { sent.add(bytes.clone()); completion = done; }
        public void after(Runnable task,long ms) { clock.after(task,ms); }
        public void cancel(Runnable task) { clock.cancel(task); }
        public void useBle(UUID service,UUID notify,UUID write,long delay,long timeout) { throw new AssertionError("not BLE"); }
        public void fail(String reason) { failures++; }
        public long millis() { return clock.now; }
        public void trace(String tag,String text) { }
        public void onConnected(String name) { connections++; }
        public void onDisconnected(String reason) { }
        public void onError(String reason) { }
        public void onBattery(int l,int r,int b,int f) { left=l; right=r; box=b; flags=f; batteryReports++; }
        public void onNoiseMode(int m) { mode=m; reports++; }
        public void onSpatial(Boolean state) { }
        public void onDeepX(Integer mode) { }
        public void onFeatureValue(FeatureId id,int value) { if (id == FeatureId.ANC_LEVEL) level=value; }
        public void onFeatureText(FeatureId id,String value) { if (id == FeatureId.FIRMWARE_INFO) firmware=value; }
    }
    private static void identification() {
        DriverModule module = new BoseClient.Module();
        String[] names = {"Bose QC35","Bose QuietComfort 35 II","Bose QC45","Bose QuietComfort SC",
                "Bose Noise Cancelling Headphones 700","Bose QuietComfort Earbuds","Bose QC Ultra Headphones 2",
                "Bose QuietComfort Ultra Earbuds (2nd Gen)","Bose Ultra Open Earbuds"};
        for (String name : names) check(module.matches(name),name);
        for (String other : new String[]{"Bose QuietComfort Ultra Headphones","Bose QuietComfort Earbuds II",
                "Bose SoundLink","My Bose","Bose QC35 adapter",null}) check(!module.matches(other),"exclude " + other);
        Rig bad = new Rig(names[0]);
        bad.rx("0202030146 01060302010b");
        check(bad.driver.caps()==0 && bad.connections==0,"unidentified device reports ignored");
        bad.identity("4039"); bad.identity("400c"); bad.rx("0202030146");
        check(bad.failures==1 && bad.connections==0 && bad.sent.size()==2,"mismatch rejects entire current session");
        bad.driver.onClose(); bad.driver.onOpen(); bad.identity("400c"); bad.rx("0202030146");
        check(bad.connections==1 && bad.left==70,"new session can identify independently");
        Rig timeout = new Rig(names[0]);
        timeout.clock.tick(5500);
        check(timeout.failures==1,"bounded handshake");
    }
    private static void qc35() {
        Rig r = new Rig("Bose QuietComfort 35 II");
        check(Arrays.equals(r.sent.get(0),hex("00010100")), "QC35 init comes first");
        check(r.sent.size()==1, "wait for BMAP version before asking QC35 for its identity");
        r.rx("0001030531"); r.rx("2e302e340003030340"); r.rx("2001");
        r.expectLast("01060100");
        check(r.connections==0 && r.driver.caps()==0,"fragmented ID alone cannot confirm features");
        r.rx("0202030146 00050305312e302e34");
        check(r.connections==1 && r.left==70 && r.right==255 && r.flags==-1 && "1.0.4".equals(r.firmware),"whole battery and firmware");
        int sent = r.sent.size();
        r.driver.setNoiseMode(MODE_ANC);
        check(r.sent.size()==sent,"read required before noise writes");
        r.rx("01060302010b");
        check(r.mode==MODE_ANC && r.level==1 && !Controls.allowsNoise(r.driver.caps(),MODE_TRANS),"QC35 ANC and advertised mask");
        r.driver.setNoiseMode(MODE_TRANS); r.driver.writeFeature(FeatureId.ANC_LEVEL,2,null);
        check(r.sent.size()==sent,"unsupported transparency and unadvertised level 2");
        r.driver.writeFeature(FeatureId.ANC_LEVEL,3,null); r.expectLast("0106020103");
        r.rx("0106040106"); check(r.level==1,"error cannot confirm a level");
        r.clock.tick(1000); r.expectLast("0106020103");
        r.completion.run(); r.clock.tick(249); r.expectLast("0106020103");
        r.clock.tick(1); r.expectLast("01060100");
        r.rx("01060302030b"); r.driver.setNoiseMode(MODE_OFF); r.expectLast("0106020100");
        r.rx("01060302000b"); r.driver.setNoiseMode(MODE_ANC); r.expectLast("0106020103");
        Runnable oldFlush = r.completion;
        r.driver.onClose(); r.driver.onOpen(); oldFlush.run();
        r.clock.tick(251); r.expectLast("00010100");
        check(r.driver.caps()==0 && r.driver.featureDescriptors().length==0,"close clears live evidence and old readback");
    }
    private static void quietAware() {
        String[] names = {"Bose QC45","Bose QuietComfort SC","QC Earbuds","Bose QC Ultra Headphones 2","QC Ultra Earbuds 2"};
        String[] ids = {"4039","4075","402f","4082","4062"};
        for (int i=0;i<names.length;i++) {
            Rig r = new Rig(names[i]); r.identity(ids[i]);
            r.expectLast("1f030100"); r.rx("1f03030101");
            check(r.mode==MODE_TRANS && !Controls.allowsNoise(r.driver.caps(),MODE_OFF),names[i]+" Aware");
            int sent = r.sent.size();
            r.driver.setNoiseMode(MODE_OFF); check(r.sent.size()==sent,names[i]+" omits off");
            r.driver.setNoiseMode(MODE_ANC); r.expectLast("1f0305020000");
            r.rx("1f030700"); check(r.mode==MODE_TRANS,"processing receipt does not confirm mode");
            r.rx("1f03030100"); check(r.mode==MODE_ANC,names[i]+" Quiet status");
            r.driver.setNoiseMode(MODE_TRANS); r.expectLast("1f0305020100");
            r.rx("1f03030102"); check(r.mode==-1,names[i]+" custom slot is unknown");
        }
        Rig r = new Rig("Bose QC Ultra Earbuds 2");
        r.identity("4062"); r.rx("020203103cffff013cffff023cffff0450ffff03");
        check(r.left==60 && r.right==60 && r.box==80 && r.flags==-1 && (r.driver.caps() & CAP_BATTERY)!=0,
                "Ultra Earbuds 2 from captured component payload");
        r.rx("0202030c45ffff020affff0155ffff03");
        check(r.left==69 && r.right==10 && r.box==85,"records may be unordered");
        r.rx("0202030801ffff0111ffff01 0202030364ffff 02020304f0ffff01");
        check(r.batteryReports==2,"malformed component records do not replace valid values");
        Rig open = new Rig("Bose Ultra Open Earbuds");
        open.identity("4068"); open.rx("0202030146 1f03030100");
        check(open.driver.caps()==CAP_BATTERY_SINGLE && open.reports==0,"open earbuds never expose ANC");
    }
    private static void nc700() {
        Rig r = new Rig("Bose NC 700 Headphones"); r.identity("4024");
        r.rx("010503030b0001");
        check(r.mode==MODE_ANC && r.level==10 && !Controls.allowsNoise(r.driver.caps(),MODE_OFF),"NC700 max ANC");
        r.driver.writeFeature(FeatureId.ANC_LEVEL,7,null); r.expectLast("010502020301");
        r.rx("010503030b0301"); check(r.level==7,"inverse scale");
        r.driver.setNoiseMode(MODE_TRANS); r.expectLast("010502020a01");
        r.rx("010503030b0a01"); check(r.mode==MODE_TRANS && r.level==0,"NC700 max awareness");
        r.rx("010503030b0000");
        int sent=r.sent.size(); r.driver.setNoiseMode(MODE_TRANS);
        check(r.mode==-1 && (r.driver.caps() & CAP_NOISE)==0 && r.sent.size()==sent,"disabled CNC clears current permission");
    }
    private static void subsets() {
        int pair = CAP_NOISE | Controls.restrictNoiseModes((1<<MODE_ANC) | (1<<MODE_TRANS));
        CoreChecks.Host host = new CoreChecks.Host(); host.caps=pair; host.mode=MODE_ANC;
        Transactions tx = new Transactions(host);
        check(!tx.begin(MODE_OFF) && host.writes==0,"blocked action rejected before dispatch");
        check(tx.begin(MODE_TRANS) && host.writes==1,"supported action starts");
        check(!tx.begin(MODE_OFF) && tx.pending()==MODE_TRANS,"unsupported action cannot replace in-flight request");
        tx.finish(false); host.caps=0;
        tx.begin(MODE_OFF); host.caps=pair; tx.noise(tx.receipt(),MODE_ANC,false);
        check(!tx.busy() && !host.success && host.writes==1,"unsupported queued operation resolves without write");
        TileSnapshot tile = new TileSnapshot("QC45",1,90,-1,-1,90,-1,MODE_OFF,pair,VERIF_UNTESTED);
        check(tile.mode==-1 && tile.caps==pair && TileSnapshot.displayCaps(pair,0,CAP_NOISE)==pair,"tile keeps subset across refresh");
        check(TileSnapshot.displayCaps(pair,CAP_NOISE,CAP_NOISE)==CAP_NOISE,"fresh full-mode capability replaces previous subset");
        LocalMeshProtocol.StateSnapshot remote = new LocalMeshProtocol.StateSnapshot(true,false,pair,MODE_OFF,
                90,-1,-1,-1,3,-1,-1,-1,"QC45");
        LocalMeshProtocol.Frame roundTrip = LocalMeshProtocol.parseFrame(LocalMeshProtocol.encodeState(remote));
        check(roundTrip.state.caps==pair && roundTrip.state.mode==-1 && roundTrip.state.ancLevel==-1,"LAN preserves supported modes and omits unrepresentable levels");
        for(int m=MODE_ANC;m<=MODE_TRANS;m++) check(Controls.allowsNoise(CAP_NOISE,m),"legacy tri-state mode "+m);
    }
    public static void main(String[] args) {
        identification(); qc35(); quietAware(); nc700(); subsets();
        System.out.println("PASS "+checks+" Bose and restricted noise-mode checks");
    }
}
