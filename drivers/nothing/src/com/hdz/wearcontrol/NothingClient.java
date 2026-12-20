package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Experimental Nothing and CMF controls. A valid report unlocks only its own feature. */
final class NothingClient extends WireDriver {
    private static final SoundPreset[] PRESETS = {
        new SoundPreset(0,"均衡","Balanced"), new SoundPreset(1,"人声增强","More voice"),
        new SoundPreset(2,"高音增强","More treble"), new SoundPreset(3,"低音增强","More bass")
    };
    private static final FeatureDescriptor PRESET = FeatureDescriptor.choice(FeatureId.EQUALIZER,VERIF_UNTESTED,
            FeatureDescriptor.SAFETY_NONE,0,false,OptionItem.fromPresets(PRESETS));
    private static final SoundPreset[] LISTENING = {
        new SoundPreset(1,"摇滚","Rock"), new SoundPreset(2,"电子","Electronic"), new SoundPreset(3,"流行","Pop"),
        new SoundPreset(4,"人声增强","Enhance vocals"), new SoundPreset(5,"古典","Classical")
    };
    private static final FeatureDescriptor LISTENING_PRESET = FeatureDescriptor.choice(FeatureId.EQUALIZER,VERIF_UNTESTED,
            FeatureDescriptor.SAFETY_NONE,0,false,OptionItem.fromPresets(LISTENING));
    private static final FeatureDescriptor LOW_LATENCY = FeatureDescriptor.toggle(FeatureId.LOW_LATENCY,VERIF_UNTESTED,false);
    private static final FeatureDescriptor LEVEL = FeatureDescriptor.choice(FeatureId.ANC_LEVEL,VERIF_UNTESTED,
            FeatureDescriptor.SAFETY_AUDIO_WARN,1 << MODE_ANC,false,
            new OptionItem[]{new OptionItem(3,"低","Low"), new OptionItem(2,"中","Mid"),
                    new OptionItem(1,"高","High"), new OptionItem(4,"自适应","Adaptive")});
    private NothingProtocol.Decoder decoder;
    private NothingProtocol.Model model;
    private volatile boolean batteryKnown, noiseKnown, levelKnown, eqKnown, latencyKnown;
    private boolean initialRequested;
    private final int[] levels = {255,255,255};
    private int charge, currentMode = -1, strength = 1;
    private final Runnable initial = this::requestInitial;
    private final Runnable timeout = () -> { if (!isConnected()) fail("Nothing status request timed out"); };
    private final Runnable readNoise = this::queryNoise, readEq = this::queryEqualizer, readLatency = this::queryLatency;
    public static final class Module implements DriverModule {
        @Override public boolean matches(String name) { return NothingProtocol.model(name) != null; }
        @Override public WireDriver create() { return new NothingClient(); }
    }
    @Override protected void prepare() { model = NothingProtocol.model(deviceName()); }
    @Override protected UUID[] services(UUID[] advertised) {
        return model == null ? new UUID[0] : new UUID[]{NothingProtocol.NT_LINK};
    }
    @Override protected int[] channels() {
        return model == null || model.channel == 0 ? new int[0] : new int[]{model.channel};
    }
    @Override protected void opened() {
        if (model == null) { fail("Unsupported Nothing / CMF model"); return; }
        decoder = new NothingProtocol.Decoder(model == NothingProtocol.Model.CMF_HEADPHONE);
        write(NothingProtocol.frame(NothingProtocol.INFO));
        schedule(initial, 1500);
        schedule(timeout, 6500);
    }
    private void requestInitial() {
        if (initialRequested || !transportOpen()) return;
        initialRequested = true;
        queryBattery();
        queryNoise();
        queryEqualizer();
        queryLatency();
    }
    @Override protected void closed() {
        decoder = null;
        initialRequested = batteryKnown = noiseKnown = levelKnown = eqKnown = latencyKnown = false;
        Arrays.fill(levels, 255);
        charge = 0;
        currentMode = -1;
        strength = 1;
    }
    @Override protected void received(byte[] chunk) {
        if (transportOpen() && decoder != null && chunk != null) decoder.feed(chunk, this::report);
    }
    private void connected() { if (!isConnected()) { cancel(timeout); ready(); } }
    private void report(int command, byte[] d) {
        switch (command) {
            case 0x4006:
                if (d.length > 0) { cancel(initial); requestInitial(); }
                break;
            case 0x4007: case 0xe001: battery(d, command == 0xe001); break;
            case 0x401e: case 0xe003: noise(d); break;
            case 0x401f: case 0x4050:
                boolean matches = command == 0x401f ? model.basicEq() : model.listeningEq();
                if (matches && (d.length == 1 || (d.length == 2 && d[1] == 0)) && (d[0] & 255) <= 7) {
                    eqKnown = true;
                    connected();
                    confirmFeature(eqDescriptor());
                    events().onEqualizer(d[0] & 255);
                }
                break;
            case 0x4041:
                if (d.length == 1 && (d[0] == 0 || d[0] == 1 || d[0] == 2)) {
                    latencyKnown = true;
                    connected();
                    confirmFeature(LOW_LATENCY, d[0] == 1 ? 1 : 0);
                }
                break;
            default: break;  // Set acknowledgments carry no confirmed setting.
        }
    }
    private void battery(byte[] d, boolean incremental) {
        if (d.length < 3 || d.length != 1 + 2 * (d[0] & 255)) return;
        int[] next = incremental ? levels.clone() : new int[]{255,255,255};
        int flags = incremental ? charge : 0, seen = 0;
        for (int i = 1; i < d.length; i += 2) {
            int slot = model.singleBattery() ? (d[i] == 6 ? 0 : -1) : d[i] - 2;
            if (slot < 0 || slot > 2) return;
            int bit = 1 << slot, value = d[i+1] & 127;
            if ((seen & bit) != 0 || (value > 100 && value != 127)) return;
            seen |= bit;
            next[slot] = value == 127 ? 255 : value;
            flags = (flags & ~bit) | (value <= 100 && d[i+1] < 0 ? bit : 0);
        }
        if (!batteryKnown && next[0] == 255 && next[1] == 255 && next[2] == 255) return;
        System.arraycopy(next, 0, levels, 0, 3);
        charge = flags;
        batteryKnown = true;
        connected();
        events().onBattery(levels[0], levels[1], levels[2], charge);
    }
    private void noise(byte[] d) {
        if (!model.hasNoise() || (d.length != 3 && d.length != 6)) return;
        int mode = -1, level = -1;
        for (int i = 0; i < d.length; i += 3) {
            if (d[i+2] != 0) return;
            int v = d[i+1] & 255;
            if (d[i] == 1 && mode < 0) {
                if (v >= 1 && v <= 4) { mode = MODE_ANC; if (level < 0) level = v; }
                else if (v == 0 || v == 5) mode = MODE_OFF;
                else if (v == 7 || v == 254) mode = MODE_TRANS;
                else return;
            } else if (d[i] == 2 && v >= 1 && v <= 4) level = v;
            else return;
        }
        if (mode < 0 && !noiseKnown) return;
        if (mode >= 0) currentMode = mode;
        if (level > 0) { strength = level; levelKnown = model.fourStrengths(); }
        noiseKnown = true;
        connected();
        if (mode >= 0) events().onNoiseMode(mode);
        if (levelKnown) confirmFeature(LEVEL, strength);
    }
    @Override public void queryBattery() { if (model != null) write(NothingProtocol.frame(NothingProtocol.BATTERY)); }
    @Override public void queryNoise() { if (model != null && model.hasNoise()) write(NothingProtocol.frame(NothingProtocol.NOISE)); }
    @Override public void queryEqualizer() {
        if (model != null && (model.basicEq() || model.listeningEq()))
            write(NothingProtocol.frame(model.basicEq() ? NothingProtocol.EQ : 0xc050));
    }
    private void queryLatency() { if (model != null) write(NothingProtocol.frame(NothingProtocol.LATENCY)); }
    @Override public void queryFeature(FeatureId id) {
        if (id == FeatureId.LOW_LATENCY) queryLatency();
        else if (id == FeatureId.ANC_LEVEL || id == FeatureId.NOISE_MODE) queryNoise();
        else super.queryFeature(id);
    }
    @Override public void changeNoise(int mode, Runnable flushed) {
        if (!isConnected() || !noiseKnown || mode < MODE_ANC || mode > MODE_TRANS) return;
        sendMode(mode == MODE_ANC ? strength : mode == MODE_OFF ? 5 : 7, flushed);
    }
    private void sendMode(int value, Runnable flushed) {
        setting(NothingProtocol.frame(0xf00f,(byte)1,(byte)value,(byte)0),readNoise,flushed);
    }
    @Override public void writeFeature(FeatureId id, int value, Runnable flushed) {
        if (!isConnected()) return;
        if (id == FeatureId.NOISE_MODE) changeNoise(value, flushed);
        if (id == FeatureId.ANC_LEVEL && currentMode == MODE_ANC && levelKnown && value >= 1 && value <= 4)
            sendMode(value, flushed);
        if (id == FeatureId.EQUALIZER && eqKnown) {
            boolean listening = model.listeningEq();
            if (listening ? value >= 1 && value <= 5 : value >= 0 && value < PRESETS.length)
                setting(NothingProtocol.frame(listening ? 0xf01d : 0xf010,(byte)value,(byte)0),readEq,flushed);
        }
        if (id == FeatureId.LOW_LATENCY && latencyKnown && (value == 0 || value == 1)) {
            byte valueByte = (byte)(value == 1 ? 1 : 2);
            byte[] payload = model.compactLatencyCommand() ? new byte[]{valueByte} : new byte[]{valueByte,0};
            setting(NothingProtocol.frame(0xf040,payload),readLatency,flushed);
        }
    }
    private void setting(byte[] frame, Runnable query, Runnable flushed) {
        writeThen(frame, () -> {
            cancel(query);
            schedule(query, 450);
            if (flushed != null) flushed.run();
        });
    }
    @Override public void setEqualizer(int preset) { writeFeature(FeatureId.EQUALIZER,preset,null); }
    private FeatureDescriptor eqDescriptor() { return model.basicEq() ? PRESET : LISTENING_PRESET; }
    @Override public SoundPreset[] equalizerPresets() {
        return eqKnown ? (model.basicEq() ? PRESETS : LISTENING).clone() : new SoundPreset[0];
    }
    @Override public FeatureDescriptor[] featureDescriptors() {
        List<FeatureDescriptor> result = new ArrayList<>();
        if (eqKnown) result.add(eqDescriptor());
        if (levelKnown) result.add(LEVEL);
        if (latencyKnown) result.add(LOW_LATENCY);
        return result.toArray(new FeatureDescriptor[0]);
    }
    private int batteryCaps() { return CAP_BATTERY | (model.singleBattery() ? CAP_BATTERY_SINGLE : 0); }
    @Override public int caps() {
        return (batteryKnown ? batteryCaps() : 0) | (noiseKnown ? CAP_NOISE : 0) | (eqKnown ? CAP_EQUALIZER : 0);
    }
    @Override public int potentialCaps() {
        return model == null ? 0 : batteryCaps() | (model.hasNoise() ? CAP_NOISE : 0)
                | (model.basicEq() || model.listeningEq() ? CAP_EQUALIZER : 0);
    }
    @Override public String brandName() { return "Nothing / CMF"; }
}
