package com.hdz.wearcontrol;

import android.bluetooth.*;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import java.util.UUID;

/** Drive the real watch filter and Battery Service callbacks with two bonded watches and one headset. */
public final class WatchBatteryChecks {
    private static int checks;
    private static void check(boolean result, String label) {
        if (!result) throw new AssertionError(label);
        checks++;
    }

    private static BluetoothDevice paired(Context ctx, String address, int type) {
        BluetoothDevice device = new BluetoothDevice(address, "test");
        device.deviceClass = new BluetoothClass(type);
        device.type = BluetoothDevice.DEVICE_TYPE_DUAL;
        ctx.bluetoothManager.adapter.bonded.add(device);
        return device;
    }

    private static void broadcast(Context ctx, BluetoothDevice device, int level) {
        WatchBatteryReader.broadcast(ctx, new Intent(StandardClient.ACTION_BATTERY_LEVEL_CHANGED)
                .putExtra(BluetoothDevice.EXTRA_DEVICE, device)
                .putExtra(StandardClient.EXTRA_BATTERY_LEVEL, level));
    }

    public static void main(String[] args) {
        Context ctx = new Context();
        ctx.preferences = new MemorySettings();
        BluetoothAdapter adapter = ctx.bluetoothManager.adapter;
        BluetoothDevice a = paired(ctx, "11:22:33:44:55:66", 0x0704);
        BluetoothDevice b = paired(ctx, "11:22:33:44:55:67", 0x0704);
        BluetoothDevice buds = paired(ctx, TileStore.deviceAddress(ctx), 0x0418);
        BluetoothDevice phone = paired(ctx, "11:22:33:44:55:69", 0x020c);
        check(WatchBatteryReader.bondedPeer(phone, false) && !WatchBatteryReader.bondedPeer(phone, true),
                "peer form filtering");
        check(WatchBatteryReader.hasBondedPeer(adapter, true) && WatchBatteryReader.hasBondedPeer(adapter, false),
                "bonded peer list detection for BLE RPA");
        BluetoothDevice bleWatch = new BluetoothDevice("11:22:33:44:55:70", "Galaxy Watch7");
        bleWatch.deviceClass = new BluetoothClass(0x0700);
        check(WatchBatteryReader.bondedPeer(bleWatch, true), "wearable uncategorized watch matched");
        broadcast(ctx, a, 21);
        check(PeerBatterySync.level == -1, "no consent");
        AppPrefs.acceptDisclaimer(ctx);
        ctx.bluetoothPermission = -1;
        broadcast(ctx, a, 22);
        check(PeerBatterySync.level == -1 && WatchBatteryReader.start(ctx, adapter) == null, "no permission");
        ctx.bluetoothPermission = 0;
        PhoneWidgetStore.installed = false;
        broadcast(ctx, a, 23);
        check(PeerBatterySync.level == -1, "no widgets");
        PhoneWidgetStore.installed = true;
        broadcast(ctx, phone, 95);
        broadcast(ctx, buds, 71);
        check(PhoneWidgetStore.level == 71 && PeerBatterySync.level == -1, "HFP limited to selected headset");
        broadcast(ctx, a, 0);
        check(PeerBatterySync.level == 0, "zero is valid");
        broadcast(ctx, b, 255);
        check(PeerBatterySync.level == -1, "unknown sentinel");
        check(WatchBatteryReader.start(ctx, adapter) == null && a.gattRequests + b.gattRequests == 0,
                "ambiguous candidate");
        ctx.bluetoothManager.connectedGatt.add(b);
        StandardBatteryRead reader = WatchBatteryReader.start(ctx, adapter);
        check(reader != null && reader.busy() && b.gattRequests == 1 && a.gattRequests == 0
                && buds.gattRequests == 0 && phone.gattRequests == 0, "prefer connected watch");
        BluetoothGattService service = new BluetoothGattService(UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb"));
        UUID id = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
        BluetoothGattCharacteristic level = new BluetoothGattCharacteristic(id, 2);
        service.characteristics.put(id, level);
        b.stack.services.add(service);
        reader.onConnectionStateChange(b.stack, 0, BluetoothProfile.STATE_CONNECTED);
        reader.onServicesDiscovered(b.stack, 0);
        Looper.getMainLooper().handler().advance(0);
        check(b.stack.read == level && !b.stack.closed, "standard read only");
        reader.onCharacteristicRead(b.stack, level, new byte[]{68}, 0);
        Looper.getMainLooper().handler().advance(0);
        check(b.stack.closed && !reader.busy() && PeerBatterySync.level == 68, "report and immediate close");
        b.bondState = BluetoothDevice.BOND_NONE;
        broadcast(ctx, b, 90);
        check(PeerBatterySync.level == 68, "unpaired rejected");
        reader = WatchBatteryReader.start(ctx, adapter);
        check(reader != null && a.gattRequests == 1, "one bonded wristwatch");
        Looper.getMainLooper().handler().advance(5000);
        check(a.stack.closed && !reader.busy() && PeerBatterySync.level == 68, "timeout closes without update");
        a.type = BluetoothDevice.DEVICE_TYPE_CLASSIC;
        check(WatchBatteryReader.start(ctx, adapter) == null && a.gattRequests == 1, "no idle reader for classic");
        a.type = BluetoothDevice.DEVICE_TYPE_DUAL;
        a.stack.services.add(service);
        for (int race = 0; race < 3; race++) {
            reader = WatchBatteryReader.start(ctx, adapter);
            check(reader != null && reader.busy(), "reader can reopen after cleanup");
            reader.onConnectionStateChange(a.stack, 0, BluetoothProfile.STATE_CONNECTED);
            reader.onServicesDiscovered(a.stack, 0);
            Looper.getMainLooper().handler().advance(0);
            reader.onCharacteristicRead(a.stack, level, new byte[]{77}, 0);
            if (race == 0) a.bondState = BluetoothDevice.BOND_NONE;
            if (race == 1) ctx.bluetoothPermission = -1;
            if (race == 2) PhoneWidgetStore.installed = false;
            Looper.getMainLooper().handler().advance(0);
            check(a.stack.closed && !reader.busy() && PeerBatterySync.level == 68, "discard late result " + race);
            a.bondState = BluetoothDevice.BOND_BONDED;
            ctx.bluetoothPermission = 0;
            PhoneWidgetStore.installed = true;
        }
        System.out.println("PASS " + checks + " watch selection, permission, broadcast and GATT checks");
    }
}
