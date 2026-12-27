package com.hdz.wearcontrol;

import android.app.Activity;
import android.app.AppOpsManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.app.KeyguardManager;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Toast;

/** Main thread only. A short-lived window, with no service, scan or connection of its own. */
final class ConnectionPopup {
    private static final int OVERLAY = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
    private static final long SHOW_MS = 6500;
    private static ConnectionPopup current;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final PopupGate gate = new PopupGate();
    private static final String TAG = "ConnectionCard";

    private final Activity preview;
    private final View previewDecor;
    private final boolean overlay, glass;
    private final String address;
    private final WindowManager manager;
    private final ConnectionCard card;
    private final Context app;
    private final Runnable timeout = this::dismiss;
    private final Runnable forceClose = this::close;
    private final Runnable checkWindow = () -> {
        if (current == this && !canShow()) close();
    };
    private final AppOpsManager.OnOpChangedListener permission = (op, pkg) -> MAIN.post(checkWindow);
    private AppOpsManager ops;
    private boolean listening, components, leaving;
    private final View.OnAttachStateChangeListener lifetime = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) {}
        @Override public void onViewDetachedFromWindow(View view) {
            if (view == card) release();
            else close();
        }
    };

    static void preview(Activity host) {
        if (!validHost(host)) return;
        try {
            if (current != null && current.preview == host && !current.leaving && current.canShow()) return;
            Context window = AppPrefs.connectionCard(host) && Settings.canDrawOverlays(host)
                    ? overlayContext(host) : host;
            new ConnectionPopup(window, host, "", "WearEars Air").show();
        } catch (RuntimeException e) {
            Log.w(TAG, "Preview unavailable", e);
        }
    }

    private static boolean validHost(Activity host) {
        return host != null && !host.isFinishing() && !host.isDestroyed() && host.getWindow() != null
                && host.getWindow().getDecorView().isAttachedToWindow();
    }

    static void closePreview(Activity host) {
        if (current != null && current.preview == host) current.close();
    }

    static void connected(Context context, BluetoothDevice device, String addr) {
        try {
            if (device == null || !gate.allows(addr, SystemClock.elapsedRealtime())
                    || !AppPrefs.connectionCard(context)) return;
            if (!DeviceForm.isPhone(context) || !DeviceForm.isPhone(context, AppPrefs.hostFormOverride(context))
                    || !AppPrefs.hasDisclaimer(context) || !BluetoothAccess.connect(context)
                    || !Settings.canDrawOverlays(context) || !unlocked(context)
                    || device.getBondState() != BluetoothDevice.BOND_BONDED
                    || !DeviceSelector.connectionCardTarget(device)) return;
            if (new ConnectionPopup(overlayContext(context), null, addr, device.getName()).show()) {
                gate.shown(addr, SystemClock.elapsedRealtime());
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Window unavailable", e);
        }
    }

    private static Context overlayContext(Context context) {
        Context app = context.getApplicationContext();
        Display display = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null) throw new IllegalStateException("No display");
        return app.createDisplayContext(display).createWindowContext(OVERLAY, null);
    }

    private static boolean unlocked(Context context) {
        PowerManager power = context.getSystemService(PowerManager.class);
        KeyguardManager lock = context.getSystemService(KeyguardManager.class);
        return power != null && power.isInteractive() && lock != null && !lock.isKeyguardLocked();
    }

    private boolean canShow() {
        try {
            return unlocked(app) && (!overlay || Settings.canDrawOverlays(app))
                    && (preview != null ? validHost(preview)
                    : AppPrefs.hasDisclaimer(app) && BluetoothAccess.connect(app) && AppPrefs.connectionCard(app));
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Cannot confirm window access", unavailable);
            return false;
        }
    }

    static void disconnected(String addr) {
        gate.disconnected(addr, SystemClock.elapsedRealtime());
        if (current != null && current.preview == null
                && (addr == null || current.address.equalsIgnoreCase(addr))) current.close();
    }

    static void battery(String addr, boolean single, int left, int right, int box, int flags) {
        ConnectionPopup popup = current;
        if (popup == null || popup.leaving || popup.preview != null || !popup.address.equalsIgnoreCase(addr)) return;
        if (!popup.canShow()) { popup.close(); return; }
        if (single && popup.components) return;
        popup.components = !single && (DeviceState.known(left) || DeviceState.known(right) || DeviceState.known(box));
        popup.card.levels(single, left, right, box, flags);
    }

    private ConnectionPopup(Context window, Activity preview, String addr, String name) {
        this.preview = preview;
        previewDecor = preview == null ? null : preview.getWindow().getDecorView();
        overlay = window != preview;
        address = addr;
        app = window.getApplicationContext();
        glass = StyleChoice.glass(NeoStyle.current(window));
        manager = window.getSystemService(WindowManager.class);
        card = new ConnectionCard(AppLocale.localizedContext(window), name, preview != null, this::dismiss, this::open);
    }

    private boolean show() {
        if (manager == null || !canShow()) return false;
        int type = overlay ? OVERLAY : WindowManager.LayoutParams.TYPE_APPLICATION_PANEL;
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        int width = manager.getCurrentWindowMetrics().getBounds().width();
        boolean round = glass && card.getResources().getConfiguration().isScreenRound();
        int panelWidth = round ? Math.round(width * .76f) : Math.min(card.dp(380), width - card.dp(24));
        if (panelWidth <= 0) return false;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(panelWidth,
                WindowManager.LayoutParams.WRAP_CONTENT, type, flags, PixelFormat.TRANSLUCENT);
        if (preview != null) {
            if (!overlay) {
                params.token = previewDecor.getWindowToken();
                if (params.token == null) return false;
            }
            card.levels(false, 84, 78, 62, 4);
        }
        params.gravity = round ? Gravity.CENTER : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        params.y = round ? 0 : card.dp(20);
        params.setTitle("WearEars Connection");
        if (current != null) current.close();
        try {
            manager.addView(card, params);
            current = this;
            card.addOnAttachStateChangeListener(lifetime);
            if (previewDecor != null) previewDecor.addOnAttachStateChangeListener(lifetime);
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            if (preview == null) {
                filter.addAction(StandardClient.ACTION_BATTERY_LEVEL_CHANGED);
                filter.addAction(StandardClient.ACTION_HF_IND_VALUE_CHANGED);
            }
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(updates, filter, Context.RECEIVER_EXPORTED);
            else app.registerReceiver(updates, filter);
            listening = true;
            if (overlay) {
                ops = app.getSystemService(AppOpsManager.class);
                if (ops != null) ops.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,
                        app.getPackageName(), permission);
            }
            if (!canShow()) { close(); return false; }
            if (NeoStyle.motion(app, NeoStyle.current(app))) {
                card.setTranslationY(card.dp(round ? 6 : glass ? 18 : 26));
                card.setAlpha(0f);
                if (glass) {
                    card.setScaleX(.957f);
                    card.setScaleY(.957f);
                    card.animate().scaleX(1f).scaleY(1f).translationY(0f).alpha(1f)
                            .setInterpolator(new OvershootInterpolator(1.12f)).setDuration(340).start();
                } else card.animate().translationY(0f).alpha(1f).setDuration(220).start();
            }
            MAIN.postDelayed(timeout, SHOW_MS);
            return true;
        } catch (RuntimeException failure) {
            if (current == this) close();
            else if (card.getParent() != null) removeWindow();
            throw failure;
        }
    }

    private final BroadcastReceiver updates = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (current != ConnectionPopup.this || intent == null) return;
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction()) || !canShow()) {
                close();
                return;
            }
            if (preview != null || components || leaving) return;
            try {
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (device == null || !address.equalsIgnoreCase(device.getAddress())) return;
                int total = -1;
                if (StandardClient.ACTION_BATTERY_LEVEL_CHANGED.equals(intent.getAction())) {
                    total = intent.getIntExtra(StandardClient.EXTRA_BATTERY_LEVEL, -1);
                } else if (StandardClient.ACTION_HF_IND_VALUE_CHANGED.equals(intent.getAction())
                        && intent.getIntExtra(StandardClient.EXTRA_HF_IND_ID, -1) == 2) {
                    total = intent.getIntExtra(StandardClient.EXTRA_HF_IND_VALUE, -1);
                }
                if (DeviceState.known(total)) card.levels(true, total, -1, -1, -1);
            } catch (SecurityException revoked) {
                Log.d(TAG, "Battery access revoked", revoked);
                close();
            } catch (RuntimeException invalid) {
                Log.w(TAG, "Invalid battery event", invalid);
            }
        }
    };

    private void open() {
        if (current != this || leaving) return;
        if (preview != null) { dismiss(); return; }
        boolean allowed = canShow();
        close();
        if (!allowed) return;
        try {
            app.startActivity(new Intent(app, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Cannot open control screen", unavailable);
            Toast.makeText(card.getContext(), R.string.card_open, Toast.LENGTH_SHORT).show();
        }
    }

    // Only intentional dismissal animates. Locks, detach, revocation and replacement remove immediately.
    private void dismiss() {
        if (current != this || leaving) return;
        if (!glass || !canShow() || !NeoStyle.motion(app, NeoStyle.current(app)) || !card.isAttachedToWindow()) {
            close();
            return;
        }
        leaving = true;
        MAIN.removeCallbacks(timeout);
        MAIN.postDelayed(forceClose, 350);
        card.animate().cancel();
        card.animate().alpha(0f).scaleX(.963f).scaleY(.963f).translationY(card.dp(12))
                .setInterpolator(new DecelerateInterpolator(1.5f)).setDuration(160).withEndAction(forceClose).start();
    }

    private boolean release() {
        if (current != this) return false;
        current = null;
        MAIN.removeCallbacks(timeout);
        MAIN.removeCallbacks(forceClose);
        MAIN.removeCallbacks(checkWindow);
        card.removeOnAttachStateChangeListener(lifetime);
        if (previewDecor != null) previewDecor.removeOnAttachStateChangeListener(lifetime);
        card.animate().cancel();
        if (listening) {
            listening = false;
            try { app.unregisterReceiver(updates); }
            catch (RuntimeException failure) { Log.w(TAG, "Cannot unregister window updates", failure); }
        }
        if (ops != null) {
            try { ops.stopWatchingMode(permission); }
            catch (RuntimeException failure) { Log.w(TAG, "Cannot stop overlay permission listener", failure); }
            ops = null;
        }
        return true;
    }

    private void close() {
        if (release()) removeWindow();
    }

    private void removeWindow() {
        try {
            manager.removeViewImmediate(card);
        } catch (RuntimeException failure) {
            Log.w(TAG, "Immediate window removal failed", failure);
            if (card.getParent() != null) {
                try {
                    card.setVisibility(View.GONE);
                    manager.removeView(card);
                } catch (RuntimeException gone) {
                    Log.w(TAG, "Window unavailable during cleanup", gone);
                }
            }
        }
    }
}
