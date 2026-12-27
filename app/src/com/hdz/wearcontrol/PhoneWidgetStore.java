package com.hdz.wearcontrol;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.AsyncTask;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.RemoteViews;

/** Independent launcher state. Earbud facts come from the same confirmed ledger as Quick Settings. */
final class PhoneWidgetStore {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static int installed = -1;
    private static Runnable scheduled;
    private static Runnable expiry;
    private static final String TAG = "PhoneWidget";

    private PhoneWidgetStore() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("phone_widget", Context.MODE_PRIVATE);
    }

    private static int[] ids(Context ctx) {
        return AppWidgetManager.getInstance(ctx).getAppWidgetIds(new ComponentName(ctx, PhoneWidgetProvider.class));
    }

    static synchronized boolean active(Context ctx) {
        if (installed == -1) {
            try {
                installed = DeviceForm.isPhone(ctx) && ids(ctx).length > 0 ? 1 : 0;
            } catch (RuntimeException unavailable) {
                Log.d(TAG, "Launcher unavailable", unavailable);
                return false;
            }
        }
        return installed == 1;
    }

    static synchronized void installed(boolean enabled) {
        installed = enabled ? 1 : 0;
        if (!enabled) {
            cancelScheduled();
            if (expiry != null) MAIN.removeCallbacks(expiry);
            expiry = null;
        }
    }

    static void systemBuds(Context ctx, String address, int level) {
        prefs(ctx).edit().putString("address", address).putInt("hfp", level)
                .putLong("received", System.currentTimeMillis()).apply();
        changed(ctx);
    }

    static boolean acceptTap(Context ctx, boolean watch) {
        SharedPreferences p = prefs(ctx);
        String key = watch ? "watch_tap" : "buds_tap";
        long now = System.currentTimeMillis();
        if (PhoneWidgetLogic.fresh(now, p.getLong(key, -1), PhoneWidgetLogic.DEBOUNCE_MS)) return false;
        p.edit().putLong(key, now).apply();
        return true;
    }

    static final class Snapshot {
        final String address;
        final boolean granted, usable;
        final TileSnapshot audio;
        final PeerBatteryPacket watch;
        final PhoneWidgetLogic display;
        final String budsLabel, modeLabel, hint;
        final int fourthLabel;

        Snapshot(Context ctx) {
            granted = AppPrefs.hasDisclaimer(ctx) && BluetoothAccess.connect(ctx);
            long now = System.currentTimeMillis();
            synchronized (TileStore.class) {
                address = granted ? TileStore.deviceAddress(ctx) : "";
                String pin = AppPrefs.deviceAddress(ctx);
                usable = granted && !address.isEmpty() && (pin.isEmpty() || pin.equalsIgnoreCase(address))
                        && AppPrefs.meshMode(ctx) != LocalMeshManager.MODE_CLIENT;
                audio = usable ? TileStore.readForQuickSettings(ctx)
                        : TileStore.readOrEmpty(ctx).forConnection(LinkState.UNKNOWN);
            }
            watch = PeerBatterySync.peer(ctx);
            PeerBatteryPacket phone = PeerBatterySync.local(ctx, false);
            SharedPreferences p = prefs(ctx);
            int hfp = usable && address.equalsIgnoreCase(p.getString("address", ""))
                    && PhoneWidgetLogic.fresh(now, p.getLong("received", -1), PhoneWidgetLogic.PEER_TTL_MS)
                    ? p.getInt("hfp", -1) : -1;
            display = new PhoneWidgetLogic(audio, hfp, phone.level, phone.charging, now);
            budsLabel = !display.single && (audio.battL >= 0 || audio.battR >= 0)
                    ? ctx.getString(R.string.widget_pair, number(audio.battL), number(audio.battR))
                    : ctx.getString(R.string.widget_buds);
            fourthLabel = display.showCase ? R.string.widget_case : R.string.widget_phone;
            modeLabel = ctx.getString(!granted ? R.string.widget_setup : display.pending ? R.string.tile_switching
                    : display.mode == Controls.MODE_ANC ? R.string.tile_mode_anc
                    : display.mode == Controls.MODE_TRANS ? R.string.tile_mode_trans
                    : display.mode == Controls.MODE_OFF ? R.string.tile_mode_off
                    : canRefreshMode() ? R.string.widget_connect : R.string.tile_open);
            hint = ctx.getString(display.pending ? R.string.sub_refreshing
                    : display.next >= 0 ? R.string.widget_cycle : canRefreshMode() ? R.string.widget_refresh
                    : R.string.tile_title);
        }

        boolean canRefreshMode() {
            return usable && (audio.caps & Controls.CAP_NOISE) != 0 && display.mode < 0;
        }

        private static String number(int value) {
            return value < 0 ? "—" : Integer.toString(value);
        }
    }

    static synchronized void changed(Context ctx) {
        if (!active(ctx) || scheduled != null) return;
        Context app = ctx.getApplicationContext();
        scheduled = () -> refresh(app, null);
        MAIN.postDelayed(scheduled, 80L);
    }

    static synchronized boolean updatePending() {
        return scheduled != null;
    }

    private static synchronized void cancelScheduled() {
        if (scheduled == null) return;
        MAIN.removeCallbacks(scheduled);
        scheduled = null;
    }

    // Keep the receiver alive until updateAppWidget has actually handed off the final image.
    static void refresh(Context context, Runnable done) {
        cancelScheduled();
        Context app = context.getApplicationContext();
        if (!active(app)) {
            if (done != null) done.run();
            return;
        }
        Runnable paint = () -> {
            try {
                int[] targets = ids(app);
                if (targets.length == 0 || !active(app)) return;
                Context localized = AppLocale.localizedContext(app);
                Snapshot state = new Snapshot(localized);
                RemoteViews views = PhoneWidgetProvider.views(localized, state);
                AppWidgetManager.getInstance(app).updateAppWidget(targets, views);
                MAIN.post(() -> armExpiry(app, state.audio.pendingExpiresAt()));
            } catch (RuntimeException unavailable) {
                Log.w(TAG, "Could not update launcher", unavailable);
            } finally {
                if (done != null) done.run();
            }
        };
        try {
            AsyncTask.SERIAL_EXECUTOR.execute(paint);
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            Log.w(TAG, "Launcher queue unavailable", rejected);
            if (done != null) done.run();
        }
    }

    private static void armExpiry(Context app, long until) {
        if (expiry != null) MAIN.removeCallbacks(expiry);
        expiry = null;
        if (!active(app) || until == 0L) return;
        // A process restart can leave the ledger pending with no live transaction to clear it.
        expiry = () -> refresh(app, null);
        MAIN.postDelayed(expiry, Math.max(1L, Math.min(12_000L, until - System.currentTimeMillis())));
    }
}
