package com.hdz.wearcontrol;

import android.bluetooth.*;
import android.content.Context;
import android.os.Build;
import android.os.Looper;
import java.util.*;

public final class DeviceSelectorChecks {
    private static final class Profile implements BluetoothProfile {
        final List<BluetoothDevice> connected = new ArrayList<>();
        public List<BluetoothDevice> getConnectedDevices() { return connected; }
        public List<BluetoothDevice> getDevicesMatchingConnectionStates(int[] states) { return connected; }
        public int getConnectionState(BluetoothDevice d) {
            return connected.contains(d) ? STATE_CONNECTED : STATE_DISCONNECTED;
        }
    }
    private static void expect(Context ctx, String pin, BluetoothDevice expected) {
        List<Selection.Result> outcomes = new ArrayList<>();
        DeviceSelector.select(ctx, ctx.bluetoothManager.adapter, pin, (result, peer) -> {
            outcomes.add(result);
            if (peer != expected) throw new AssertionError("Wrong peer from selection");
        });
        Looper.getMainLooper().handler().advance(1500);
        Selection.Result wanted = expected == null ? Selection.Result.NONE : Selection.Result.SELECTED;
        if (!outcomes.equals(Collections.singletonList(wanted))) throw new AssertionError(outcomes.toString());
    }
    public static void main(String[] args) {
        Build.VERSION.SDK_INT = 37;
        Context ctx = new Context();
        BluetoothAdapter adapter = ctx.bluetoothManager.adapter;
        Profile calls = new Profile(), music = new Profile();
        adapter.proxies.put(BluetoothProfile.HEADSET, calls);
        adapter.proxies.put(BluetoothProfile.A2DP, music);
        BluetoothDevice watch = new BluetoothDevice("11:22:33:44:55:66", "Galaxy Watch7");
        watch.deviceClass = new BluetoothClass(0x0704);
        if (DeviceSelector.connectionCardTarget(watch)) throw new AssertionError("No watch popups");
        BluetoothDevice qcy = new BluetoothDevice("AA:BB:CC:DD:EE:10", "QCY MeloBuds N65");
        if (!DeviceSelector.connectionCardTarget(qcy)) throw new AssertionError("Recognise model without class");
        BluetoothDevice generic = new BluetoothDevice("AA:BB:CC:DD:EE:11", "Studio pair");
        generic.deviceClass = new BluetoothClass(0x0418);
        if (!DeviceSelector.connectionCardTarget(generic)) throw new AssertionError("Generic headphones");
        adapter.bonded.add(watch);
        calls.connected.add(watch);
        expect(ctx, "", null);
        expect(ctx, watch.address, watch);
        BluetoothDevice buds = new BluetoothDevice("AA:BB:CC:DD:EE:FF", "Unnamed headset");
        adapter.bonded.add(buds);
        music.connected.add(buds);
        expect(ctx, "", buds);
        adapter.proxies.remove(BluetoothProfile.HEADSET);
        expect(ctx, "", buds);
        System.out.println("PASS real selector with calling watch, manual pin, unknown-class headset and HFP timeout");
    }
}
