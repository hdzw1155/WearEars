package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;
import java.security.MessageDigest;
import java.util.function.BooleanSupplier;

import static com.hdz.wearcontrol.Controls.*;

/** H3 fixtures: tsnery/h3-control@783baf5e03f68cac3f000f1100ce295dc3f4fdab,
 * src/main/transport/fixtures/h3-probe-{a,b,eq}.json. N65 transcript and vectors:
 * MatheusFerreiraS/OpenQCY-Desktop-n65@e32e4be9de6599b5a935b69ac0a03c8215f95c50,
 * docs/n65-protocol-research.md, tests/QcyN65Tests.cs. */
public final class QcyChecks {
    private static final String FW = "FEDCBA00FF00070023300302000DEF", BAT = "FEDCBA00FF000700242F03646464EF",
            ANC = "FEDCBA00FF000700261703010500EF", OFF = "FEDCBA80FF0006181703020000EF";
    // TargetInfo is projected to its two public product/firmware fields; unrelated identifiers are omitted.
    private static final String H3_ID = "FEDCBA0003000C000003050912050A1C524173EF";
    // Captured payloads with the sequence number corresponding to this test's read.
    private static final String H3_BAT = "FEDCBA00C1000D0001020A020205010400320000EF";
    private static final String H3_EQ = "FEDCBA00FF004D0002224901DAFD3700FA00280002DC00B4FB500002F4016400460002"
            + "E80300004600020807FA00640002F00A2C015000024C1DFA007800029411C8008200028A28000046000260540000460002EF";
    private static int checks;
    private static void check(boolean yes, String text) { if (!yes) throw new AssertionError(text); checks++; }
    private static byte[] hex(String s) {
        byte[] bytes = new byte[s.length()/2];
        for (int i=0; i<bytes.length; i++) bytes[i] = (byte)Integer.parseInt(s.substring(2*i,2*i+2),16);
        return bytes;
    }
    private static final class Rig implements WireDriver.Port, Controls.Listener {
        final WireDriver driver = new QcyClient.Module().create();
        final CoreChecks.Clock clock = new CoreChecks.Clock();
        final List<byte[]> sent = new ArrayList<>();
        final EnumMap<FeatureId, Integer> features = new EnumMap<>(FeatureId.class);
        int ready, failed, mode = -1, eq = -1, eqReports, flushes, limit = 20;
        boolean holdFlush;
        Runnable heldFlush;
        FeatureTransactions featureTx;
        int[] battery;
        String fw;
        UUID[] gatt;
        Rig(String name) { driver.bind(name,this,this); driver.onOpen(); }
        void feed(String rx) { driver.received(hex(rx)); }
        boolean sent(String frame) { return sent.stream().anyMatch(s -> Arrays.equals(s,hex(frame))); }
        long writes(String tlv) {
            byte[] payload=hex(tlv);
            return sent.stream().filter(f -> (f[4]&255)==255 &&
                    Arrays.equals(Arrays.copyOfRange(f,8,f.length-1),payload)).count();
        }
        public int maxAtomicBleWrite() { return limit; }
        public void send(byte[] bytes, Runnable flushed) {
            sent.add(bytes);
            if (flushed != null) {
                if (holdFlush) heldFlush=flushed; else flushed.run();
            }
        }
        public void after(Runnable task,long ms) { clock.after(task,ms); }
        public void cancel(Runnable task) { clock.cancel(task); }
        public void useBle(UUID service, UUID rx, UUID tx,long ms,long timeout) { gatt = new UUID[]{service,rx,tx}; }
        public void fail(String msg) { failed++; }
        public long millis() { return clock.now; }
        public void trace(String tag,String message) { }
        public void onConnected(String name) { ready++; }
        public void onBattery(int l,int r,int box,int charge) { battery = new int[]{l,r,box,charge}; }
        public void onNoiseMode(int v) { mode=v; }
        public void onEqualizer(Integer v) {
            eq=v==null ? -1 : v;
            eqReports++;
            if (featureTx != null && v != null) {
                FeatureTransactions.Request receipt=featureTx.receipt(FeatureId.EQUALIZER);
                featureTx.report(receipt, FeatureId.EQUALIZER, v, FeatureTransactions.dispatched(receipt));
            }
        }
        public void onFeatureValue(FeatureId id,int val) { features.put(id,val); }
        public void onFeatureText(FeatureId id,String text) { if (id==FeatureId.FIRMWARE_INFO) fw=text; }
        public void onDeepX(Integer v) { throw new AssertionError(); }
        public void onSpatial(Boolean v) { throw new AssertionError(); }
        public void onDisconnected(String msg) { }
        public void onError(String msg) { throw new AssertionError(msg); }
    }
    private static void routing() {
        QcyClient.Module module = new QcyClient.Module();
        check(module.matches("QCY H3") && module.matches("QCY MeloBuds N65") && !module.matches("QCY H3 Pro")
                && !module.matches("QCY H3-APP") && !module.matches("SOUNDPEATS H3") && !module.matches("QCY H2"),
                "model specific audio names");
        byte[] advert = hex("4173000000000000000000AC8460E12783");
        Rig h3 = new Rig("QCY H3"), n65 = new Rig("QCY MeloBuds N65");
        check(h3.driver.services(null).length == 0 && h3.driver.channels().length == 0, "no private writes to classic SPP");
        h3.driver.openFallback();
        check(h3.gatt[0].toString().startsWith("0000a002-") && h3.gatt[1].toString().startsWith("00000002-")
                && h3.gatt[2].toString().startsWith("00000001-") && !module.identifiesService(h3.gatt[0]), "A002 characteristics");
        check(h3.driver.requiresBlePeerScan() && h3.driver.blePeerManufacturerId() == 0x521c,
                "scanner requires scoped QCY manufacturer record");
        String mac = "84:ac:60:83:27:e1";
        check(h3.driver.matchesBlePeer(mac,0x521c,advert) && !n65.driver.matchesBlePeer(mac,0x521c,advert), "H3 product / peer");
        for (int i=11;i<=16;i++) {
            byte[] wrong=advert.clone(); wrong[i]^=1;
            check(!h3.driver.matchesBlePeer(mac,0x521c,wrong),"other same-name peer " + i);
        }
        for (int len=0;len<17;len++)
            check(!h3.driver.matchesBlePeer(mac,0x521c,Arrays.copyOf(advert,len)), "truncated advert " + len);
        check(!h3.driver.matchesBlePeer(mac,0x0059,advert) && !h3.driver.matchesBlePeer("84-ac:60:83:27:e1",0x521c,advert)
                && !h3.driver.matchesBlePeer("84:ac:60:83:2X:e1",0x521c,advert), "company and address format");
        advert[0]=(byte)0x80; advert[1]=0x7e;
        check(n65.driver.matchesBlePeer(mac,0x521c,advert) && !h3.driver.matchesBlePeer(mac,0x521c,advert), "N65 product / peer");
    }
    private static void n65() {
        for (int width=1;width<26;width++) {
            Rig r=new Rig("QCY MeloBuds N65");
            byte[] all=hex(FW+BAT+ANC+OFF);
            for (int at=0;at<all.length;at+=width)
                r.driver.received(Arrays.copyOfRange(all,at,Math.min(all.length,at+width)));
            check(r.ready==1 && "2.0.13".equals(r.fw) && r.mode==MODE_OFF, "N65 capture chunks "+width);
            check(Arrays.equals(r.battery,new int[]{100,100,100,0}) && r.driver.caps()==(CAP_BATTERY|CAP_NOISE),
                    "N65 three batteries "+width);
            r.driver.onClose();
        }
        Rig r=new Rig("QCY MeloBuds N65");
        check(r.sent("FEDCBAC0FF000423FE0130EF"), "captured firmware query");
        r.feed(OFF+"FEDCBA00FF00070123300302000DEFFEDCBA00FF00070012300302000DEF");
        check(r.ready==0, "ignore unsolicited push before identity, wrong status and wrong seq");
        r.feed(FW);
        check(r.sent("FEDCBAC0FF000424FE012FEF") && r.sent("FEDCBAC0FF000426FE0117EF"), "captured read sequence");
        r.feed("FEDCBA00FF000700262F03646464EF"+ANC);
        check(r.mode==MODE_ANC && r.battery==null, "mismatched read kind cannot steal seq");
        r.feed(BAT);
        r.feed("FEDCBA80FF0006012F03D8D080EF");
        check(Arrays.equals(r.battery,new int[]{88,80,255,7}),"N65 charge flags and unavailable case level");
        r.feed("FEDCBA80FF0005012F020050EF");
        check(Arrays.equals(r.battery,new int[]{0,80,255,0}),"two-ear report preserves empty ear and omits case");
        r.driver.changeNoise(MODE_OFF,()->r.flushes++);
        check(r.flushes==1 && r.sent("FEDCBAC0FF0006281703020000EF") && r.mode==MODE_ANC, "off written once");
        r.feed("FEDCBA00FF00020028EF");
        check(r.mode==MODE_ANC, "empty ACK never changes current mode");
        r.feed(OFF);
        check(r.mode==MODE_OFF, "confirmed mode push");
        r.driver.changeNoise(MODE_ANC,null); r.driver.changeNoise(MODE_TRANS,null);
        r.clock.tick(2999);
        check(r.writes("1703010500")==0 && r.writes("1703030104")==0,"rapid N65 changes wait for transition");
        r.clock.tick(1);
        check(r.writes("1703030104")==1 && r.writes("1703010500")==0, "N65 applies newest request once");
        r.feed("FEDCBA00FF000600274A020000EF");
        check(r.features.get(FeatureId.LOW_LATENCY)==0, "N65 game mode response");
        r.driver.writeFeature(FeatureId.LOW_LATENCY,1,()->r.flushes++);
        check(r.writes("4A020100")==1 && r.flushes==2 && r.features.get(FeatureId.LOW_LATENCY)==0,
                "game command matches field capture and awaits state");
        r.feed("FEDCBA80FF0005014A020100EF");
        check(r.features.get(FeatureId.LOW_LATENCY)==1, "N65 game state push");
        r.driver.changeNoise(MODE_ANC,null);
        r.clock.tick(3000);
        check(r.writes("1703010500")==1,"N65 captured ANC default");
        int before=r.sent.size();
        r.driver.writeFeature(FeatureId.EQUALIZER,3,null);
        r.driver.writeFeature(FeatureId.FIND_MY_BUDS,1,null);
        r.driver.changeNoise(9,null);
        check(r.sent.size()==before,"read-only EQ, no find/reset or arbitrary modes");
        r.driver.onClose(); r.feed(FW+OFF); r.clock.tick(5000);
        check(r.sent.size()==before && r.driver.caps()==0,"late data and delayed readbacks after close");
        Rig other=new Rig("QCY MeloBuds N65");
        other.feed(FW.replace("02000DEF","02000EEF")+BAT+ANC);
        before=other.sent.size(); other.driver.changeNoise(MODE_OFF,null);
        check(other.driver.caps()==CAP_BATTERY && other.sent.size()==before, "unknown firmware read only");
    }
    private static void h3() {
        Rig r=new Rig("QCY H3");
        check(r.sent("FEDCBAC003000600FFFFFFFF00EF"), "captured target query");
        r.feed(H3_ID.replace("4173EF","4178EF"));
        check(r.ready==0,"reject sibling product id on GATT session");
        r.clock.tick(1800);
        r.feed(H3_ID.replace("000003050912","000103050912"));
        check(r.ready==1 && "0.9.1.2".equals(r.fw), "H3 captures firmware and hardware ids");
        // Fresh session retains captured identity sequence zero.
        r.driver.onClose(); r.driver.onOpen(); r.feed(H3_ID);
        r.feed(H3_BAT);
        check(Arrays.equals(r.battery,new int[]{50,255,255,0}) && (r.driver.caps()&CAP_BATTERY_SINGLE)!=0,
                "single headset battery and charge from measured ADV field");
        check(r.features.get(FeatureId.LOW_LATENCY)==0,"H3 game mode read only");
        r.feed("FEDCBA00FF000700031703010102EF");
        r.driver.changeNoise(MODE_TRANS,null);
        check(r.sent("FEDCBAC0FF0006041703030104EF") && r.mode==MODE_ANC,"H3 captured transparency");
        r.driver.changeNoise(MODE_ANC,null);
        check(r.sent("FEDCBAC0FF0006051703010102EF"),"H3 restore noisy/high profile");
        r.feed(H3_EQ);
        FeatureDescriptor eq = Arrays.stream(r.driver.featureDescriptors()).filter(s -> s.id == FeatureId.EQUALIZER).findFirst().orElse(null);
        check(r.eq==QcyClient.CURRENT_CURVE && eq!=null && eq.kind==FeatureDescriptor.Kind.READ_ONLY && eq.options.length==8
                && (r.driver.caps() & CAP_EQUALIZER)==0, "captured H3 curve has preset ID 1 with different filter data");
        int before = r.sent.size();
        r.driver.writeFeature(FeatureId.EQUALIZER,1,null);
        r.driver.writeFeature(FeatureId.LOW_LATENCY,1,null);
        check(r.sent.size()==before,"H3 no segmented curve writes, no H3 Pro game write");
        check(r.sent.stream().allMatch(f -> f.length<=20), "control messages fit minimum ATT payload");
        Rig silent = new Rig("QCY H3");
        silent.driver.received(hex("FEDCBA00FFFFFF"+FW));
        silent.clock.tick(4600);
        check(silent.failed==1 && silent.ready==0,"oversize length and cross-model handshake ignored");
    }
    private static byte[] eqResponse(int seq,byte[] curve) {
        byte[] msg = new byte[12+curve.length];
        byte[] header = hex("FEDCBA00FF000000002200");
        System.arraycopy(header,0,msg,0,header.length);
        msg[6]=(byte)(curve.length+4); msg[8]=(byte)seq; msg[10]=(byte)curve.length;
        System.arraycopy(curve,0,msg,11,curve.length);
        msg[msg.length-1]=(byte)0xef;
        return msg;
    }
    // SHA-256 over each official-app curve's literal data bytes, taken independently from
    // e32e4be:Protocol/QcyN65Equalizer.cs. Includes master gain, complete filters and their order.
    private static final String[] N65_SHA = {
        "01 5a7290dc3f28a478bd3822899b182a0e767b4de8d5b1cfd18baf388de37e4a58",
        "13 e9f7330e35aee44ef6089351f1b69712fd54b9073b8ea2a2b316b7f6376391d4",
        "02 1575db8f350581410200b64a33b48bcc0fa8135f0e379ac37a104d1845e9cda4",
        "03 3dfe26b4e7f2997ed2751d6792010fe20be6c12177b0be0808d7cd7488eba1cc",
        "04 aad6b8d01befcfbc4149449b0179dc31950b2cb6db99ccf3a7adae851eee10c0",
        "05 b26f8e5672e08e00b667573a9ade3d6a5a158a40cbcf375332c997c63441afdd",
        "06 e443e6cf74975f2b31b394871aa8073a1428169b7eb536a8cadd41198f2a299b",
        "11 6254ca9c7a98520e6beab3adbfaa4c3f0568fd4c3fed5fc2068cb29393c7df1f",
        "10 426113277fc39ef9d35c2efc71352e58bfd43090eed20cf43dc69e3c61531173",
        "0f 734b25410c567e9f59b0fa4ece46f595b9c7950e83f9be6f6b146e8256891576",
        "0d 8c7d62bc323da334b76ba6e88f5f82ff8bbfe54dfee182dff206e133053ef6df"
    };
    private static void hardwareEq() throws Exception {
        byte[] def=QcyEqualizer.curve(QcyProtocol.Model.N65,1);
        for(String entry:N65_SHA) {
            int id=Integer.parseInt(entry.substring(0,2),16);
            Rig r=new Rig("QCY MeloBuds N65");
            r.limit=512;
            r.feed(FW);
            int before=r.sent.size(); r.driver.setEqualizer(id);
            check(r.sent.size()==before,"await current-session EQ before write");
            r.driver.received(eqResponse(0x25,def));
            check(r.eq==1 && (r.driver.caps() & CAP_EQUALIZER)!=0,"captured preset enables writes");
            r.driver.setEqualizer(id);
            byte[] wire=r.sent.get(r.sent.size()-1);
            byte[] raw=Arrays.copyOfRange(wire,10,wire.length-1);
            check(wire.length==(id==1?63:70) && (wire[3]&255)==0xc0 && (wire[4]&255)==255
                    && wire[6]==wire.length-8 && wire[8]==0x22 && wire[9]==raw.length
                    && Arrays.equals(MessageDigest.getInstance("SHA-256").digest(raw),hex(entry.substring(3))),
                    "complete hardware curve "+entry.substring(0,2));
            r.feed("FEDCBA00FF00020028EF");
            r.clock.tick(350);
            int seq=r.sent.get(r.sent.size()-1)[7]&255;
            byte[] wrongGain=raw.clone();
            wrongGain[1]^=1; // Same preset id, different master gain.
            int reports = r.eqReports;
            r.driver.received(eqResponse(seq,wrongGain));
            check(r.eq==1 && r.eqReports==reports,"empty ACK and mismatched full curve ignored");
            r.driver.queryEqualizer();
            int verified=r.sent.get(r.sent.size()-1)[7]&255;
            r.driver.received(eqResponse(verified,raw));
            check(r.eq==id && r.eqReports==reports+1, "complete readback confirms selected curve "+id);
            r.driver.onClose();
        }
        Rig shortMtu=new Rig("QCY MeloBuds N65");
        shortMtu.limit=62; shortMtu.feed(FW); shortMtu.driver.received(eqResponse(0x25,def));
        int before=shortMtu.sent.size();
        shortMtu.driver.setEqualizer(1);
        check(before==shortMtu.sent.size() && (shortMtu.driver.caps() & CAP_EQUALIZER)==0,
                "one byte below smallest atomic frame leaves status read-only");
        Rig partial=new Rig("QCY MeloBuds N65");
        partial.limit=63; partial.feed(FW); partial.driver.received(eqResponse(0x25,def));
        before=partial.sent.size(); partial.driver.setEqualizer(2);
        check(partial.sent.size()==before,"partial negotiated MTU blocks larger presets");
        partial.driver.setEqualizer(1);
        check(partial.sent.get(partial.sent.size()-1).length==63,"minimum exact size allowed");
        partial.clock.tick(8100);
        check(partial.eq==-1 && partial.sent.stream().filter(f -> f.length==63).count()==1,
                "unconfirmed curve loses current value on timeout without retrying the write");
        Rig otherFw=new Rig("QCY MeloBuds N65");
        otherFw.limit=247; otherFw.feed(FW.replace("02000DEF","02000EEF")); otherFw.driver.received(eqResponse(0x25,def));
        before=otherFw.sent.size(); otherFw.driver.setEqualizer(1);
        check(otherFw.sent.size()==before && (otherFw.driver.caps()&CAP_EQUALIZER)==0,"unknown EQ firmware disallows writes");
        Rig h=new Rig("QCY H3");
        h.limit=84; h.feed(H3_ID); h.feed(H3_EQ);
        before=h.sent.size(); h.driver.setEqualizer(2);
        check(h.sent.size()==before,"H3 cannot borrow H3 Pro preset curves");
        h.holdFlush=true;
        h.driver.setEqualizer(1);
        byte[] captured=hex("FEDCBAC0FF004C04224901DAFD3700FA00280002DC00B4FB500002F40164004600020807FA00640002"
                +"F00A2C015000029411C8008200024C1DFA00780002E803000046000210270000460002F0550000460002EF");
        check(Arrays.equals(captured,h.sent.get(h.sent.size()-1)), "actual H3 default SET exactly (matched seq)");
        h.driver.onClose(); h.clock.tick(9000);
        h.heldFlush.run(); h.driver.onOpen();
        check((h.driver.caps() & CAP_EQUALIZER)==0,"late old flush cannot confirm after reconnect");
    }
    private static void restoreFromUi() {
        for (boolean h3 : new boolean[]{true,false}) {
            Rig r=new Rig(h3?"QCY H3":"QCY MeloBuds N65");
            r.limit=84;
            byte[] canonical=QcyEqualizer.curve(h3?QcyProtocol.Model.H3:QcyProtocol.Model.N65,1);
            r.feed(h3?H3_ID:FW);
            if (h3) r.feed(H3_EQ);
            else {
                byte[] edited=canonical.clone();
                edited[1]^=1;
                r.driver.received(eqResponse(0x25,edited));
            }
            check(r.eq==QcyClient.CURRENT_CURVE, "original preset ID with different band/master has distinct display value");
            r.featureTx=new FeatureTransactions(new FeatureTransactions.Host() {
                public boolean live(){return r.driver.isConnected();}
                public boolean writable(FeatureId id,int value){
                    return Arrays.stream(r.driver.featureDescriptors()).anyMatch(s -> s.id==id &&
                            s.kind==FeatureDescriptor.Kind.CHOICE && s.isValidValue(value));
                }
                public Integer currentValue(FeatureId id){return r.eq;}
                public void read(FeatureId id){r.driver.queryFeature(id);}
                public void write(FeatureId id,int value,BooleanSupplier claim,Runnable flushed){
                    if(claim.getAsBoolean()) r.driver.writeFeature(id,value,flushed);
                }
                public void later(Runnable task,long delay){r.clock.after(task,delay);}
                public void cancel(Runnable task){r.clock.cancel(task);}
                public void changed(FeatureId id,int value,boolean active,boolean success){}
            });
            check(r.featureTx.begin(FeatureId.EQUALIZER,1) && r.featureTx.busy(FeatureId.EQUALIZER),
                    "UI feature transaction dispatches restore with same reported hardware ID");
            byte[] write=r.sent.get(r.sent.size()-1);
            check(write.length==11+canonical.length && Arrays.equals(canonical,Arrays.copyOfRange(write,10,write.length-1)),
                    "restore sends full default curve through normal transaction");
            r.clock.tick(350);
            r.driver.received(eqResponse(r.sent.get(r.sent.size()-1)[7]&255,canonical));
            check(r.eq==1 && !r.featureTx.busy(FeatureId.EQUALIZER), "matching full curve completes UI transaction");
            int before=r.sent.size();
            check(r.featureTx.begin(FeatureId.EQUALIZER,1) && !r.featureTx.busy(FeatureId.EQUALIZER)
                    && r.sent.size()==before,"already exact factory curve does not write again");
        }
    }
    public static void main(String[] args) throws Exception {
        routing(); n65(); h3(); hardwareEq(); restoreFromUi();
        System.out.println("QcyChecks: "+checks+" passed");
    }
}
