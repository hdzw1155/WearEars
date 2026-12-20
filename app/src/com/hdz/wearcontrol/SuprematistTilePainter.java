package com.hdz.wearcontrol;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

import java.io.ByteArrayOutputStream;

/** The square artwork and the native touch rows share these design coordinates. */
final class SuprematistTilePainter {
    static final int SIZE = 450;
    static final int COLOR_POSTER_BG = 0xFFF4F3EE;
    static final int INK = 0xFF111317;
    static final int MUTED = 0xFF49505D;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int TRACK = 0xFFEAE8DF;
    private static final int BLUE = 0xFF0D4FB8;
    private static final int RED = 0xFFDF1B22;
    private static final int YELLOW = 0xFFF6C100;

    static final int BATTERY_LEFT = 42, BATTERY_TOP = 120, BATTERY_BOTTOM = 272;
    static final int MODE_TOP = 276, MODE_BOTTOM = 373, MODE_LEFT = 66, MODE_WIDTH = 106;
    static final int OPEN_TOP = 374, OPEN_BOTTOM = 436;
    static final int STATUS_TOP = 81;
    static final int[] MODES = {Controls.MODE_ANC, Controls.MODE_TRANS, Controls.MODE_OFF};
    static final int[] MODE_LABELS = {R.string.tile_mode_anc, R.string.tile_mode_trans, R.string.tile_mode_off};
    static final int[] SELECTED_LABELS = {R.string.tile_mode_anc_selected, R.string.tile_mode_trans_selected,
            R.string.tile_mode_off_selected};

    private static final int[] ICONS = {R.drawable.ic_anc, R.drawable.ic_trans, R.drawable.ic_off};
    private static final int[] BATTERY_LABELS = {R.string.label_left_short, R.string.label_right_short, R.string.label_case_short};
    private static final int[] COLORS = {RED, BLUE, YELLOW};

    private final Canvas canvas;
    private final Context context;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();

    private SuprematistTilePainter(Canvas canvas, Context context) {
        this.canvas = canvas;
        this.context = context;
    }

    static byte[] png(Context context, TileSnapshot snapshot) {
        Bitmap bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        try {
            new SuprematistTilePainter(new Canvas(bitmap), context).draw(snapshot);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes);
            return bytes.toByteArray();
        } finally {
            bitmap.recycle();
        }
    }

    static boolean modeEnabled(TileSnapshot snapshot, int index) {
        return snapshot.connection == LinkState.CONNECTED && snapshot.hasCapability(Controls.CAP_NOISE)
                && Controls.allowsNoise(snapshot.caps, MODES[index]);
    }

    private void draw(TileSnapshot s) {
        canvas.drawColor(COLOR_POSTER_BG);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD_ITALIC));
        paint.setTextSize(36);
        float wordWidth = paint.measureText("WearEars");
        float start = (SIZE - 29 - wordWidth) / 2;
        slanted(start, 45, 24, 25, 7);
        fill(RED);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(INK);
        canvas.drawText("WearEars", start + 29, 72, paint);

        panel(BATTERY_LEFT, BATTERY_TOP, SIZE - BATTERY_LEFT, BATTERY_BOTTOM);
        text(context.getString(R.string.battery_title), 58, 138, 20, INK, Paint.Align.LEFT);
        icon(R.drawable.ic_refresh, 367, 128, 20, MUTED);
        if (s.isSingleBattery()) {
            batteryRow(context.getString(R.string.label_total), 0, s.singleBatteryLevel(),
                    s.charging(TileSnapshot.FLAG_CHARGE_LEFT), 183, 41, true);
        } else {
            batteryRow(context.getString(BATTERY_LABELS[0]), 0, s.battL, s.charging(TileSnapshot.FLAG_CHARGE_LEFT), 154, 32, false);
            batteryRow(context.getString(BATTERY_LABELS[1]), 1, s.battR, s.charging(TileSnapshot.FLAG_CHARGE_RIGHT), 191, 32, false);
            batteryRow(context.getString(BATTERY_LABELS[2]), 2, s.battC, s.charging(TileSnapshot.FLAG_CHARGE_CASE), 228, 32, false);
        }

        panel(MODE_LEFT - 5, MODE_TOP + 2, SIZE - MODE_LEFT + 5, MODE_BOTTOM - 5);
        text(context.getString(R.string.tile_supreme_noise), MODE_LEFT + 13, 296, 20, INK, Paint.Align.LEFT);
        for (int i = 0; i < MODES.length; i++) {
            int x = MODE_LEFT + i * MODE_WIDTH + 4;
            boolean enabled = modeEnabled(s, i);
            boolean active = enabled && MODES[i] == s.mode;
            slanted(x, 312, MODE_WIDTH - 8, 45, 11);
            fill(!enabled ? 0xFFDBDAD5 : active ? BLUE : MUTED);
            int ink = enabled ? WHITE : MUTED;
            icon(ICONS[i], x + 17, 324, 19, ink);
            text(context.getString(MODE_LABELS[i]), x + 61, 335, 20, ink, Paint.Align.CENTER);
        }

        slanted(144, 383, 162, 37, 10);
        fill(BLUE);
        text(context.getString(R.string.tile_open), 217, 401, 21, WHITE, Paint.Align.CENTER);
        paint.setColor(WHITE);
        paint.setStrokeWidth(2.6f);
        canvas.drawLine(269, 406, 278, 397, paint);
        canvas.drawLine(271, 397, 278, 397, paint);
        canvas.drawLine(278, 397, 278, 404, paint);
    }

    private void batteryRow(String label, int index, int percent, boolean charging, int y, int h, boolean single) {
        int color = COLORS[index];
        int badgeWidth = single ? 78 : 43;
        int left = 58, skew = 8;
        slanted(left, y, badgeWidth, h, skew);
        fill(color);
        text(label, left + badgeWidth / 2f, y + h / 2f, single ? 20 : 22,
                index == 2 ? INK : WHITE, Paint.Align.CENTER);
        float slash = left + badgeWidth + 1;
        paint.setStrokeWidth(1.6f);
        paint.setColor(INK);
        canvas.drawLine(slash, y + h - 1, slash + skew, y + 1, paint);

        float bar = slash + 13;
        float width = 287 - bar;
        slanted(bar, y + 2, width, h - 4, skew);
        fill(TRACK);
        float span = width - skew;
        if (TileSnapshot.batteryKnown(percent) && percent > 0) {
            slanted(bar, y + 2, skew + span * percent / 100f, h - 4, skew);
            fill(color);
        }
        slanted(bar, y + 2, width, h - 4, skew);
        outline(MUTED, 1.3f);
        paint.setStrokeWidth(1.3f);
        for (int i = 1; i < 6; i++) {
            float x = bar + span * i / 6f;
            canvas.drawLine(x, y + h - 2, x + skew, y + 2, paint);
        }
        if (charging) icon(R.drawable.ic_bolt, 291, y + (h - 21) / 2, 21, INK);
        boolean known = TileSnapshot.batteryKnown(percent);
        text(known ? percent + "%" : "--", 391, y + h / 2f, single ? 31 : 25,
                !known ? MUTED : percent <= 20 && !charging ? RED : INK, Paint.Align.RIGHT);
    }

    private void panel(int left, int top, int right, int bottom) {
        paint.setColor(WHITE);
        canvas.drawRoundRect(left, top, right, bottom, 3, 3, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(INK);
        paint.setStrokeWidth(1.8f);
        canvas.drawRoundRect(left, top, right, bottom, 3, 3, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void slanted(float x, float y, float width, float height, float skew) {
        shape.rewind();
        shape.moveTo(x + skew, y);
        shape.lineTo(x + width, y);
        shape.lineTo(x + width - skew, y + height);
        shape.lineTo(x, y + height);
        shape.close();
    }

    private void fill(int color) {
        paint.setColor(color);
        canvas.drawPath(shape, paint);
    }

    private void outline(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        canvas.drawPath(shape, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void text(String value, float x, float centerY, float size, int color, Paint.Align align) {
        paint.setColor(color);
        paint.setTextAlign(align);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(size);
        canvas.drawText(value, x, centerY - (paint.ascent() + paint.descent()) / 2f, paint);
    }

    private void icon(int resource, int x, int y, int size, int color) {
        Drawable drawable = context.getDrawable(resource).mutate();
        drawable.setTint(color);
        drawable.setBounds(x, y, x + size, y + size);
        drawable.draw(canvas);
    }
}
