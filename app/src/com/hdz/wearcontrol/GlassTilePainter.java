package com.hdz.wearcontrol;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import java.io.ByteArrayOutputStream;

/** Glass tile on the same square canvas as Supreme. The status line is a native Wear element. */
final class GlassTilePainter {
    static final int STATUS_TOP = 54, BATTERY_TOP = 92, BATTERY_BOTTOM = 226;
    static final int MODE_TOP = 228, MODE_BOTTOM = 336, MODE_WIDTH = 112;
    static final int OPEN_TOP = 336, OPEN_BOTTOM = 436;
    private static final int SIZE = SuprematistTilePainter.SIZE;
    private static final int[] ICONS = {R.drawable.ic_anc,R.drawable.ic_trans,R.drawable.ic_off};
    private static final int[] LABELS = {R.string.label_left,R.string.label_right,R.string.label_case};
    private final Canvas c;
    private final Context ctx;
    private static final Shader.TileMode EDGE = Shader.TileMode.CLAMP;
    private final int style, ink, muted, material;
    private final boolean dark;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    static byte[] png(Context ctx, TileSnapshot s, int style) {
        return png(ctx, s, style, AppPrefs.glassMaterial(ctx));
    }

    static byte[] png(Context ctx, TileSnapshot s, int style, int material) {
        Bitmap b = Bitmap.createBitmap(SIZE,SIZE,Bitmap.Config.ARGB_8888);
        try {
            new GlassTilePainter(new Canvas(b), ctx, style, material).draw(s);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (!b.compress(Bitmap.CompressFormat.PNG, 100, bytes)) {
                throw new IllegalStateException("Glass tile PNG encoding failed");
            }
            return bytes.toByteArray();
        } finally {
            b.recycle();
        }
    }

    private GlassTilePainter(Canvas c, Context ctx, int style, int material) {
        this.material = GlassOptions.material(material);
        dark = StyleChoice.night(style);
        this.c = c;
        this.ctx = ctx;
        this.style = style;
        ink = NeoStyle.textPrimary(style);
        muted = NeoStyle.textDim(style);
        p.setTextAlign(Paint.Align.CENTER);
    }

    private void draw(TileSnapshot s) {
        background();
        text("WearEars",SIZE/2,39,28,ink,true,205);
        panel(GlassSurface.HERO,42,BATTERY_TOP,SIZE-42,BATTERY_BOTTOM);
        if (s.isSingleBattery()) {
            int value = s.singleBatteryLevel();
            badge(139,value,s.charging(TileSnapshot.FLAG_CHARGE_LEFT));
            boolean noise = s.hasCapability(Controls.CAP_NOISE);
            text(ctx.getString(R.string.label_total),273,noise ? 143 : 157,26,ink,true,154);
            if (noise) icon(R.drawable.ic_refresh,273,184,28,NeoStyle.accentColor(style));
        } else {
            for (int i=0;i<3;i++) {
                int x = SIZE/2 + (i-1)*115;
                badge(x,i==0 ? s.battL : i==1 ? s.battR : s.battC,s.charging(1<<i));
                text(ctx.getString(LABELS[i]),x,204,22,muted,false,105);
            }
        }
        if (s.hasCapability(Controls.CAP_NOISE)) {
            for (int i=0;i<3;i++) {
                int x = SIZE/2 + (i-1)*MODE_WIDTH;
                boolean enabled = SuprematistTilePainter.modeEnabled(s,i);
                int mode = SuprematistTilePainter.MODES[i];
                boolean pending = enabled && mode == s.pendingMode;
                boolean active = enabled && !pending && mode == s.confirmedMode;
                int tint = active ? NeoStyle.accentColor(style) : enabled ? ink : muted;
                panel(active ? GlassSurface.PRIMARY : GlassSurface.BUTTON,x-52,237,x+52,327);
                if (pending) {
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(NeoStyle.accentColor(style));
                    for (int dot = -1; dot <= 1; dot++) c.drawCircle(x + dot * 13,264,4,p);
                } else icon(ICONS[i],x,264,30,tint);
                text(ctx.getString(SuprematistTilePainter.MODE_LABELS[i]),x,301,23,tint,active,96);
            }
        } else {
            panel(GlassSurface.BUTTON,81,243,369,321);
            icon(R.drawable.ic_refresh,139,282,31,NeoStyle.accentColor(style));
            text(ctx.getString(R.string.btn_refresh),249,282,26,ink,true,180);
        }
        panel(GlassSurface.PRIMARY,130,343,320,410);
        text(ctx.getString(R.string.tile_open),SIZE/2,376,25,NeoStyle.ctaTextColor(style),true,164);
    }

    // The same timeline entry must reproduce the same image across process restarts.
    // All optical layers are static. No View tree, animation clock or second bitmap.
    private void background() {
        if (StyleChoice.solid(style)) {
            // A single flat tint identifies each material without transparency or light effects.
            switch (material) {
                case GlassOptions.POLAR: c.drawColor(dark ? 0xff100f1b : 0xfff4f1fa); break;
                case GlassOptions.WAVE: c.drawColor(dark ? 0xff06151d : 0xffe4f6f6); break;
                case GlassOptions.AZURE: c.drawColor(dark ? 0xff031327 : 0xffdfedfe); break;
                default: c.drawColor(NeoStyle.pageBg(style));
            }
            return;
        }
        panel(GlassSurface.PAGE, 0, 0, SIZE, SIZE);
        glow(88, 49, 300, dark ? 0x443885db : 0x96ffffff);
        glow(386, 367, 270, dark ? 0x3136a9cd : 0x444ac8f9);
        switch (material) {
            case GlassOptions.POLAR:
                prism();
                bubble(75, 89, 33);
                bubble(377, 329, 45);
                bubble(108, 376, 15);
                break;
            case GlassOptions.WAVE:
                ribbons();
                bubble(392, 130, 26);
                bubble(77, 335, 21);
                break;
            case GlassOptions.AZURE:
                underwater();
                break;
            default:
                // Concentric micro-Fresnel rings and both lips are drawn by GlassSurface.GROUP.
                glow(235, 260, 214, dark ? 0x23356a97 : 0x50ffffff);
                bubble(53, 271, 24);
                bubble(360, 76, 15);
        }
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
    }

    private void glow(float x, float y, float radius, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xffffffff);
        p.setShader(new RadialGradient(x, y, radius, color, color & 0xffffff, EDGE));
        c.drawCircle(x, y, radius, p);
    }

    private void prism() {
        glow(340, 72, 175, dark ? 0x5f824eb8 : 0x60ffb0dc);
        glow(97, 316, 160, dark ? 0x512c8bba : 0x5a78e8ec);
        // Two narrow, separated reflections at the leading edge of the seven-colour fan.
        p.setShader(new LinearGradient(143, 139, 294, 323, new int[]{
                0x00ffffff, 0x5cffffff, 0x00ffffff, 0x447feaff, 0x00ffffff, 0x58ff6389,
                0x59ff9b49, 0x53ffdf60, 0x5136dfaa, 0x6051d3ff, 0x56506cff, 0x59a262ff, 0x00ba87ff},
                new float[]{0, .08f, .086f, .113f, .12f, .24f, .33f, .412f, .51f, .61f, .72f, .86f, 1}, EDGE));
        c.drawRect(0, 0, SIZE, SIZE, p);
    }

    private void ribbons() {
        glow(178, 229, 221, dark ? 0x505557d2 : 0x50b2abff);
        glow(382, 194, 175, dark ? 0x4235d2d6 : 0x543ce6ee);
        Path strand = new Path();
        p.setStyle(Paint.Style.STROKE);
        p.setShader(new LinearGradient(0, 180, SIZE, 260,
                new int[]{0x9651dbff, 0x8048ffd6, 0x887fbaff, 0x90d99aff, 0x9876f4ff}, null, EDGE));
        for (int ribbon = 0; ribbon < 3; ribbon++) {
            for (int fiber = -3; fiber <= 3; fiber++) {
                float dy = fiber * 6f;
                float lift = ribbon == 0 ? 151 : ribbon == 1 ? -132 : 70;
                strand.rewind();
                strand.moveTo(-5, 200 + dy + ribbon * 17);
                strand.cubicTo(126, 230 + lift + dy, 268, 244 - lift - dy, 455, 205 + dy);
                p.setStrokeWidth(fiber == 0 ? 2.2f : 1.2f);
                p.setAlpha((dark ? 195 : 163) - 26 * Math.abs(fiber));
                c.drawPath(strand, p);
            }
        }
        p.setAlpha(255);
    }

    private void underwater() {
        p.setShader(new LinearGradient(0, 0, 0, SIZE, dark ? 0xff064675 : 0xff97ddfa,
                dark ? 0xff020817 : 0xffe5f7ff, EDGE));
        c.drawRect(0, 0, SIZE, SIZE, p);
        glow(205, -40, 302, dark ? 0x6c1ad5f5 : 0xbbffffff);
        int save = c.save();
        c.skew(-.24f, 0);
        for (int i = 0; i < 3; i++) {
            int x = 115 + 125 * i;
            int w = i == 1 ? 68 : 48;
            p.setShader(new LinearGradient(x - w, 0, x + w, 0,
                    new int[]{0x00a1f5ff, dark ? 0x4238d4ff : 0x94ffffff, 0x00a1f5ff}, null, EDGE));
            c.drawRect(x - w, 0, x + w, SIZE, p);
        }
        c.restoreToCount(save);
        p.setShader(new LinearGradient(0, 0, 0, SIZE, 0x00000915, dark ? 0xcd000919 : 0x773997ed, EDGE));
        c.drawRect(0, 0, SIZE, SIZE, p);
        p.setShader(null);
        int seed = 173;
        for (int i = 0; i < 84; i++) {
            seed = seed * 1664525 + 1013904223;
            float x = (seed >>> 16) * (SIZE / 65536f);
            float y = (seed & 0xffff) * (SIZE / 65536f);
            p.setColor(i % 6 == 0 ? 0x8fffffff : 0x50e0fcff);
            c.drawCircle(x, y, .7f + (i % 4) * .32f, p);
        }
    }

    private void bubble(float x, float y, float r) {
        p.setColor(0xffffffff);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(x, y, r,
                new int[]{0x00a4eaff, 0x0096eaff, 0x2656bdf6, 0x4fffffff},
                new float[]{0, .7f, .94f, 1}, EDGE));
        c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(1.35f);
        p.setShader(new SweepGradient(x, y, new int[]{0x4089e5ff, 0x95e8acff, 0x3887caff,
                0xbaffffff, 0x55b8e7ff, 0x4089e5ff}, null));
        c.drawCircle(x, y, r, p);
        p.setShader(null);
        p.setColor(0xbcffffff);
        p.setStrokeWidth(r * .077f);
        float h = r * .82f;
        c.drawArc(x - h, y - h, x + h, y + h, 212, 33, false, p);
        p.setColor(0x975bdcff);
        p.setStrokeWidth(1.4f);
        c.drawArc(x - h, y - h, x + h, y + h, 36, 40, false, p);
    }

    private void badge(int x,int value,boolean charging) {
        int y = 144;
        int tint = GlassLevelsView.levelColor(style,value,charging);
        GlassLevelsView.ring(c,x,y,37,style,tint,value,p);
        text(TileSnapshot.batteryKnown(value) ? value+"%" : "—",x,y,24,ink,true,61);
        // Keep the bolt clear of the curved upper-right rim, even on the case ring.
        if (charging) GlassLevelsView.bolt(c,x+48,y-16,10,tint,p);
    }

    private void text(String s,int x,int y,int size,int color,boolean bold,int maxWidth) {
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        p.setTextSize(size);
        float w = p.measureText(s);
        if (w>maxWidth) p.setTextSize(size*maxWidth/w);
        p.setColor(color);
        c.drawText(s,x,y-(p.ascent()+p.descent())*.5f,p);
    }

    private void icon(int id,int x,int y,int dim,int color) {
        Drawable icon = ctx.getDrawable(id);
        if (icon == null) return;
        icon.mutate().setTint(color);
        icon.setBounds(x-dim/2,y-dim/2,x+dim/2,y+dim/2);
        icon.draw(c);
    }

    private void panel(int kind,int l,int t,int r,int b) {
        // GROUP uses HERO's watch radius and also includes the thick lens's second lower lip.
        if (kind == GlassSurface.HERO && material == GlassOptions.LENS) kind = GlassSurface.GROUP;
        GlassSurface panel = new GlassSurface(style, kind, 1.9f, material, true);
        panel.setBounds(l,t,r,b);
        panel.draw(c);
    }
}
