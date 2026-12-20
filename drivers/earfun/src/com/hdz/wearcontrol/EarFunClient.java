package com.hdz.wearcontrol;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** EarFun Air Pro 4. The selected name and TW600-3091 firmware identify the protocol. */
final class EarFunClient extends WireDriver implements GaiaV3Reports.Sink {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    private static final int FIRMWARE = 9, LEFT = 6, RIGHT = 7, CASE = 0x17, NOISE = 0x15;
    private static final String DEVICE_FW = "TW600-3091_";
    private static final FeatureDescriptor VERSION = FeatureDescriptor.readOnly(FeatureId.FIRMWARE_INFO, VERIF_UNTESTED, false);
    private GaiaV3Reports decoder;
    private volatile boolean identified, batteryKnown, noiseKnown;
    private int requestedMode = -1, remainingReads;
    private final Runnable timeout = () -> { if (!isConnected()) fail("EarFun status timed out"); };
    private final Runnable readback = this::checkSetting;

    public static final class Module implements DriverModule {
        public boolean matches(String name) { return name != null && "EarFun Air Pro 4".equalsIgnoreCase(name.trim()); }
        public WireDriver create() { return new EarFunClient(); }
    }
    protected UUID[] services(UUID[] advertised) { return new UUID[]{SPP}; }
    protected void opened() {
        if (!new Module().matches(deviceName())) { fail("Unknown EarFun model"); return; }
        decoder = new GaiaV3Reports();
        write(GaiaV3Reports.request(FIRMWARE));
        schedule(timeout, 5500);
    }
    protected void closed() {
        decoder = null;
        identified = batteryKnown = noiseKnown = false;
        requestedMode = -1;
        remainingReads = 0;
    }
    protected void received(byte[] bytes) { if (decoder != null && bytes != null) decoder.feed(bytes, this); }
    public boolean accepts(int vendor, int command, int size) {
        if (vendor != 10 || command >>> 8 != 0x83) return false;
        switch (command & 255) {
            case FIRMWARE: return size > DEVICE_FW.length() + 1;
            case LEFT: case RIGHT: case CASE: case NOISE: return size == 2;
            default: return false;
        }
    }
    public void receive(int vendor, int command, byte[] data) {
        if (data[0] != 0) return;
        int id = command & 255;
        if (id == FIRMWARE) {
            for (int i = 1; i < data.length; i++) if (data[i] < 32 || data[i] > 126) return;
            String version = new String(data, 1, data.length - 1, StandardCharsets.US_ASCII);
            if (!version.startsWith(DEVICE_FW)) return;
            boolean first = !identified;
            identified = true;
            ready();
            confirmFeature(VERSION);
            reportFeatureText(FeatureId.FIRMWARE_INFO, version);
            if (first) { queryNoise(); queryBattery(); }
            return;
        }
        if (!identified) return;
        int value = data[1] & 255;
        if (id == NOISE) {
            if (value > 2) return;
            int mode = value == 0 ? MODE_OFF : value == 1 ? MODE_ANC : MODE_TRANS;
            noiseKnown = true;
            if (mode == requestedMode) { requestedMode = -1; cancel(readback); }
            events().onNoiseMode(mode);
        } else if (value <= 100) {
            batteryKnown = true;
            events().onBattery(id == LEFT ? value : 255, id == RIGHT ? value : 255, id == CASE ? value : 255, -1);
        }
    }
    public void queryNoise() { if (identified) write(GaiaV3Reports.request(NOISE)); }
    public void queryBattery() {
        if (!identified) return;
        for (int part : new int[]{LEFT, RIGHT, CASE}) write(GaiaV3Reports.request(part));
    }
    public void changeNoise(int mode, Runnable flushed) {
        if (!noiseKnown || mode < MODE_ANC || mode > MODE_TRANS) return;
        int wire = mode == MODE_OFF ? 0 : mode == MODE_ANC ? 1 : 2;
        cancel(readback);
        requestedMode = mode;
        remainingReads = 5;
        writeThen(GaiaV3Reports.setting(0x14, wire), () -> {
            if (flushed != null) flushed.run();
            if (requestedMode == mode) schedule(readback, 1000);
        });
    }
    private void checkSetting() {
        if (requestedMode < 0 || remainingReads == 0) return;
        queryNoise();
        if (--remainingReads > 0) schedule(readback, 1000);
        else requestedMode = -1;
    }
    public String brandName() { return "EarFun"; }
    public int caps() { return (batteryKnown ? CAP_BATTERY : 0) | (noiseKnown ? CAP_NOISE : 0); }
    public int potentialCaps() { return CAP_BATTERY | CAP_NOISE; }
    public FeatureDescriptor[] featureDescriptors() { return identified ? new FeatureDescriptor[]{VERSION} : new FeatureDescriptor[0]; }
}
