package com.hdz.wearcontrol;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/** Wallpaper-independent floor and optics inside the existing glass rim and lens. */
final class ConnectionGlass {
    private static final Shader.TileMode EDGE = Shader.TileMode.CLAMP;
    final Shader ground;
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path strands;
    private final boolean snow;
    private final float density;

    ConnectionGlass(RectF f, int material, boolean dark, float density) {
        this.density = density;
        snow = material == GlassOptions.AZURE;
        float w = f.width(), h = f.height(), x = f.left, y = f.top;
        ground = new LinearGradient(x, y, x + .37f*w, f.bottom,
                dark ? (snow ? 0xff073053 : 0xff111d33) : (snow ? 0xffc5ecff : 0xfff6fbff),
                dark ? 0xff050b16 : 0xffdbeafb, EDGE);
        if (material == GlassOptions.WAVE) {
            strands = new Path();
            for (int row = 0; row < 3; row++) {
                float lift = (row == 0 ? .41f : row == 1 ? -.33f : .23f)*h;
                for (int fiber = -3; fiber <= 3; fiber++) {
                    float offset = fiber*h*.014f;
                    strands.moveTo(x, y+.36f*h+offset);
                    strands.cubicTo(x+.31f*w, y+.42f*h+lift+offset,
                            x+.72f*w, y+.47f*h-lift-offset, f.right, y+.37f*h+offset);
                }
            }
            light.setStyle(Paint.Style.STROKE);
            light.setStrokeWidth(.72f*density);
            light.setShader(new LinearGradient(x,y,f.right,y,
                    new int[]{0x104978ed,0x7042bff8,0x592bdbc8,0x56846af8,0x253bdeff},null,EDGE));
        } else {
            strands = null;
            if (material == GlassOptions.POLAR) {
                light.setShader(new LinearGradient(x+.36f*w,y+.22f*h,x+.66f*w,y+.63f*h,
                        new int[]{0x00ffffff,0x52ffffff,0x00ffffff,0x3f70daff,0x00ffffff,
                                0x36ff6492,0x30ff9949,0x30ffde60,0x3936dfaa,0x4751d3ff,0x39506cff,
                                0x3fa262ff,0x00ba87ff},
                        new float[]{0,.082f,.09f,.115f,.124f,.24f,.33f,.41f,.51f,.61f,.72f,.86f,1},EDGE));
            } else {
                int tint = snow ? (dark ? 0x7043cdef : 0xe8ffffff) : (dark ? 0x574584bc : 0xf0ffffff);
                light.setShader(new RadialGradient(x+.72f*w,y-.06f*h,w*.67f,tint,tint & 0xffffff,EDGE));
            }
        }
    }

    void draw(Canvas canvas, RectF frame) {
        if (strands != null) canvas.drawPath(strands,light);
        else canvas.drawRect(frame,light);
        if (!snow) return;
        Shader glow = light.getShader();
        light.setShader(null);
        light.setColor(0x88eeffff);
        for (int i = 0; i < 42; i++) {
            canvas.drawCircle(frame.left + frame.width()*((i*37+11)%101)/101f,
                    frame.top + frame.height()*((i*17+i*i)%97)/97f, density*(.42f+.18f*(i%4)),light);
        }
        light.setColor(0xffffffff);
        light.setShader(glow);
    }
}
