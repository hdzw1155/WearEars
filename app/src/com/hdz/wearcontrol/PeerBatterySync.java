package com.hdz.wearcontrol;

import android.Manifest;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.*;
import android.util.Log;
import java.util.Collections;
import java.util.function.Predicate;

/** A single interaction window, shared across activity and widget. All radio ownership stays on main. */
final class PeerBatterySync {
    private static final ParcelUuid SERVICE = ParcelUuid.fromString("c99968d2-d22a-49b8-aef1-454152530001");
    private static final int WINDOW_MS = 4000;
    private static final String TAG = "PeerBattery";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static PeerBatterySync current;
    private static Context listening;
    private static final TileConnectionReceiver BATTERY = new TileConnectionReceiver();
    private static Runnable deferred;
    private final Context app;
    private final boolean watch;
    private final Runnable completed;
    private StandardBatteryRead reader;
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothLeAdvertiser advertiser;

    private PeerBatterySync(Context app, Runnable completed) {
        this.app = app;
        this.completed = completed;
        watch = DeviceForm.isWatch(app);
    }

    static PeerBatteryPacket local(Context ctx, boolean includeBuds) {
        int level = -1;
        boolean charging = false;
        try {
            BatteryManager manager = ctx.getSystemService(BatteryManager.class);
            if (manager != null) {
                level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                charging = manager.isCharging();
            }
        } catch (RuntimeException unavailable) {
            Log.d(TAG, "Host battery unavailable", unavailable);
        }
        TileSnapshot s = includeBuds ? TileStore.readForQuickSettings(ctx) : null;
        return new PeerBatteryPacket(DeviceForm.isWatch(ctx) ? PeerBatteryPacket.WATCH : PeerBatteryPacket.PHONE,
                level, charging, s == null ? -1 : s.isSingleBattery() ? s.singleBatteryLevel() : s.battL,
                s == null || s.isSingleBattery() ? -1 : s.battR, s == null ? -1 : s.confirmedMode);
    }

    /** Only called at authentication and on the existing Mesh heartbeat. No independent timer. */
    static final class MeshSender {
        private String last;
        private long sampled = -1, sent = -1;

        void send(Context app, Predicate<String> queue) {
            long now = SystemClock.elapsedRealtime();
            if (PhoneWidgetLogic.fresh(now, sampled, 14_000L) || !AppPrefs.hasDisclaimer(app)) return;
            sampled = now;
            String encoded = LocalMeshProtocol.encodePeerBattery(local(app, false));
            if (!encoded.equals(last) || !PhoneWidgetLogic.fresh(now, sent, 600_000L)) {
                if (!queue.test(encoded)) {
                    sampled = -1;
                    return;
                }
                last = encoded;
                sent = now;
            }
        }
    }

    private static SharedPreferences cache(Context ctx) {
        return ctx.getSharedPreferences("peer_battery", Context.MODE_PRIVATE);
    }

    static WatchPhoneBattery phoneMonitor(Context ctx, WatchPhoneBattery.Listener listener) {
        return new WatchPhoneBattery(cache(ctx), MAIN, System::currentTimeMillis, listener);
    }

    static PeerBatteryPacket peer(Context ctx) {
        SharedPreferences p = cache(ctx);
        int form = DeviceForm.isWatch(ctx) ? PeerBatteryPacket.PHONE : PeerBatteryPacket.WATCH;
        boolean fresh = p.getInt("form", 0) == form && PhoneWidgetLogic.fresh(System.currentTimeMillis(),
                p.getLong("time", -1), PhoneWidgetLogic.PEER_TTL_MS);
        return new PeerBatteryPacket(form, fresh ? p.getInt("level", -1) : -1,
                fresh && p.getBoolean("charging", false), -1, -1, -1);
    }

    static void receive(Context ctx, PeerBatteryPacket packet) {
        if (packet == null || !AppPrefs.hasDisclaimer(ctx)
                || DeviceForm.isWatch(ctx) == (packet.form == PeerBatteryPacket.WATCH)) return;
        SharedPreferences p = cache(ctx);
        if (packet.level < 0) {
            if (packet.form == PeerBatteryPacket.PHONE && p.getInt("form", 0) == PeerBatteryPacket.PHONE) {
                p.edit().remove("time").remove("level").remove("charging").apply();
            }
            return;
        }
        PeerBatteryPacket previous = peer(ctx);
        boolean changed = previous.level != packet.level || previous.charging != packet.charging;
        long now = System.currentTimeMillis();
        if (!changed && PhoneWidgetLogic.fresh(now, p.getLong("time", -1), 60_000L)) return;
        p.edit().putInt("form", packet.form).putInt("level", packet.level)
                .putBoolean("charging", packet.charging).putLong("time", now).apply();
        if (changed && packet.form == PeerBatteryPacket.WATCH) PhoneWidgetStore.changed(ctx);
    }

    static void systemWatch(Context ctx, int level) {
        if (level < 0 || DeviceForm.isWatch(ctx) || !BluetoothAccess.connect(ctx)) return;
        // The standard Battery Level characteristic does not carry a charging bit.
        PeerBatteryPacket previous = peer(ctx);
        receive(ctx, new PeerBatteryPacket(PeerBatteryPacket.WATCH, level,
                previous.level == level && previous.charging, -1, -1, -1));
    }

    // Some launchers/ROMs restrict implicit manifest delivery. Listen only while the
    // activity is visible, and defer radio setup until after the first frame.
    static void resume(Context ctx) {
        Context app = ctx.getApplicationContext();
        if (deferred != null || !AppPrefs.hasDisclaimer(app) || !BluetoothAccess.connect(app)) return;
        if (!DeviceForm.isWatch(app) && !PhoneWidgetStore.active(app)) return;
        if (listening == null && PhoneWidgetStore.active(app)) {
            IntentFilter filter = new IntentFilter(StandardClient.ACTION_BATTERY_LEVEL_CHANGED);
            try {
                if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(BATTERY, filter, Context.RECEIVER_EXPORTED);
                else app.registerReceiver(BATTERY, filter);
                listening = app;
            } catch (RuntimeException unavailable) {
                Log.d(TAG, "Bluetooth battery events unavailable", unavailable);
            }
        }
        if (current != null) return;
        deferred = () -> {
            deferred = null;
            open(app, null);
        };
        MAIN.postDelayed(deferred, 350L);
    }

    static void open(Context ctx, Runnable completed) {
        cancelDeferred();
        PeerBatterySync window = null;
        try {
            Context app = ctx.getApplicationContext();
            if (current != null || !AppPrefs.hasDisclaimer(app) || !BluetoothAccess.connect(app)
                    || !(DeviceForm.isWatch(app) || PhoneWidgetStore.active(app))) return;
            window = new PeerBatterySync(app, completed);
            current = window;
            MAIN.postDelayed(window.end, WINDOW_MS);
            BluetoothManager manager = app.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter != null && adapter.isEnabled()) window.start(adapter);
        } catch (RuntimeException unavailable) {
            Log.d(TAG, "Bluetooth unavailable", unavailable);
        } finally {
            if (window == null) {
                if (completed != null) completed.run();
            } else if (window.reader == null && window.scanner == null && window.advertiser == null) {
                window.finish();
            }
        }
    }

    private void start(BluetoothAdapter adapter) {
        this.adapter = adapter;
        if (!watch) reader = WatchBatteryReader.start(app, adapter);
        if (BluetoothAccess.scan(app)) {
            try {
                scanner = adapter.getBluetoothLeScanner();
                if (scanner != null) {
                    ScanFilter filter = new ScanFilter.Builder().setServiceData(SERVICE,
                            new byte[]{PeerBatteryPacket.MAGIC, PeerBatteryPacket.VERSION}).build();
                    scanner.startScan(Collections.singletonList(filter), new ScanSettings.Builder()
                            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback);
                }
            } catch (RuntimeException unavailable) {
                Log.d(TAG, "Scan unavailable", unavailable);
            }
        }
        if (Build.VERSION.SDK_INT >= 31 && app.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)
                != PackageManager.PERMISSION_GRANTED) return;
        try {
            advertiser = adapter.getBluetoothLeAdvertiser();
            if (advertiser == null) return;
            AdvertiseData data = new AdvertiseData.Builder().addServiceData(SERVICE, local(app, true).encode()).build();
            advertiser.startAdvertising(new AdvertiseSettings.Builder().setConnectable(false)
                    .setTimeout(WINDOW_MS).setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
                    .build(), data, advertiseCallback);
        } catch (RuntimeException unavailable) {
            Log.d(TAG, "Advertising unavailable", unavailable);
        }
    }

    private final AdvertiseCallback advertiseCallback = new AdvertiseCallback() {
        @Override public void onStartSuccess(AdvertiseSettings settings) {
            if (current != PeerBatterySync.this) stopAdvertising();
        }
    };
    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult result) {
            if (current != PeerBatterySync.this || result == null || result.getScanRecord() == null
                    || !BluetoothAccess.connect(app)) return;
            PeerBatteryPacket packet = PeerBatteryPacket.decode(result.getScanRecord().getServiceData(SERVICE));
            if (packet == null) return;
            try {
                BluetoothDevice peer = result.getDevice();
                // Non-connectable Android BLE ads rotate a random private address (BOND_NONE).
                // Verify exact peer class when bonded; otherwise verify this host has a bonded opposite-form peer.
                boolean trusted = peer != null && peer.getBondState() == BluetoothDevice.BOND_BONDED
                        ? WatchBatteryReader.bondedPeer(peer, !watch)
                        : WatchBatteryReader.hasBondedPeer(adapter, !watch);
                if (trusted) receive(app, packet);
            } catch (RuntimeException unavailable) {
                Log.d(TAG, "Peer no longer available", unavailable);
            }
        }
    };

    private void stopAdvertising() {
        try {
            if (advertiser != null) advertiser.stopAdvertising(advertiseCallback);
        } catch (RuntimeException unavailable) {
            Log.d(TAG, "Advertiser stopped by system", unavailable);
        }
    }

    static void widgetsDisabled() {
        pause();
        if (current != null && !current.watch) current.finish();
    }

    private static void cancelDeferred() {
        if (deferred != null) {
            MAIN.removeCallbacks(deferred);
            deferred = null;
        }
    }

    static void pause() {
        cancelDeferred();
        if (listening != null) {
            try {
                listening.unregisterReceiver(BATTERY);
            } catch (IllegalArgumentException | SecurityException unavailable) {
                Log.d(TAG, "Bluetooth battery receiver already removed", unavailable);
            }
            listening = null;
        }
        if (current != null && current.completed == null) current.finish();
    }

    private final Runnable end = this::finish;
    private void finish() {
        if (current != this) return;
        current = null;
        MAIN.removeCallbacks(end);
        if (reader != null) reader.close();
        stopAdvertising();
        try {
            if (scanner != null) scanner.stopScan(scanCallback);
        } catch (RuntimeException unavailable) {
            Log.d(TAG, "Scanner stopped by system", unavailable);
        } finally {
            if (completed != null) completed.run();
        }
    }
}
