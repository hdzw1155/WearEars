package com.hdz.wearcontrol;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.lang.ref.WeakReference;

/** Passive QS tile. Observe the ledger only while SystemUI listens, never wake a hidden tile. */
public final class QuickSettingsTileService extends TileService {
    private static WeakReference<QuickSettingsTileService> visible;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable repaint = this::render;
    private SharedPreferences store;
    private int generation;
    private String address;
    private QuickTileState.Status link;
    private final SharedPreferences.OnSharedPreferenceChangeListener changed = (prefs, key) -> {
        if (prefs != store) return;
        if (key == null || "qs_tile_connected".equals(key) || "tile_address".equals(key)
                || "device_address".equals(key) || "disclaimer_ack_vc".equals(key)) resetLink();
        else if (!key.startsWith("tile_batt") && !"tile_mode".equals(key) && !"tile_caps".equals(key)
                && !"qs_tile_seen".equals(key) && !"app_lang".equals(key)) return;
        if (!main.hasCallbacks(repaint)) main.post(repaint);
    };

    // Manifest receiver and service callbacks run on the main thread. A2DP may follow
    // ACL_CONNECTED without changing the stored boolean. Recheck only a visible tile.
    static void audioChanged() {
        QuickSettingsTileService tile = visible == null ? null : visible.get();
        if (tile == null || tile.store == null) return;
        tile.resetLink();
        if (!tile.main.hasCallbacks(tile.repaint)) tile.main.post(tile.repaint);
    }

    @Override public void onStartListening() {
        super.onStartListening();
        if (store == null) {
            store = getSharedPreferences(AppPrefs.STORE, MODE_PRIVATE);
            store.registerOnSharedPreferenceChangeListener(changed);
            visible = new WeakReference<>(this);
        }
        resetLink();
        render();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (store != null) render();
    }

    private void resetLink() {
        generation++;
        address = null;
        link = QuickTileState.Status.UNKNOWN;
    }

    private void stop() {
        if (visible != null && visible.get() == this) visible = null;
        if (store != null) store.unregisterOnSharedPreferenceChangeListener(changed);
        store = null;
        resetLink();
        main.removeCallbacks(repaint);
    }

    @Override public void onStopListening() {
        stop();
        super.onStopListening();
    }

    @Override public void onDestroy() {
        stop();
        super.onDestroy();
    }

    private QuickTileState.Status access() {
        if (!AppPrefs.hasDisclaimer(this)) return QuickTileState.Status.CONSENT;
        if (!BluetoothAccess.connect(this)) return QuickTileState.Status.PERMISSION;
        BluetoothManager bt = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bt == null ? null : bt.getAdapter();
        if (adapter == null || !adapter.isEnabled()) return QuickTileState.Status.OFF;
        String selected = TileStore.deviceAddress(this);
        String pin = AppPrefs.deviceAddress(this);
        if (selected.isEmpty() || !pin.isEmpty() && !pin.equalsIgnoreCase(selected)
                || !store.getBoolean("qs_tile_connected", false)) return QuickTileState.Status.IDLE;
        if (!selected.equals(address)) {
            resetLink();
            address = selected;
            int ticket = generation;
            // Bounded profile lookup on reveal or link change. No discovery or private socket.
            AudioConnections.query(getApplicationContext(), 0, (devices, complete) -> {
                if (store == null || ticket != generation) return;
                link = complete ? QuickTileState.Status.IDLE : QuickTileState.Status.UNKNOWN;
                try {
                    for (BluetoothDevice device : devices) {
                        if (selected.equalsIgnoreCase(device.getAddress())) {
                            link = QuickTileState.Status.CONNECTED;
                            break;
                        }
                    }
                } catch (SecurityException revoked) {
                    link = QuickTileState.Status.PERMISSION;
                }
                render();
            });
        }
        return link;
    }

    private void render() {
        if (store == null) return;
        Tile tile = getQsTile();
        if (tile == null) return;
        Context localized;
        QuickTileState state;
        try {
            localized = AppLocale.localizedContext(this);
            state = TileStore.shade(this, access());
        } catch (RuntimeException unavailable) {
            Log.w("QuickTile", "Cannot verify the current audio snapshot", unavailable);
            localized = this;
            state = new QuickTileState(unavailable instanceof SecurityException
                    ? QuickTileState.Status.PERMISSION : QuickTileState.Status.UNKNOWN, null, 0);
        }
        apply(tile, localized, state);
        tile.updateTile();
    }

    static int icon(int mode) {
        switch (mode) {
            case Controls.MODE_ANC: return R.drawable.ic_anc;
            case Controls.MODE_OFF: return R.drawable.ic_off;
            case Controls.MODE_TRANS: return R.drawable.ic_trans;
            default: return R.drawable.ic_stat_notif;
        }
    }

    static String subtitle(Context ctx, QuickTileState state) {
        int hint;
        switch (state.status) {
            case CONSENT: hint = R.string.tile_disclaimer_required; break;
            case PERMISSION: hint = R.string.status_no_perm; break;
            case OFF: hint = R.string.status_bt_off; break;
            case IDLE: hint = R.string.status_idle; break;
            case CONNECTED: hint = R.string.status_connected; break;
            default: hint = R.string.status_profiles_pending; break;
        }
        int mode = 0;
        switch (state.mode) {
            case Controls.MODE_ANC: mode = R.string.tile_mode_anc; break;
            case Controls.MODE_OFF: mode = R.string.btn_off; break;
            case Controls.MODE_TRANS: mode = R.string.btn_trans; break;
        }
        String text = ctx.getString(mode == 0 ? hint : mode);
        if (state.battery >= 0) {
            String battery = ctx.getString(R.string.qs_tile_battery, state.battery);
            text = mode == 0 ? battery : ctx.getString(R.string.qs_tile_mode_battery, text, battery);
        }
        return text;
    }

    private static void apply(Tile tile, Context ctx, QuickTileState state) {
        String text = subtitle(ctx, state);
        String label = ctx.getString(R.string.qs_tile_label);
        tile.setLabel(label);
        tile.setSubtitle(text);
        tile.setContentDescription(label + ", " + text);
        tile.setIcon(Icon.createWithResource(ctx, icon(state.mode)));
        tile.setState(state.status == QuickTileState.Status.CONNECTED ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
    }

    @Override
    @SuppressWarnings("deprecation") // The Intent overload is required through API 33.
    public void onClick() {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (Build.VERSION.SDK_INT >= 34) {
            PendingIntent launch = PendingIntent.getActivity(this, 0, open,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            startActivityAndCollapse(launch);
        } else {
            startActivityAndCollapse(open);
        }
    }
}
