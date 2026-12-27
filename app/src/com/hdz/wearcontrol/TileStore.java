package com.hdz.wearcontrol;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

/**
 * 磁贴数据契约: 全 App 只有这里知道磁贴读写哪些键。
 *
 * <p>磁贴展示的是"最后一次成功通讯时的快照"(耳机名/电量/充电标志/档位/时间/能力位)。
 * 写方法返回"值是否真的变了", 调用方据此决定要不要 {@link #push} —
 * 客户端每次轮询都会回调电量, 值没变还推一次的话, 系统每 30 秒就重画一遍磁贴, 纯浪费电。
 */
final class TileStore {

    /** 本 App 所有配置/快照共用的 SharedPreferences 文件名(主界面也在用, 别改) */
    static final String PREFS = AppPrefs.STORE;

    private static final String KEY_NAME = "tile_name";
    private static final String KEY_LAST_OK = "tile_last_ok";
    private static final String KEY_BATT_L = "tile_batt_l";
    private static final String KEY_BATT_R = "tile_batt_r";
    private static final String KEY_BATT_C = "tile_batt_c";
    private static final String KEY_BATT_TOTAL = "tile_batt_total";
    private static final String KEY_CHARGE = "tile_charge";
    private static final String KEY_MODE = "tile_mode";
    private static final String KEY_QS_CONNECTED = "qs_tile_connected";
    private static final String KEY_QS_SEEN = "qs_tile_seen";
    /** 最近一次连接的驱动能力位: 磁贴靠它决定显示哪些区 */
    private static final String KEY_CAPS = "tile_caps";
    /** 最近一次连接的驱动验证等级 */
    private static final String KEY_VERIF = "tile_verif";

    private static final Handler UPDATES = new Handler(Looper.getMainLooper());
    private static boolean updateQueued;

    private TileStore() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String defaultName(Context ctx) {
        try {
            return ctx.getString(R.string.tile_default_name);
        } catch (RuntimeException e) {
            return "TWS 耳机";
        }
    }

    /** 读出磁贴要展示的全部数据(一次读齐, 磁贴请求里不会再摸第二遍 prefs) */
    static synchronized TileSnapshot read(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return new TileSnapshot(
                p.getString(KEY_NAME, defaultName(ctx)),
                p.getLong(KEY_LAST_OK, 0L),
                p.getInt(KEY_BATT_L, TileSnapshot.UNKNOWN),
                p.getInt(KEY_BATT_R, TileSnapshot.UNKNOWN),
                p.getInt(KEY_BATT_C, TileSnapshot.UNKNOWN),
                p.getInt(KEY_BATT_TOTAL, TileSnapshot.UNKNOWN),
                p.getInt(KEY_CHARGE, TileSnapshot.UNKNOWN),
                p.getInt(KEY_MODE, TileSnapshot.UNKNOWN),
                p.getInt(KEY_CAPS, 0),
                p.getInt(KEY_VERIF, TwsClient.VERIF_UNTESTED),
                p.getInt("tile_pending", -1), p.getLong("tile_pending_until", 0L));
    }

    private static String checkedAutoAddress = "";

    static synchronized String deviceAddress(Context ctx) {
        String address = AppPrefs.snapshotAddress(ctx);
        if (address.isEmpty() || address.equals(checkedAutoAddress) || !AppPrefs.deviceAddress(ctx).isEmpty()) return address;
        // Older automatic selection could remember the paired phone's call-capable wristwatch.
        try {
            if (!BluetoothAccess.connect(ctx)) return address;
            BluetoothManager manager = ctx.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) return address;
            BluetoothClass deviceClass = adapter.getRemoteDevice(address).getBluetoothClass();
            if (DeviceSelector.wristWatch(deviceClass)) {
                selectDevice(ctx, "", "", 0, TwsClient.VERIF_UNTESTED);
                return "";
            }
            if (deviceClass != null) checkedAutoAddress = address;
        } catch (RuntimeException unavailable) { /* No class evidence to discard this snapshot. */ }
        return address;
    }

    /**
     * {@link #read} 的兜底版: 磁贴服务里读 prefs 万一抛异常, 也要给出一份能渲染的空快照,
     * 不能让异常逃到系统回调线程(那会直接崩进程)。
     */
    static TileSnapshot readOrEmpty(Context ctx) {
        try {
            return read(ctx);
        } catch (RuntimeException e) {
            // 落到下面的默认快照
        }
        return new TileSnapshot(defaultName(ctx), 0L,
                TileSnapshot.UNKNOWN, TileSnapshot.UNKNOWN, TileSnapshot.UNKNOWN,
                TileSnapshot.UNKNOWN, TileSnapshot.UNKNOWN, TileSnapshot.UNKNOWN,
                0, TwsClient.VERIF_UNTESTED);
    }

    /** Quick Settings renders the last observed link state and the confirmed snapshot. */
    static synchronized TileSnapshot readForQuickSettings(Context ctx) {
        String address = deviceAddress(ctx);
        TileSnapshot snapshot = readOrEmpty(ctx);
        try {
            String pinned = AppPrefs.deviceAddress(ctx);
            boolean connected = !address.isEmpty() && prefs(ctx).getBoolean(KEY_QS_CONNECTED, false)
                    && (pinned.isEmpty() || pinned.equalsIgnoreCase(address));
            return snapshot.forConnection(connected ? LinkState.CONNECTED : LinkState.DISCONNECTED);
        } catch (RuntimeException unreadable) {
            return snapshot.forConnection(LinkState.UNKNOWN);
        }
    }

    static synchronized QuickTileState shade(Context ctx, QuickTileState.Status access) {
        if (access != QuickTileState.Status.CONNECTED) return new QuickTileState(access, null, 0);
        return new QuickTileState(access, readForQuickSettings(ctx), observations(prefs(ctx)));
    }

    // A disconnected device keeps its historical Wear / launcher snapshot. The shade needs
    // per-field evidence so a new left-only report cannot resurrect an old right level.
    private static int observations(SharedPreferences prefs) {
        try { return prefs.getInt(KEY_QS_SEEN, 0); }
        catch (ClassCastException malformed) {
            android.util.Log.w("TileStore", "Discarding invalid shade evidence", malformed);
            prefs.edit().remove(KEY_QS_SEEN).apply();
            return 0;
        }
    }

    private static void seen(SharedPreferences prefs, int mask) {
        if (mask != observations(prefs)) prefs.edit().putInt(KEY_QS_SEEN, mask).apply();
    }

    /** Records an observation from the existing control session or a system Bluetooth event. */
    static synchronized void noteQuickSettingsConnection(Context ctx, String address, boolean connected) {
        SharedPreferences prefs = prefs(ctx);
        if (address != null && (address.isEmpty() || !address.equalsIgnoreCase(deviceAddress(ctx)))) return;
        if (!connected) seen(prefs, 0);
        if (prefs.getBoolean(KEY_QS_CONNECTED, false) != connected) {
            prefs.edit().putBoolean(KEY_QS_CONNECTED, connected).apply();
            PhoneWidgetStore.changed(ctx);
        }
    }

    /**
     * 每次与耳机真实通讯成功(连上/切档/收到电量)都叫一声, 磁贴的"上一次连接"读它。
     *
     * @return 磁贴显示的分钟数是否变了: 变了才值得 push, 否则磁贴上的时间会一直停在连上那一刻
     */
    static synchronized boolean noteOk(Context ctx) {
        long now = System.currentTimeMillis();
        SharedPreferences p = prefs(ctx);
        long prev = p.getLong(KEY_LAST_OK, 0L);
        if (prev / 60000L == now / 60000L) return false;
        p.edit().putLong(KEY_LAST_OK, now).apply();
        return prev / 60000L != now / 60000L;
    }

    /**
     * 保存左右耳+盒电量与充电标志(分体电量设备)。
     *
     * @param chargeFlags TwsClient.onBattery 第 4 参 f: bit0 左耳 / bit1 右耳 / bit2 充电盒,
     *                    未知传 {@link TileSnapshot#UNKNOWN}
     * @return 电量或充电标志是否发生变化(调用方据此决定是否 push)
     */
    static synchronized boolean saveBattery(Context ctx, int l, int r, int c, int chargeFlags) {
        return saveBattery(ctx, l, r, c, chargeFlags, false);
    }

    static synchronized boolean saveBattery(Context ctx, int l, int r, int c, int chargeFlags, boolean complete) {
        int nl = TileSnapshot.saneBattery(l);
        int nr = TileSnapshot.saneBattery(r);
        int nc = TileSnapshot.saneBattery(c);
        int nf = TileSnapshot.saneChargeFlags(chargeFlags);
        SharedPreferences p = prefs(ctx);
        int mask = QuickTileState.parts(observations(p), nl, nr, complete);
        if (!complete) {
            if (nl < 0) nl = p.getInt(KEY_BATT_L, -1);
            if (nr < 0) nr = p.getInt(KEY_BATT_R, -1);
            if (nc < 0) nc = p.getInt(KEY_BATT_C, -1);
            if (nf < 0) nf = p.getInt(KEY_CHARGE, -1);
        }
        if (p.getInt(KEY_BATT_L, TileSnapshot.UNKNOWN) == nl
                && p.getInt(KEY_BATT_R, TileSnapshot.UNKNOWN) == nr
                && p.getInt(KEY_BATT_C, TileSnapshot.UNKNOWN) == nc
                && p.getInt(KEY_CHARGE, TileSnapshot.UNKNOWN) == nf) {
            seen(p, mask);
            return false;
        }
        p.edit()
                .putInt(KEY_QS_SEEN, mask)
                .putInt(KEY_BATT_L, nl)
                .putInt(KEY_BATT_R, nr)
                .putInt(KEY_BATT_C, nc)
                .putInt(KEY_CHARGE, nf)
                .apply();
        PhoneWidgetStore.changed(ctx);
        return true;
    }

    /**
     * 保存整机总电量(标准协议兜底/单电池头戴)。
     *
     * @return 总电量是否变化
     */
    static synchronized boolean saveBatterySingle(Context ctx, int total) {
        int nt = TileSnapshot.saneBattery(total);
        if (nt < 0) return false;
        SharedPreferences p = prefs(ctx);
        int mask = observations(p) | QuickTileState.TOTAL;
        if (p.getInt(KEY_BATT_TOTAL, TileSnapshot.UNKNOWN) == nt) {
            seen(p, mask);
            return false;
        }
        p.edit().putInt(KEY_QS_SEEN, mask).putInt(KEY_BATT_TOTAL, nt).apply();
        PhoneWidgetStore.changed(ctx);
        return true;
    }

    /** @return 档位是否发生变化 */
    static synchronized boolean saveMode(Context ctx, int mode) {
        SharedPreferences p = prefs(ctx);
        if (mode < TileSnapshot.UNKNOWN || mode > TwsClient.MODE_TRANS) return false;
        int mask = observations(p) | QuickTileState.MODE;
        if (p.getInt(KEY_MODE, TileSnapshot.UNKNOWN) == mode) {
            seen(p, mask);
            return false;
        }
        p.edit().putInt(KEY_QS_SEEN, mask).putInt(KEY_MODE, mode).apply();
        PhoneWidgetStore.changed(ctx);
        return true;
    }

    /** @return 名字是否发生变化 */
    static synchronized boolean saveName(Context ctx, String name) {
        if (name == null || name.isEmpty()) return false;
        String n = name;
        SharedPreferences p = prefs(ctx);
        if (n.equals(p.getString(KEY_NAME, null))) return false;
        p.edit().putString(KEY_NAME, n).apply();
        return true;
    }

    /**
     * 保存本次连接的驱动能力位与验证等级: 磁贴布局靠它决定显示单电量还是三段电量、
     * 要不要显示降噪/空间音频/DeepX 区。
     *
     * @return 能力位或验证等级是否变化
     */
    static synchronized boolean saveCaps(Context ctx, int caps, int potentialCaps, int verifLevel) {
        SharedPreferences p = prefs(ctx);
        caps = TileSnapshot.displayCaps(p.getInt(KEY_CAPS, 0), caps, potentialCaps);
        if (p.getInt(KEY_CAPS, 0) == caps && p.getInt(KEY_VERIF, -1) == verifLevel) {
            return false;
        }
        p.edit().putInt(KEY_CAPS, caps).putInt(KEY_VERIF, verifLevel).apply();
        PhoneWidgetStore.changed(ctx);
        return true;
    }

    /** 换设备时原子清理旧快照，避免新名字配上旧耳机电量。 */
    static synchronized void selectDevice(Context ctx, String address, String name, int caps, int verif) {
        selectDevice(ctx, address, name, caps, caps, verif);
    }

    static synchronized void selectDevice(Context ctx, String address, String name, int caps, int potentialCaps, int verif) {
        SharedPreferences p = prefs(ctx);
        SharedPreferences.Editor e = p.edit();
        boolean sameDevice = address.equals(p.getString("tile_address", ""));
        if (!sameDevice) {
            e.remove(KEY_BATT_L).remove(KEY_BATT_R).remove(KEY_BATT_C).remove(KEY_BATT_TOTAL)
                    .remove(KEY_CHARGE).remove(KEY_MODE).remove(KEY_LAST_OK).remove(KEY_QS_CONNECTED).remove(KEY_QS_SEEN)
                    .remove("tile_pending").remove("tile_pending_until");
        } else {
            caps = TileSnapshot.displayCaps(p.getInt(KEY_CAPS, 0), caps, potentialCaps);
        }
        if (name == null || name.isEmpty()) name = sameDevice ? p.getString(KEY_NAME, defaultName(ctx)) : defaultName(ctx);
        e.putString("tile_address", address).putString(KEY_NAME, name)
                .putInt(KEY_CAPS, caps).putInt(KEY_VERIF, verif).apply();
        PhoneWidgetStore.changed(ctx);
    }

    /** 乐观显示单独存储；失败时只撤销 pending，不写回另一笔未确认的模式。 */
    static synchronized void pending(Context ctx, int mode) {
        prefs(ctx).edit().putInt("tile_pending", mode)
                .putLong("tile_pending_until", mode < 0 ? 0L : System.currentTimeMillis() + 12000L).apply();
        PhoneWidgetStore.changed(ctx);
        pushNow(ctx);
    }

    /** 数据变更合并通知宿主重画磁贴。 */
    static synchronized void push(Context ctx) {
        if (!DeviceForm.isWatch(ctx)) return;
        if (updateQueued) return;
        updateQueued = true;
        final Context app = ctx.getApplicationContext();
        UPDATES.postDelayed(new Runnable() { @Override public void run() {
            synchronized (TileStore.class) { updateQueued = false; }
            pushNow(app);
        }}, 180L);
    }

    static void pushNow(Context ctx) {
        if (!DeviceForm.isWatch(ctx)) return;
        try { TwsTileService.requestUpdate(ctx); }
        catch (RuntimeException e) {
            android.util.Log.w("TileStore", "Cannot request tile update", e);
        }
    }
}
