package com.hdz.wearcontrol;

import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/** No foreground observers. Exercise the actual Hub, ConnectionOwner and Transactions with a fake radio. */
public final class WidgetLinkChecks {
    private static int count;
    private static void check(boolean result, String label) {
        if (!result) throw new AssertionError(label);
        count++;
    }

    public static void main(String[] args) {
        Context app = new Context();
        Handler main = Looper.getMainLooper().handler();
        app.preferences = new MemorySettings();
        AppPrefs.acceptDisclaimer(app);
        AppPrefs.setPhoneBurstMode(app, true);
        String address = "00:11:22:33:44:55";
        TileStore.address = address;
        DeviceSelector.preferred = new BluetoothDevice(address, "vivo TWS Air3 Pro");
        ControlHub hub = new ControlHub(app);
        int[] completed = {0};
        Runnable done = () -> completed[0]++;
        hub.performFromWidget(-1, "AA:BB:CC:DD:EE:FF", done);
        check(completed[0] == 1 && !hub.needed(), "ignore obsolete address");
        hub.performFromWidget(-1, address, done);
        main.advance(0);
        WearPeer first = DriverRegistry.peer;
        check(hub.live() && hub.transactions.busy() && !hub.foreground(), "background demand");
        hub.performFromWidget(Controls.MODE_ANC, address, done);
        check(completed[0] == 2 && hub.transactions.pending() < 0, "no reentry");
        first.primary();
        main.advance(899);
        check(hub.live() && !hub.transactions.busy() && completed[0] == 2, "drain late readings");
        main.advance(1);
        check(!hub.live() && !hub.needed() && first.listener == null && completed[0] == 3, "release at 900 ms");
        hub.performFromWidget(Controls.MODE_TRANS, address, done);
        main.advance(0);
        WearPeer second = DriverRegistry.peer;
        second.primary();
        main.advance(0);
        check(second != first && second.writtenMode == Controls.MODE_TRANS, "send confirmed-capability mode");
        second.listener.onNoiseMode(Controls.MODE_TRANS);
        main.advance(449);
        check(hub.live() && !hub.transactions.busy() && completed[0] == 3, "mode acknowledged");
        main.advance(1);
        check(!hub.live() && second.listener == null && completed[0] == 4, "release at 450 ms");
        hub.performFromWidget(Controls.MODE_OFF, address, done);
        main.advance(6999);
        check(hub.transactions.busy() && completed[0] == 4, "silent peer pending");
        main.advance(1);
        check(!hub.transactions.busy() && !hub.needed() && !hub.live() && completed[0] == 5, "deadline release");
        hub.performFromWidget(Controls.MODE_ANC, address, done);
        main.advance(0);
        hub.perform(-1);
        main.advance(7001);
        check(completed[0] == 6 && hub.transactions.busy() && hub.transactions.pending() == -1,
                "old deadline cannot cancel a replacement");
        hub.disconnect();
        main.advance(60001);
        check(!hub.needed() && !hub.live() && completed[0] == 6, "no polling or duplicate completion");
        System.out.println("PASS " + count + " widget short-link checks");
    }
}
