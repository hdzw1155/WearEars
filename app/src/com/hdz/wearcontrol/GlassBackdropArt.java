package com.hdz.wearcontrol;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Pure static bitmap bakers for the Liquid Glass backdrop engine:
 *   - Multi-orb ambient / 2.4x Dive vertical scroll canvas
 *   - Blown-crystal iridescent bubble sprites (4 palettes)
 *   - Physical 7-wavelength Cauchy prism fan (Polarized) & volumetric god-rays (Azure)
 *   - Pre-blurred Dive refraction strip so vertical scrolling never runs CPU blur on UI thread
 */
final class GlassBackdropArt {
    private static final Shader.TileMode EDGE = Shader.TileMode.CLAMP;

    // 7-wavelength Cauchy spectrum from optical-prism-light.js
    private static final double[] CAUCHY_N = {1.514, 1.518, 1.522, 1.528, 1.533, 1.539, 1.546};
    private static final int[][] CAUCHY_RGB = {
            {255, 118, 92}, {255, 178, 96}, {255, 236, 134}, {118, 244, 186},
            {82, 234, 255}, {96, 162, 255}, {176, 128, 255}
    };

    // 4 blown-crystal bubble palettes (tint, rimA, rimB) from bubbles.js
    static final int[][][] PAL_LIGHT = {
            {{76, 168, 255}, {48, 148, 255}, {130, 232, 240}},
            {{56, 206, 214}, {28, 186, 198}, {164, 244, 238}},
            {{138, 152, 255}, {112, 128, 248}, {192, 212, 255}},
            {{248, 184, 146}, {236, 158, 118}, {255, 226, 204}}
    };
    static final int[][][] PAL_DARK = {
            {{52, 158, 255}, {104, 206, 255}, {76, 242, 234}},
            {{32, 216, 212}, {88, 244, 236}, {132, 196, 255}},
            {{134, 118, 255}, {178, 164, 255}, {98, 224, 255}},
            {{74, 186, 255}, {152, 228, 255}, {212, 244, 255}}
    };
    static final int[][][] PAL_AZURE_DARK = {
            {{42, 146, 206}, {96, 196, 238}, {62, 214, 222}},
            {{30, 178, 196}, {82, 224, 234}, {118, 196, 236}},
            {{58, 134, 198}, {122, 194, 238}, {88, 218, 232}},
            {{86, 182, 224}, {162, 228, 248}, {196, 242, 255}}
    };

    private GlassBackdropArt() {}

    /** Multi-orb ambient backdrop + 2.4x super-long Dive scroll canvas. */
    static void renderBaseBackdrop(Canvas c, Paint p, float w, float h, int material, boolean dark, boolean dive) {
        p.setAlpha(255);
        p.setStyle(Paint.Style.FILL);
        if (dive) {
            p.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{
                            0xFFF6FCFF, 0xFFEDF7FE, 0xFFE0F2FC,
                            0xFFA8D7F2, 0xFF3E89B8, 0xFF143D63,
                            0xFF051526, 0xFF020914, 0xFF000103
                    },
                    new float[]{0f, 0.22f, 0.40f, 0.48f, 0.54f, 0.60f, 0.70f, 0.84f, 1f}, EDGE));
            c.drawRect(0, 0, w, h, p);
            drawGlow(c, p, w * 0.22f, h * 0.12f, w * 0.86f, 0x5256C2FA);
            drawGlow(c, p, w * 0.82f, h * 0.24f, w * 0.78f, 0x456CE8E0);
            drawGlow(c, p, w * 0.50f, h * 0.52f, w * 0.82f, 0x452480C0);
            drawGlow(c, p, w * 0.46f, h * 0.76f, w * 0.72f, 0x240C4A80);
        } else if (material == AppPrefs.GLASS_MAT_AZURE) {
            if (!dark) {
                p.setShader(new LinearGradient(0, 0, 0, h,
                        new int[]{0xFFF4FBFF, 0xFFE6F4FC, 0xFFD4EAF8}, new float[]{0f, 0.45f, 1f}, EDGE));
                c.drawRect(0, 0, w, h, p);
                drawGlow(c, p, w * 0.18f, h * 0.22f, w * 0.64f, 0x6B54C2F8);
                drawGlow(c, p, w * 0.82f, h * 0.24f, w * 0.56f, 0x6668E8E0);
                drawGlow(c, p, w * 0.78f, h * 0.78f, w * 0.56f, 0x57FFCEA2);
            } else {
                p.setShader(new LinearGradient(0, 0, 0, h,
                        new int[]{0xFF041220, 0xFF020812, 0xFF01040A, 0xFF000103},
                        new float[]{0f, 0.24f, 0.62f, 1f}, EDGE));
                c.drawRect(0, 0, w, h, p);
                drawGlow(c, p, w * 0.48f, -h * 0.04f, w * 0.64f, 0x452698D4);
                drawGlow(c, p, w * 0.24f, h * 0.28f, w * 0.46f, 0x29125C94);
            }
        } else if (!dark) {
            p.setShader(new LinearGradient(0, 0, w, h,
                    new int[]{0xFFF6FAFF, 0xFFECF3FC, 0xFFE1ECFA}, new float[]{0f, 0.54f, 1f}, EDGE));
            c.drawRect(0, 0, w, h, p);
            drawGlow(c, p, w * 0.16f, h * 0.22f, w * 0.68f, 0x7356BCFF);
            drawGlow(c, p, w * 0.84f, h * 0.78f, w * 0.62f, 0x6EFFC496);
            drawGlow(c, p, w * 0.78f, h * 0.18f, w * 0.56f, 0x6370E8DE);
        } else {
            p.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{0xFF070A12, 0xFF05070C, 0xFF030509}, new float[]{0f, 0.55f, 1f}, EDGE));
            c.drawRect(0, 0, w, h, p);
            drawGlow(c, p, w * 0.18f, h * 0.24f, w * 0.66f, 0x6E1C76FF);
            drawGlow(c, p, w * 0.84f, h * 0.78f, w * 0.60f, 0x5E12C8C2);
            drawGlow(c, p, w * 0.78f, h * 0.18f, w * 0.54f, 0x4F6A5AF8);
        }
        p.setShader(null);
    }

    private static void drawGlow(Canvas c, Paint p, float cx, float cy, float r, int color) {
        p.setShader(new RadialGradient(cx, cy, Math.max(1f, r), color, color & 0x00FFFFFF, EDGE));
        c.drawCircle(cx, cy, r, p);
    }

    /** Blown-crystal iridescent sphere sprite. */
    static void renderBubbleSprite(Canvas c, int size, int[][] pal, boolean darkSprite) {
        float half = size * 0.5f;
        float r = half - 2f;
        int tr = pal[0][0], tg = pal[0][1], tb = pal[0][2];
        int ar = pal[1][0], ag = pal[1][1], ab = pal[1][2];
        int br = pal[2][0], bg = pal[2][1], bb = pal[2][2];

        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
        c.save();
        c.translate(half, half);

        int[] bodyColors = !darkSprite ? new int[]{
                Color.argb(122, 255, 255, 255),
                Color.argb(14, tr, tg, tb),
                Color.argb(54, tr, tg, tb),
                Color.argb(115, ar, ag, ab),
                Color.argb(14, ar, ag, ab)
        } : new int[]{
                Color.argb(26, 255, 255, 255),
                Color.argb(10, tr, tg, tb),
                Color.argb(52, tr, tg, tb),
                Color.argb(124, ar, ag, ab),
                Color.argb(12, ar, ag, ab)
        };
        bp.setStyle(Paint.Style.FILL);
        bp.setShader(new RadialGradient(-r * 0.28f, -r * 0.32f, r, bodyColors,
                new float[]{0f, 0.56f, 0.83f, 0.95f, 1f}, EDGE));
        c.drawCircle(0, 0, r, bp);

        bp.setStyle(Paint.Style.STROKE);
        bp.setStrokeWidth(Math.max(1.3f, r * 0.042f));
        bp.setShader(new LinearGradient(-r, -r, r, r, new int[]{
                Color.argb(darkSprite ? 158 : 220, 255, 255, 255),
                Color.argb(darkSprite ? 148 : 150, ar, ag, ab),
                Color.argb(darkSprite ? 118 : 128, br, bg, bb),
                Color.argb(darkSprite ? 148 : 200, 225, 248, 255)
        }, new float[]{0f, 0.32f, 0.68f, 1f}, EDGE));
        c.drawCircle(0, 0, r - bp.getStrokeWidth() * 0.5f, bp);

        bp.setShader(null);
        bp.setStyle(Paint.Style.FILL);
        bp.setColor(Color.argb(darkSprite ? 138 : 220, 255, 255, 255));
        c.save();
        c.translate(-r * 0.36f, -r * 0.36f);
        c.rotate(-45f);
        c.drawOval(-r * 0.20f, -r * 0.075f, r * 0.20f, r * 0.075f, bp);
        c.restore();

        bp.setColor(Color.argb(darkSprite ? 162 : 220, 240, 252, 255));
        c.drawCircle(-r * 0.16f, -r * 0.56f, Math.max(1.2f, r * 0.040f), bp);

        bp.setStyle(Paint.Style.STROKE);
        bp.setStrokeCap(Paint.Cap.ROUND);
        bp.setStrokeWidth(Math.max(1.1f, r * 0.032f));
        bp.setColor(darkSprite ? Color.argb(98, br, bg, bb) : Color.argb(175, 255, 255, 255));
        float arcR = r * 0.80f;
        c.drawArc(-arcR, -arcR, arcR, arcR, 25f, 52f, false, bp);

        c.restore();
    }

    /** Physical 7-wavelength Cauchy dispersion fan for Polarized. */
    static void renderCauchyPrism(Canvas c, Path rayPath, float w, float h, boolean dark, boolean watch) {
        float entryX = w * (watch ? 0.28f : 0.22f);
        float entryY = h * (watch ? 0.42f : 0.26f);
        double incAngle = 0.88;
        float incDx = (float) Math.cos(incAngle), incDy = (float) Math.sin(incAngle);
        float incNx = -incDy, incNy = incDx;
        float srcX = entryX - incDx * (w * 0.72f);
        float srcY = entryY - incDy * (w * 0.72f);
        float incHalf = dark ? w * 0.078f : w * 0.046f;
        int incA = dark ? 52 : 66;

        Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
        lp.setStyle(Paint.Style.FILL);
        if (dark) lp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));

        float ex = entryX + incDx * 14f, ey = entryY + incDy * 14f;
        lp.setShader(new LinearGradient(srcX, srcY, ex, ey, new int[]{
                Color.argb(incA, 255, 248, 224),
                Color.argb((int) (incA * 0.82f), 255, 242, 208),
                0x00FFF4D6
        }, new float[]{0f, 0.82f, 1f}, EDGE));
        drawQuad(c, rayPath, srcX + incNx * incHalf, srcY + incNy * incHalf,
                srcX - incNx * incHalf, srcY - incNy * incHalf,
                ex - incNx * incHalf * 0.92f, ey - incNy * incHalf * 0.92f,
                ex + incNx * incHalf * 0.92f, ey + incNy * incHalf * 0.92f, lp);

        double theta1 = 0.74, apexA = 0.96;
        double baseDev = prismDev(theta1, CAUCHY_N[3], apexA);
        float fanLen = (float) Math.hypot(w, h) * 0.88f;
        float wNear = dark ? w * 0.048f : w * 0.034f;
        float wFar = dark ? w * 0.150f : w * 0.130f;
        float bandA = dark ? 0.115f : 0.105f;

        for (int i = 0; i < CAUCHY_N.length; i++) {
            double dev = prismDev(theta1, CAUCHY_N[i], apexA);
            double rayAng = incAngle + 0.14 + (dev - baseDev) * 6.4;
            float rdx = (float) Math.cos(rayAng), rdy = (float) Math.sin(rayAng);
            float rnx = -rdy, rny = rdx;
            float endX = entryX + rdx * fanLen, endY = entryY + rdy * fanLen;
            int cr = CAUCHY_RGB[i][0], cg = CAUCHY_RGB[i][1], cb = CAUCHY_RGB[i][2];
            lp.setShader(new LinearGradient(entryX, entryY, endX, endY, new int[]{
                    Color.argb(0, cr, cg, cb),
                    Color.argb((int) (255 * bandA * 1.05f), cr, cg, cb),
                    Color.argb((int) (255 * bandA * 0.54f), cr, cg, cb),
                    Color.argb(0, cr, cg, cb)
            }, new float[]{0f, 0.08f, 0.55f, 1f}, EDGE));
            drawQuad(c, rayPath, entryX + rnx * wNear, entryY + rny * wNear,
                    entryX - rnx * wNear, entryY - rny * wNear,
                    endX - rnx * wFar, endY - rny * wFar,
                    endX + rnx * wFar, endY + rny * wFar, lp);
        }

        float glintR = w * (dark ? 0.17f : 0.11f);
        lp.setShader(new RadialGradient(entryX, entryY, Math.max(1f, glintR), new int[]{
                Color.argb(dark ? 82 : 86, 255, 252, 240),
                Color.argb(dark ? 32 : 28, 176, 236, 255),
                0x00FFFFFF
        }, new float[]{0f, 0.45f, 1f}, EDGE));
        c.drawCircle(entryX, entryY, glintR, lp);
    }

    private static double prismDev(double theta1, double n, double apexA) {
        double r1 = Math.asin(Math.max(-0.99, Math.min(0.99, Math.sin(theta1) / n)));
        double r2 = apexA - r1;
        double theta2 = Math.asin(Math.max(-0.99, Math.min(0.99, n * Math.sin(r2))));
        return theta1 + theta2 - apexA;
    }

    /** Volumetric shallow/abyssal ocean god-rays for Azure. */
    static void renderOceanGodRays(Canvas c, Path rayPath, float w, float h, boolean dark) {
        float[][] specs = dark ? new float[][]{
                {0.28f, 0.14f, 0.065f, 0.24f, 0.68f, 0.24f, 164, 232, 255},
                {0.52f, 0.43f, 0.10f, 0.36f, 0.86f, 0.30f, 188, 242, 255},
                {0.72f, 0.80f, 0.05f, 0.19f, 0.54f, 0.16f, 132, 214, 248}
        } : new float[][]{
                {0.18f, 0.44f, 0.13f, 0.38f, 0.78f, 0.24f, 255, 252, 234},
                {0.48f, 0.72f, 0.17f, 0.46f, 0.86f, 0.28f, 255, 254, 242},
                {0.76f, 0.96f, 0.11f, 0.33f, 0.68f, 0.20f, 220, 250, 255}
        };
        Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
        lp.setStyle(Paint.Style.FILL);
        lp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        for (float[] s : specs) {
            float x0 = w * s[0], x1 = w * s[1], wt = w * s[2], wb = w * s[3], len = h * s[4];
            float alpha = s[5];
            int r = (int) s[6], g = (int) s[7], b = (int) s[8];
            for (int layer = 0; layer < 2; layer++) {
                float ws = layer == 0 ? 1.0f : 0.48f;
                float peak = alpha * (layer == 0 ? 0.55f : 0.72f);
                lp.setShader(new LinearGradient(x0, -10f, x1, len, new int[]{
                        Color.argb((int) (255 * peak), r, g, b),
                        Color.argb((int) (255 * peak * 0.52f), r, g, b),
                        Color.argb((int) (255 * peak * 0.14f), r, g, b),
                        Color.argb(0, r, g, b)
                }, new float[]{0f, 0.36f, 0.76f, 1f}, EDGE));
                drawQuad(c, rayPath, x0 - wt * 0.5f * ws, -12f, x0 + wt * 0.5f * ws, -12f,
                        x1 + wb * 0.5f * ws, len, x1 - wb * 0.5f * ws, len, lp);
            }
        }
    }

    private static void drawQuad(Canvas c, Path rayPath, float x0, float y0, float x1, float y1,
                                 float x2, float y2, float x3, float y3, Paint paint) {
        rayPath.rewind();
        rayPath.moveTo(x0, y0);
        rayPath.lineTo(x1, y1);
        rayPath.lineTo(x2, y2);
        rayPath.lineTo(x3, y3);
        rayPath.close();
        c.drawPath(rayPath, paint);
    }

    /** Pre-bake a low-res blurred copy of a static backdrop so scroll never runs CPU blur. */
    static Bitmap bakeBlurredStrip(Bitmap src, int outW, int outH, GlassMotion.BoxBlur blur) {
        if (src == null || src.isRecycled() || outW < 4 || outH < 4) return null;
        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        c.drawBitmap(src, null, new RectF(0f, 0f, outW, outH), paint);
        int[] px = new int[outW * outH];
        int[] tmp = new int[outW * outH];
        out.getPixels(px, 0, outW, 0, 0, outW, outH);
        blur.apply(px, tmp, outW, outH);
        out.setPixels(px, 0, outW, 0, 0, outW, outH);
        out.prepareToDraw();
        return out;
    }
}
