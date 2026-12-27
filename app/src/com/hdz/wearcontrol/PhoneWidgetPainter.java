package com.hdz.wearcontrol;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;

/** One seamless square at launcher resolution. The XML overlays only the four hit targets. */
final class PhoneWidgetPainter {
    static final int SIZE = 360;
    private static final int WATCH = 0, BUDS = 1, CASE = 2, PHONE = 3;
    private final Bitmap bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
    private final Canvas c = new Canvas(bitmap);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path path = new Path();
    private final boolean dark, solid;
    private final int ink, secondary;

    private PhoneWidgetPainter(Context ctx) {
        boolean night = (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        dark = GlassOptions.dark(AppPrefs.glassAppearance(ctx), false, night);
        solid = AppPrefs.glassOpaque(ctx);
        ink = dark ? 0xfff3f9ff : 0xff112340;
        secondary = solid ? ink : dark ? 0xffaec2df : 0xff536884;
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        background(AppPrefs.glassMaterial(ctx));
    }

    static Bitmap paint(Context ctx, PhoneWidgetStore.Snapshot s) {
        PhoneWidgetPainter a = new PhoneWidgetPainter(ctx);
        PhoneWidgetLogic d = s.display;
        a.ring(99, 76, WATCH, s.granted ? s.watch.level : -1, s.watch.charging, ctx.getString(R.string.widget_watch));
        a.ring(261, 76, BUDS, d.buds, d.budsCharging, s.budsLabel);
        a.mode(s);
        a.ring(261, 242, d.showCase ? CASE : PHONE, d.fourth, d.fourthCharging, ctx.getString(s.fourthLabel));
        return a.bitmap;
    }

    private void brush(int color, float width) {
        p.setShader(null);
        p.setColor(color);
        p.setStyle(width == 0 ? Paint.Style.FILL : Paint.Style.STROKE);
        p.setStrokeWidth(width);
    }

    private void glow(float x, float y, float r, int color) {
        brush(Color.WHITE, 0);
        p.setShader(new RadialGradient(x, y, r, color, color & 0xffffff, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, p);
    }

    private void background(int material) {
        brush(dark ? 0xff0c192e : 0xfff6faff, 0);
        if (!solid) {
            p.setColor(Color.WHITE);
            p.setShader(new LinearGradient(100, 0, 240, 360,
                    dark ? new int[]{0xe110203a, 0xeb081020, 0xf2040a14}
                         : new int[]{0xf6ffffff, 0xe6e6f5ff, 0xf3f7fbff},
                    new float[]{0, .56f, 1}, Shader.TileMode.CLAMP));
        }
        c.drawRoundRect(2, 2, 358, 358, 54, 54, p);
        if (!solid) {
            path.addRoundRect(2, 2, 358, 358, 54, 54, Path.Direction.CW);
            c.save();
            c.clipPath(path);
            glow(63, 24, 217, dark ? 0x4438a8f8 : 0x55ffffff);
            glow(315, 364, 162, dark ? 0x242cbce8 : 0x4452c4f8);
            if (material == GlassOptions.POLAR) {
                brush(Color.WHITE, 0);
                p.setShader(new LinearGradient(95, 95, 248, 248, new int[]{0x00ffffff, 0x2aff86ad,
                        0x22ffae66, 0x21ffe477, 0x2243e1ba, 0x2059e3ff, 0x2b8090fa, 0x239757e8,
                        0x00ffffff}, null, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, SIZE, SIZE, p);
            } else if (material == GlassOptions.WAVE) {
                for (int i = 0; i < 21; i++) {
                    path.rewind();
                    path.moveTo(-4, 190 + i * 2);
                    path.cubicTo(120, 355 - i * 9, 221, 8 + i * 10, 364, 174 - i * 2);
                    brush(i < 10 ? 0x2658d7ff : 0x204e98ff, 1.2f);
                    c.drawPath(path, p);
                }
            } else if (material == GlassOptions.AZURE) {
                glow(248, 65, 180, 0x385ce3ff);
                for (int i = 0; i < 3; i++) {
                    float x = 120 + 83 * i;
                    brush(Color.WHITE, 0);
                    p.setShader(new LinearGradient(x, 0, x + 64, 29,
                            new int[]{0x005edfff, 0x298be5ff, 0x005edfff}, null, Shader.TileMode.CLAMP));
                    c.drawRect(0, 0, SIZE, SIZE, p);
                }
                brush(dark ? 0x47ffffff : 0x55ffffff, 0);
                for (int i = 1; i <= 48; i++) c.drawCircle(i * 137 % SIZE, i * 79 % SIZE, .7f + i % 3 * .4f, p);
            } else {
                for (int i = 0; i < 5; i++) {
                    brush((28 - i * 5) << 24 | 0x81dfff, 1.25f);
                    float edge = 6 + i * 2.8f;
                    c.drawRoundRect(edge, edge, SIZE - edge, SIZE - edge, 54 - edge, 54 - edge, p);
                }
            }
            brush(Color.WHITE, 4);
            p.setShader(new LinearGradient(0, 334, 0, 358, 0x0059ccff, 0x7859ccff, Shader.TileMode.CLAMP));
            c.drawRoundRect(5, 5, 355, 355, 51, 51, p);
            c.restore();
        }
        brush(solid ? secondary : Color.WHITE, solid ? 2 : 2.6f);
        if (!solid) p.setShader(new LinearGradient(0, 0, SIZE, SIZE, new int[]{0xffffffff, 0x49edfcff,
                0x28349cdf, 0xaad0f5ff}, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(2, 2, 358, 358, 54, 54, p);
    }

    private void ring(float x, float y, int icon, int level, boolean charging, String label) {
        brush(dark ? 0x24ffffff : 0x200f2040, 8.3f);
        c.drawCircle(x, y, 48.4f, p);
        if (level > 0) {
            int color = level <= 20 ? 0xffff453a : level <= 45 ? 0xffffa521 : dark ? 0xff30d866 : 0xff28bd5e;
            brush(color, 8.3f);
            c.drawArc(x - 48.4f, y - 48.4f, x + 48.4f, y + 48.4f, -90, level * 3.6f, false, p);
        }
        c.save();
        c.translate(x, y);
        brush(ink, 3);
        if (icon == WATCH) {
            c.drawRoundRect(-9, -9, 9, 9, 5, 5, p);
            c.drawRoundRect(-5, -14, 5, -9, 1, 1, p);
            c.drawRoundRect(-5, 9, 5, 14, 1, 1, p);
        } else if (icon == BUDS) {
            for (int side = -1; side <= 1; side += 2) {
                c.drawCircle(side * 6.8f, -5, 4.6f, p);
                c.drawRoundRect(side * 8 - 1.6f, 0, side * 8 + 1.6f, 11, 1.6f, 1.6f, p);
            }
        } else if (icon == CASE) {
            c.drawRoundRect(-14, -10, 14, 10, 7, 7, p);
            c.drawLine(-13, -2, 13, -2, p);
            c.drawPoint(0, 4, p);
        } else {
            c.drawRoundRect(-9, -15, 9, 15, 4, 4, p);
            c.drawLine(-2, 10, 2, 10, p);
        }
        c.restore();
        labels(x, y, level < 0 ? "—" : level + "%", label, charging && level >= 0);
    }

    private void labels(float x, float y, String title, String subtitle, boolean charging) {
        brush(ink, 0);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(21);
        float width = p.measureText(title);
        if (width > 145) p.setTextSize(21 * 145 / width);
        c.drawText(title, charging ? x - 8 : x, y + 74, p);
        if (charging) {
            c.save();
            c.translate(x + width / 2 + 3, y + 66);
            path.rewind();
            path.moveTo(2, -10);
            path.lineTo(-6, 1);
            path.lineTo(-1, 1);
            path.lineTo(-3, 10);
            path.lineTo(6, -2);
            path.lineTo(1, -2);
            path.close();
            brush(dark ? 0xffffcb48 : 0xffbd7200, 0);
            c.drawPath(path, p);
            c.restore();
        }
        brush(secondary, 0);
        p.setTextSize(16);
        float w = p.measureText(subtitle);
        if (w > 146) p.setTextSize(16 * 146 / w);
        c.drawText(subtitle, x, y + 95, p);
    }

    private void mode(PhoneWidgetStore.Snapshot s) {
        PhoneWidgetLogic d = s.display;
        boolean trans = d.mode == Controls.MODE_TRANS;
        boolean active = trans || d.mode == Controls.MODE_ANC || d.pending;
        c.save();
        c.translate(99, 242);
        if (active && !solid) glow(0, 10, 67, trans ? 0x8014c9c9 : 0x902188ff);
        int top = active ? trans ? 0xff14c9c9 : 0xff40aeff : dark ? 0xff425975 : 0xffe6effb;
        int bottom = active ? trans ? 0xff0284c7 : 0xff0052c7 : dark ? 0xff22324a : 0xffbdd1e5;
        brush(bottom, 0);
        if (!solid) p.setShader(new LinearGradient(-30, -48, 30, 48, top, bottom, Shader.TileMode.CLAMP));
        c.drawCircle(0, 0, 49, p);
        brush(solid ? ink : Color.WHITE, 2);
        if (!solid) p.setShader(new LinearGradient(-27, -45, 27, 45, 0xeaffffff, 0x35a4e7ff, Shader.TileMode.CLAMP));
        c.drawCircle(0, 0, 49, p);
        brush(active ? Color.WHITE : ink, 3.6f);
        if (d.pending) {
            brush(Color.WHITE, 0);
            for (int i = -1; i < 2; i++) c.drawCircle(12 * i, 0, 3.8f, p);
        } else if (!s.granted) {
            c.drawRoundRect(-11, -2, 11, 14, 4, 4, p);
            c.drawArc(-7, -15, 7, 1, 180, 180, false, p);
            c.drawLine(0, 4, 0, 7, p);
        } else if (trans) {
            c.drawCircle(0, 0, 3.5f, p);
            c.drawArc(-10, -10, 10, 10, -46, 92, false, p);
            c.drawArc(-10, -10, 10, 10, 134, 92, false, p);
        } else if (d.mode == Controls.MODE_OFF) {
            c.drawCircle(0, 0, 14, p);
            c.drawLine(-10, -10, 10, 10, p);
        } else {
            for (int i = -2; i <= 2; i++) {
                float h = i == 0 ? 12 : Math.abs(i) == 1 ? 6.5f : .3f;
                c.drawLine(7 * i, -h, 7 * i, h, p);
            }
        }
        c.restore();
        labels(99, 242, s.modeLabel, s.hint, false);
    }
}
