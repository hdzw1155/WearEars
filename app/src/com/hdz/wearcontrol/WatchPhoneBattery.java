package com.hdz.wearcontrol;

import android.content.SharedPreferences;
import android.os.Handler;
import java.util.function.LongSupplier;

/** Main-thread observer for one attached, foreground watch page. No radio or periodic work. */
final class WatchPhoneBattery implements SharedPreferences.OnSharedPreferenceChangeListener, Runnable {
    interface Listener {
        void show(int level, boolean charging);
    }

    private final SharedPreferences cache;
    private final Handler main;
    private final LongSupplier clock;
    private final Listener listener;
    private boolean observing, charging;
    private int shown = -1;
    private long armedAt = -1;

    WatchPhoneBattery(SharedPreferences cache, Handler main, LongSupplier clock, Listener listener) {
        this.cache = cache;
        this.main = main;
        this.clock = clock;
        this.listener = listener;
    }

    void active(boolean visible) {
        if (observing != visible) {
            observing = visible;
            if (visible) cache.registerOnSharedPreferenceChangeListener(this);
            else cache.unregisterOnSharedPreferenceChangeListener(this);
        }
        if (visible) refresh();
        else {
            main.removeCallbacks(this);
            armedAt = -1;
        }
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        // Android notifies on main after applying all keys, including a renewed timestamp.
        refresh();
    }

    @Override public void run() {
        armedAt = -1;
        refresh();
    }

    void refresh() {
        if (!observing) return;
        long received = cache.getLong("time", -1);
        long now = clock.getAsLong();
        int level = PeerBatteryPacket.battery(cache.getInt("level", -1));
        long age = now - received;
        if (cache.getInt("form", 0) != PeerBatteryPacket.PHONE || received <= 0 || now < received
                || age >= PeerBatteryPacket.MAX_AGE_MS) level = -1;
        boolean charge = level >= 0 && cache.getBoolean("charging", false);
        if (level != shown || charge != charging) {
            shown = level;
            charging = charge;
            listener.show(level, charge);
        }
        long next = level < 0 ? -1 : received;
        if (armedAt != next) {
            main.removeCallbacks(this);
            armedAt = next;
            if (level >= 0) main.postDelayed(this, PeerBatteryPacket.MAX_AGE_MS - age);
        }
    }
}
