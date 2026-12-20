package com.hdz.wearcontrol;

import android.bluetooth.*;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Looper;
import java.util.*;

public final class StandardBatteryChecks {
    private static final UUID SERVICE = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    private static final UUID LEVEL = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
    private static int checks;
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }
    private static void tick(long ms) { Looper.getMainLooper().handler().advance(ms); }

    private static final class Rig implements Controls.Listener {
        final BluetoothDevice peer = new BluetoothDevice();
        final Context context = new Context();
        final StandardClient client = new StandardClient((ctx, excluded, reply) ->
                reply.onResult(Collections.singletonList(peer), true));
        final BluetoothGatt gatt = peer.stack;
        final BluetoothGattService service = new BluetoothGattService(SERVICE);
        final BluetoothGattCharacteristic level = new BluetoothGattCharacteristic(LEVEL, 2);
        final List<Integer> battery = new ArrayList<>();
        Rig(int type) {
            peer.type = type;
            gatt.services.add(service);
            service.characteristics.put(LEVEL, level);
            client.init(context);
            client.addListener(this);
            client.connect(peer);
            client.queryBattery();
        }
        StandardBatteryRead callback() { return (StandardBatteryRead) peer.lastGattCallback; }
        void discover() {
            callback().onConnectionStateChange(gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED);
            tick(0);
            callback().onServicesDiscovered(gatt, BluetoothGatt.GATT_SUCCESS);
            tick(0);
        }
        public void onBattery(int left, int right, int box, int flags) {
            check(right == 255 && box == 255 && flags == 0, "single service does not invent component values");
            battery.add(left);
        }
        public void onConnected(String name) { }
        public void onDisconnected(String message) { }
        public void onError(String message) { throw new AssertionError(message); }
        public void onNoiseMode(int mode) { }
        public void onSpatial(Boolean state) { }
        public void onDeepX(Integer value) { }
    }

    private static void success(int sdk, int value) {
        Build.VERSION.SDK_INT = sdk;
        Rig rig = new Rig(BluetoothDevice.DEVICE_TYPE_DUAL);
        rig.discover();
        check(rig.gatt.read == rig.level && rig.gatt.discoveries == 1, "single readable level requested");
        byte[] payload = {(byte) value};
        rig.level.setValue(payload);
        rig.callback().onCharacteristicRead(rig.gatt, rig.level, 0);
        if (sdk >= 33) rig.callback().onCharacteristicRead(rig.gatt, rig.level, payload, 0);
        payload[0] = (byte) 200;
        tick(0);
        check(rig.battery.equals(Collections.singletonList(value)) && rig.gatt.closed, "value snapshot and close");
        check(rig.gatt.writes.isEmpty() && rig.gatt.descriptorStarts == 0, "no writes or subscriptions");
        rig.client.queryBattery();
        check(rig.peer.gattRequests == 1, "periodic poll does not reopen the GATT connection");
        rig.client.refreshPublicProfiles(found -> check(found, "profile refresh result independent of BAS"));
        check(rig.peer.gattRequests == 2, "manual refresh retries an idle reader");
        rig.client.disconnect();
        check(rig.gatt.closed, "client teardown closes current request");
    }

    public static void main(String[] args) {
        success(30, 0); success(33, 100);
        Rig classic = new Rig(BluetoothDevice.DEVICE_TYPE_CLASSIC);
        check(classic.peer.gattRequests == 0 && classic.client.isConnected(), "classic-only devices keep passive battery");
        classic.client.disconnect();
        Rig ambiguous = new Rig(BluetoothDevice.DEVICE_TYPE_LE);
        ambiguous.gatt.services.add(new BluetoothGattService(SERVICE));
        ambiguous.discover();
        check(ambiguous.gatt.closed && ambiguous.gatt.read == null, "multiple battery instances are ambiguous");
        ambiguous.client.disconnect();
        Rig unsupported = new Rig(BluetoothDevice.DEVICE_TYPE_DUAL);
        unsupported.service.characteristics.clear();
        unsupported.discover();
        check(unsupported.gatt.closed && unsupported.client.isConnected(), "absent level preserves audio session");
        unsupported.client.disconnect();
        Rig timeout = new Rig(BluetoothDevice.DEVICE_TYPE_LE);
        StandardBatteryRead previous = timeout.callback();
        timeout.discover(); tick(5000);
        check(timeout.gatt.closed && timeout.client.isConnected(), "time limit closes only the GATT client");
        timeout.client.refreshPublicProfiles(found -> { });
        previous.onCharacteristicRead(timeout.gatt, timeout.level, new byte[]{99}, 0);
        tick(0);
        check(timeout.battery.isEmpty() && !timeout.gatt.closed, "old callback cannot overwrite or close the next request");
        timeout.discover();
        timeout.callback().onCharacteristicRead(timeout.gatt, timeout.level, new byte[]{(byte) 101}, 0);
        tick(0);
        check(timeout.gatt.closed && timeout.battery.isEmpty(), "invalid percentages cannot become battery readings");
        timeout.client.disconnect();
        Rig system = new Rig(BluetoothDevice.DEVICE_TYPE_DUAL);
        system.discover();
        system.context.receivers.get(0).onReceive(system.context,
                new Intent("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED")
                        .putExtra(BluetoothDevice.EXTRA_DEVICE, system.peer)
                        .putExtra("android.bluetooth.device.extra.BATTERY_LEVEL", 85));
        system.callback().onCharacteristicRead(system.gatt, system.level, new byte[]{68}, 0);
        tick(0);
        check(system.battery.equals(Collections.singletonList(85)) && system.gatt.closed,
                "newer Android battery report supersedes the pending BAS read");
        system.client.disconnect();
        fastPair();
        System.out.println("PASS " + checks + " standard Battery Service checks");
    }

    private static void fastPair() {
        Rig rig = new Rig(BluetoothDevice.DEVICE_TYPE_CLASSIC);
        check(rig.peer.attemptedService == null, "unadvertised RFCOMM endpoints are never probed");
        rig.peer.uuids = new android.os.ParcelUuid[]{new android.os.ParcelUuid(FastPairBattery.SERVICE)};
        List<int[]> reports = new ArrayList<>();
        rig.client.removeListener(rig);
        rig.client.addListener(new Controls.Listener() {
            public void onBattery(int l, int r, int c, int flags) { reports.add(new int[]{l, r, c, flags}); }
            public void onConnected(String name) { }
            public void onDisconnected(String why) { }
            public void onError(String why) { throw new AssertionError(why); }
            public void onNoiseMode(int mode) { }
            public void onSpatial(Boolean state) { }
            public void onDeepX(Integer value) { }
        });
        rig.peer.socket = new BluetoothSocket();
        rig.peer.socket.input = new java.io.ByteArrayInputStream(new byte[]{3,3,0,3,87,65,127});
        rig.client.refreshPublicProfiles(found -> { });
        waitFor(rig.peer.socket);
        check(FastPairBattery.SERVICE.equals(rig.peer.attemptedService), "only the advertised service is used");
        check(rig.client.caps() == Controls.CAP_BATTERY && Arrays.equals(reports.get(0), new int[]{87,65,255,0}),
                "a valid split report switches the normal client and UI to component topology");
        rig.context.receivers.get(0).onReceive(rig.context, new Intent("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED")
                .putExtra(BluetoothDevice.EXTRA_DEVICE, rig.peer).putExtra("android.bluetooth.device.extra.BATTERY_LEVEL", 59));
        check(reports.size() == 1, "aggregate broadcast cannot overwrite a confirmed split reading");
        rig.peer.socket = new BluetoothSocket();
        rig.peer.socket.block = true;
        rig.client.refreshPublicProfiles(found -> { });
        tick(5000);
        waitFor(rig.peer.socket);
        check(rig.client.isConnected() && rig.client.caps() == Controls.CAP_BATTERY_SINGLE
                && reports.size() == 2 && reports.get(1)[0] == 59, "timeout returns to the known Android total");
        rig.peer.socket = new BluetoothSocket();
        rig.peer.socket.block = true;
        rig.client.refreshPublicProfiles(found -> { });
        rig.client.disconnect();
        waitFor(rig.peer.socket);
        check(reports.size() == 2 && !rig.client.isConnected(), "cancelled read cannot revive a disconnected peer");
    }

    private static void waitFor(BluetoothSocket socket) {
        try { socket.awaitWorker(); } catch (InterruptedException e) { throw new AssertionError(e); }
        tick(0);
    }
}
