package com.hdz.wearcontrol;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

/** Bose BMAP over SPP. Only a matching ProductInfo and a live feature report authorize writes. */
final class BoseClient extends WireDriver {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    private static final int ANR = 0x0106, CNC = 0x0105, MODE = 0x1f03, BATTERY = 0x0202, FW = 5;
    private static final int GET = 1, SETGET = 2, STATUS = 3, START = 5;
    private static final int ANC_OFF = (1 << MODE_ANC) | (1 << MODE_OFF);
    private static final int ANC_AWARE = (1 << MODE_ANC) | (1 << MODE_TRANS);
    private static final FeatureDescriptor FIRMWARE = FeatureDescriptor.readOnly(FeatureId.FIRMWARE_INFO, VERIF_UNTESTED, false);

    enum Model {
        QC35(0x400c,8,ANR, "qc35","qc35 i","qc35 headphones","quietcomfort 35","quietcomfort 35 i"),
        QC35_II(0x4020,8,ANR, "qc35 ii","qc35 ii headphones","quietcomfort 35 ii","quietcomfort 35 ii headphones","quietcomfort 35 headphones ii","quietcomfort 35 series ii"),
        QC45(0x4039,8,MODE,"qc45","quietcomfort 45","quietcomfort 45 headphones"),
        QC(0x4075,8,MODE,"qc headphones","quietcomfort headphones","quietcomfort sc","quietcomfort sc headphones"),
        NC700(0x4024,8,CNC,"nc 700","nc700","nc 700 headphones","headphones 700","noise cancelling headphones 700"),
        EARBUDS(0x402f,8,MODE,"qc earbuds","quietcomfort earbuds","quietcomfort earbuds 1st gen"),
        ULTRA2(0x4082,2,MODE,"qc ultra headphones 2","qc ultra 2 headphones","qc ultra headphones 2nd gen","quietcomfort ultra headphones 2nd gen","quietcomfort ultra headphones 2"),
        ULTRA2_BUDS(0x4062,2,MODE,"qc ultra earbuds 2","qc ultra earbuds 2nd gen","quietcomfort ultra earbuds 2nd gen","quietcomfort ultra earbuds 2"),
        OPEN(0x4068,2,0,"ultra open earbuds");

        final int id, channel, noise;
        final String[] names;
        Model(int id, int channel, int noise, String... names) {
            this.id = id; this.channel = channel; this.noise = noise; this.names = names;
        }
        private static final java.util.regex.Pattern PREFIX = java.util.regex.Pattern.compile("^bose\\s+");
        private static final java.util.regex.Pattern SEPARATORS = java.util.regex.Pattern.compile("[-_\\s]+");
        static Model match(String label) {
            if (label == null) return null;
            String lower = PREFIX.matcher(label.toLowerCase(Locale.ROOT).trim()).replaceFirst("");
            String n = SEPARATORS.matcher(lower.replace("(", "").replace(")", "")).replaceAll(" ");
            for (Model m : values()) for (String name : m.names) if (name.equals(n)) return m;
            return null;
        }
    }

    private Model model;
    private boolean productRequested, identified, rejected;
    private volatile boolean batteryKnown, firmwareKnown, noiseKnown;
    private int anrMask, lastAnr = -1;
    private volatile FeatureDescriptor levels;
    private final byte[] frame = new byte[259];
    private int used;
    private final Runnable timeout = () -> { if (!isConnected()) fail("Bose BMAP handshake timed out"); };

    @Override protected void prepare() { model = Model.match(deviceName()); }
    @Override protected UUID[] services(UUID[] advertised) { return model == null ? new UUID[0] : new UUID[]{SPP}; }
    @Override protected int[] channels() {
        if (model == null) return new int[0];
        return model == Model.QC ? new int[]{8,9} : new int[]{model.channel};
    }
    @Override protected void opened() {
        if (model == null) { fail("Unknown Bose model"); return; }
        used = 0;
        // These headsets ignore other GETs until BMAP version negotiation completes.
        if (model.noise == ANR || model == Model.QC45 || model == Model.QC) write(packet(1,GET));
        else requestProduct();
        schedule(timeout,5500);
    }
    private void requestProduct() {
        productRequested = true;
        write(packet(3,GET));
    }
    @Override protected void closed() {
        used = anrMask = 0;
        lastAnr = -1;
        productRequested = identified = rejected = batteryKnown = firmwareKnown = noiseKnown = false;
        levels = null;
    }
    private static byte[] packet(int address, int operation, int... payload) {
        byte[] b = new byte[payload.length + 4];
        b[0] = (byte)(address >> 8); b[1] = (byte)address;
        b[2] = (byte)operation; b[3] = (byte)payload.length;
        for (int i = 0; i < payload.length; i++) b[4+i] = (byte)payload[i];
        return b;
    }
    @Override protected void received(byte[] bytes) {
        if (!transportOpen() || model == null || bytes == null) return;
        for (byte b : bytes) {
            frame[used++] = b;
            if (used >= 4 && used == 4 + (frame[3] & 255)) {
                if (!rejected && (frame[2] & 0x0f) == STATUS)
                    status((frame[0] & 255) * 256 + (frame[1] & 255), Arrays.copyOfRange(frame,4,used));
                used = 0;
            }
        }
    }
    private void status(int address, byte[] p) {
        if (address == 1 && !productRequested && p.length >= 3 && p.length <= 16) {
            for (byte b : p) if (b != '.' && (b < '0' || b > '9')) return;
            requestProduct();
            return;
        }
        if (productRequested && address == 3 && p.length == 3) {
            if (((p[0] & 255) * 256 + (p[1] & 255)) != model.id) {
                identified = noiseKnown = batteryKnown = firmwareKnown = false;
                rejected = true;
                levels = null;
                cancel(timeout);
                fail("Bose product ID mismatch"); return;
            }
            if (!identified) {
                identified = true;
                write(packet(BATTERY,GET)); write(packet(FW,GET));
                if (model.noise != 0) write(packet(model.noise,GET));
            }
            return;
        }
        if (!identified) return;
        if (address == BATTERY) battery(p);
        else if (address == FW && p.length > 0 && p.length <= 64) {
            for (byte b : p) if (b < 32 || b > 126) return;
            firmwareKnown = true; markReady();
            confirmFeature(FIRMWARE); reportFeatureText(FeatureId.FIRMWARE_INFO, new String(p,StandardCharsets.US_ASCII));
        } else if (model.noise != 0 && address == model.noise) noise(p);
    }
    private void markReady() { if (!isConnected()) { cancel(timeout); ready(); } }
    private void battery(byte[] p) {
        if (p.length == 0) return;
        if (model == Model.ULTRA2_BUDS) {
            if (p.length % 4 != 0) return;
            int[] values = {255,255,255,255,255};
            boolean[] seen = new boolean[5];
            for (int i = 0; i < p.length; i += 4) {
                int id = p[i+3] & 255, value = p[i] & 255;
                if (id < 1 || id > 4) continue;
                if (seen[id] || (value > 100 && value != 255)) return;
                seen[id] = true; values[id] = value;
            }
            if (values[1] == 255 && values[2] == 255 && values[3] == 255) return;
            batteryKnown = true; markReady(); events().onBattery(values[2],values[1],values[3],-1);
        } else {
            // Only interpret a single scalar/whole-device record. Do not label a bud as the case.
            if (p.length != 1 && (p.length != 4 || p[3] != 0)) return;
            int pct = p[0] & 255;
            if (pct > 100) return;
            batteryKnown = true; markReady(); events().onBattery(pct,255,255,-1);
        }
    }
    private void noise(byte[] p) {
        int value;
        if (model.noise == ANR) {
            if (p.length != 2) return;
            int setting = p[0] & 255, mask = p[1] & 255;
            if (setting > 3 || (mask & (1 << setting)) == 0 || (mask & 1) == 0 || (mask & 10) == 0) return;
            if (mask != anrMask) {
                anrMask = mask;
                ArrayList<OptionItem> options = new ArrayList<>();
                for (int i = 1; i <= 3; i++) if ((mask & (1 << i)) != 0)
                    options.add(new OptionItem(i,"档位 "+i,"Level "+i));
                levels = FeatureDescriptor.choice(FeatureId.ANC_LEVEL, VERIF_UNTESTED,0,
                        1 << MODE_ANC,false,options.toArray(new OptionItem[0]));
            }
            if (setting != 0) lastAnr = setting;
            value = setting == 0 ? MODE_OFF : MODE_ANC;
            noiseKnown = true; markReady();
            if (setting != 0) confirmFeature(levels,setting);
        } else if (model.noise == CNC) {
            if (p.length != 3 || p[0] != 11 || (p[1] & 255) > 10) return;
            if ((p[2] & 1) == 0) {
                noiseKnown = false;
                events().onNoiseMode(-1);
                return;
            }
            int strength = 10 - p[1];
            value = strength == 0 ? MODE_TRANS : MODE_ANC;
            if (levels == null) {
                OptionItem[] options = new OptionItem[11];
                for (int i = 0; i <= 10; i++) options[i] = new OptionItem(i,Integer.toString(i),Integer.toString(i));
                levels = FeatureDescriptor.choice(FeatureId.ANC_LEVEL,VERIF_UNTESTED,0,1 << MODE_ANC,false,options);
            }
            noiseKnown = true; markReady(); confirmFeature(levels,strength);
        } else if (model.noise == MODE) {
            if (p.length != 1 || (p[0] & 255) > 10) return;
            // Slots beyond 1 can be custom, immersive or other factory modes. Preserve "unknown".
            value = p[0] == 0 ? MODE_ANC : p[0] == 1 ? MODE_TRANS : -1;
            noiseKnown = true; markReady();
        } else return;
        events().onNoiseMode(value);
    }
    @Override public void queryNoise() { if (identified && model.noise != 0) write(packet(model.noise,GET)); }
    @Override public void queryBattery() { if (identified) write(packet(BATTERY,GET)); }
    private void set(int address, int op, Runnable flushed, int... payload) {
        writeThen(packet(address,op,payload), () -> {
            if (flushed != null) flushed.run();
            schedule(() -> { if (identified) write(packet(address,GET)); },250);
        });
    }
    @Override public void changeNoise(int mode, Runnable flushed) {
        if (!identified || !noiseKnown || !Controls.allowsNoise(caps(),mode)) return;
        if (model.noise == ANR) {
            int enabled = lastAnr > 0 && (anrMask & (1 << lastAnr)) != 0 ? lastAnr : (anrMask & 2) != 0 ? 1 : 3;
            set(ANR,SETGET,flushed,mode == MODE_ANC ? enabled : 0);
        } else if (model.noise == CNC) set(CNC,SETGET,flushed,mode == MODE_ANC ? 0 : 10,1);
        else set(MODE,START,flushed,mode == MODE_ANC ? 0 : 1,0);
    }
    @Override public void queryFeature(FeatureId id) {
        if (id == FeatureId.ANC_LEVEL || id == FeatureId.NOISE_MODE) queryNoise();
        else if (id == FeatureId.FIRMWARE_INFO && identified) write(packet(FW,GET));
    }
    @Override public void writeFeature(FeatureId id, int value, Runnable flushed) {
        if (id == FeatureId.NOISE_MODE) { changeNoise(value,flushed); return; }
        if (id != FeatureId.ANC_LEVEL || !identified || !noiseKnown || levels == null) return;
        if (model.noise == ANR && value >= 1 && value <= 3 && (anrMask & (1 << value)) != 0)
            set(ANR,SETGET,flushed,value);
        else if (model.noise == CNC && value >= 0 && value <= 10) set(CNC,SETGET,flushed,10-value,1);
    }
    @Override public FeatureDescriptor[] featureDescriptors() {
        ArrayList<FeatureDescriptor> specs = new ArrayList<>();
        if (noiseKnown && levels != null) specs.add(levels);
        if (firmwareKnown) specs.add(FIRMWARE);
        return specs.toArray(new FeatureDescriptor[0]);
    }
    private int topology() { return model == Model.ULTRA2_BUDS ? CAP_BATTERY : CAP_BATTERY_SINGLE; }
    private int noiseCaps() {
        if (model == null || model.noise == 0) return 0;
        return CAP_NOISE | Controls.restrictNoiseModes(model.noise == ANR ? ANC_OFF : ANC_AWARE);
    }
    @Override public int potentialCaps() { return topology() | noiseCaps(); }
    @Override public int caps() { return (batteryKnown ? topology() : 0) | (noiseKnown ? noiseCaps() : 0); }
    @Override public String brandName() { return "Bose"; }
    public static final class Module implements DriverModule {
        @Override public boolean matches(String name) { return Model.match(name) != null; }
        @Override public WireDriver create() { return new BoseClient(); }
    }
}
