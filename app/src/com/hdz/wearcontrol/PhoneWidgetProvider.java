package com.hdz.wearcontrol;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

public final class PhoneWidgetProvider extends AppWidgetProvider {
    private static final String WATCH = "com.hdz.wearcontrol.widget.WATCH";
    private static final String BUDS = "com.hdz.wearcontrol.widget.BUDS";
    private static final String MODE = "com.hdz.wearcontrol.widget.MODE";
    private static final int FLAGS = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;

    @Override public void onUpdate(Context ctx, AppWidgetManager manager, int[] ids) {
        if (!DeviceForm.isPhone(ctx) || ids == null || ids.length == 0) return;
        PhoneWidgetStore.installed(true);
        PendingResult result = goAsync();
        WidgetBroadcast.run(result == null ? null : result::finish, done -> PhoneWidgetStore.refresh(ctx, done));
    }

    @Override public void onDisabled(Context ctx) {
        PhoneWidgetStore.installed(false);
        if (DeviceForm.isPhone(ctx)) PeerBatterySync.widgetsDisabled();
    }

    private static Intent home(Context ctx) {
        return new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    private static PendingIntent click(Context ctx, String action, String address) {
        Intent intent = new Intent(ctx, PhoneWidgetProvider.class).setAction(action)
                .setIdentifier(address).putExtra("address", address);
        return PendingIntent.getBroadcast(ctx, 0, intent, FLAGS);
    }

    private static String description(Context ctx, String label, int level, boolean charging, int action) {
        String value = level < 0 ? ctx.getString(R.string.widget_unknown) : level + "%";
        if (charging && level >= 0) value += " " + ctx.getString(R.string.tile_charging);
        return ctx.getString(R.string.widget_level, label, value, ctx.getString(action));
    }

    static RemoteViews views(Context ctx, PhoneWidgetStore.Snapshot s) {
        RemoteViews views = new RemoteViews(ctx.getPackageName(), R.layout.widget_wearears_2x2);
        views.setImageViewBitmap(R.id.widget_panel, PhoneWidgetPainter.paint(ctx, s));
        PhoneWidgetLogic d = s.display;
        PendingIntent open = PendingIntent.getActivity(ctx, 0, home(ctx), FLAGS);
        views.setOnClickPendingIntent(R.id.widget_watch, s.granted ? click(ctx, WATCH, "") : open);
        views.setOnClickPendingIntent(R.id.widget_buds, s.usable ? click(ctx, BUDS, s.address) : open);
        views.setOnClickPendingIntent(R.id.widget_mode, s.usable && (d.pending || d.next >= 0 || s.canRefreshMode())
                ? click(ctx, MODE, s.address) : open);
        views.setOnClickPendingIntent(R.id.widget_fourth, open);
        String setup = ctx.getString(R.string.widget_required);
        views.setContentDescription(R.id.widget_watch, s.granted ? description(ctx, ctx.getString(R.string.widget_watch),
                s.watch.level, s.watch.charging, R.string.widget_refresh) : setup);
        views.setContentDescription(R.id.widget_buds, s.granted ? description(ctx, s.budsLabel, d.buds,
                d.budsCharging, s.usable ? R.string.widget_refresh : R.string.tile_open) : setup);
        views.setContentDescription(R.id.widget_mode, s.granted ?
                ctx.getString(R.string.widget_mode, s.modeLabel, s.hint) : setup);
        views.setContentDescription(R.id.widget_fourth, description(ctx, ctx.getString(s.fourthLabel),
                d.fourth, d.fourthCharging, R.string.tile_open));
        return views;
    }

    @Override public void onReceive(Context ctx, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (action == null) return;
        if (!WATCH.equals(action) && !BUDS.equals(action) && !MODE.equals(action)) {
            super.onReceive(ctx, intent);
            return;
        }
        if (!PhoneWidgetStore.active(ctx)) return;
        Context app = ctx.getApplicationContext();
        PhoneWidgetStore.Snapshot s = new PhoneWidgetStore.Snapshot(app);
        boolean watch = WATCH.equals(action);
        if (!s.granted || !watch && (!s.usable || !s.address.equals(intent.getStringExtra("address")))) {
            PhoneWidgetStore.changed(app);
            ctx.startActivity(home(ctx));
            return;
        }
        if ((!watch && s.display.pending) || !PhoneWidgetStore.acceptTap(app, watch)) return;
        int mode = MODE.equals(action) ? s.display.next : -1;
        if (MODE.equals(action) && mode < 0 && !s.canRefreshMode()) {
            ctx.startActivity(home(ctx));
            return;
        }
        PendingResult result = goAsync();
        WidgetBroadcast.run(result == null ? null : result::finish, finish -> {
            Runnable done = () -> PhoneWidgetStore.refresh(app, finish);
            if (watch) PeerBatterySync.open(app, done);
            else {
                ControlHub.get(app).performFromWidget(mode, s.address, done);
                if (mode >= 0 && PhoneWidgetStore.updatePending()) PhoneWidgetStore.refresh(app, null);
            }
        });
    }
}
