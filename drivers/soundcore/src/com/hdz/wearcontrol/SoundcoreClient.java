package com.hdz.wearcontrol;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.UUID;

/** RFCOMM control for exact Soundcore models. Every write uses the current connection's state. */
final class SoundcoreClient extends WireDriver {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    private static final byte[] EMPTY = {};
    private static final FeatureDescriptor EQ = FeatureDescriptor.choice(FeatureId.EQUALIZER, VERIF_UNTESTED,
            FeatureDescriptor.SAFETY_NONE, 0, false, OptionItem.fromPresets(SoundcoreEqualizer.PRESETS));
    private static final FeatureDescriptor ANC_SCENE = FeatureDescriptor.choice(FeatureId.ANC_LEVEL, VERIF_UNTESTED,
            FeatureDescriptor.SAFETY_AUDIO_WARN, 1 << MODE_ANC, false,
            new OptionItem[]{new OptionItem(0, "交通", "Transport"), new OptionItem(1, "户外", "Outdoor"),
                    new OptionItem(2, "室内", "Indoor")});
    private SoundcoreProtocol.Model model;
    private SoundcoreProtocol.Decoder decoder;
    private volatile byte[] modes;
    private volatile boolean eqKnown, batteryKnown;
    private boolean statusKnown;
    private final Runnable timeout = () -> { if (!isConnected()) fail("Soundcore status request timed out"); };
    private final Runnable refresh = this::queryBattery;

    public static final class Module implements DriverModule {
        @Override public boolean matches(String name) { return SoundcoreProtocol.model(name) != null; }
        @Override public WireDriver create() { return new SoundcoreClient(); }
    }
    @Override protected void prepare() { model = SoundcoreProtocol.model(deviceName()); }
    @Override protected UUID[] services(UUID[] advertised) {
        if (model == null) return new UUID[0];
        LinkedHashSet<UUID> candidates = new LinkedHashSet<>();
        if (advertised != null) {
            for (UUID id : advertised) {
                if (id != null && id.toString().startsWith(SoundcoreProtocol.VENDOR)) candidates.add(id);
            }
        }
        String suffix = model.serviceSuffix();
        if (suffix != null) candidates.add(UUID.fromString(SoundcoreProtocol.VENDOR + suffix));
        candidates.add(SPP);
        return candidates.toArray(new UUID[0]);
    }
    @Override protected void opened() {
        if (model == null) { fail("Unsupported Soundcore model"); return; }
        decoder = new SoundcoreProtocol.Decoder(model == SoundcoreProtocol.Model.SPACE_ONE_PRO);
        schedule(timeout, 6000);
        queryBattery();
    }
    @Override protected void closed() {
        decoder = null;
        modes = null;
        statusKnown = eqKnown = batteryKnown = false;
    }
    @Override protected void received(byte[] bytes) {
        if (transportOpen() && decoder != null && bytes != null) decoder.feed(bytes, this::frame);
    }
    private void frame(int command, byte[] body) {
        if (command == SoundcoreProtocol.STATUS && body.length > 0) snapshot(body);
        if (command == SoundcoreProtocol.MODES && statusKnown && isConnected() && model.modesWidth != 0
                && body.length == model.modesWidth) {
            int mode = SoundcoreProtocol.uiMode(body[0]);
            modes = mode >= 0 ? body : null;
            events().onNoiseMode(mode);
            if (sceneKnown(modes)) confirmFeature(ANC_SCENE, body[1]);
        }
    }
    private void snapshot(byte[] d) {
        statusKnown = model.identity(d) && (!model.earbuds() || ((d[0] & 255) <= 1 && (d[1] & 255) <= 1));
        if (!statusKnown) {
            modes = null;
            eqKnown = batteryKnown = false;
            return;
        }
        int mode = model.modesWidth == 0 ? -1 : SoundcoreProtocol.uiMode(d[model.modesOffset]);
        modes = mode >= 0 ? Arrays.copyOfRange(d, model.modesOffset, model.modesOffset + model.modesWidth) : null;
        int preset = model.nativeEq() ? (d[2] & 255) | ((d[3] & 255) << 8) : -1;
        eqKnown = preset >= 0 && (preset < SoundcoreEqualizer.PRESETS.length || preset == 0xfefe);
        int[] battery = battery(d);
        batteryKnown = battery[0] != 255 || battery[1] != 255 || battery[2] != 255;
        if (!batteryKnown && modes == null && !eqKnown) return;
        if (!isConnected()) { cancel(timeout); ready(); }
        if (batteryKnown) events().onBattery(battery[0], battery[1], battery[2], battery[3]);
        if (modes != null) events().onNoiseMode(mode);
        if (sceneKnown(modes)) confirmFeature(ANC_SCENE, modes[1]);
        if (eqKnown) {
            confirmFeature(EQ);
            events().onEqualizer(preset);
        }
    }
    private int[] battery(byte[] d) {
        int[] data = {255, 255, 255, -1};
        if (model.batterySteps == 0) return data;
        if (!model.earbuds()) {
            data[0] = level(d[0], model.batterySteps);
            if (model != SoundcoreProtocol.Model.SPACE_Q45 && model != SoundcoreProtocol.Model.SPACE_ONE
                    && (d[1] == 0 || d[1] == 1)) data[3] = d[1];
            return data;
        }
        boolean left = d[1] == 1 || d[0] == 0, right = d[1] == 1 || d[0] == 1;
        if (left) data[0] = level(d[2], model.batterySteps);
        if (right) data[1] = level(d[3], model.batterySteps);
        if (model.caseOffset >= 0) {
            int steps = model == SoundcoreProtocol.Model.SPACE_A40 ? 10 : model.batterySteps;
            data[2] = level(d[model.caseOffset], steps);
        }
        if ((!left || (d[4] & 255) <= 1) && (!right || (d[5] & 255) <= 1))
            data[3] = (left ? d[4] : 0) | (right ? d[5] * 2 : 0);
        return data;
    }
    private int level(byte raw, int steps) {
        int value = (raw & 255) + (model.zeroBasedBattery() ? 1 : 0);
        return value <= steps ? value * 100 / steps : 255;
    }
    @Override public void queryBattery() {
        if (transportOpen() && model != null) write(SoundcoreProtocol.outgoing(SoundcoreProtocol.STATUS, EMPTY));
    }
    @Override public void queryNoise() { if (model != null && model.modesWidth != 0) queryBattery(); }
    @Override public void queryEqualizer() { if (model != null && model.nativeEq()) queryBattery(); }
    @Override public void changeNoise(int mode, Runnable flushed) {
        byte[] current = modes;
        int raw = SoundcoreProtocol.wireMode(mode);
        if (!isConnected() || current == null || raw < 0) return;
        byte[] next = current.clone();
        next[0] = (byte) raw;
        sendSetting(SoundcoreProtocol.SET_MODES, next, flushed);
    }
    @Override public void setEqualizer(int preset) { writeFeature(FeatureId.EQUALIZER, preset, null); }
    @Override public void writeFeature(FeatureId id, int value, Runnable flushed) {
        if (id == FeatureId.NOISE_MODE) changeNoise(value, flushed);
        if (id == FeatureId.ANC_LEVEL) {
            byte[] current = modes;
            if (isConnected() && sceneKnown(current) && current[0] == 0 && value >= 0 && value <= 2) {
                byte[] next = current.clone();
                next[1] = (byte) value;
                sendSetting(SoundcoreProtocol.SET_MODES, next, flushed);
            }
        }
        if (id != FeatureId.EQUALIZER || !isConnected() || !eqKnown) return;
        byte[] payload = SoundcoreEqualizer.payload(value);
        if (payload != null) sendSetting(SoundcoreProtocol.SET_EQ, payload, flushed);
    }
    private void sendSetting(int command, byte[] body, Runnable flushed) {
        writeThen(SoundcoreProtocol.outgoing(command, body), () -> {
            cancel(refresh);
            schedule(refresh, 400);
            if (flushed != null) flushed.run();
        });
    }
    @Override public SoundPreset[] equalizerPresets() {
        return eqKnown ? SoundcoreEqualizer.PRESETS.clone() : new SoundPreset[0];
    }
    @Override public FeatureDescriptor[] featureDescriptors() {
        if (sceneKnown(modes)) return eqKnown ? new FeatureDescriptor[]{EQ, ANC_SCENE} : new FeatureDescriptor[]{ANC_SCENE};
        return eqKnown ? new FeatureDescriptor[]{EQ} : new FeatureDescriptor[0];
    }
    private boolean sceneKnown(byte[] current) {
        return current != null && model.nativeEq() && (current[1] & 255) <= 2;
    }
    @Override public void queryFeature(FeatureId id) {
        if (id == FeatureId.ANC_LEVEL || id == FeatureId.NOISE_MODE) queryNoise();
        else super.queryFeature(id);
    }
    private int batteryCaps() {
        return model.earbuds() ? CAP_BATTERY : CAP_BATTERY | CAP_BATTERY_SINGLE;
    }
    @Override public int caps() {
        return (batteryKnown ? batteryCaps() : 0) | (modes != null ? CAP_NOISE : 0) | (eqKnown ? CAP_EQUALIZER : 0);
    }
    @Override public int potentialCaps() {
        if (model == null) return 0;
        return (model.batterySteps != 0 ? batteryCaps() : 0) | (model.modesWidth != 0 ? CAP_NOISE : 0)
                | (model.nativeEq() ? CAP_EQUALIZER : 0);
    }
    @Override public String brandName() { return "Soundcore"; }
}
