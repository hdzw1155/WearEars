package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import static com.hdz.wearcontrol.Controls.*;

/** Recorded bidirectional exchanges for the Tour Pro 3's vendor RFCOMM service. */
public final class JblChecks {
    private static int checks;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }
    private static byte[] hex(String str) {
        String clean = str.replace(" ", "");
        byte[] bytes = new byte[clean.length()/2];
        for (int i=0;i<bytes.length;i++) bytes[i] = (byte)Integer.parseInt(clean.substring(i*2, i*2+2),16);
        return bytes;
    }
    private static final class Rig implements WireDriver.Port, Controls.Listener {
        final WireDriver driver = new JblClient.Module().create();
        final CoreChecks.Clock clock = new CoreChecks.Clock();
        final List<byte[]> writes = new ArrayList<>();
        final List<Integer> trans = new ArrayList<>();
        Runnable flushed;
        int mode=-1, connections, failed, strength=-1, wear=-9;
        final DeviceState state = new DeviceState();
        Rig() { driver.bind("JBL Tour Pro 3",this,this); driver.onOpen(); }
        void rx(String str) { driver.received(hex(str)); }
        void last(String str) { check(Arrays.equals(writes.get(writes.size()-1),hex(str)),"expected "+str); }
        public void send(byte[] bytes,Runnable done) { writes.add(bytes.clone()); flushed=done; }
        public void after(Runnable work,long ms) { clock.after(work,ms); }
        public void cancel(Runnable work) { clock.cancel(work); }
        public long millis() { return clock.now; }
        public void trace(String tag,String text) { }
        public void useBle(UUID service,UUID notify,UUID write,long delay,long timeout) { throw new AssertionError("unexpected BLE"); }
        public void fail(String reason) { failed++; }
        public void onConnected(String name) { connections++; state.connected=true; }
        public void onDisconnected(String reason) { }
        public void onError(String reason) { }
        public void onNoiseMode(int value) { mode=value; }
        public void onBattery(int l,int r,int b,int f) { throw new AssertionError("no battery on mode channel"); }
        public void onDeepX(Integer mode) { }
        public void onSpatial(Boolean value) { state.featureValue(FeatureId.SPATIAL_AUDIO,value ? 1 : 0); }
        public void onFeatureSpec(FeatureDescriptor spec) { state.featureSpec(spec); }
        public void onFeatureValue(FeatureId id,int value) {
            if (id==FeatureId.TRANS_MODE) trans.add(value);
            if (id==FeatureId.ANC_LEVEL) strength=value;
            if (id==FeatureId.WEAR_STATUS) wear=value;
        }
    }
    public static void main(String[] args) {
        DriverModule module = new JblClient.Module();
        check(module.matches("JBL TOUR PRO 3") && module.matches("JBL Tour Pro3"),"documented product");
        check(!module.matches("Tour Pro 3") && !module.matches("JBL Tour Pro 2")
                && !module.matches("JBL Tour Pro 3-LE") && !module.matches(null),"strict private route");
        Rig r = new Rig(); r.last("055a040001090500");
        check(r.driver.services(null)[0].equals(UUID.fromString("00000000-0000-0000-0099-aabbccddeeff")),"vendor service");
        r.driver.setNoiseMode(MODE_ANC);
        r.rx("055d05001300000101");
        check(r.state.featureValue(FeatureId.SPATIAL_AUDIO)==null && r.driver.caps()==0,"unsolicited spatial state waits for device evidence");
        r.rx("055b0800060e000a01000000 055c05000c00000001");
        check(r.writes.size()==1 && r.connections==0 && r.wear==-9,"unconfirmed device cannot act");
        r.rx("990500055b090001"); r.rx("0905000000000006");
        check(r.mode==MODE_OFF && r.driver.caps()==CAP_NOISE && r.connections==1,"fragmented off snapshot, no private battery");
        check(r.state.hardwareSpatialOn() && !r.state.isFeatureWritable(FeatureId.SPATIAL_AUDIO)
                && r.state.featureSpec(FeatureId.HEAD_TRACKING)==null,"spatial notification can inhibit local DSP and exposes only a read-only state");
        int preSpatialWrite = r.writes.size();
        r.driver.setSpatial(false); r.driver.writeFeature(FeatureId.SPATIAL_AUDIO,0,null);
        r.rx("055d05001300000000 055d05001300000201");
        check(r.state.hardwareSpatialOn() && r.writes.size()==preSpatialWrite,"no invented spatial write or interpretation of unknown values");
        r.rx("055d05001300000001");
        check(!r.state.hardwareSpatialOn(),"observed off notification");
        r.driver.setNoiseMode(MODE_ANC); r.last("055a0600060e000a0100");
        int count=r.writes.size(); r.clock.tick(1000);
        check(r.writes.size()==count,"readback follows physical flush");
        r.flushed.run(); r.clock.tick(300); r.last("055a040001090500");
        r.rx("055b0800060e000a01000000"); check(r.mode==MODE_OFF,"set echo does not confirm");
        r.rx("055d05008600000100055d08000109050000010700");
        check(r.mode==MODE_ANC && r.strength==7,"coalesced event reports ANC and strength");
        r.driver.writeFeature(FeatureId.ANC_LEVEL,1,null); r.last("055a0600060e001e0100");
        r.driver.setNoiseMode(MODE_TRANS); r.last("055a0600060e000a0a04");
        count=r.writes.size(); r.driver.writeFeature(FeatureId.ANC_LEVEL,7,null);
        check(r.writes.size()==count,"no shared strength-register write during a mode switch");
        r.rx("055d080001090500000a0700");
        check(r.mode==MODE_TRANS && r.trans.get(r.trans.size()-1)==7,"ambient and level");
        r.driver.writeFeature(FeatureId.TRANS_MODE,2,null); r.last("055a0600060e001e0200");
        count=r.writes.size(); r.driver.writeFeature(FeatureId.ANC_LEVEL,2,null); r.driver.writeFeature(FeatureId.TRANS_MODE,17,null);
        check(r.writes.size()==count,"wrong parent mode and invalid level rejected");
        r.driver.writeFeature(FeatureId.TRANS_MODE,8,null); r.last("055a0600060e000a0904");
        r.rx("055d08000109050000090004");
        check(r.trans.get(r.trans.size()-1)==8,"TalkThru confirmed");
        count=r.writes.size(); r.driver.writeFeature(FeatureId.TRANS_MODE,4,null);
        check(r.writes.size()==count,"TalkThru has no ambient level dial");
        r.driver.writeFeature(FeatureId.TRANS_MODE,0,null); r.last("055a0600060e000a0a04");
        r.trans.clear(); r.rx("055b090001090500000a070000");
        check(r.trans.equals(Arrays.asList(0,7)),"Ambient preset confirmation, then reported actual level");
        r.driver.setNoiseMode(MODE_OFF); r.last("055a0400060e000b");
        r.rx("055d08000109050000001ee4");
        r.rx("055c05000c00000001"); check(r.wear==DeviceState.WEAR_UNKNOWN,"do not guess side or other ear");
        r.rx("055c05000c00000101"); check(r.wear==DeviceState.WEAR_BOTH,"both confirmed in");
        r.rx("055c05000c00000100"); check(r.wear==DeviceState.WEAR_UNKNOWN,"undocumented side mapping");
        r.rx("055c05000c00000000"); check(r.wear==DeviceState.WEAR_NONE,"both confirmed out");
        r.rx("055d08000109050000ff0000");
        count=r.writes.size(); r.driver.setNoiseMode(MODE_ANC);
        check(r.driver.caps()==0 && r.mode==-1 && count==r.writes.size(),"unknown state blocks writes");
        r.rx("055bffff055d0000055d08000109050000010700");
        check(r.mode==MODE_ANC,"bounded decoder recovers after invalid lengths");
        r.driver.setNoiseMode(MODE_OFF); r.flushed.run(); r.clock.tick(2500);
        check(r.mode==-1 && r.driver.caps()==0,"unconfirmed transition invalidates state and requests a fresh read");
        r.last("055a040001090500");
        r.driver.onClose(); r.driver.onOpen(); r.clock.tick(5500);
        check(r.failed==1 && r.driver.caps()==0 && r.driver.featureDescriptors().length==0,"timeout and session isolation");
        System.out.println("PASS "+checks+" JBL Tour Pro 3 checks");
    }
}
