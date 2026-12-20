package com.hdz.wearcontrol;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothLeAudio;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;

/** Only selection and private transport are simulated. Owner, public client and profile probe are real. */
public final class ConnectionOwnerChecks implements ConnectionOwner.Host {
    private final BluetoothDevice first = new BluetoothDevice("00:11:22:33:44:55", "First");
    private final BluetoothDevice other = new BluetoothDevice("66:77:88:99:AA:BB", "Other");
    private final Context app = new Context();
    private final Handler main = Looper.getMainLooper().handler();
    private final ConnectionOwner owner = new ConnectionOwner(app, main, this);
    private final List<TwsClient> bindings = new ArrayList<>();
    private final BluetoothLeAudio profile = new BluetoothLeAudio();
    private int status, hint;
    private boolean foreground = true, allow = true, synced = true;

    private ConnectionOwnerChecks() {
        app.preferences = new MemorySettings();
        AppPrefs.acceptDisclaimer(app);
        DeviceSelector.preferred = first;
        DeviceSelector.alternate = other;
        app.bluetoothManager.adapter.proxies.put(BluetoothProfile.A2DP, profile);
        app.bluetoothManager.adapter.proxies.put(BluetoothProfile.HEADSET, new BluetoothLeAudio());
        owner.ensure();
    }

    public boolean needed() { return true; }
    public boolean foreground() { return foreground; }
    public boolean canTryStandard() { return foreground && allow; }
    public boolean hasSyncedData() { return synced; }
    public String expectedAddress() { return null; }
    public void parked() { }
    public void reset() { }
    public void unavailable(int state, int hint) { status = state; this.hint = hint; }
    public Controls.Listener bind(TwsClient client, String address, String name, boolean waking) {
        bindings.add(client);
        return new Controls.Listener() {
            public void onConnected(String name) { if (owner.current(client)) owner.connected(); }
            public void onDisconnected(String why) { if (owner.current(client)) owner.failed(why); }
            public void onError(String why) { if (owner.current(client)) owner.failed(why); }
            public void onNoiseMode(int mode) { }
            public void onSpatial(Boolean state) { }
            public void onDeepX(Integer mode) { }
            public void onBattery(int l, int r, int dock, int flags) { }
        };
    }

    private static void check(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }

    private void successAndManualRetry() {
        TwsClient old = bindings.get(0);
        profile.connected.add(first);
        owner.failed("bad handshake");
        check(!owner.current(old) && !owner.live(), "Private instance invalid before profile report");
        main.advance(0);
        check(bindings.size() == 2 && owner.standardFallbackLive()
                && bindings.get(1).caps() == Controls.CAP_BATTERY_SINGLE, "Read-only public fallback");
        owner.manual();
        main.advance(15000);
        check(bindings.size() == 2, "No automatic manufacturer retries during healthy public session");
        DeviceSelector.preferred = other;
        DeviceSelector.alternate = first;
        check(owner.retryManufacturer() && owner.current(bindings.get(2))
                && bindings.get(2).privateLink() && first.address.equals(owner.address()),
                "Explicit retry targets original device even when auto selection prefers another");
        owner.connected();
        owner.failed("live disconnect");
        check(bindings.size() == 3 && !owner.standardFallbackLive(), "Established private link retains normal drop policy");
        owner.reset();
    }

    private void failedPublicProbe() {
        profile.connected.add(other);
        owner.failed("bad handshake");
        main.advance(0);
        check(!owner.live() && status == R.string.status_conn_failed && bindings.size() == 2,
                "Different device on public profile cannot impersonate selected peer");
        main.advance(2999);
        check(bindings.size() == 2, "Original 3 s backoff");
        main.advance(1);
        check(bindings.size() == 3 && bindings.get(2).privateLink(), "Bounded private retry");
        owner.failed("second private short failure");
        main.advance(0);
        check(status == R.string.status_channel_contested, "One short failure per private attempt");
        main.advance(50000);
        check(bindings.size() == 4, "Contested channel stops probing");
        owner.reset();
    }

    private void stalePublicResultAndConsent() {
        profile.connected.add(first);
        owner.failed("bad handshake");
        owner.reset();
        DeviceSelector.preferred = other;
        owner.ensure();
        main.advance(0);
        check(bindings.size() == 3 && !owner.live() && other.address.equals(owner.address()),
                "Late profile result cannot revive a replaced selection");
        app.bluetoothPermission = -1;
        owner.failed("permission revoked");
        check(bindings.size() == 3, "Revocation blocks fallback");
        owner.reset();
    }

    private void selectedScannerPermission(int api, String requiredPermission) {
        int saved = android.os.Build.VERSION.SDK_INT;
        android.os.Build.VERSION.SDK_INT = api;
        try {
            owner.reset();
            app.permissions.put(requiredPermission, -1);
            check(BluetoothAccess.scanPermission().equals(requiredPermission) && BluetoothAccess.connect(app),
                    "distinct connect and scan permissions on API " + api);
            int before = bindings.size();
            first.name = "No scan headset";
            owner.ensure();
            check(bindings.size() == before + 1, "a direct connection needs no location/scan grant");
            owner.reset();
            first.name = "QCY H3";
            owner.ensure();
            check(status == R.string.status_no_perm && hint == R.string.sub_scan_permission_action
                    && bindings.size() == before + 1, "selected QCY reports its scan permission to the foreground");
            app.permissions.put(requiredPermission, 0);
            owner.ensure();
            check(bindings.size() == before + 2, "permission result reopens selected manufacturer");
            profile.connected.add(first);
            owner.failed("Cannot identify the selected headset’s BLE control address");
            main.advance(0);
            check(owner.standardFallbackLive(), "failed LE lookup permits same-headset public status");
            check(owner.retryManufacturer() && bindings.size() == before + 4, "explicit manufacturer retry after fallback");
            owner.reset();
        } finally { android.os.Build.VERSION.SDK_INT = saved; }
    }

    private void profileChangeAfterEmptySelection() {
        owner.reset();
        DeviceSelector.nextResult = Selection.Result.NONE;
        owner.ensure();
        check(status == R.string.status_no_device, "Initially no connected headset");
        String leAudio = "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED";
        Intent event = new Intent(leAudio).putExtra(BluetoothDevice.EXTRA_DEVICE, first);
        app.sendBroadcast(event.putExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_CONNECTING));
        check(bindings.size() == 1, "Incomplete profile connection does not start a session");
        foreground = false;
        app.sendBroadcast(event.putExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_CONNECTED));
        check(bindings.size() == 1, "Background connection broadcasts do not open a session");
        foreground = true;
        AppPrefs.setDeviceAddress(app, first.address);
        Intent otherConnected = new Intent(leAudio).putExtra(BluetoothDevice.EXTRA_DEVICE, other)
                .putExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_CONNECTED);
        app.sendBroadcast(otherConnected);
        check(bindings.size() == 1, "Another headset cannot wake a pinned device");
        app.sendBroadcast(event);
        check(bindings.size() == 2 && first.address.equals(owner.address()), "Connected LE headset refreshes idle selector");
        app.sendBroadcast(event);
        check(bindings.size() == 2, "Duplicate profile notification does not replace a connecting session");
        owner.reset();
        AppPrefs.setDeviceAddress(app, "");
        DeviceSelector.deferOnce = true;
        DeviceSelector.nextResult = Selection.Result.NONE;
        owner.ensure();
        app.sendBroadcast(new Intent("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED")
                .putExtra(BluetoothDevice.EXTRA_DEVICE, first)
                .putExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_CONNECTED));
        DeviceSelector.pending.run();
        check(bindings.size() == 3, "Connection during old enumeration triggers one fresh selection");
        owner.reset();
    }

    private void parkedBondLoss() {
        WireSession old = (WireSession) bindings.get(0);
        old.usable = true;
        owner.connected();
        owner.park();
        check(owner.isParked() && !owner.acceptsReports(old), "Parked session no longer accepts queued reports");
        String missingKey = "android.bluetooth.device.action.KEY_MISSING";
        app.sendBroadcast(new Intent(missingKey).putExtra(BluetoothDevice.EXTRA_DEVICE, other));
        check(owner.isParked(), "Another device cannot invalidate this session");
        Intent bond = new Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                .putExtra(BluetoothDevice.EXTRA_DEVICE, first);
        app.sendBroadcast(bond.putExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE));
        check(owner.isParked(), "Late unbond broadcast ignored after successful re-pair");
        app.sendBroadcast(new Intent(missingKey).putExtra(BluetoothDevice.EXTRA_DEVICE, first));
        check(!owner.isParked() && owner.address().isEmpty() && hint == R.string.sub_err_pairing,
                "Failed Android 17 re-pair clears cached connection");
        main.advance(45000);
        check(bindings.size() == 1, "No repeated private connection against a missing key");
        app.sendBroadcast(new Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                .putExtra(BluetoothDevice.EXTRA_DEVICE, other)
                .putExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_BONDED));
        check(bindings.size() == 1, "Unrelated re-pair does not wake the controller");
        app.sendBroadcast(bond.putExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_BONDED));
        check(bindings.size() == 2 && owner.current(bindings.get(1)), "Successful re-pair takes a fresh selection");
        owner.reset();
    }

    private void emptyLiveFallback(boolean dropped) {
        WireSession privateClient = (WireSession) bindings.get(0);
        check(!owner.tryStandardAfterEmptySync() && !owner.acceptsReports(privateClient),
                "Connecting private session cannot supply live reports or empty-sync fallback");
        profile.connected.add(first);
        privateClient.usable = true;
        owner.connected();
        check(!owner.tryStandardAfterEmptySync(), "Already synced manufacturer session kept");
        synced = false;
        allow = false;
        check(!owner.tryStandardAfterEmptySync(), "In-flight operation prevents switching clients");
        allow = true;
        if (dropped) {
            // The worker already closed its socket; received frames can precede the disconnect on the main queue.
            privateClient.usable = false;
            check(!owner.live() && owner.acceptsReports(privateClient) && !owner.tryStandardAfterEmptySync(),
                    "Queued last report accepted in session order, commands and timer blocked on a closed socket");
            owner.failed("disconnected before first battery response");
        } else {
            check(owner.tryStandardAfterEmptySync(), "Silent private session starts a public probe");
        }
        check(!owner.current(privateClient) && !owner.acceptsReports(privateClient) && bindings.size() == 2,
                "Old reports cannot repopulate state during the fallback");
        main.advance(0);
        check(owner.standardFallbackLive() && owner.acceptsReports(bindings.get(1))
                        && owner.address().equals(first.address) && !owner.tryStandardAfterEmptySync(),
                "Only the same headset can supply public state, without another private attempt");
        owner.reset();
    }
    private void bondLossDuringRetryDelay() {
        owner.failed("socket disconnected");
        main.advance(0);
        check(!owner.live() && bindings.size() == 2, "Public probe ended before delayed system event");
        app.sendBroadcast(new Intent("android.bluetooth.device.action.KEY_MISSING")
                .putExtra(BluetoothDevice.EXTRA_DEVICE, first));
        main.advance(15000);
        check(hint == R.string.sub_err_pairing && bindings.size() == 2,
                "Late key failure for the last failed peer cancels scheduled retry");
        owner.reset();
    }

    public static void main(String[] args) {
        int saved = android.os.Build.VERSION.SDK_INT;
        android.os.Build.VERSION.SDK_INT = 37;
        try {
            new ConnectionOwnerChecks().profileChangeAfterEmptySelection();
            new ConnectionOwnerChecks().parkedBondLoss();
            new ConnectionOwnerChecks().emptyLiveFallback(false);
            new ConnectionOwnerChecks().emptyLiveFallback(true);
            new ConnectionOwnerChecks().bondLossDuringRetryDelay();
        } finally { android.os.Build.VERSION.SDK_INT = saved; }
        new ConnectionOwnerChecks().selectedScannerPermission(30,"android.permission.ACCESS_FINE_LOCATION");
        new ConnectionOwnerChecks().selectedScannerPermission(31,"android.permission.BLUETOOTH_SCAN");
        new ConnectionOwnerChecks().successAndManualRetry();
        new ConnectionOwnerChecks().failedPublicProbe();
        new ConnectionOwnerChecks().stalePublicResultAndConsent();
        ConnectionOwnerChecks blocked = new ConnectionOwnerChecks();
        blocked.allow = false;
        blocked.owner.failed("write in progress");
        check(blocked.bindings.size() == 1, "No fallback when host owns a write or hearing-safety action");
        blocked.owner.reset();
        ConnectionOwnerChecks background = new ConnectionOwnerChecks();
        background.foreground = false;
        background.owner.failed("tile-only request");
        check(background.bindings.size() == 1, "No background fallback");
        background.owner.reset();
        ConnectionOwnerChecks timeout = new ConnectionOwnerChecks();
        timeout.profile.connected.add(timeout.first);
        timeout.main.advance(40000);
        check(timeout.owner.standardFallbackLive(), "Handshake timeout can recover via public audio profile");
        timeout.owner.reset();
        System.out.println("PASS same-device fallback, profile hotplug, Android 17 re-pair, ordered final reports and retry");
    }
}

final class DeviceSelector {
    static BluetoothDevice preferred, alternate;
    static Selection.Result nextResult = Selection.Result.SELECTED;
    static boolean deferOnce;
    static Runnable pending;
    interface Callback { void selected(Selection.Result result, BluetoothDevice device); }
    static void select(Context app, BluetoothAdapter adapter, String pin, Callback cb) {
        BluetoothDevice selected = pin.isEmpty() || pin.equals(preferred.address) ? preferred : alternate;
        Selection.Result result = nextResult;
        nextResult = Selection.Result.SELECTED;
        Runnable deliver = () -> cb.selected(result, result == Selection.Result.SELECTED ? selected : null);
        if (deferOnce) { deferOnce = false; pending = deliver; }
        else deliver.run();
    }
}

final class DriverRegistry {
    static TwsClient create(Context app, BluetoothDevice peer) { return new WireSession("QCY H3".equals(peer.name)); }
}

final class WireSession extends StandardClient {
    private final boolean scan;
    boolean usable;
    WireSession(boolean scan) { this.scan = scan; }
    @Override public boolean needsBleScan() { return scan; }
    @Override public void connect(BluetoothDevice device) { }
    @Override public boolean isConnected() { return usable; }
    @Override public boolean privateLink() { return true; }
    boolean tryExecute(Runnable work) { work.run(); return true; }
}
