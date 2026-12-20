package com.hdz.wearcontrol;

import android.bluetooth.*;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.util.UUID;
import java.util.function.IntConsumer;

/** One short, read-only Battery Service request on the already selected audio peer. */
final class StandardBatteryRead extends BluetoothGattCallback {
    private static final UUID SERVICE = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    private static final UUID LEVEL = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable deadline = this::close;
    private final IntConsumer report;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic reading;
    private boolean discovering;

    StandardBatteryRead(IntConsumer report) { this.report = report; }

    void start(Context app, BluetoothDevice peer) {
        try {
            int type = peer.getType();
            if (type != BluetoothDevice.DEVICE_TYPE_LE && type != BluetoothDevice.DEVICE_TYPE_DUAL) return;
            gatt = peer.connectGatt(app, false, this, BluetoothDevice.TRANSPORT_LE);
            if (gatt != null) main.postDelayed(deadline, 5000);
        } catch (RuntimeException unavailable) { close(); }
    }

    boolean busy() { return gatt != null; }

    @Override public void onConnectionStateChange(BluetoothGatt source, int status, int state) {
        main.post(() -> {
            if (source == null || source != gatt) return;
            if (status != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) {
                close();
            } else if (state == BluetoothProfile.STATE_CONNECTED && !discovering) {
                discovering = true;
                try {
                    if (!source.discoverServices()) close();
                } catch (RuntimeException unavailable) { close(); }
            }
        });
    }

    @Override public void onServicesDiscovered(BluetoothGatt source, int status) {
        main.post(() -> {
            if (source == null || source != gatt || !discovering || reading != null) return;
            if (status != BluetoothGatt.GATT_SUCCESS) { close(); return; }
            try {
                BluetoothGattService battery = null;
                for (BluetoothGattService service : source.getServices()) {
                    if (service == null || !SERVICE.equals(service.getUuid())) continue;
                    // Multiple instances describe separate batteries. The UI needs a single device value.
                    if (battery != null) { close(); return; }
                    battery = service;
                }
                reading = battery == null ? null : battery.getCharacteristic(LEVEL);
                if (reading == null || (reading.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) == 0
                        || !source.readCharacteristic(reading)) close();
            } catch (RuntimeException unavailable) { close(); }
        });
    }

    @Override public void onCharacteristicRead(BluetoothGatt source, BluetoothGattCharacteristic c, int status) {
        if (Build.VERSION.SDK_INT < 33 && c != null) result(source, c, c.getValue(), status);
    }
    @Override public void onCharacteristicRead(BluetoothGatt source, BluetoothGattCharacteristic c,
                                               byte[] value, int status) {
        result(source, c, value, status);
    }
    private void result(BluetoothGatt source, BluetoothGattCharacteristic c, byte[] value, int status) {
        int level = value != null && value.length == 1 ? value[0] & 255 : -1;
        main.post(() -> {
            if (source == null || source != gatt || c == null || c != reading) return;
            close();
            if (status == BluetoothGatt.GATT_SUCCESS && level >= 0 && level <= 100) report.accept(level);
        });
    }

    void close() {
        main.removeCallbacks(deadline);
        BluetoothGatt old = gatt;
        gatt = null;
        reading = null;
        if (old != null) {
            try { old.disconnect(); } catch (RuntimeException ignored) { }
            try { old.close(); } catch (RuntimeException ignored) { }
        }
    }
}
