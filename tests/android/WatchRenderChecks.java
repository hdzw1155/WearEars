package com.hdz.wearcontrol;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Installed only on the disposable emulator by watch_smoke.py. */
public final class WatchRenderChecks extends Instrumentation {
    private final StringBuilder report = new StringBuilder();
    private String scenario;
    private int checks;

    @Override public void onCreate(Bundle arguments) {
        scenario = arguments.getString("scenario");
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Context app = getTargetContext();
            check(DeviceForm.isWatch(app), "watch auto-detection");
            AppPrefs.setLang(app, "fresh".equals(scenario) ? "en" : "zh");
            AppPrefs.setUiStyle(app, AppPrefs.STYLE_GLASS);
            AppPrefs.setGlassAppearance(app, GlassOptions.NIGHT);
            AppPrefs.setGlassMaterial(app, GlassOptions.LENS);
            AppPrefs.setGlassOpaque(app, false);
            AppPrefs.acceptDisclaimer(app);
            if ("tiles".equals(scenario)) tiles(AppLocale.forLanguage(app, "zh"));
            else home(app, "fresh".equals(scenario));
            result.putString("report", report + "PASS " + scenario + " " + checks);
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("failure", report + Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }

    private static boolean contains(byte[] message, byte[] png) {
        for (int i = 0; i <= message.length - png.length; i++) {
            if (message[i] == png[0] && Arrays.equals(message, i, i + png.length, png, 0, png.length)) return true;
        }
        return false;
    }

    private void tiles(Context ctx) throws Exception {
        String[] names = {"polar", "wave", "azure", "lens"};
        String[] variants = {"light", "dark", "solid-light", "solid-dark", "single", "pending"};
        Set<Integer> pixels = new HashSet<>();
        int[] buffer = new int[450 * 450];
        int maxPayload = 0;
        Bitmap scratch = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(scratch);
        for (int v = 0; v < variants.length; v++) {
            boolean single = v == 4, pending = v == 5;
            int style = StyleChoice.glass(v != 0 && v != 2, v == 2 || v == 3);
            TileSnapshot s = TileSnapshot.forResources(single ? -1 : 97, single ? -1 : 83, single ? -1 : 64,
                    single ? 100 : -1, single ? 1 : 4, Controls.MODE_ANC,
                    Controls.CAP_NOISE | (single ? Controls.CAP_BATTERY_SINGLE : Controls.CAP_BATTERY),
                    pending ? Controls.MODE_TRANS : -1, pending ? System.currentTimeMillis() + 5000 : 0,
                    LinkState.CONNECTED);
            report.append(variants[v]);
            for (int m = 0; m < names.length; m++) {
                String name = "tile-" + names[m] + "-" + variants[v] + ".png";
                byte[] png = GlassTilePainter.png(ctx, s, style, m);
                Bitmap image = BitmapFactory.decodeByteArray(png, 0, png.length);
                check(image != null && image.getWidth() == 450 && image.getHeight() == 450, name);
                image.getPixels(buffer, 0, 450, 0, 0, 450, 450);
                check(pixels.add(Arrays.hashCode(buffer)), "duplicate pixels " + name);
                image.recycle();
                String key = TileRenderSpec.version(s, style, "zh", m);
                byte[] payload = TileRenderSpec.resources(ctx, key).toProto().toByteArray();
                check(contains(payload, png), "resource cache mismatch " + name);
                if (pending) check(contains(payload, GlassTilePainter.png(ctx, s.withoutPending(), style, m)),
                        "pending resource lacks fallback");
                maxPayload = Math.max(maxPayload, payload.length);
                try (FileOutputStream stream = new FileOutputStream(new File(ctx.getExternalFilesDir(null), name))) {
                    stream.write(png);
                }
                report.append(' ').append(png.length);
                if (v >= 4) continue;
                for (int kind = GlassSurface.PAGE; kind <= GlassSurface.CONTROL_DECK; kind++) {
                    GlassSurface surface = new GlassSurface(style, kind, 1.9f, m, true);
                    for (int size : new int[]{0, 1, 64, 1, 0, 64}) {
                        surface.setBounds(0, 0, size, size);
                        surface.draw(canvas);
                        Outline outline = new Outline();
                        surface.getOutline(outline);
                        boolean padded = kind != GlassSurface.PAGE && kind != GlassSurface.BAR;
                        boolean empty = size == 0 || (size == 1 && padded);
                        check(outline.isEmpty() == empty && (empty || outline.getRadius() >= 0),
                                "invalid outline " + kind + " at " + size);
                    }
                }
            }
            report.append('\n');
        }
        report.append("max serialized bytes ").append(maxPayload).append('\n');
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    private void settle() {
        waitForIdleSync();
        SystemClock.sleep(600);
        waitForIdleSync();
    }

    private void inspect(TextView pill, int level, boolean charging) {
        settle();
        runOnMainSync(() -> {
            check(pill.isAttachedToWindow() && pill.hasWindowFocus(), "home is not focused");
            check(pill.getVisibility() == (level < 0 ? View.GONE : View.VISIBLE), "visibility " + level);
            if (level < 0) return;
            String text = pill.getText().toString();
            check(text.equals(pill.getContext().getString(R.string.glass_phone_level, level)), text);
            check((pill.getCompoundDrawablesRelative()[2] != null) == charging, "charging bolt");
            int width = pill.getWidth() - pill.getCompoundPaddingLeft() - pill.getCompoundPaddingRight();
            check(pill.getPaint().measureText(text) <= width + 1 && pill.getLineCount() == 1, "label clipped");
            report.append(text).append(charging ? " + " : " ").append(pill.getWidth()).append("px\n");
        });
    }

    private void home(Context app, boolean fresh) throws Exception {
        check(app.getResources().getConfiguration().fontScale >= 1.29f, "large type");
        SharedPreferences p = app.getSharedPreferences("peer_battery", 0);
        p.edit().clear().commit();
        if (fresh) PeerBatterySync.receive(app, new PeerBatteryPacket(PeerBatteryPacket.PHONE, 82, true, -1, -1, -1));
        Activity home = startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle();
        TextView pill = (TextView) field(field(home, "glass"), "phonePill");
        inspect(pill, fresh ? 82 : -1, fresh);
        PeerBatterySync.receive(app, new PeerBatteryPacket(PeerBatteryPacket.PHONE, 100, true, -1, -1, -1));
        inspect(pill, 100, true);
        Activity settings = startActivitySync(SettingsActivity.intent(home).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle();
        check(!settings.isFinishing() && settings.hasWindowFocus(), "settings");
        PeerBatterySync.receive(app, new PeerBatteryPacket(PeerBatteryPacket.PHONE, 38, false, -1, -1, -1));
        waitForIdleSync();
        check(pill.getText().toString().contains("100%"), "paused view received update");
        runOnMainSync(settings::finish);
        inspect(pill, 38, false);
        p.edit().putLong("time", System.currentTimeMillis() - PeerBatteryPacket.MAX_AGE_MS + 400).apply();
        inspect(pill, -1, false);
        PeerBatterySync.receive(app, new PeerBatteryPacket(PeerBatteryPacket.PHONE, 0, false, -1, -1, -1));
        inspect(pill, 0, false);
        PeerBatterySync.receive(app, new PeerBatteryPacket(PeerBatteryPacket.PHONE, -1, false, -1, -1, -1));
        inspect(pill, -1, false);
        PeerBatterySync.MeshSender sender = new PeerBatterySync.MeshSender();
        int[] attempts = {0};
        sender.send(app, data -> { attempts[0]++; return false; });
        sender.send(app, data -> { attempts[0]++; return true; });
        sender.send(app, data -> { attempts[0]++; return true; });
        check(attempts[0] == 2, "full queue retries once");
        if (fresh) {
            Activity sheet = startActivitySync(SettingsActivity.intent(home).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle();
            int[] buttons = {R.id.glass_polar, R.id.glass_wave, R.id.glass_azure, R.id.glass_lens};
            for (int m = 0; m < buttons.length; m++) {
                Activity old = sheet;
                GlassBackdropView scene = (GlassBackdropView) field(old, "glassBackdrop");
                check(scene != null && scene.isAttachedToWindow(), "live settings backdrop");
                ActivityMonitor monitor = addMonitor(SettingsActivity.class.getName(), null, false);
                int button = buttons[m];
                runOnMainSync(() -> {
                    scene.hostAdded();
                    scene.hostAdded();
                    old.findViewById(button).performClick();
                });
                sheet = waitForMonitorWithTimeout(monitor, 5000);
                check(sheet != null && sheet != old, "settings recreation " + m);
                waitForIdleSync();
                check(AppPrefs.glassMaterial(app) == m, "selection " + m);
                check(!scene.isAttachedToWindow() && field(scene, "bindingObserver") == null
                        && field(scene, "baseBmp") == null && field(scene, "blurBmp") == null
                        && field(scene, "raysBmp") == null && !(boolean) field(scene, "posted"),
                        "retired scene " + m);
            }
            runOnMainSync(sheet::finish);
            inspect(pill, -1, false);
        }
        runOnMainSync(home::finish);
        settle();
        check(!pill.isAttachedToWindow(), "detach");
        WatchPhoneBattery observer = (WatchPhoneBattery) field(field(home, "glass"), "phoneMonitor");
        check(!(boolean) field(observer, "observing") && (long) field(observer, "armedAt") == -1, "observer released");
        Context unavailable = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public int checkSelfPermission(String permission) { throw new SecurityException("revoked"); }
        };
        Context off = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public Object getSystemService(String name) {
                if (Context.BLUETOOTH_SERVICE.equals(name)) throw new IllegalStateException("adapter off");
                return super.getSystemService(name);
            }
        };
        int[] completed = {0};
        runOnMainSync(() -> {
            PeerBatterySync.open(unavailable, () -> completed[0]++);
            PeerBatterySync.open(off, () -> completed[0]++);
            PeerBatterySync.open(off, () -> completed[0]++);
            PeerBatterySync.pause();
        });
        check(completed[0] == 3, "radio failure must complete once per window and permit reopening");
    }
}
