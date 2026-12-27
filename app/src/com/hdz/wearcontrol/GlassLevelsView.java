package com.hdz.wearcontrol;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/**
 * 1:1 battery capsules matching HTML previews:
 *   - Phone (Image 1 / wearears-shell.css): 3 wide low-profile pebble capsules (84dp tall, R=30dp),
 *     centered short slim 44dp x 3.5dp crystal bar, lightning bolt next to percentage (64% ⚡)
 *   - Watch (手表端核心UI.html): 2+1 mirrored horizontal-bar cards (86% | %92, full-width 充电盒 ⚡ %64)
 */
public final class GlassLevelsView extends View {
    private final int[] values = {-1, -1, -1};
    private final String[] labels = new String[3], numbers = new String[3];
    private final GlassSurface[] cards = new GlassSurface[3];
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d, sp;
    private final int style;
    private final boolean watch;
    private final GlassMeter meter;
    private final float barHeight;
    private final float[] fillWidths = new float[3];
    private boolean layoutSingle, laidOut;
    private boolean single, ready;
    private int flags;

    private final float[] lblSize = new float[3], lblX = new float[3], lblBase = new float[3];
    private final float[] boltX = new float[3], boltY = new float[3], boltSz = new float[3];
    private final GlassMotion.NumberLayout[] numLayout = {
            new GlassMotion.NumberLayout(), new GlassMotion.NumberLayout(), new GlassMotion.NumberLayout()
    };
    private final float[] numBase = new float[3];
    private final float[] barLeft = new float[3], barY = new float[3], barWidth = new float[3];

    public GlassLevelsView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        style = NeoStyle.current(ctx);
        d = getResources().getDisplayMetrics().density;
        sp = getResources().getDisplayMetrics().scaledDensity;
        watch = DeviceForm.isWatch(ctx, AppPrefs.hostFormOverride(ctx));
        barHeight = (watch ? 5f : 3.5f) * d;
        meter = new GlassMeter(style, d, barHeight);
        for (int i = 0; i < cards.length; i++) {
            cards[i] = new GlassSurface(ctx, style, GlassSurface.CARD_BATT);
            cards[i].attachHost(this, 0f, 0f);
        }
        p.setStrokeCap(Paint.Cap.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void levels(boolean total, int l, int r, int box, int charge) {
        l = known(l);
        r = total ? -1 : known(r);
        box = total ? -1 : known(box);
        charge = charge < 0 ? 0 : charge & (total ? 1 : 7);
        if (ready && total == single && l == values[0] && r == values[1]
                && box == values[2] && flags == charge) return;
        if (single != total || !ready) requestLayout();
        ready = true;
        single = total;
        values[0] = l; values[1] = r; values[2] = box;
        flags = charge;
        Context ctx = getContext();
        labels[0] = ctx.getString(single ? R.string.label_total : R.string.label_left);
        labels[1] = ctx.getString(R.string.label_right);
        labels[2] = ctx.getString(R.string.label_case);
        StringBuilder spoken = new StringBuilder();
        for (int i = 0; i < count(); i++) {
            if (i > 0) spoken.append(", ");
            numbers[i] = GlassBatteryFormat.format(values[i], watch, single, i);
            spoken.append(labels[i]).append(' ').append(values[i] < 0
                    ? ctx.getString(R.string.glass_unavailable) : values[i] + "%");
            if (charging(i)) spoken.append(' ').append(ctx.getString(R.string.glass_charging));
        }
        setContentDescription(spoken);
        if (laidOut && layoutSingle == single) computeMetrics();
        invalidate();
    }

    private int count() { return single ? 1 : 3; }
    private boolean charging(int i) { return (flags & (1 << i)) != 0; }
    private static int known(int v) { return DeviceState.known(v) ? v : -1; }

    @Override protected void onMeasure(int width, int height) {
        int w = resolveSize(Math.round(d * 298), width);
        float diameter = getResources().getConfiguration().screenWidthDp;
        float pairHeight = Math.max(108, Math.min(130, 0.62f * diameter));
        // Phone 3 capsules are sleek low-profile pebbles (82dp tall with R=30dp!)
        float h = single ? (watch ? 62 : 70) : (watch ? pairHeight : 82);
        float scale = Math.max(1f, Math.min(1.25f, sp / d));
        setMeasuredDimension(w, resolveSize(Math.round(h * d * scale), height));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (!changed && laidOut && single == layoutSingle) return;
        laidOut = true;
        layoutSingle = single;
        int w = r - l, h = b - t, gap = Math.round((watch ? 7 : 10) * d);
        if (single) {
            cards[0].setBounds(0, 0, w, h);
        } else if (watch) {
            int top = Math.round((h - gap) * 0.58f), half = (w - gap) / 2;
            cards[0].setBounds(0, 0, half, top);
            cards[1].setBounds(w - half, 0, w, top);
            cards[2].setBounds(0, top + gap, w, h);
        } else {
            for (int i = 0; i < 3; i++) {
                cards[i].setBounds(i * (w + gap) / 3, 0, (i + 1) * (w + gap) / 3 - gap, h);
            }
        }
        computeMetrics();
    }

    private void computeMetrics() {
        if (!ready) return;
        for (int i = 0; i < count(); i++) {
            Rect b = cards[i].getBounds();
            if (b.isEmpty()) continue;
            boolean wide = single || (watch && i == 2);
            boolean right = watch && i == 1;
            boolean phonePebble = !watch && !single;
            float pad = Math.min(b.width() * 0.16f, (wide ? (watch ? 13 : 20) : (watch ? 10 : 10)) * d);
            float left = b.left + pad, end = b.right - pad, width = Math.max(1f, end - left);
            float y = b.top + b.height() * (wide ? 0.36f : phonePebble ? 0.25f : 0.23f);
            float mid = b.exactCenterX();
            float anchor = (wide || (watch && !right)) ? left : (right ? end : mid);

            p.setTypeface(Typeface.DEFAULT);
            float bSz = Math.min(4.6f * d, width * 0.085f);
            // On Phone pebbles, bolt sits next to the percentage (64% ⚡) just like Image 1!
            boolean boltOnLabel = charging(i) && !phonePebble;
            float gap = boltOnLabel ? bSz * 2.4f : 0f;
            float maxLabel = (wide ? width * 0.52f : width) - gap;
            float tSize = Math.min((watch ? 11.5f : 11.5f) * sp, b.height() * 0.28f);
            p.setTextSize(tSize);
            float measured = p.measureText(labels[i]);
            if (measured > maxLabel && measured > 0f) {
                tSize *= maxLabel / measured;
                p.setTextSize(tSize);
                measured = p.measureText(labels[i]);
            }
            lblSize[i] = tSize;
            lblX[i] = (wide || (watch && !right)) ? anchor : (right ? anchor - measured : anchor - (measured + gap) * 0.5f);
            lblBase[i] = y - (p.ascent() + p.descent()) * 0.5f;

            // Number layout
            String s = numbers[i];
            GlassMotion.NumberLayout nl = numLayout[i];
            nl.parse(s);
            float nSize = Math.min((watch ? (wide && !single ? 18f : 21.5f) : 21f) * sp, b.height() * 0.39f);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(nSize);
            float digits = p.measureText(s, nl.from, nl.to);
            float unit = values[i] < 0 ? 0f : p.measureText("%") * 0.56f + 1.2f * d;
            float numBoltGap = (charging(i) && phonePebble) ? bSz * 2.0f : 0f;
            float align = (wide || right) ? 1f : (phonePebble ? 0.5f : 0f);
            float numX = phonePebble ? (mid - numBoltGap * 0.5f) : (wide ? end : anchor);
            nl.position(numX, (wide ? width * 0.46f : width) - numBoltGap, align, nSize, digits, unit, d);
            p.setTextSize(nl.size);
            float ny = wide ? y : b.top + b.height() * (phonePebble ? 0.55f : 0.55f);
            numBase[i] = ny - (p.ascent() + p.descent()) * 0.5f;

            if (boltOnLabel) {
                boltX[i] = right ? lblX[i] - gap * 0.5f : lblX[i] + measured + gap * 0.5f;
                boltY[i] = y;
            } else {
                // Phone pebble: bolt right next to '%' (64% ⚡)
                float rightEdge = nl.unitSize > 0f ? (nl.unitX + unit * 0.85f) : (nl.digitsX + digits);
                boltX[i] = rightEdge + bSz * 1.15f;
                boltY[i] = ny;
            }
            boltSz[i] = bSz;

            if (phonePebble) {
                // Exact Image 1 short centered 44dp progress bar
                float bw = Math.min(width, 44f * d);
                barWidth[i] = bw;
                barLeft[i] = mid - bw * 0.5f;
                barY[i] = b.bottom - 12.5f * d;
            } else {
                barWidth[i] = width;
                barLeft[i] = left;
                barY[i] = b.bottom - (watch ? Math.min(11f * d, b.height() * 0.17f) : 13f * d);
            }
            fillWidths[i] = values[i] < 0 ? 0f : barWidth[i] * values[i] / 100f;
        }
    }

    @Override protected void onDraw(Canvas c) {
        if (!ready) return;
        for (int i = 0; i < count(); i++) {
            cards[i].draw(c);
            Rect b = cards[i].getBounds();
            if (b.isEmpty()) continue;

            p.setStyle(Paint.Style.FILL);
            p.setTextAlign(Paint.Align.LEFT);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(NeoStyle.textDim(style));
            p.setTextSize(lblSize[i]);
            c.drawText(labels[i], lblX[i], lblBase[i], p);

            GlassMotion.NumberLayout nl = numLayout[i];
            String s = numbers[i];
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(nl.size);
            p.setColor(NeoStyle.textPrimary(style));
            c.drawText(s, nl.from, nl.to, nl.digitsX, numBase[i], p);
            if (nl.unitSize > 0f) {
                p.setTextSize(nl.unitSize);
                p.setColor(NeoStyle.textDim(style));
                c.drawText("%", nl.unitX, numBase[i], p);
            }

            if (charging(i)) {
                bolt(c, boltX[i], boltY[i], boltSz[i], NeoStyle.accentColor(style), p);
            }

            meter.draw(c, barLeft[i], barY[i], barWidth[i], barHeight, fillWidths[i]);
        }
    }

    static int levelColor(int style, int value, boolean charging) {
        return NeoStyle.volumeFill(style);
    }

    static void ring(Canvas c, float x, float y, float r, int style, int tint, float value, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(r * 0.135f);
        p.setColor(NeoStyle.volumeTrack(style));
        c.drawCircle(x, y, r, p);
        if (value > 0) {
            p.setColor(tint);
            c.drawArc(x - r, y - r, x + r, y + r, -90, value * 3.6f, false, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    static void bolt(Canvas c, float x, float y, float size, int tint, Paint p) {
        Paint.Style oldStyle = p.getStyle();
        Paint.Cap oldCap = p.getStrokeCap();
        int oldColor = p.getColor();
        float oldWidth = p.getStrokeWidth();
        p.setStyle(Paint.Style.STROKE);
        p.setColor(tint);
        p.setStrokeWidth(size * 0.36f);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x + 0.2f * size, y - size, x - 0.58f * size, y, p);
        c.drawLine(x - 0.58f * size, y, x + 0.46f * size, y, p);
        c.drawLine(x + 0.46f * size, y, x - 0.25f * size, y + size, p);
        p.setStyle(oldStyle);
        p.setStrokeCap(oldCap);
        p.setStrokeWidth(oldWidth);
        p.setColor(oldColor);
    }
}
