package com.hdz.wearcontrol;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

/** The actual five user gains, on the log-frequency axis used by LocalEqCurve. */
final class GlassEqGraph extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final int[] gains = new int[LocalEqCurve.BANDS];
    private final float[] positions = new float[LocalEqCurve.BANDS];
    private final float d;
    private final int ink, guide, card;
    private LinearGradient fill;

    GlassEqGraph(Context context, int style) {
        super(context);
        d = getResources().getDisplayMetrics().density;
        ink = NeoStyle.accentColor(style);
        guide = NeoStyle.volumeTrack(style);
        card = NeoStyle.cardColor(style);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void update(LocalEqualizer eq) {
        boolean changed = false;
        for (int i=0; i<gains.length; i++) {
            int value = eq.gain(i);
            if (gains[i] != value) {
                gains[i] = value;
                changed = true;
            }
        }
        if (changed) invalidate();
    }

    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) {
        double first = LocalEqCurve.centerHz(0), last = LocalEqCurve.centerHz(gains.length-1);
        for (int i = 0; i < positions.length; i++) {
            positions[i] = d*7 + (w-d*14)*(float)(Math.log(LocalEqCurve.centerHz(i)/first)/Math.log(last/first));
        }
        if (h>0) fill = new LinearGradient(0,0,0,h,(ink & 0x00FFFFFF)|0x70000000,ink & 0x00FFFFFF,
                Shader.TileMode.CLAMP);
    }

    private float y(int i) {
        return getHeight()*.5f - (getHeight()*.5f - d*8) * gains[i] / LocalEqCurve.RANGE_DB;
    }

    @Override protected void onDraw(Canvas c) {
        int h=getHeight(), w=getWidth();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(d);
        p.setColor(guide);
        c.drawLine(0,h*.5f,w,h*.5f,p);
        path.rewind();
        for (int i=0; i<gains.length; i++) {
            float x=positions[i];
            c.drawLine(x,d*5,x,h-d*5,p);
            if (i==0) path.moveTo(x,y(i)); else path.lineTo(x,y(i));
        }
        p.setColor(ink);
        p.setStrokeWidth(2*d);
        p.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(path,p);
        path.lineTo(w-d*7,h);
        path.lineTo(d*7,h);
        path.close();
        p.setStyle(Paint.Style.FILL);
        p.setShader(fill);
        c.drawPath(path,p);
        p.setShader(null);
        for (int i=0; i<gains.length; i++) {
            p.setColor(ink);
            c.drawCircle(positions[i],y(i),4.5f*d,p);
            p.setColor(card);
            c.drawCircle(positions[i],y(i),2.5f*d,p);
        }
    }
}
