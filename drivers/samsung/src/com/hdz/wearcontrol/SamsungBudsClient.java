package com.hdz.wearcontrol;

import java.util.UUID;
import java.util.ArrayList;
import java.util.List;

/** Experimental push-based Samsung SPP driver. Writes are enabled by the current headset snapshot. */
final class SamsungBudsClient extends WireDriver {
    private static final SoundPreset[] PRESETS = {
            new SoundPreset(0, "正常", "Normal"), new SoundPreset(1, "低音增强", "Bass boost"),
            new SoundPreset(2, "柔和", "Soft"), new SoundPreset(3, "动感", "Dynamic"),
            new SoundPreset(4, "清晰", "Clear"), new SoundPreset(5, "高音增强", "Treble boost")
    };
    private static final FeatureDescriptor EQ = FeatureDescriptor.choice(FeatureId.EQUALIZER, VERIF_UNTESTED,
            FeatureDescriptor.SAFETY_NONE, 0, false, OptionItem.fromPresets(PRESETS));
    private static final FeatureDescriptor WEAR = FeatureDescriptor.readOnly(FeatureId.WEAR_STATUS, VERIF_UNTESTED, false);
    private static final FeatureDescriptor ANC_LEVEL = FeatureDescriptor.choice(FeatureId.ANC_LEVEL, VERIF_UNTESTED,
            FeatureDescriptor.SAFETY_AUDIO_WARN, 1 << MODE_ANC, false,
            new OptionItem[]{new OptionItem(0, "低", "Low"), new OptionItem(1, "高", "High")});
    private SamsungProtocol.Model model;
    private SamsungProtocol.Decoder decoder;
    private volatile boolean noiseKnown, eqKnown, batteryKnown, wearKnown, ancLevelKnown;
    private boolean chargeKnown;
    private int legacyPreset, currentMode = -1;
    private boolean managerSent;
    private final Runnable timeout = () -> { if (!isConnected()) fail("Samsung status report timed out"); };

    @Override protected void prepare() { model = SamsungProtocol.model(deviceName()); }
    @Override protected UUID[] services(UUID[] advertised) { return model == null ? new UUID[0] : new UUID[]{model.service}; }
    @Override protected void opened() {
        if (model == null) { fail("Unsupported Galaxy Buds model"); return; }
        decoder = new SamsungProtocol.Decoder(model);
        noiseKnown = eqKnown = batteryKnown = wearKnown = ancLevelKnown = chargeKnown = managerSent = false;
        currentMode = -1;
        schedule(timeout, 6000);
    }
    @Override protected void closed() {
        decoder = null;
        noiseKnown = eqKnown = batteryKnown = wearKnown = ancLevelKnown = chargeKnown = false;
    }
    @Override protected void received(byte[] bytes) {
        if (!transportOpen() || decoder == null || bytes == null || bytes.length == 0) return;
        for (SamsungProtocol.Frame f : decoder.feed(bytes)) {
            byte[] d = f.data;
            if (f.id == SamsungProtocol.EXTENDED) {
                extendedStatus(d);
            } else if (f.id == SamsungProtocol.STATUS && isConnected()) {
                if (model == SamsungProtocol.Model.BUDS) {
                    if (d.length >= 6 && d[0] == model.earType)
                        reportStatus(d[1], d[2], (byte) 255, d[5], -1);
                } else if (d.length >= 7) {
                    reportStatus(d[1], d[2], d[6], d[5], chargeKnown && d.length >= 8 ? charging(d[7]) : -1);
                }
            } else if (f.id == SamsungProtocol.NOISE_UPDATE && noiseKnown && d.length >= 1 && d.length <= 2) {
                reportNoiseUpdate(d[0] & 255);
            } else if (f.id == SamsungProtocol.ACK && d.length == 2) {
                int id = d[0] & 255, value = d[1] & 255;
                if (id == SamsungProtocol.NOISE_SET && noiseKnown) {
                    reportNoiseUpdate(value);
                } else if (id == SamsungProtocol.EQ_SET && eqKnown && model != SamsungProtocol.Model.BUDS
                        && value <= 5) reportEq(value);
                else if (id == SamsungProtocol.ANC_LEVEL_SET && ancLevelKnown && value <= 1)
                    confirmFeature(ANC_LEVEL, value);
            }
        }
    }
    private void extendedStatus(byte[] d) {
        if (d.length < 13 || d[1] != model.earType) return;
        int revision = d[0] & 255;
        boolean layout = model.knownLayout(revision, d.length);
        if (revision == model.testedRevision && !layout) return; // Truncated captured layout.
        boolean legacy = model == SamsungProtocol.Model.BUDS;
        int chargeOffset = model.chargeOffset(revision);
        chargeKnown = layout && chargeOffset >= 0 && chargeOffset < d.length;
        int flags = chargeKnown ? charging(d[chargeOffset]) : -1;
        int wireNoise = d[12] & 255;
        int mode = SamsungProtocol.noiseMode(wireNoise);
        noiseKnown = layout && model.hasThreeModes()
                && (mode >= 0 || (model == SamsungProtocol.Model.BUDS4_PRO && wireNoise == 3));
        int eq;
        if (legacy) {
            int rawPreset = d[11] & 255;
            legacyPreset = rawPreset % 5;
            eq = (d[10] & 255) > 1 || rawPreset > 9 ? -1 : d[10] == 0 ? 0 : legacyPreset + 1;
        } else {
            eq = (model == SamsungProtocol.Model.PLUS ? d[11] : d[9]) & 255;
        }
        eqKnown = layout && eq >= 0 && eq <= 5;
        ancLevelKnown = noiseKnown && (model == SamsungProtocol.Model.PRO || model == SamsungProtocol.Model.FE)
                && (d[24] & 255) <= 1;
        reportStatus(d[2], d[3], legacy ? (byte) 255 : d[7], d[6], flags);
        if (noiseKnown) reportNoise(mode);
        if (eqKnown) reportEq(eq);
        if (ancLevelKnown) confirmFeature(ANC_LEVEL, d[24]);
        int spatial = model.spatialOffset(revision);
        if (layout && spatial >= 0 && spatial < d.length && (d[spatial] == 0 || d[spatial] == 1))
            events().onSpatial(d[spatial] == 1);
        if (layout && !managerSent && isConnected()) {
            managerSent = true;
            write(SamsungProtocol.managerInfo(model));
        }
    }
    private void reportNoise(int mode) {
        currentMode = mode;
        events().onNoiseMode(mode);
    }
    private void reportNoiseUpdate(int wire) {
        int mode = SamsungProtocol.noiseMode(wire);
        if (mode >= 0 || (model == SamsungProtocol.Model.BUDS4_PRO && wire == 3)) reportNoise(mode);
    }
    private static int charging(byte value) {
        int bits = value & 255;
        if ((bits & ~0x15) != 0) return -1;
        return ((bits >> 4) & 1) | ((bits >> 1) & 2) | ((bits << 2) & 4);
    }
    private static int battery(byte value) { return (value & 255) <= 100 ? value & 255 : 255; }
    private void reportStatus(byte l, byte r, byte c, byte placement, int flags) {
        int left = battery(l), right = battery(r), box = battery(c);
        batteryKnown = left <= 100 || right <= 100 || box <= 100;
        if (!batteryKnown && !noiseKnown && !eqKnown) return;
        if (!isConnected()) { cancel(timeout); ready(); }
        if (batteryKnown) events().onBattery(left, right, box, flags);
        int pl = (placement & 255) >> 4, pr = placement & 15;
        if (model == SamsungProtocol.Model.BUDS) {
            // Original Buds use a wearing bit per ear. Zero means explicitly not worn.
            if ((placement & ~0x11) != 0) {
                if (wearKnown) reportFeature(FeatureId.WEAR_STATUS, DeviceState.WEAR_UNKNOWN);
                return;
            }
            if (pl == 0) pl = 2;
            if (pr == 0) pr = 2;
        }
        if (pl <= 4 && pr <= 4) {
            wearKnown = true;
            int wear = (pl == 1 ? DeviceState.WEAR_LEFT : 0) | (pr == 1 ? DeviceState.WEAR_RIGHT : 0);
            if (wear == 0 && (pl == 0 || pr == 0)) wear = DeviceState.WEAR_UNKNOWN;
            confirmFeature(WEAR, wear);
        } else if (wearKnown) reportFeature(FeatureId.WEAR_STATUS, DeviceState.WEAR_UNKNOWN);
    }
    private void reportEq(int eq) {
        confirmFeature(EQ);
        events().onEqualizer(eq);
    }
    // The earbuds push a full snapshot on connection and send incremental changes/acks thereafter.
    @Override public void queryBattery() { }
    @Override public void queryNoise() { }
    @Override public boolean refreshByReconnecting() { return true; }
    @Override public void changeNoise(int mode, Runnable flushed) {
        byte[] frame = SamsungProtocol.noise(mode);
        if (isConnected() && noiseKnown && frame != null) writeThen(frame, flushed);
    }
    @Override public void writeFeature(FeatureId id, int value, Runnable flushed) {
        if (id == FeatureId.NOISE_MODE) changeNoise(value, flushed);
        if (id == FeatureId.EQUALIZER && isConnected() && eqKnown) {
            byte[] frame = SamsungProtocol.equalizer(model, value, legacyPreset);
            if (frame != null) writeThen(frame, flushed);
        }
        if (id == FeatureId.ANC_LEVEL && isConnected() && ancLevelKnown && currentMode == MODE_ANC) {
            byte[] frame = SamsungProtocol.ancLevel(value);
            if (frame != null) writeThen(frame, flushed);
        }
    }
    @Override public void setEqualizer(int preset) { writeFeature(FeatureId.EQUALIZER, preset, null); }
    @Override public SoundPreset[] equalizerPresets() { return eqKnown ? PRESETS.clone() : new SoundPreset[0]; }
    @Override public FeatureDescriptor[] featureDescriptors() {
        List<FeatureDescriptor> known = new ArrayList<>();
        if (eqKnown) known.add(EQ);
        if (wearKnown) known.add(WEAR);
        if (ancLevelKnown) known.add(ANC_LEVEL);
        return known.toArray(new FeatureDescriptor[0]);
    }
    @Override public int caps() {
        return (batteryKnown ? CAP_BATTERY : 0) | (noiseKnown ? CAP_NOISE : 0) | (eqKnown ? CAP_EQUALIZER : 0);
    }
    @Override public int potentialCaps() {
        return CAP_BATTERY | CAP_EQUALIZER | (model != null && model.hasThreeModes() ? CAP_NOISE : 0);
    }
    @Override public String brandName() { return "Samsung Galaxy Buds"; }
    public static final class Module implements DriverModule {
        @Override public boolean matches(String name) { return SamsungProtocol.model(name) != null; }
        @Override public WireDriver create() { return new SamsungBudsClient(); }
    }
}
