package com.hdz.wearcontrol;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;

/**
 * Pure Apple visionOS / Control-Center luminous crystal horizontal progress bar
 * (exact 1:1 port of .w7-hbar-track / .w7-hbar-fill in wearears-watch.css).
 */
final class GlassMeter {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int style;
    private final float d;
    private final Shader fillShader;
    private final Matrix matrix = new Matrix();

    GlassMeter(int style, float density, float height) {
        this.style = style;
        this.d = density;
        boolean dark = StyleChoice.night(style);
        fillShader = StyleChoice.solid(style) ? null : new LinearGradient(0f, 0f, 1f, 0f,
                dark ? 0x78FFFFFF : 0x5718263E, dark ? 0xE8FFFFFF : 0xA818263E,
                Shader.TileMode.CLAMP);
    }

    void draw(Canvas c, float left, float y, float width, float height, float amount) {
        float end = Math.min(width, amount);
        if (width <= 0) return;
        c.save();
        c.translate(left, y);
        float r = height * 0.5f;

        // Sleek recessed crystal track (no heavy border box!)
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(StyleChoice.solid(style)
                ? NeoStyle.volumeTrack(style)
                : NeoStyle.light(style) ? 0x1C0F1C34 : 0x24FFFFFF);
        c.drawRoundRect(0f, -r, width, r, r, r, paint);

        if (end > 0.5f) {
            float drawEnd = Math.max(height, end);
            boolean dark = StyleChoice.night(style);
            if (!StyleChoice.solid(style)) {
                if (dark) {
                    // Subtle luminous outer crystal glow in Dark (matches box-shadow: 0 0 8px rgba(255,255,255,0.30))
                    paint.setColor(0x28FFFFFF);
                    c.drawRoundRect(-0.5f * d, -r - 1.2f * d, drawEnd + 0.5f * d, r + 1.2f * d,
                            r + 1.2f * d, r + 1.2f * d, paint);
                }
                matrix.setScale(drawEnd, 1f);
                fillShader.setLocalMatrix(matrix);
                paint.setShader(fillShader);
                paint.setColor(0xFFFFFFFF);
                c.drawRoundRect(0f, -r, drawEnd, r, r, r, paint);
                paint.setShader(null);
            } else {
                paint.setColor(NeoStyle.volumeFill(style));
                c.drawRoundRect(0f, -r, drawEnd, r, r, r, paint);
            }
        }
        c.restore();
    }
}
