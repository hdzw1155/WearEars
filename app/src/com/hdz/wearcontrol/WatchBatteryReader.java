package com.hdz.wearcontrol;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import java.lang.reflect.Method;
import java.util.Locale;

/** Only a bonded wristwatch can supply the watch slot. Never probe an arbitrary BLE peripheral. */
final class WatchBatteryReader {
    private static volatile Method batteryLevelMethod;
    private static volatile boolean batteryLevelResolved;

    private WatchBatteryReader() {}

    static boolean bondedPeer(BluetoothDevice device, boolean wantWatch) {
        if (device == null || device.getBondState() != BluetoothDevice.BOND_BONDED) return false;
        BluetoothClass type = device.getBluetoothClass();
        if (wantWatch) {
            if (DeviceSelector.wristWatch(type)) return true;
            if (type != null && type.getMajorDeviceClass() == BluetoothClass.Device.Major.WEARABLE
                    && type.getDeviceClass() == BluetoothClass.Device.WEARABLE_UNCATEGORIZED) return true;
            if (type == null || type.getMajorDeviceClass() == BluetoothClass.Device.Major.UNCATEGORIZED) {
                try {
                    String name = device.getName();
                    return name != null && name.toLowerCase(Locale.ROOT).contains("watch");
                } catch (RuntimeException ignored) { return false; }
            }
            return false;
        }
        return type != null && type.getMajorDeviceClass() == BluetoothClass.Device.Major.PHONE;
    }

    static boolean hasBondedPeer(BluetoothAdapter adapter, boolean wantWatch) {
        if (adapter == null) return false;
        try {
            java.util.Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded == null) return false;
            for (BluetoothDevice device : bonded) {
                if (bondedPeer(device, wantWatch)) return true;
            }
        } catch (RuntimeException unavailable) {
            Log.d("WatchBattery", "Cannot inspect bonded peers", unavailable);
        }
        return false;
    }

    static int readSystemBattery(BluetoothDevice device) {
        if (device == null) return -1;
        try {
            if (!batteryLevelResolved) {
                batteryLevelResolved = true;
                batteryLevelMethod = BluetoothDevice.class.getMethod("getBatteryLevel");
            }
            Method method = batteryLevelMethod;
            if (method == null) return -1;
            Object raw = method.invoke(device);
            return raw instanceof Integer ? PeerBatteryPacket.battery((Integer) raw) : -1;
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return -1;
        }
    }

    static void broadcast(Context ctx, Intent intent) {
        if (!PhoneWidgetStore.active(ctx) || !AppPrefs.hasDisclaimer(ctx) || !BluetoothAccess.connect(ctx)) return;
        BluetoothDevice peer = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        int level = PeerBatteryPacket.battery(intent.getIntExtra(StandardClient.EXTRA_BATTERY_LEVEL, -1));
        if (peer == null || peer.getBondState() != BluetoothDevice.BOND_BONDED) return;
        if (bondedPeer(peer, true)) {
            PeerBatterySync.systemWatch(ctx, level);
        } else if (peer.getAddress().equalsIgnoreCase(TileStore.deviceAddress(ctx))) {
            PhoneWidgetStore.systemBuds(ctx, peer.getAddress(), level);
        }
    }

    static StandardBatteryRead start(Context app, BluetoothAdapter adapter) {
        if (!BluetoothAccess.connect(app) || !PhoneWidgetStore.active(app) || !AppPrefs.hasDisclaimer(app)) return null;
        try {
            BluetoothManager manager = app.getSystemService(BluetoothManager.class);
            BluetoothDevice only = null, connected = null;
            int matches = 0;
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                if (!bondedPeer(device, true)) continue;
                only = device;
                matches++;
                if (manager != null && manager.getConnectionState(device, BluetoothProfile.GATT)
                        == BluetoothProfile.STATE_CONNECTED) {
                    if (connected != null) return null;
                    connected = device;
                }
            }
            BluetoothDevice target = connected != null ? connected : matches == 1 ? only : null;
            if (target == null) return null;
            int cached = readSystemBattery(target);
            if (cached >= 0) PeerBatterySync.systemWatch(app, cached);
            StandardBatteryRead read = new StandardBatteryRead(level -> {
                // The callback can race unpairing, revocation or removal of the last widget.
                try {
                    if (BluetoothAccess.connect(app) && PhoneWidgetStore.active(app)
                            && AppPrefs.hasDisclaimer(app) && bondedPeer(target, true)) {
                        PeerBatterySync.systemWatch(app, level);
                    }
                } catch (RuntimeException unavailable) {
                    Log.d("WatchBattery", "Watch no longer available", unavailable);
                }
            });
            read.start(app, target);
            return read.busy() ? read : null;
        } catch (RuntimeException unavailable) {
            Log.d("WatchBattery", "Watch service unavailable", unavailable);
            return null;
        }
    }
}
