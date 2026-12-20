package com.hdz.wearcontrol;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Uses Android's audio profiles and battery broadcasts. For connected dual-mode and LE peers,
 * a short Battery Service read can supply a value before Android's next broadcast.
 */
public class StandardClient implements TwsClient {
    private static final String TAG = "StandardClient";

    /** 隐藏广播: 系统把 HFP BIEV / Apple XAPL / BLE BAS 聚合后的总电量发出来(字符串 @hide, 动态注册可用) */
    private static final String ACTION_BATTERY_LEVEL_CHANGED =
            "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED";
    private static final String EXTRA_BATTERY_LEVEL =
            "android.bluetooth.device.extra.BATTERY_LEVEL";

    /**
     * HFP 1.7 HF indicator 变化广播(API 28+ 有, 但常量被标 @hide, android.jar 里没有, 只能用字符串).
     * 规范: http://www.bluetooth.com/specifications/assigned-numbers/hands-free-profile
     */
    private static final String ACTION_HF_IND_VALUE_CHANGED =
            "android.bluetooth.headset.action.HF_INDICATORS_VALUE_CHANGED";
    private static final String EXTRA_HF_IND_ID =
            "android.bluetooth.headset.extra.HF_INDICATORS_IND_ID";
    private static final String EXTRA_HF_IND_VALUE =
            "android.bluetooth.headset.extra.HF_INDICATORS_IND_VALUE";

    private final List<Listener> listeners = new ArrayList<Listener>();
    interface ProfileQuery { void query(Context app, int excluded, AudioConnections.Callback callback); }
    private final ProfileQuery profiles;

    public StandardClient() { this(AudioConnections::query); }
    StandardClient(ProfileQuery profiles) { this.profiles = profiles; }

    private Context app;
    private BluetoothDevice device;
    private String address;
    private String deviceName;
    private volatile boolean connected;
    private volatile boolean closing = true;
    private volatile int session;
    private boolean receiverOn;
    private int disconnectedProfiles, linkRequest;
    private Consumer<Boolean> profileRefresh;
    private StandardBatteryRead batteryRead;
    private boolean batteryRequested;
    private FastPairBatteryRead fastPairRead;
    private boolean fastPairRequested;
    private volatile boolean componentBattery;
    private boolean allowTotalAfterMiss;
    private int lastTotal = -1;
    private boolean checkingLink;
    private int pendingSystemBattery = -1;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context ctx, Intent intent) {
            if (closing || intent == null) return;
            try {
                String action = intent.getAction();
                if (action == null) return;
                Object raw = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                BluetoothDevice d = raw instanceof BluetoothDevice ? (BluetoothDevice) raw : null;
                String addr = safeAddress(d);
                if (address == null || addr == null || !address.equalsIgnoreCase(addr)) return;

                if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                    if (!connected) {
                        String name = safeName(d);
                        if (name != null) deviceName = name;
                        disconnectedProfiles = 0;
                        checkCurrentLink();
                    }
                } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
                    // 双模设备单链路断开时可能仍有音频 Profile 在线，交由 AudioConnections 核验。
                    if (connected) checkCurrentLink();
                } else if (AudioConnections.profile(action) >= 0) {
                    int profile = AudioConnections.profile(action);
                    int value = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                    if (value == BluetoothProfile.STATE_CONNECTED) disconnectedProfiles &= ~(1 << profile);
                    else if (value == BluetoothProfile.STATE_DISCONNECTED || value == BluetoothProfile.STATE_DISCONNECTING)
                        disconnectedProfiles |= 1 << profile;
                    else return;
                    // 明确断开的 Profile 不再接受代理中尚未更新的旧 connected 列表。
                    checkCurrentLink();
                } else if (ACTION_HF_IND_VALUE_CHANGED.equals(action)) {
                    int id = intent.getIntExtra(EXTRA_HF_IND_ID, -1);
                    int value = intent.getIntExtra(EXTRA_HF_IND_VALUE, -1);
                    if (id == 2) systemBattery(value); // HF indicator id 2 = 电量
                } else if (ACTION_BATTERY_LEVEL_CHANGED.equals(action)) {
                    systemBattery(intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1));
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "Ignoring malformed Bluetooth broadcast", e);
            }
        }
    };

    @Override
    public void init(Context ctx) {
        app = ctx != null ? ctx.getApplicationContext() : null;
    }

    private static String safeName(BluetoothDevice d) {
        if (d == null) return null;
        try { return d.getName(); }
        catch (SecurityException ignored) { return null; }
    }

    private static String safeAddress(BluetoothDevice d) {
        if (d == null) return null;
        try { return d.getAddress(); }
        catch (SecurityException ignored) { return null; }
    }

    @Override
    public void connect(BluetoothDevice target) {
        disconnect();
        closing = false;
        ++session;
        device = target;
        address = safeAddress(target);
        deviceName = safeName(target);
        disconnectedProfiles = 0;
        ensureReceiver();
        checkCurrentLink();
    }

    private void ensureReceiver() {
        if (receiverOn || app == null) return;
        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED");
        f.addAction("android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED");
        f.addAction("android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED");
        f.addAction(ACTION_HF_IND_VALUE_CHANGED);
        f.addAction(ACTION_BATTERY_LEVEL_CHANGED);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED);
            else app.registerReceiver(receiver, f);
            receiverOn = true;
        } catch (RuntimeException e) {
            // 个别 ROM 会拦动态注册; 收不到广播就只是没有电量, 不影响连接判断
            Log.w(TAG, "Cannot register Bluetooth battery receiver", e);
        }
    }

    /** 同时查询 A2DP/HFP/LE Audio，单一 Profile 断开不误判其他有效音频连接。 */
    @Override public boolean refreshPublicProfiles(Consumer<Boolean> completed) {
        disconnectedProfiles = 0;
        profileRefresh = completed;
        checkCurrentLink();
        return true;
    }

    private void checkCurrentLink() {
        if (closing || app == null || device == null) return;
        final int request = ++linkRequest, sourceSession = session;
        checkingLink = true;
        profiles.query(app, disconnectedProfiles, new AudioConnections.Callback() {
            @Override public void onResult(List<BluetoothDevice> devices, boolean complete) {
                if (closing || sourceSession != session || request != linkRequest) return;
                checkingLink = false;
                boolean found = false;
                try {
                    if (devices != null && address != null) {
                        for (BluetoothDevice d : devices) {
                            String dAddr = safeAddress(d);
                            if (dAddr != null && address.equalsIgnoreCase(dAddr)) found = true;
                        }
                    }
                } catch (SecurityException revoked) { complete = false; }
                Consumer<Boolean> completed = profileRefresh;
                profileRefresh = null;
                int earlyBattery = pendingSystemBattery;
                pendingSystemBattery = -1;
                if (found) {
                    linkUp();
                    if (sourceSession != session || closing) return;
                    if (earlyBattery >= 0) systemBattery(earlyBattery);
                    if (completed != null) requestBattery(true);
                }
                if (completed != null) completed.accept(found);
                if (closing || found || connected && !complete) return;
                if (connected) {
                    connected = false;
                    resetBatteryReads();
                    fireDisconnected("耳机音频已断开");
                } else {
                    fireError(complete ? "耳机还没连上手表, 请先在系统蓝牙设置里连接" : "无法确认耳机连接状态");
                }
            }
        });
    }

    private void linkUp() {
        if (closing || connected) return;
        connected = true;
        fireConnected(deviceName != null ? deviceName : "耳机");
    }

    private void deliverBattery(int value) {
        if (closing || !connected || value < 0 || value > 100) return;
        lastTotal = value;
        if (componentBattery && !allowTotalAfterMiss) return;
        componentBattery = false;
        publishBattery(value, 255, 255, 0);
    }

    private void publishBattery(int left, int right, int box, int charge) {
        Listener[] arr = snapshot();
        for (Listener l : arr) {
            try {
                l.onBattery(left, right, box, charge);
            } catch (RuntimeException e) {
                Log.w(TAG, "Battery listener failed", e);
            }
        }
    }

    private void systemBattery(int value) {
        if (value < 0 || value > 100) return;
        if (!connected) {
            if (checkingLink) pendingSystemBattery = value;
            return;
        }
        closeBatteryRead();
        batteryRequested = true;
        deliverBattery(value);
    }

    private void closeBatteryRead() {
        if (batteryRead != null) batteryRead.close();
        batteryRead = null;
    }

    private void resetBatteryReads() {
        pendingSystemBattery = -1;
        checkingLink = false;
        if (fastPairRead != null) fastPairRead.close();
        fastPairRead = null;
        fastPairRequested = false;
        closeBatteryRead();
        batteryRequested = false;
        componentBattery = false;
        allowTotalAfterMiss = false;
        lastTotal = -1;
    }

    @Override
    public void disconnect() {
        closing = true;
        resetBatteryReads();
        profileRefresh = null;
        ++session;
        if (receiverOn && app != null) {
            try {
                app.unregisterReceiver(receiver);
            } catch (RuntimeException e) {
                Log.d(TAG, "Cannot unregister Bluetooth battery receiver", e);
            }
            receiverOn = false;
        }
        connected = false;
    }

    @Override
    public boolean isConnected() {
        return connected;
    }

    @Override
    public void addListener(Listener l) {
        if (l == null) return;
        synchronized (listeners) {
            if (!listeners.contains(l)) listeners.add(l);
        }
    }

    @Override
    public void removeListener(Listener l) {
        synchronized (listeners) {
            listeners.remove(l);
        }
    }

    @Override
    public void queryBattery() {
        requestBattery(false);
    }

    private void requestBattery(boolean manual) {
        if (closing || !connected || fastPairRead != null) return;
        if (manual || !fastPairRequested) {
            fastPairRequested = true;
            fastPairRead = FastPairBatteryRead.start(device, sample -> {
                fastPairRead = null;
                if (closing || !connected) return;
                if (sample != null && (componentBattery || sample.left <= 100 || sample.right <= 100 || sample.box <= 100)) {
                    closeBatteryRead();
                    allowTotalAfterMiss = false;
                    componentBattery = true;
                    publishBattery(sample.left, sample.right, sample.box, sample.charge);
                } else {
                    allowAggregateAfterMiss();
                    requestStandardBattery(manual);
                }
            });
            if (fastPairRead != null) return;
            allowAggregateAfterMiss();
        }
        requestStandardBattery(manual);
    }

    private void allowAggregateAfterMiss() {
        allowTotalAfterMiss = true;
        if (lastTotal >= 0 && componentBattery) deliverBattery(lastTotal);
    }

    private void requestStandardBattery(boolean manual) {
        if ((componentBattery && !allowTotalAfterMiss) || (!manual && batteryRequested) || (batteryRead != null && batteryRead.busy())) return;
        batteryRequested = true;
        batteryRead = new StandardBatteryRead(this::deliverBattery);
        batteryRead.start(app, device);
    }

    @Override
    public void queryNoise() {
        // 标准协议没有通用的降噪查询, 不假装
    }

    @Override
    public void setNoiseMode(int mode) {
        // 入口已按 caps 隐藏; 真走到这里也只能安静忽略, 别弹错误吓人
    }

    @Override
    public void querySpatial() {
    }

    @Override
    public void setSpatial(boolean on) {
    }

    @Override
    public void queryDeepX() {
    }

    @Override
    public void setDeepX(int mode) {
    }

    @Override
    public int caps() {
        return componentBattery ? CAP_BATTERY : CAP_BATTERY_SINGLE;
    }

    @Override
    public int verifLevel() {
        return VERIF_UNTESTED;
    }

    @Override
    public String brandName() {
        return "System Bluetooth";
    }

    private Listener[] snapshot() {
        synchronized (listeners) {
            return listeners.toArray(new Listener[0]);
        }
    }

    private void fireConnected(final String name) {
        for (Listener l : snapshot()) {
            try {
                l.onConnected(name);
            } catch (RuntimeException e) {
                Log.w(TAG, "Connection listener failed", e);
            }
        }
    }

    private void fireDisconnected(final String reason) {
        for (Listener l : snapshot()) {
            try {
                l.onDisconnected(reason);
            } catch (RuntimeException e) {
                Log.w(TAG, "Disconnection listener failed", e);
            }
        }
    }

    private void fireError(final String msg) {
        for (Listener l : snapshot()) {
            try {
                l.onError(msg);
            } catch (RuntimeException e) {
                Log.w(TAG, "Error listener failed", e);
            }
        }
    }
}
