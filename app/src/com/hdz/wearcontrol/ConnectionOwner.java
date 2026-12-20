package com.hdz.wearcontrol;

import android.bluetooth.*;
import android.content.*;
import android.os.*;
import java.util.function.Consumer;

/** Main-thread owner of selection, retry budget and physical-session lifetime. */
final class ConnectionOwner {
    interface Host {
        boolean needed();
        boolean foreground();
        String expectedAddress();
        Controls.Listener bind(TwsClient source, String address, String name, boolean wakingFromPark);
        void parked();
        default boolean canSoftParkOnDrop() { return false; }
        boolean hasSyncedData();
        boolean canTryStandard();
        void reset();
        void unavailable(int status, int hint);
    }
    private enum Phase { IDLE, SELECTING, CONNECTING, LIVE, PARKED }
    private final Context app;
    private final Host host;
    private final Handler main;
    private volatile TwsClient source;
    private Controls.Listener reports;
    private volatile Phase phase = Phase.IDLE;
    private int generation, retries, shortDrops;
    private boolean listening, wakingFromPark;
    private boolean waitingForAudio, profileChangedDuringSelection;
    private String bondRecoveryAddress = "";
    private String lastFailedAddress = "";
    private BluetoothDevice selectedPeer;
    private boolean standardFallback, fallbackContested;
    private long liveSinceMs, connectingSinceMs;
    private volatile String address = "";
    // Up to six RFCOMM candidates, followed by authentication, GATT setup or a protocol handshake.
    private static final long CONNECT_TIMEOUT_MS = 40000;
    /** 连接至少稳定存活 12 秒才清零重试计数，防止同品牌手机系统服务秒踢导致的无限闪断死循环。 */
    private static final long STABLE_SESSION_MS = 12000;
    // Public from API 36; Android 17 sends it after system re-pairing fails.
    private static final String ACTION_KEY_MISSING = "android.bluetooth.device.action.KEY_MISSING";
    private final Runnable retry = this::ensure;
    private final Runnable deadline = () -> failed("Connection timed out");
    private final Runnable markStable = () -> {
        if (phase == Phase.LIVE) {
            retries = 0;
            shortDrops = 0;
        }
    };
    private final BroadcastReceiver radio = new BroadcastReceiver() {
        @Override public void onReceive(Context ctx, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (!BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                try { onPeerChange(intent, action); }
                catch (RuntimeException ignored) { } // Permission revoked or device extra unavailable.
                return;
            }
            int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
            if (state == BluetoothAdapter.STATE_ON) { retries = 0; shortDrops = 0; main.removeCallbacks(retry); ensure(); }
            else if (state == BluetoothAdapter.STATE_TURNING_OFF || state == BluetoothAdapter.STATE_OFF)
                stopWith(R.string.status_bt_off, R.string.sub_bt_off_action);
        }
    };
    private void onPeerChange(Intent intent, String action) {
        Object extra = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        if (!(extra instanceof BluetoothDevice)) return;
        BluetoothDevice peer = (BluetoothDevice) extra;
        String peerAddress = peer.getAddress();
        if (peerAddress == null || peerAddress.isEmpty()) return;
        int bond = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1);
        if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action) || ACTION_KEY_MISSING.equals(action)) {
            if (ACTION_KEY_MISSING.equals(action) || bond == BluetoothDevice.BOND_NONE && peer.getBondState() == bond) {
                if (peerAddress.equalsIgnoreCase(address) || peerAddress.equalsIgnoreCase(lastFailedAddress)) {
                    stopWith(R.string.status_conn_failed, R.string.sub_err_pairing);
                    if (host.foreground()) bondRecoveryAddress = peerAddress;
                }
                return;
            }
            if (bond != BluetoothDevice.BOND_BONDED || peer.getBondState() != bond
                    || !peerAddress.equalsIgnoreCase(bondRecoveryAddress)) return;
        } else if (AudioConnections.profile(action) < 0
                || intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) != BluetoothProfile.STATE_CONNECTED) return;
        if (!host.foreground() || !allowed()) return;
        String pin = AppPrefs.deviceAddress(app);
        if (!pin.isEmpty() && !peerAddress.equalsIgnoreCase(pin)) return;
        if (phase == Phase.SELECTING) {
            profileChangedDuringSelection = true;
        } else if (phase == Phase.IDLE && (waitingForAudio || peerAddress.equalsIgnoreCase(bondRecoveryAddress))) {
            main.removeCallbacks(retry);
            ensure();
        }
    }
    ConnectionOwner(Context app, Handler main, Host host) { this.app = app; this.main = main; this.host = host; }
    void manual() {
        if (phase == Phase.IDLE || phase == Phase.PARKED) {
            retries = 0;
            shortDrops = 0;
        }
        main.removeCallbacks(retry);
        if (phase == Phase.PARKED) {
            wakingFromPark = true;
            phase = Phase.IDLE;
        }
        ensure();
    }
    void wakeFromPark() {
        if (phase == Phase.PARKED) {
            retries = 0;
            wakingFromPark = true;
            phase = Phase.IDLE;
            main.removeCallbacks(retry);
            ensure();
        } else {
            ensure();
        }
    }
    boolean isParked() { return phase == Phase.PARKED; }
    String connectionStage() { return phase.name(); }
    boolean current(TwsClient client) { return client != null && source == client; }
    boolean acceptsReports(TwsClient client) { return phase == Phase.LIVE && current(client); }
    boolean live() { TwsClient s = source; return phase == Phase.LIVE && s != null && s.isConnected(); }
    boolean privateLink(String target) {
        TwsClient s = source;
        return s != null && phase == Phase.LIVE && s.privateLink() && s.isConnected()
                && target.equals(address) && current(s);
    }
    boolean activePrivateLink() {
        TwsClient s = source;
        return s != null && phase == Phase.LIVE && s.privateLink() && s.isConnected();
    }
    String address() { return address; }
    boolean standardFallbackLive() { return standardFallback && live(); }
    boolean retryManufacturer() {
        if (!standardFallbackLive() || !host.canTryStandard()) return false;
        retries = shortDrops = 0;
        reopenCurrent();
        return true;
    }
    boolean tryStandardAfterEmptySync() {
        return live() && !host.hasSyncedData() && canStartStandard() && startStandard(false);
    }
    private boolean canStartStandard() {
        return source != null && source.privateLink() && selectedPeer != null && host.canTryStandard() && allowed();
    }
    private boolean startStandard(boolean contested) {
        // Recheck the same headset against public profiles; invalidate private callbacks and pending writes first.
        BluetoothDevice peer = selectedPeer;
        int nextGeneration = generation + 1;
        reset();
        if (generation != nextGeneration || !host.canTryStandard() || !allowed()) return false;
        fallbackContested = contested;
        open(peer, true);
        return standardFallback && source != null;
    }
    boolean refreshByReconnecting() { return source != null && source.refreshByReconnecting(); }
    boolean allowed() { return BluetoothAccess.connect(app) && AppPrefs.hasDisclaimer(app); }
    void ensure() {
        ensure(null);
    }
    void reopenCurrent() {
        String target = address;
        reset();
        ensure(target.isEmpty() ? null : target);
    }
    private void ensure(String target) {
        if (!host.needed()) return;
        if (!AppPrefs.hasDisclaimer(app)) { stopWith(R.string.status_idle, R.string.tile_disclaimer_required); return; }
        if (!BluetoothAccess.connect(app)) { stopWith(R.string.status_no_perm, R.string.sub_no_perm_action); return; }
        if (phase == Phase.LIVE && !live()) reset();
        if (phase != Phase.IDLE) return;
        try {
            if (!listening) {
                IntentFilter f = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
                f.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
                f.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
                if (Build.VERSION.SDK_INT >= 33) f.addAction(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED);
                f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
                if (Build.VERSION.SDK_INT >= 37) f.addAction(ACTION_KEY_MISSING);
                // Profile connections wake selection. Socket/GATT callbacks own live link disconnection.
                try {
                    if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(radio, f, Context.RECEIVER_EXPORTED);
                    else app.registerReceiver(radio, f);
                    listening = true;
                } catch (RuntimeException ignored) { }
            }
            BluetoothManager manager = app.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) { stopWith(R.string.status_bt_off, R.string.sub_bt_off_action); return; }
            phase = Phase.SELECTING;
            waitingForAudio = false;
            profileChangedDuringSelection = false;
            final int id = ++generation;
            DeviceSelector.select(app, adapter, target == null ? AppPrefs.deviceAddress(app) : target, (result, peer) -> {
                if (id != generation || phase != Phase.SELECTING) return;
                if (!AppPrefs.hasDisclaimer(app)) { stopWith(R.string.status_idle, R.string.tile_disclaimer_required); return; }
                if (!BluetoothAccess.connect(app)) { stopWith(R.string.status_no_perm, R.string.sub_no_perm_action); return; }
                if (profileChangedDuringSelection) {
                    phase = Phase.IDLE;
                    ensure(target);
                    return;
                }
                switch (result) {
                    case AMBIGUOUS: stopWith(R.string.status_multiple_devices, R.string.sub_select_device_action); return;
                    case INCOMPLETE:
                        if (host.foreground() && retries < 3) {
                            stopWith(R.string.status_profiles_pending, R.string.sub_reconnecting_hint);
                            main.postDelayed(retry, 3000L << retries++);
                        } else {
                            stopWith(R.string.status_profiles_pending, R.string.sub_profiles_retry);
                        }
                        waitingForAudio = true;
                        return;
                    case PIN_UNAVAILABLE:
                        stopWith(R.string.status_pin_unavailable, R.string.sub_select_device_action);
                        waitingForAudio = true;
                        return;
                    case NONE:
                        stopWith(R.string.status_no_device, R.string.sub_connect_audio);
                        waitingForAudio = true;
                        return;
                    default: open(peer, false);
                }
            });
        } catch (SecurityException revoked) { stopWith(R.string.status_no_perm, R.string.sub_no_perm_action); }
        catch (RuntimeException error) { failed(error.toString()); }
    }
    private void open(BluetoothDevice peer, boolean fallback) {
        try {
            String nextAddress = peer.getAddress();
            boolean sameAddress = nextAddress != null && nextAddress.equalsIgnoreCase(address);
            boolean waking = wakingFromPark && sameAddress;
            if (wakingFromPark && !sameAddress) {
                // 唤醒期间自动切到了另一台耳机：先彻底清空旧设备事务，严禁串发指令
                host.reset();
            }
            wakingFromPark = false;
            address = nextAddress == null ? "" : nextAddress;
            String expected = host.expectedAddress();
            String pin = AppPrefs.deviceAddress(app);
            if (address.isEmpty() || (expected != null && !expected.equalsIgnoreCase(address))
                    || (!pin.isEmpty() && !pin.equalsIgnoreCase(address))) {
                stopWith(R.string.status_pin_unavailable, R.string.sub_select_device_action); return;
            }
            selectedPeer = peer;
            bondRecoveryAddress = "";
            lastFailedAddress = "";
            standardFallback = fallback;
            if (fallback) {
                source = new StandardClient();
                source.init(app);
            } else {
                source = DriverRegistry.create(app, peer);
            }
            if ((source.needsDiscoveryPermission() && !BluetoothAccess.cancelDiscovery(app))
                    || (source.needsBleScan() && !BluetoothAccess.scan(app))) {
                stopWith(R.string.status_no_perm, R.string.sub_scan_permission_action); return;
            }
            phase = Phase.CONNECTING;
            connectingSinceMs = SystemClock.elapsedRealtime();
            reports = host.bind(source, address, peer.getName(), waking);
            source.addListener(reports);
            main.postDelayed(deadline, CONNECT_TIMEOUT_MS);
            source.connect(peer);
        } catch (SecurityException revoked) { stopWith(R.string.status_no_perm, R.string.sub_no_perm_action); }
        catch (RuntimeException error) { failed(error.toString()); }
    }
    void connected() {
        phase = Phase.LIVE;
        fallbackContested = false;
        liveSinceMs = SystemClock.elapsedRealtime();
        main.removeCallbacks(deadline);
        main.removeCallbacks(markStable);
        main.postDelayed(markStable, STABLE_SESSION_MS);
    }
    /** 手机按需短连接模式：优雅归还 RFCOMM 通道给同品牌系统服务，保留界面与设备状态快照。 */
    void park() {
        if (phase != Phase.LIVE || !activePrivateLink()) return;
        enterParkState();
    }
    private void enterParkState() {
        ++generation;
        main.removeCallbacks(deadline);
        main.removeCallbacks(retry);
        main.removeCallbacks(markStable);
        retries = 0;
        shortDrops = 0;
        liveSinceMs = 0L;
        connectingSinceMs = 0L;
        wakingFromPark = false;
        TwsClient old = source;
        source = null;
        Controls.Listener oldReports = reports;
        reports = null;
        phase = Phase.PARKED;
        if (old != null) {
            old.removeListener(oldReports);
            old.disconnect();
        }
        host.parked();
    }
    boolean refreshPublicProfiles(Consumer<Boolean> completed) {
        TwsClient s = source;
        if (s == null || !live()) return false;
        return s.refreshPublicProfiles(found -> { if (current(s)) completed.accept(found && allowed()); });
    }
    void command(Consumer<TwsClient> action) { command(action, null); }
    void command(Consumer<TwsClient> action, Runnable rejected) {
        TwsClient s = source;
        if (!live() || !allowed()) {
            if (rejected != null) rejected.run();
            return;
        }
        Runnable work = () -> {
            if (current(s) && s.isConnected() && allowed()) {
                action.accept(s);
            } else if (rejected != null) {
                main.post(rejected);
            }
        };
        boolean queued = s instanceof WireSession ? ((WireSession) s).tryExecute(work) : runDirect(s, work);
        if (!queued && rejected != null) rejected.run();
    }
    private static boolean runDirect(TwsClient s, Runnable work) { s.execute(work); return true; }
    void failed(String reason) {
        android.util.Log.d("WearEars", reason);
        // 手机按需短连接模式：如果本轮已读回有效数据且无在途操作，被同品牌系统服务踢断时直接吸收为待命态，彻底消除闪烁与重连风暴。
        if (phase == Phase.LIVE && source != null && source.privateLink() && host.canSoftParkOnDrop()) {
            enterParkState();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        boolean fallbackProbe = standardFallback && phase == Phase.CONNECTING;
        boolean wasShortLive = phase == Phase.LIVE
                && liveSinceMs > 0L
                && (now - liveSinceMs) < STABLE_SESSION_MS;
        boolean wasShortConnect = phase == Phase.CONNECTING
                && connectingSinceMs > 0L
                && !"Connection timed out".equals(reason)
                && (now - connectingSinceMs) < STABLE_SESSION_MS;
        boolean channelContested = fallbackProbe && fallbackContested;
        if (!fallbackProbe && source != null && source.privateLink() && (wasShortLive || wasShortConnect)) {
            shortDrops++;
            if (shortDrops >= 2) {
                channelContested = true;
            }
        }
        wakingFromPark = false;
        if ((phase == Phase.CONNECTING || wasShortLive && !host.hasSyncedData()) && canStartStandard()) {
            startStandard(channelContested);
            return;
        }
        // The system can deliver bond failure just after the socket closed or the public probe ended.
        String failedAddress = address;
        if (channelContested) {
            stopWith(R.string.status_channel_contested, R.string.sub_channel_contested);
            if (phase == Phase.IDLE && host.foreground()) lastFailedAddress = failedAddress;
            return;
        }
        stopWith(R.string.status_conn_failed, R.string.sub_reconnecting_hint);
        if (phase == Phase.IDLE && host.foreground()) lastFailedAddress = failedAddress;
        if (host.foreground() && retries < 3) main.postDelayed(retry, 3000L << retries++);
        else if (host.foreground()) host.unavailable(R.string.status_idle, R.string.sub_reconnect_paused);
    }
    private void stopWith(int status, int hint) {
        reset();
        host.unavailable(status, hint);
        releaseIfIdle();
    }
    void reset() {
        ++generation;
        main.removeCallbacks(deadline);
        main.removeCallbacks(retry);
        main.removeCallbacks(markStable);
        liveSinceMs = 0L;
        connectingSinceMs = 0L;
        wakingFromPark = false;
        selectedPeer = null;
        waitingForAudio = false;
        profileChangedDuringSelection = false;
        bondRecoveryAddress = "";
        lastFailedAddress = "";
        standardFallback = false;
        fallbackContested = false;
        TwsClient old = source;
        source = null;
        phase = Phase.IDLE;
        address = "";
        if (old != null) { old.removeListener(reports); old.disconnect(); }
        reports = null;
        host.reset();
    }
    void releaseIfIdle() {
        if (host.needed()) return;
        if (phase != Phase.IDLE) reset();
        main.removeCallbacks(retry);
        if (listening) {
            try { app.unregisterReceiver(radio); }
            catch (RuntimeException ignored) { }
            listening = false;
        }
    }
}
