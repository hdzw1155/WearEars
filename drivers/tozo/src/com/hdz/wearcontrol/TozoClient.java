package com.hdz.wearcontrol;

import java.util.UUID;

/** NC9 Pro uses complete GATT notifications on the audio peer. The case is a separate peer. */
final class TozoClient extends WireDriver {
    private static final UUID SERVICE = id(0xb610), NOTIFY = id(0xb612), WRITE = id(0xb611);
    private static final FeatureDescriptor SCENES = FeatureDescriptor.choice(FeatureId.ANC_LEVEL,
            VERIF_UNTESTED, FeatureDescriptor.SAFETY_NONE, 1 << MODE_ANC, false,
            new OptionItem(1, "降噪", "Noise cancelling"), new OptionItem(3, "抗风噪", "Wind", OptionItem.ROLE_WIND),
            new OptionItem(4, "休闲", "Leisure"), new OptionItem(6, "自适应", "Adaptive", OptionItem.ROLE_ADAPTIVE));
    private static UUID id(int id) {
        return UUID.fromString(String.format(java.util.Locale.ROOT, "0000%04x-0000-1000-8000-00805f9b34fb", id));
    }
    private volatile boolean batteryKnown, noiseKnown;
    private volatile int current = -1;
    private int expectedAck = -1;
    private long writeGeneration, modeSettlesAt;
    private boolean waitingForFlush;
    private final Runnable deadline = () -> { if (!isConnected()) fail("TOZO status timed out"); };
    private final Runnable readback = this::queryNoise;

    public static final class Module implements DriverModule {
        public boolean matches(String name) { return name != null && "TOZO NC9 Pro".equalsIgnoreCase(name.trim()); }
        public WireDriver create() { return new TozoClient(); }
    }
    protected UUID[] services(UUID[] advertised) { return new UUID[0]; }
    protected void openFallback() { openBle(SERVICE, NOTIFY, WRITE, 500, 10000); }
    protected void opened() {
        if (!new Module().matches(deviceName())) { fail("Unknown TOZO model"); return; }
        schedule(deadline, 6000);
        queryNoise();
        schedule(this::queryBattery, 150);
    }
    protected void closed() {
        batteryKnown = noiseKnown = waitingForFlush = false;
        current = expectedAck = -1;
        modeSettlesAt = 0;
    }
    private boolean modeSettled() { return !waitingForFlush && clockMillis() >= modeSettlesAt; }
    public void queryNoise() { if (modeSettled()) write(new byte[]{0, 0x30, 0, 0}); }
    public void queryBattery() { write(new byte[]{0, 2, 0, 0}); }

    protected void received(byte[] packet) {
        if (!transportOpen() || packet == null || packet.length < 5 || packet.length != 4 + (packet[2] & 255)) return;
        byte check = 0;
        for (int i = 3; i < packet.length - 1; i++) check += packet[i];
        if (packet[packet.length - 1] != check) return;
        int value = packet[3] & 255;
        if (packet[0] == 0 && packet[1] == 2 && packet.length == 6) {
            int right = packet[4] & 255;
            if (value > 100 || right > 100) return;
            batteryKnown = true;
            cancel(deadline); ready();
            events().onBattery(value, right, 255, -1);
        } else if (packet[0] == 0 && packet[1] == 0x30 && packet.length == 5) {
            int mode = value == 0 ? MODE_OFF : value == 2 ? MODE_TRANS : SCENES.isValidValue(value) ? MODE_ANC : -1;
            if (mode < 0 || !modeSettled()) return;
            current = value;
            noiseKnown = true;
            cancel(deadline); ready();
            events().onNoiseMode(mode);
            if (mode == MODE_ANC) confirmFeature(SCENES, value);
        } else if (packet[0] == 0x10 && (packet[1] & 255) == expectedAck && packet.length == 5 && value == 0) {
            expectedAck = -1;
            waitForSettledMode();
        } else if (isConnected() && packet[0] == 0x20 && packet[1] == 0x0d && packet.length == 6
                && value == 1 && (packet[4] == 1 || packet[4] == 3)) {
            waitForSettledMode();
        }
    }
    public void changeNoise(int mode, Runnable flushed) {
        if (!noiseKnown || mode < MODE_ANC || mode > MODE_TRANS) return;
        set(mode == MODE_OFF ? 0 : mode == MODE_TRANS ? 2 : 1, flushed);
    }
    public void queryFeature(FeatureId id) { if (id == FeatureId.ANC_LEVEL || id == FeatureId.NOISE_MODE) queryNoise(); }
    public void writeFeature(FeatureId id, int value, Runnable flushed) {
        if (id == FeatureId.NOISE_MODE) changeNoise(value, flushed);
        if (id == FeatureId.ANC_LEVEL && SCENES.isValidValue(current) && SCENES.isValidValue(value)) set(value, flushed);
    }
    private void set(int scene, Runnable flushed) {
        int command;
        switch (scene) {
            case 0: case 1: command = 4; break;
            case 2: command = 5; break;
            case 3: command = 7; break;
            case 4: command = 8; break;
            case 6: command = 0x11; break;
            default: return;
        }
        byte enable = (byte) (scene == 0 ? 0 : 1);
        cancel(readback);
        waitingForFlush = true;
        expectedAck = command;
        long generation = ++writeGeneration;
        writeThen(new byte[]{0x10, (byte) command, 1, enable, enable}, () -> {
            if (flushed != null) flushed.run();
            if (generation != writeGeneration) return;
            waitingForFlush = false;
            waitForSettledMode();
        });
    }
    private void waitForSettledMode() {
        // Captures show intermediate states until 1.5 s after the SET acknowledgement.
        // A generic transaction may also ask for a read after 1 s; use the same gate for both.
        modeSettlesAt = clockMillis() + 1500;
        cancel(readback);
        schedule(readback, 1500);
    }
    public FeatureDescriptor[] featureDescriptors() {
        return SCENES.isValidValue(current) ? new FeatureDescriptor[]{SCENES} : new FeatureDescriptor[0];
    }
    public String brandName() { return "TOZO"; }
    public int potentialCaps() { return CAP_BATTERY | CAP_NOISE; }
    public int caps() { return (batteryKnown ? CAP_BATTERY : 0) | (noiseKnown ? CAP_NOISE : 0); }
}
