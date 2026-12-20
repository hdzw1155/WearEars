package com.hdz.wearcontrol;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.Equalizer;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.CopyOnWriteArraySet;

/** One low-priority native EQ on a positive session. A stronger owner keeps control. */
final class LocalEqualizer {
    private static final String ENABLED = "local_eq_enabled";
    private static final String GAIN = "local_eq_gain_";
    private final SharedPreferences prefs;
    private final LocalEqCurve curve = new LocalEqCurve();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArraySet<Runnable> listeners = new CopyOnWriteArraySet<>();
    enum Status { OFF, WAITING, ACTIVE, PREVIEW, UNAVAILABLE, BUSY }
    private Status status = Status.OFF;
    private int target;
    private boolean preview;
    private boolean dirty = true;
    private Equalizer effect;
    private Equalizer.Settings original;

    LocalEqualizer(Context context) {
        prefs = context.getSharedPreferences(AppPrefs.STORE, Context.MODE_PRIVATE);
        for (int i = 0; i < LocalEqCurve.BANDS; i++) {
            curve.set(i, prefs.getInt(GAIN + i, 0));
        }
    }

    boolean enabled() { return prefs.getBoolean(ENABLED, false); }
    boolean previouslyEnabled() { return prefs.getBoolean("local_eq_confirmed", false); }
    void setEnabled(boolean enabled) {
        SharedPreferences.Editor editor = prefs.edit().putBoolean(ENABLED, enabled);
        if (enabled) editor.putBoolean("local_eq_confirmed", true);
        editor.apply();
    }
    synchronized int gain(int band) { return curve.gain(band); }
    synchronized int attenuationDb() { return curve.attenuationDb(); }
    synchronized Status status() { return status; }
    void addListener(Runnable listener) { listeners.add(listener); }
    void removeListener(Runnable listener) { listeners.remove(listener); }

    synchronized void setGain(int band, int db) {
        if (curve.gain(band) == db) return;
        curve.set(band, db);
        prefs.edit().putInt(GAIN + band, curve.gain(band)).apply();
        dirty = true;
        applyIfControlled();
    }

    synchronized void resetCurve() {
        SharedPreferences.Editor editor = prefs.edit();
        for (int i = 0; i < LocalEqCurve.BANDS; i++) {
            curve.set(i, 0);
            editor.remove(GAIN + i);
        }
        editor.apply();
        dirty = true;
        applyIfControlled();
    }

    /** Playback callbacks, preview and user settings all converge here. Session 0 always releases. */
    synchronized void sync(int session, boolean ownPreview) {
        int wanted = enabled() ? Math.max(0, session) : 0;
        preview = ownPreview;
        if (target != wanted) {
            releaseEffect();
            target = wanted;
            if (target > 0) {
                try {
                    effect = new Equalizer(-1, target);
                    effect.setControlStatusListener(this::controlChanged);
                    effect.setEnableStatusListener(this::enableChanged);
                } catch (RuntimeException unavailable) {
                    releaseEffect();
                    changeStatus(Status.UNAVAILABLE);
                }
            }
        }
        if (target == 0) {
            changeStatus(enabled() ? Status.WAITING : Status.OFF);
        } else {
            applyIfControlled();
        }
    }

    private synchronized void controlChanged(AudioEffect sender, boolean control) {
        if (sender != effect) return;
        if (!control) {
            original = null;
            dirty = true;
            changeStatus(Status.BUSY);
        } else {
            applyIfControlled();
        }
    }

    private synchronized void enableChanged(AudioEffect sender, boolean enabled) {
        if (sender == effect) applyIfControlled();
    }

    private void applyIfControlled() {
        if (effect == null) return;
        try {
            if (!effect.hasControl() || (original == null && effect.getEnabled())) {
                changeStatus(Status.BUSY);
                return;
            }
            if (dirty) {
                Equalizer.Settings settings = effect.getProperties();
                short[] range = effect.getBandLevelRange();
                if (settings.numBands <= 0 || settings.bandLevels.length != settings.numBands
                        || range.length != 2 || range[0] >= 0 || range[1] < 0) {
                    throw new IllegalStateException("Invalid native EQ band layout");
                }
                if (original == null) original = effect.getProperties();
                settings.curPreset = -1;
                for (short band = 0; band < settings.numBands; band++) {
                    settings.bandLevels[band] = curve.levelMillibels(effect.getCenterFreq(band), range[0], range[1]);
                }
                effect.setProperties(settings);
                dirty = false;
            }
            if (!effect.getEnabled() && (effect.setEnabled(true) != AudioEffect.SUCCESS || !effect.getEnabled())) {
                throw new IllegalStateException("Native EQ stayed disabled");
            }
            changeStatus(preview ? Status.PREVIEW : Status.ACTIVE);
        } catch (RuntimeException unavailable) {
            releaseEffect();
            changeStatus(Status.UNAVAILABLE);
        }
    }

    private void releaseEffect() {
        Equalizer old = effect;
        effect = null;
        if (old != null) {
            try {
                if (original != null && old.hasControl()) {
                    old.setEnabled(false);
                    old.setProperties(original);
                }
            } catch (RuntimeException ignored) {
                // A closing playback session can invalidate the effect before restoration.
            } finally {
                try { old.release(); } catch (RuntimeException ignored) { }
            }
        }
        original = null;
        dirty = true;
    }

    private void changeStatus(Status next) {
        if (status == next) return;
        status = next;
        for (Runnable listener : listeners) ui.post(() -> { if (listeners.contains(listener)) listener.run(); });
    }
}
