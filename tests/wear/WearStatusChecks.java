package com.hdz.wearcontrol;

import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.hdz.wearcontrol.vivo.VivoGaiaClient;
import java.util.UUID;

import static com.hdz.wearcontrol.DeviceState.*;
import static com.hdz.wearcontrol.FeatureId.*;

/** Actual GAIA byte stream -> SessionReports -> hub/transactions -> UI listener, without a radio. */
public final class WearStatusChecks implements ControlHub.UiListener {
    private final Context app = new Context();
    private final Handler main = Looper.getMainLooper().handler();
    private final ControlHub hub = new ControlHub(app);
    private final DeviceState state = hub.state();
    private int checks, reports, last = WEAR_UNKNOWN;
    private final FeatureDescriptor verified = FeatureDescriptor.findBuds(Controls.VERIF_REAL, false,
            new OptionItem[]{new OptionItem(3, "双耳", "Both")}, "", "", 20_000);

    private void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
        checks++;
    }
    public void onFeatureValue(FeatureId id, int value) {
        if (id != WEAR_STATUS) return;
        check(value == state.wearStatus && value == state.displayWearStatus()
                && state.featureValue(id) == value, "UI sees committed live state");
        reports++;
        last = value;
    }
    public void onConnected(String name) { }
    public void onDisconnected(String why) { throw new AssertionError(why); }
    public void onError(String why) { throw new AssertionError(why); }
    public void onBattery(int left, int right, int box, int charge) { }
    public void onNoiseMode(int mode) { }
    public void onSpatial(Boolean state) { }
    public void onDeepX(Integer mode) { }
    public void onConnectionState(int status, int hint) { }
    public void onOperationChanged(int target, boolean active, boolean success) { }

    private void run() {
        app.preferences = new MemorySettings();
        AppPrefs.acceptDisclaimer(app);
        AppPrefs.setPhoneBurstMode(app, true);
        DeviceSelector.preferred = new BluetoothDevice("00:11:22:33:44:55", "vivo TWS Air3 Pro");
        hub.addListener(this);
        hub.connect();
        main.advance(0);
        WearPeer first = DriverRegistry.peer;
        Controls.Listener stale = first.listener;
        check(hub.live() && first.queries == 1 && state.featureSpec(WEAR_STATUS) == null,
                "handshake sends 020D before advertising the capability");
        first.primary();
        first.reply(0x0d, 1, 12);
        main.advance(449);
        check(first.queries == 1 && reports == 0 && state.hasInitialReadings(), "rejected wear frame");
        main.advance(1);
        check(first.queries == 2, "missing descriptor cannot prevent the retry");
        main.advance(1000);
        check(hub.live() && !state.parked, "battery and mode alone must not preempt late wear");
        for (int value : new int[]{WEAR_BOTH, WEAR_LEFT, WEAR_RIGHT, WEAR_NONE}) {
            first.reply(0x0d, 0, value << 2);
            main.advance(0);
            check(last == value && state.isFeatureConfirmedLive(WEAR_STATUS), "live wear " + value);
            check(FindBudsGuard.canStart(verified, 3, state.wearStatus) == (value == WEAR_NONE), "in-ear gate");
            check(hub.writable(FIND_MY_BUDS, 3) == (value == WEAR_NONE), "in-ear blocks vivo find buds");
        }
        check(reports == 4 && hub.writable(FIND_MY_BUDS, 3), "vivo find buds available when not in-ear");
        main.advance(901);
        check(state.parked && state.displayWearStatus() == WEAR_NONE && state.wearStatus == WEAR_UNKNOWN
                && state.featureValue(WEAR_STATUS) == null && !state.isFeatureConfirmedLive(WEAR_STATUS),
                "standby keeps a label only");
        check(!FindBudsGuard.canStart(verified, 3, state.wearStatus), "saved NONE cannot authorize sound");
        main.advance(60_000);
        check(first.queries == 2 && DriverRegistry.peer == first, "no wake while parked");

        hub.perform(-1);
        main.advance(0);
        WearPeer second = DriverRegistry.peer;
        check(second != first && second.queries >= 2 && hub.live() && state.wearStatus == WEAR_UNKNOWN,
                "wake refresh queries wear and clears live evidence");
        stale.onFeatureValue(WEAR_STATUS, WEAR_NONE);
        second.primary();
        main.advance(1001);
        check(hub.live() && !hub.transactions.busy() && state.wearStatus == WEAR_UNKNOWN && reports == 4,
                "stale source rejected, refresh completion does not park early");
        second.reply(0x0d, 0, 4);
        main.advance(0);
        check(last == WEAR_LEFT && reports == 5, "fresh wake report");
        int before = second.queries;
        hub.perform(-1);
        check(second.queries == before + 1, "live manual refresh sends its own read");
        second.primary();
        main.advance(1400);
        check(hub.live(), "old value cannot satisfy new read");
        second.reply(0x0d, 0, 8);
        main.advance(901);
        check(state.parked && state.displayWearStatus() == WEAR_RIGHT, "updated parked label");
        hub.perform(-1);
        main.advance(0);
        DriverRegistry.peer.primary();
        main.advance(6100);
        check(state.parked && state.displayWearStatus() == WEAR_UNKNOWN, "silent wake bounded to six seconds");

        AppPrefs.setPhoneBurstMode(app, false);
        hub.connectionModeChanged();
        main.advance(0);
        WearPeer held = DriverRegistry.peer;
        held.primary();
        held.reply(0x0d, 0, 12);
        main.advance(2000);
        check(held.queries == 1 && hub.live(), "no redundant handshake read");
        held.reply(0x0d, 0, 0);
        main.advance(2499);
        check(held.queries == 1 && last == WEAR_NONE, "push postpones probe");
        main.advance(1);
        check(held.queries == 2, "confirmed foreground device sampled after quiet interval");
        main.advance(5000);
        check(held.queries == 2, "silent device backs off");
        held.reply(0x0d, 0, 12);
        main.advance(0);
        hub.removeListener(this);
        hub.disconnect();
        main.advance(65_000);
        check(held.queries == 2 && state.displayWearStatus() == WEAR_UNKNOWN, "disconnect cancels sampling");
        hub.addListener(this);
        hub.connect();
        main.advance(0);
        WearPeer interrupted = DriverRegistry.peer;
        check(hub.live() && main.pendingIn(450) == 1, "one initial read queued");
        hub.removeListener(this);
        hub.disconnect();
        check(main.pendingIn(450) == 0, "disconnect removes queued read immediately");
        main.advance(6001);
        check(interrupted.queries == 1 && !hub.live(), "old read never wakes a disconnected peer");
        state.begin("A", "first", 0, 0);
        state.connected = true;
        state.featureValue(WEAR_STATUS, WEAR_LEFT);
        state.enterParked();
        state.resumeParked("B", "next");
        check(state.displayWearStatus() == WEAR_UNKNOWN && state.wearStatus == WEAR_UNKNOWN,
                "no snapshot transfers to another address");
        check(!LocalMeshProtocol.isAllowedRemoteFeature(WEAR_STATUS)
                && !LocalMeshProtocol.isAllowedRemoteFeature(FIND_MY_BUDS), "no mesh wear injection or remote ring");
        System.out.println("PASS " + checks + " wear status checks");
    }
    public static void main(String[] args) { new WearStatusChecks().run(); }
}

final class DriverRegistry {
    static WearPeer peer;
    static TwsClient create(Context app, BluetoothDevice device) { return peer = new WearPeer(); }
}

final class WearPeer extends StandardClient implements WireDriver.Port {
    private final WireDriver driver = new VivoGaiaClient.Module().create();
    Controls.Listener listener;
    int queries;
    public void addListener(Controls.Listener l) { listener = l; }
    public void removeListener(Controls.Listener l) { if (listener == l) listener = null; }
    public void connect(BluetoothDevice device) {
        driver.bind(device.getName(), this, listener);
        driver.onOpen();
    }
    public void disconnect() { driver.onClose(); }
    public boolean isConnected() { return driver.isConnected(); }
    public boolean privateLink() { return true; }
    public int caps() { return driver.caps(); }
    public int potentialCaps() { return driver.potentialCaps(); }
    public String brandName() { return driver.brandName(); }
    public int wearQueryIntervalMs() { return driver.wearQueryIntervalMs(); }
    public FeatureDescriptor[] featureDescriptors() { return driver.featureDescriptors(); }
    public void queryFeature(FeatureId id) { driver.queryFeature(id); }
    public void queryBattery() { driver.queryBattery(); }
    public void queryNoise() { driver.queryNoise(); }
    int writtenMode = -1;
    public void changeNoise(int mode, Runnable flushed) {
        writtenMode = mode;
        flushed.run();
    }
    public boolean refreshPublicProfiles(java.util.function.Consumer<Boolean> completed) { return false; }
    public void send(byte[] data, Runnable flushed) {
        int cmd = (data[6] & 255) << 8 | (data[7] & 255);
        if (cmd == 0x020d) queries++;
        if (cmd == 0x0120 || cmd == 0x0220) throw new AssertionError("Unexpected find command");
        if (flushed != null) flushed.run();
    }
    void reply(int cmd, int... payload) {
        byte[] frame = new byte[8 + payload.length];
        frame[0] = -1;
        frame[1] = 3;
        frame[3] = (byte) payload.length;
        frame[5] = 0x1b;
        frame[6] = (byte) 0x82;
        frame[7] = (byte) cmd;
        for (int i = 0; i < payload.length; i++) frame[8 + i] = (byte) payload[i];
        driver.received(frame);
    }
    void primary() { reply(7, 0, 72, 81, 66, 0); reply(0x30, 0, 1); }
    public void after(Runnable r, long delay) { Looper.getMainLooper().handler().postDelayed(r, delay); }
    public void cancel(Runnable r) { Looper.getMainLooper().handler().removeCallbacks(r); }
    public void useBle(UUID svc, UUID n, UUID w, long delay, long timeout) { throw new AssertionError("BLE"); }
    public void fail(String why) { throw new AssertionError(why); }
    public long millis() { return android.os.SystemClock.elapsedRealtime(); }
    public void trace(String tag, String message) { }
}
