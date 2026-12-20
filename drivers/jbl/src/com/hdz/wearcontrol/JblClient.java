package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;

/** JBL Tour Pro 3 listening controls observed on its vendor RFCOMM service. */
final class JblClient extends WireDriver {
    private static final UUID SERVICE = UUID.fromString("00000000-0000-0000-0099-aabbccddeeff");
    private static final int OFF = 0, ANC = 1, AMBIENT = 10, TALK = 9;
    private static final int AMBIENT_PRESET = 0, TALK_PRESET = 8;
    private static final byte[] GET_MODE = {5,0x5a,4,0,1,9,5,0};
    private static final byte[] SET_OFF = {5,0x5a,4,0,6,14,0,11};
    private static final FeatureDescriptor ANC_LEVELS = choices(false, true);
    private static final FeatureDescriptor AMBIENT_LEVELS = choices(true, true);
    private static final FeatureDescriptor AMBIENT_PRESETS = choices(true, false);
    private static final FeatureDescriptor WEAR = FeatureDescriptor.readOnly(FeatureId.WEAR_STATUS, VERIF_UNTESTED, false);
    private static final FeatureDescriptor SPATIAL = FeatureDescriptor.readOnly(FeatureId.SPATIAL_AUDIO, VERIF_UNTESTED, false,
            "耳机上报的空间音频状态。可在 JBL Headphones 中切换。", "Reported by the earbuds. Change this in JBL Headphones.");

    // Only the first 13 bytes are used. Skip the rest of unrelated packets by their wire length.
    private final byte[] header = new byte[13];
    private int position, size;
    private volatile int current = -1;
    private int pending = -1;
    private final int[] wear = {-1, -1};
    private volatile boolean levelKnown, wearKnown;
    private boolean ambientPresetRequested;
    private volatile Boolean spatial;
    private volatile FeatureDescriptor transChoices;
    private final Runnable timeout = () -> { if (!isConnected()) fail("JBL listening-mode query timed out"); };
    private final Runnable recheckMode = () -> {
        pending = current = -1;
        ambientPresetRequested = levelKnown = false;
        events().onNoiseMode(-1);
        queryNoise();
    };

    private static FeatureDescriptor choices(boolean transparency, boolean numeric) {
        ArrayList<OptionItem> options = new ArrayList<>();
        if (transparency) options.add(new OptionItem(AMBIENT_PRESET, "环境感知", "Ambient Aware"));
        if (numeric) for (int i = 1; i <= 7; i++) options.add(new OptionItem(i, String.valueOf(i), String.valueOf(i)));
        if (transparency) options.add(new OptionItem(TALK_PRESET, "人声通透", "TalkThru", OptionItem.ROLE_VOICE));
        return FeatureDescriptor.choice(transparency ? FeatureId.TRANS_MODE : FeatureId.ANC_LEVEL,
                VERIF_UNTESTED, FeatureDescriptor.SAFETY_NONE, 1 << (transparency ? MODE_TRANS : MODE_ANC),
                false, options.toArray(new OptionItem[0]));
    }

    @Override protected UUID[] services(UUID[] advertised) { return new UUID[]{SERVICE}; }
    @Override protected void opened() {
        queryNoise();
        schedule(timeout, 5500);
    }
    @Override protected void closed() {
        position = size = 0;
        current = pending = wear[0] = wear[1] = -1;
        levelKnown = wearKnown = ambientPresetRequested = false;
        transChoices = null;
        spatial = null;
    }
    @Override public void queryNoise() { write(GET_MODE); }
    @Override public void queryBattery() { }
    @Override protected void received(byte[] bytes) {
        if (bytes == null || !transportOpen()) return;
        for (byte b : bytes) {
            if (position == 0 && b != 5) continue;
            if (position == 1 && b != 0x5b && b != 0x5c && b != 0x5d) {
                position = b == 5 ? 1 : 0;
                continue;
            }
            if (position < header.length) header[position] = b;
            position++;
            if (position == 4) {
                int length = (header[2] & 255) | ((header[3] & 255) << 8);
                if (length < 2 || length > 4096) { position = 0; continue; }
                size = length + 4;
            } else if (position >= 6 && position == size) {
                if (size <= header.length) reportPacket();
                position = 0;
            }
        }
    }
    private void reportPacket() {
        int type = header[1];
        if ((type == 0x5b && size == 13 || type == 0x5d && size == 12)
                && header[4] == 1 && header[5] == 9 && header[6] == 5 && header[7] == 0 && header[8] == 0) {
            reportMode(header[9] & 255, header[10] & 255);
        } else if (type == 0x5d && size == 9 && header[4] == 0x13 && header[5] == 0 && header[6] == 0
                && (header[7] == 0 || header[7] == 1) && header[8] == 1) {
            spatial = header[7] == 1;
            if (isConnected()) reportSpatial();
        } else if (isConnected() && type == 0x5c && size == 9 && header[4] == 12 && header[5] == 0
                && header[6] == 0 && (header[7] == 0 || header[7] == 1) && (header[8] == 0 || header[8] == 1)) {
            wear[header[7]] = header[8];
            // The capture identifies two earbuds but does not establish which side each ID represents.
            int state = wear[0] != wear[1] ? DeviceState.WEAR_UNKNOWN
                    : wear[0] == 1 ? DeviceState.WEAR_BOTH : DeviceState.WEAR_NONE;
            wearKnown = true;
            confirmFeature(WEAR, state);
        }
    }
    private void reportSpatial() {
        confirmFeature(SPATIAL);
        events().onSpatial(spatial);
    }
    private void reportMode(int raw, int level) {
        if (raw != OFF && raw != ANC && raw != AMBIENT && raw != TALK) {
            current = -1;
            levelKnown = false;
            transChoices = null;
            if (isConnected()) events().onNoiseMode(-1);
            return;
        }
        current = raw;
        boolean confirmedAmbientPreset = ambientPresetRequested && pending == AMBIENT && current == AMBIENT;
        if (pending == current) {
            cancel(recheckMode);
            pending = -1;
            ambientPresetRequested = false;
        }
        levelKnown = level >= 1 && level <= 7 && (raw == AMBIENT || raw == ANC);
        transChoices = raw == AMBIENT && levelKnown ? AMBIENT_LEVELS : AMBIENT_PRESETS;
        if (!isConnected()) {
            cancel(timeout);
            ready();
            if (spatial != null) reportSpatial();
        }
        events().onNoiseMode(raw == OFF ? MODE_OFF : raw == ANC ? MODE_ANC : MODE_TRANS);
        if (raw == ANC && levelKnown) confirmFeature(ANC_LEVELS, level);
        if (raw == AMBIENT || raw == TALK) {
            if (confirmedAmbientPreset && levelKnown) confirmFeature(transChoices, AMBIENT_PRESET);
            confirmFeature(transChoices, raw == TALK ? TALK_PRESET : levelKnown ? level : AMBIENT_PRESET);
        }
    }
    private void writeSetting(byte[] bytes, Runnable flushed) {
        writeThen(bytes, () -> {
            if (flushed != null) flushed.run();
            schedule(this::queryNoise, 300);
        });
    }
    private void setMode(int raw, Runnable flushed) {
        cancel(recheckMode);
        pending = raw;
        ambientPresetRequested = false;
        byte[] frame = raw == OFF ? SET_OFF : new byte[]{5,0x5a,6,0,6,14,0,10,(byte) raw,(byte)(raw == ANC ? 0 : 4)};
        writeSetting(frame, () -> {
            if (flushed != null) flushed.run();
            if (pending == raw) schedule(recheckMode, 2500);
        });
    }
    @Override public void changeNoise(int mode, Runnable flushed) {
        if (!isConnected() || current < 0) return;
        if (mode == MODE_OFF) setMode(OFF, flushed);
        else if (mode == MODE_ANC) setMode(ANC, flushed);
        else if (mode == MODE_TRANS) setMode(AMBIENT, flushed);
    }
    @Override public void queryFeature(FeatureId id) {
        if (id == FeatureId.NOISE_MODE || id == FeatureId.ANC_LEVEL || id == FeatureId.TRANS_MODE) queryNoise();
    }
    @Override public void writeFeature(FeatureId id, int value, Runnable flushed) {
        if (id == FeatureId.NOISE_MODE) { changeNoise(value, flushed); return; }
        if (!isConnected() || pending >= 0) return;
        if (id == FeatureId.TRANS_MODE && (current == AMBIENT || current == TALK)) {
            if (value == AMBIENT_PRESET) {
                setMode(AMBIENT, flushed);
                ambientPresetRequested = true;
                return;
            }
            if (value == TALK_PRESET) { setMode(TALK, flushed); return; }
        }
        // Both level controls use one register. Only write in the matching, reported submode.
        if (levelKnown && value >= 1 && value <= 7 && (id == FeatureId.ANC_LEVEL && current == ANC
                || id == FeatureId.TRANS_MODE && current == AMBIENT))
            writeSetting(new byte[]{5,0x5a,6,0,6,14,0,30,(byte)value,0}, flushed);
    }
    @Override public FeatureDescriptor[] featureDescriptors() {
        ArrayList<FeatureDescriptor> specs = new ArrayList<>();
        if (current == ANC && levelKnown) specs.add(ANC_LEVELS);
        if ((current == AMBIENT || current == TALK) && transChoices != null) specs.add(transChoices);
        if (wearKnown) specs.add(WEAR);
        if (isConnected() && spatial != null) specs.add(SPATIAL);
        return specs.toArray(new FeatureDescriptor[0]);
    }
    @Override public int potentialCaps() { return CAP_NOISE; }
    @Override public int caps() { return current < 0 ? 0 : CAP_NOISE; }
    @Override public String brandName() { return "JBL"; }
    public static final class Module implements DriverModule {
        @Override public boolean matches(String name) {
            return name != null && "jbltourpro3".equals(name.toLowerCase(Locale.ROOT).replaceAll("[\\s_-]+", ""));
        }
        @Override public WireDriver create() { return new JblClient(); }
    }
}
