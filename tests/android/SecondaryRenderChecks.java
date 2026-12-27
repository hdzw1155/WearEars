package com.hdz.wearcontrol;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.function.BooleanSupplier;
import java.util.zip.CRC32;

/** Separate instrumentation APK, no hooks in the production app. Only run on disposable emulators. */
public final class SecondaryRenderChecks extends Instrumentation {
    private String scenario;
    private boolean round;
    private Context app;
    private int checks;
    private String step;
    private final StringBuilder notes = new StringBuilder();
    private final HashSet<Long> previews = new HashSet<>();

    @Override public void onCreate(Bundle arguments) {
        scenario = arguments.getString("scenario");
        round = "round".equals(arguments.getString("form"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            app = getTargetContext();
            check(DeviceForm.isWatch(app) == round && app.getResources().getConfiguration().fontScale >= 1.29f, "form");
            AppPrefs.acceptDisclaimer(app);
            AppPrefs.setConnectionCard(app, false);
            AppPrefs.setLang(app, "night".equals(scenario) ? "en" : "zh");
            AppPrefs.setUiStyle(app, StyleChoice.GLASS);
            if ("lifecycle".equals(scenario)) {
                shade();
                pages(GlassOptions.LENS, round ? GlassOptions.NIGHT : GlassOptions.DIVE, false, false, true);
                settingsPause();
                pages(GlassOptions.AZURE, GlassOptions.DAY, true, false, false);
            } else if ("legacy".equals(scenario)) {
                for (int style : new int[]{StyleChoice.SUPREME, StyleChoice.MINIMAL, StyleChoice.CLASSIC, StyleChoice.LIQUID}) {
                    AppPrefs.setUiStyle(app, style);
                    step = "legacy " + style;
                    for (Class<?> type : screens()) {
                        Activity a = launch(type);
                        check(field(a, "glassBackdrop") == null, "legacy backdrop");
                        leave(a);
                    }
                }
            } else {
                int appearance = "day".equals(scenario) ? GlassOptions.DAY : GlassOptions.NIGHT;
                for (int material = 0; material < 4; material++) {
                    pages(material, appearance, false, (material + appearance) % 2 == 0, false);
                }
                check(previews.size() == 4, "four distinct previews");
            }
            result.putString("report", notes + "PASS " + scenario + " " + checks);
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("failure", step + " " + notes + Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private static Class<?>[] screens() {
        return new Class<?>[]{LocalEqActivity.class, SpatialLabActivity.class, DeveloperSettingsActivity.class};
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(step + " " + what);
        checks++;
    }

    private static Object field(Object owner, String name) {
        try {
            Class<?> type = owner instanceof Class ? (Class<?>) owner : owner.getClass();
            Field f = type.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(owner instanceof Class ? null : owner);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(name, e);
        }
    }

    private void ui(Runnable action) {
        Throwable[] failure = {null};
        runOnMainSync(() -> {
            try { action.run(); }
            catch (Throwable error) { failure[0] = error; }
        });
        if (failure[0] != null) throw new AssertionError(step, failure[0]);
    }

    private void await(BooleanSupplier ready, String message) {
        long until = SystemClock.uptimeMillis() + 6000;
        boolean[] ok = {false};
        do {
            ui(() -> ok[0] = ready.getAsBoolean());
            if (ok[0]) break;
            SystemClock.sleep(40);
        } while (SystemClock.uptimeMillis() < until);
        check(ok[0], message);
    }

    private Activity launch(Class<?> type) {
        Activity a = startActivitySync(new Intent(app, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await(a::hasWindowFocus, type.getSimpleName() + " focus");
        return a;
    }

    private void released(GlassBackdropView scene) {
        if (scene == null) return;
        ui(() -> check(!scene.isAttachedToWindow() && !(boolean)field(scene, "posted")
                && field(scene, "baseBmp") == null && field(scene, "blurBmp") == null
                && field(scene, "raysBmp") == null && field(scene, "bindingObserver") == null, "scene retained"));
    }

    private void leave(Activity a) {
        GlassBackdropView scene = (GlassBackdropView)field(a, "glassBackdrop");
        View decor = a.getWindow().getDecorView();
        ui(a::finish);
        await(() -> a.isDestroyed() && !decor.isAttachedToWindow(), "destroy");
        released(scene);
    }

    private Activity replace(Activity a, int orientation) {
        GlassBackdropView old = (GlassBackdropView)field(a, "glassBackdrop");
        ActivityMonitor monitor = addMonitor(a.getClass().getName(), null, false);
        ui(() -> {
            if (round) a.recreate();
            else a.setRequestedOrientation(orientation);
        });
        Activity next = waitForMonitorWithTimeout(monitor, 6000);
        removeMonitor(monitor);
        check(next != null && next != a, "recreate");
        await(next::hasWindowFocus, "focus after rotation");
        await(() -> a.isDestroyed() && !old.isAttachedToWindow(), "old decor");
        released(old);
        if (!round) check(next.getResources().getConfiguration().orientation ==
                (orientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE ? Configuration.ORIENTATION_LANDSCAPE
                        : Configuration.ORIENTATION_PORTRAIT), "orientation");
        return next;
    }

    private void pages(int material, int appearance, boolean solid, boolean still, boolean stress) {
        AppPrefs.setGlassMaterial(app, material);
        AppPrefs.setGlassAppearance(app, appearance);
        AppPrefs.setGlassOpaque(app, solid);
        AppPrefs.setGlassStill(app, still);
        for (Class<?> type : screens()) {
            step = scenario + "/" + material + "/" + type.getSimpleName();
            Activity a = launch(type);
            scene(a, material, solid, still);
            if (a instanceof SpatialLabActivity) dial((SpatialLabActivity)a, stress);
            if (stress) {
                a = replace(a, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
                scene(a, material, false, false);
                if (!round) {
                    a = replace(a, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
                    scene(a, material, false, false);
                }
            }
            if (a instanceof DeveloperSettingsActivity) popup(a, material, still || solid, stress);
            else leave(a);
        }
    }

    private void scene(Activity a, int material, boolean solid, boolean still) {
        GlassBackdropView b = (GlassBackdropView)field(a, "glassBackdrop");
        if (solid) { check(b == null, "solid"); return; }
        check(b != null && (int)field(b, "material") == material && b.isAnimated() != still, "material or motion");
        View panel = a instanceof LocalEqActivity ? (View)((View)field(a, "graph")).getParent()
                : a.findViewById(a instanceof SpatialLabActivity ? R.id.spatial_scene_card : R.id.mesh_card);
        await(() -> b.owns(panel) && field(b, "baseBmp") != null && field(b, "blurBmp") != null, "refraction");
        ui(() -> {
            check((boolean)field(b, "posted") != still, "active");
            b.onScreenStateChanged(View.SCREEN_STATE_OFF);
            check(!(boolean)field(b, "posted"), "screen off");
            b.onScreenStateChanged(View.SCREEN_STATE_ON);
            a.onWindowFocusChanged(false);
            check(!(boolean)field(b, "posted"), "focus lost");
            a.onWindowFocusChanged(true);
            check((boolean)field(b, "posted") != still, "resume");
            AppScrollView scroll = (AppScrollView)field(b, "scrollRef");
            scroll.scrollTo(0, 60);
            check(scroll.getScrollY() > 0, "linked scroll");
            scroll.scrollTo(0, 0);
        });
    }

    private void dial(SpatialLabActivity a, boolean stress) {
        check(field(field(a, "tracker"), "manager") ==
                app.getApplicationContext().getSystemService(android.hardware.SensorManager.class),
                "dynamic sensor receiver must not retain Activity");
        SpatialLabDialView dial = a.findViewById(R.id.spatial_dial);
        View play = a.findViewById(R.id.spatial_btn_play);
        GlassBackdropView scene = (GlassBackdropView)field(a, "glassBackdrop");
        if (stress) {
            ui(play::performClick);
            await(() -> field(a, "playback") != null && field(field(a, "playback"), "track") != null, "AudioTrack");
            ui(() -> check(!(boolean)field(scene, "posted"), "playback animation"));
        }
        ui(() -> {
            long now = SystemClock.uptimeMillis();
            for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP}) {
                MotionEvent event = MotionEvent.obtain(now, now, action, dial.getWidth() * .8f, dial.getHeight() * .5f, 0);
                try { check(dial.onTouchEvent(event), "drag"); }
                finally { event.recycle(); }
            }
            check(dial.getAzimuthDeg() == 90f, "drag azimuth");
            int key = KeyEvent.KEYCODE_NAVIGATE_NEXT;
            check(a.onKeyDown(key, new KeyEvent(KeyEvent.ACTION_DOWN, key)) && dial.getAzimuthDeg() == 105f, "crown");
        });
        if (stress) {
            Object session = field(a, "playback");
            SystemClock.sleep(650);
            ui(() -> {
                check(session == field(a, "playback") && !(boolean)field(scene, "posted"), "track continuity");
                AudioTrack track = (AudioTrack)field(session, "track");
                check(track.getPlayState() == AudioTrack.PLAYSTATE_PLAYING, "playing");
                notes.append("AudioTrack underruns=").append(track.getUnderrunCount()).append(' ');
                play.performClick();
                play.performClick();
                check(!(boolean)field(scene, "posted"), "restart fade");
            });
            await(() -> field(a, "playback") != session && field(a, "playback") != null
                    && field(field(a, "playback"), "track") != null, "restarted");
            ui(play::performClick);
            await(() -> field(a, "playback") == null && (boolean)field(scene, "posted"), "fade and resume");
        }
    }

    private Object current() { return field(ConnectionPopup.class, "current"); }

    private Object show(Activity a, boolean overlay) {
        ui(() -> {
            AppPrefs.setConnectionCard(app, overlay);
            ConnectionPopup.preview(a);
            Object first = current();
            ConnectionPopup.preview(a);
            check(first != null && first == current(), "one popup");
        });
        Object popup = current();
        View card = (View)field(popup, "card");
        await(() -> card.isAttachedToWindow() && card.getWidth() > 0 && card.getAlpha() >= .999f, "popup attach");
        check((boolean)field(popup, "listening") && overlay == (boolean)field(popup, "overlay")
                && overlay == (field(popup, "ops") != null), "window ownership");
        return popup;
    }

    private void gone(Object popup) {
        await(() -> current() != popup && !((View)field(popup, "card")).isAttachedToWindow(), "popup detach");
        Handler main = (Handler)field(ConnectionPopup.class, "MAIN");
        check(!(boolean)field(popup, "listening") && field(popup, "ops") == null
                && !main.hasCallbacks((Runnable)field(popup, "timeout"))
                && !main.hasCallbacks((Runnable)field(popup, "forceClose")), "receiver, permission watcher, timeout");
    }

    private void capture(View card, int material) {
        Bitmap image = Bitmap.createBitmap(card.getWidth(), card.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            ui(() -> card.draw(new Canvas(image)));
            File file = new File(app.getExternalFilesDir(null), scenario + material + ".png");
            try (FileOutputStream output = new FileOutputStream(file)) {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, output), "encode");
            }
            int[] row = new int[image.getWidth()];
            CRC32 crc = new CRC32();
            for (int y = 0; y < image.getHeight(); y++) {
                image.getPixels(row, 0, row.length, 0, y, row.length, 1);
                for (int color : row) {
                    crc.update(color);
                    crc.update(color >> 8);
                    crc.update(color >> 16);
                }
            }
            previews.add(crc.getValue());
            notes.append(file.getName()).append('=').append(file.length()).append(' ');
        } catch (IOException error) {
            throw new AssertionError(error);
        } finally { image.recycle(); }
    }

    private void popup(Activity a, int material, boolean still, boolean stress) {
        Object popup = show(a, false);
        View card = (View)field(popup, "card");
        if (still) check(card.getScaleX() == 1 && card.getTranslationY() == 0, "still preview");
        capture(card, material);
        Runnable timeout = (Runnable)field(popup, "timeout");
        ui(() -> {
            timeout.run();
            check(still ? current() == null : (boolean)field(popup, "leaving"), "dismiss animation");
        });
        gone(popup);
        Object second = show(a, false);
        ui(() -> {
            timeout.run();
            check(current() == second, "old timer");
            ((BroadcastReceiver)field(second, "updates")).onReceive(app, new Intent(Intent.ACTION_SCREEN_OFF));
            check(current() == null, "lock");
        });
        gone(second);
        if (stress) {
            Object overlay = show(a, true);
            ui(() -> ConnectionPopup.closePreview(a));
            gone(overlay);
        }
        Object last = show(a, false);
        leave(a);
        gone(last);
        ui(() -> {
            ConnectionPopup.preview(a);
            check(current() == null, "destroyed host");
        });
    }

    private void settingsPause() {
        step = "settings pause";
        Activity settings = launch(SettingsActivity.class);
        Object overlay = show(settings, true);
        ui(() -> {
            ((Runnable)field(overlay, "timeout")).run();
            ConnectionPopup.preview(settings);
            check(current() != null && current() != overlay, "replacement while leaving");
        });
        gone(overlay);
        Object replacement = current();
        Activity developer = launch(DeveloperSettingsActivity.class);
        gone(replacement);
        leave(developer);
        await(settings::hasWindowFocus, "return to settings");
        leave(settings);
        AppPrefs.setConnectionCard(app, false);
    }

    private void shade() {
        step = "shade";
        String peer = "00:11:22:33:44:55";
        AppPrefs.setDeviceAddress(app, peer);
        int caps = Controls.CAP_NOISE | Controls.CAP_BATTERY;
        TileStore.selectDevice(app, peer, "Test", caps, 0);
        TileStore.noteQuickSettingsConnection(app, peer, true);
        TileStore.saveBattery(app, 100, 12, 6, 0, true);
        TileStore.saveMode(app, Controls.MODE_ANC);
        QuickTileState.Status up = QuickTileState.Status.CONNECTED;
        check(TileStore.shade(app, up).battery == 12, "dual");
        TileStore.noteQuickSettingsConnection(app, peer, false);
        check(TileStore.shade(app, up).status == QuickTileState.Status.IDLE, "disconnect");
        TileStore.noteQuickSettingsConnection(app, peer, true);
        check(TileStore.shade(app, up).battery < 0 && TileStore.shade(app, up).mode < 0, "stale");
        TileStore.saveBattery(app, 100, -1, -1, -1);
        check(TileStore.shade(app, up).battery == 100, "repeat observation");
        int[] icons = {R.drawable.ic_anc, R.drawable.ic_off, R.drawable.ic_trans};
        int[] labels = {R.string.tile_mode_anc, R.string.btn_off, R.string.btn_trans};
        for (String lang : new String[]{"zh", "en"}) {
            Context ctx = AppLocale.forLanguage(app, lang);
            for (int i = 0; i < labels.length; i++) {
                TileStore.saveMode(app, i);
                QuickTileState state = TileStore.shade(app, up);
                String text = QuickSettingsTileService.subtitle(ctx, state);
                check(text.contains(ctx.getString(labels[i])) && text.contains("100%")
                        && QuickSettingsTileService.icon(state.mode) == icons[i], "localized mode " + lang);
            }
            for (QuickTileState.Status status : QuickTileState.Status.values()) {
                QuickTileState state = new QuickTileState(status, null, 0);
                String text = QuickSettingsTileService.subtitle(ctx, state);
                check(!text.isEmpty() && !text.contains("%") && QuickSettingsTileService.icon(state.mode)
                        == R.drawable.ic_stat_notif, "neutral " + status);
            }
        }
        AppPrefs.setDeviceAddress(app, "11:22:33:44:55:66");
        check(TileStore.shade(app, up).status == QuickTileState.Status.IDLE, "pin mismatch");
        TileStore.selectDevice(app, AppPrefs.deviceAddress(app), "Other", Controls.CAP_BATTERY_SINGLE, 0);
        TileStore.noteQuickSettingsConnection(app, AppPrefs.deviceAddress(app), true);
        check(TileStore.shade(app, up).mode < 0 && TileStore.shade(app, up).battery < 0, "switch");
        TileStore.saveBatterySingle(app, 0);
        check(TileStore.shade(app, up).battery == 0, "empty single");
        app.getSharedPreferences(AppPrefs.STORE, Context.MODE_PRIVATE).edit().putString("qs_tile_seen", "bad").apply();
        check(TileStore.shade(app, up).battery == -1, "malformed mask");
        TileStore.saveBatterySingle(app, 0);
        check(TileStore.shade(app, up).battery == 0, "repair");
        TileStore.noteQuickSettingsConnection(app, null, false);
        AppPrefs.setDeviceAddress(app, "");
    }
}
