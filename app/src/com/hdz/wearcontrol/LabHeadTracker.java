package com.hdz.wearcontrol;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.LinkedHashSet;
import java.util.Set;

/** Opt-in, foreground-only pose input for the binaural audition. Main-thread owned. */
final class LabHeadTracker implements SensorEventListener {
    enum State { UNAVAILABLE, OFF, WAITING, TRACKING, LOST }
    private final SensorManager manager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final HeadRelativeAzimuth pose = new HeadRelativeAzimuth();
    private final Runnable changed;
    private Sensor sensor;
    private State state = State.OFF;
    private static final long STALE_MS = 2000;
    private long freshSinceNs;
    private long lastEventNs;

    LabHeadTracker(Context context, Runnable changed) {
        // Dynamic sensor enumeration lazily installs a framework receiver for the
        // manager's lifetime. Only the actual pose listener belongs to this screen.
        manager = context.getApplicationContext().getSystemService(SensorManager.class);
        this.changed = changed;
    }

    private Sensor find() {
        if (manager == null || Build.VERSION.SDK_INT < 33) return null;
        try {
            Set<Sensor> all = new LinkedHashSet<>(manager.getSensorList(Sensor.TYPE_HEAD_TRACKER));
            all.addAll(manager.getDynamicSensorList(Sensor.TYPE_HEAD_TRACKER));
            // A sensor ID cannot be publicly linked to the current Bluetooth audio route.
            return all.size() == 1 ? all.iterator().next() : null;
        } catch (RuntimeException denied) { return null; }
    }

    void refreshAvailability() {
        if (sensor == null) {
            state = find() == null ? State.UNAVAILABLE : State.OFF;
            changed.run();
        }
    }

    void toggle() {
        if (sensor != null) {
            stop(State.OFF);
            return;
        }
        sensor = find();
        if (sensor != null) {
            try {
                if (manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, handler)) {
                    state = State.WAITING;
                    pose.recenter();
                    freshSinceNs = SystemClock.elapsedRealtimeNanos();
                    lastEventNs = freshSinceNs;
                    handler.postDelayed(checkFreshness, STALE_MS);
                    changed.run();
                    return;
                }
            } catch (RuntimeException denied) { /* Report the actual registration outcome. */ }
        }
        stop(State.UNAVAILABLE);
    }

    State state() { return state; }

    float relative(float source, float previous) { return pose.relative(source, previous); }

    void recenter() {
        if (sensor == null) return;
        pose.recenter();
        state = State.WAITING;
        changed.run();
    }

    void pause() { stop(State.OFF); }

    private void stop(State next) {
        if (sensor != null) manager.unregisterListener(this);
        sensor = null;
        handler.removeCallbacks(checkFreshness);
        pose.recenter();
        state = next;
        changed.run();
    }

    private final Runnable checkFreshness = new Runnable() {
        @Override public void run() {
            if (sensor == null) return;
            long remaining = STALE_MS - (SystemClock.elapsedRealtimeNanos() - freshSinceNs) / 1_000_000L;
            if (remaining <= 0) stop(State.LOST);
            else handler.postDelayed(this, remaining);
        }
    };

    @Override public void onSensorChanged(SensorEvent event) {
        if (sensor == null || event.sensor != sensor || event.timestamp <= lastEventNs) return;
        long age = SystemClock.elapsedRealtimeNanos() - event.timestamp;
        if (age < 0) return;
        lastEventNs = event.timestamp;
        if (Build.VERSION.SDK_INT >= 33 && event.firstEventAfterDiscontinuity) recenter();
        if (age >= STALE_MS * 1_000_000L || event.values.length < 3) return;
        if (!pose.update(event.values[0], event.values[1], event.values[2], false)) return;
        freshSinceNs = event.timestamp;
        state = State.TRACKING;
        changed.run();
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
