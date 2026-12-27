package com.hdz.wearcontrol;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;
import java.lang.ref.WeakReference;

/**
 * 1:1 Android Liquid Glass surface matching WearEars HTML Image 1 (wearears-shell.css / wearears-watch.css):
 *   - Crystal-clear dark obsidian / bright sapphire interior (ZERO milky haze, ZERO double-outline sticker box!)
 *   - Real blurred/refracted backdrop slice from GlassBackdropView clipped cleanly inside the capsule
 *   - Subtle localized top-left specular glow + single razor-sharp directional 135-deg glass rim
 *   - Top-edge razor-thin white specular crescent + bottom-edge subtle cyan caustic bounce
 *   - Exact HTML capsule radii: Battery 30dp (Phone)/20dp (Watch), Control Deck 34dp, Bento 30dp, Pill 999dp.
 */
final class GlassSurface extends Drawable {
    static final int PAGE = 0, GROUP = 1, BUTTON = 2, PRIMARY = 3, WARNING = 4,
            HERO = 5, POPUP = 6, LENS = 7, BAR = 8, CARD_BATT = 9, CONTROL_DECK = 10;
    private static final Shader.TileMode EDGE = Shader.TileMode.CLAMP;

    private final int style, kind, material;
    private final boolean dive, watch, dark, solid;
    private final float d;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF frame = new RectF();
    private final RectF shadowRect = new RectF(), lipRect = new RectF();
    private final RectF topEdge = new RectF(), bottomEdge = new RectF();
    private final Matrix shaderMatrix = new Matrix();
    private Shader glintShader, flareShader;
    private float flareBaseX, flareY, flareW, edgeHeight;
    private boolean thickLens;
    private final Rect lastBounds = new Rect();
    private final Path clipPath = new Path();
    private float radius;
    private boolean pressed, focused;

    private Shader base, domeGlow, sheen, conic, fresnel, rim, barFade;
    private ConnectionGlass popup;
    private int fill;
    private WeakReference<View> hostRef;
    private WeakReference<GlassBackdropView> backdropRef;
    private float localOffsetX, localOffsetY;
    private long shellKey;

    private static final GlassMotion.SurfaceCache<Bitmap> SHELL_CACHE =
            new GlassMotion.SurfaceCache<>(GlassMotion.surfaceBudget(false, Runtime.getRuntime().maxMemory()));

    static void configureCache(boolean watch) {
        SHELL_CACHE.resize(GlassMotion.surfaceBudget(watch, Runtime.getRuntime().maxMemory()));
    }

    static void trimCache() {
        SHELL_CACHE.clear();
    }

    GlassSurface(int style, int kind, float density) {
        this(style, kind, density, AppPrefs.GLASS_MAT_LENS, false, false);
    }

    /** A static tile has a frozen material and density, with no Activity or scrolling backdrop. */
    GlassSurface(int style, int kind, float density, int material, boolean watch) {
        this(style, kind, density, GlassOptions.material(material), false, watch);
    }

    GlassSurface(Context context, int style, int kind) {
        this(style, kind, context.getResources().getDisplayMetrics().density,
                AppPrefs.glassMaterial(context), NeoStyle.dive(context, style),
                DeviceForm.isWatch(context, AppPrefs.hostFormOverride(context)));
    }

    private GlassSurface(int style, int kind, float density, int material, boolean dive, boolean watch) {
        this.material = material;
        this.dive = dive;
        this.watch = watch;
        this.style = style;
        this.kind = kind;
        this.d = density;
        this.dark = StyleChoice.night(style);
        this.solid = StyleChoice.solid(style);
    }

    void attachHost(View host, float offsetX, float offsetY) {
        if (host != (hostRef == null ? null : hostRef.get())) {
            hostRef = host == null ? null : new WeakReference<>(host);
            backdropRef = null;
        }
        offset(offsetX, offsetY);
    }

    void offset(float x, float y) {
        localOffsetX = x;
        localOffsetY = y;
    }

    static void control(TextView v, int style, boolean active) {
        bind(v, style, active ? PRIMARY : BUTTON);
        v.setTextColor(active ? NeoStyle.accentColor(style) : NeoStyle.textPrimary(style));
        v.setSelected(active);
    }

    static void bind(View v, int style, int kind) {
        if (v == null) return;
        Context ctx = v.getContext();
        int material = AppPrefs.glassMaterial(ctx);
        boolean dive = NeoStyle.dive(ctx, style);
        boolean watch = DeviceForm.isWatch(ctx, AppPrefs.hostFormOverride(ctx));
        Drawable previous = v.getBackground();
        if (previous instanceof GlassSurface) {
            GlassSurface glass = (GlassSurface) previous;
            if (glass.style == style && glass.kind == kind
                    && glass.material == material && glass.dive == dive && glass.watch == watch) {
                glass.attachHost(v, 0f, 0f);
                return;
            }
        }
        if (kind == PRIMARY && v instanceof TextView) ((TextView) v).setTextColor(NeoStyle.ctaTextColor(style));
        int left = v.getPaddingLeft(), top = v.getPaddingTop(),
                right = v.getPaddingRight(), bottom = v.getPaddingBottom();
        GlassSurface surface = new GlassSurface(style, kind,
                v.getResources().getDisplayMetrics().density, material, dive, watch);
        surface.attachHost(v, 0f, 0f);
        v.setBackground(surface);
        if (v.isAttachedToWindow() && !(previous instanceof GlassSurface)) {
            GlassBackdropView backdrop = GlassBackdropView.find(v);
            if (backdrop != null) backdrop.hostAdded();
        }
        v.setPadding(left, top, right, bottom);
        v.setElevation(0f);
        if (kind == BUTTON || kind == PRIMARY || kind == LENS) {
            v.setFocusable(true);
            v.setStateListAnimator(null);
        }
    }

    private GlassBackdropView resolveBackdrop(View host) {
        if (host == null || solid || kind == PAGE) return null;
        GlassBackdropView cached = backdropRef == null ? null : backdropRef.get();
        if (cached != null && cached.owns(host)) return cached;
        GlassBackdropView found = GlassBackdropView.find(host);
        backdropRef = found == null ? null : found.reference();
        return found;
    }

    @Override protected void onBoundsChange(Rect b) {
        if (lastBounds.equals(b)) return;
        lastBounds.set(b);
        float x = b.left, y = b.top, w = b.width(), h = b.height();
        base = domeGlow = sheen = conic = fresnel = rim = barFade = null;
        glintShader = flareShader = null;
        clipPath.rewind();
        if (w <= 0 || h <= 0) {
            radius = 0f;
            frame.setEmpty();
            return;
        }
        thickLens = !solid && material == AppPrefs.GLASS_MAT_LENS
                && (kind == GROUP || kind == CARD_BATT || kind == CONTROL_DECK || kind == POPUP);
        float bottomLip = thickLens ? 3.2f * d : 1.5f * d;
        float pad = kind == LENS ? 1.5f * d : (kind == PAGE || kind == BAR ? 0f : 1f * d);
        frame.set(x + pad, y + pad, x + w - pad, y + h - Math.max(pad, bottomLip));
        if (frame.height() < 4f) frame.set(x + pad, y + pad, x + w - pad, y + h - pad);

        if (frame.isEmpty()) {
            frame.setEmpty();
            radius = 0f;
            return;
        }

        float maxR = Math.min(frame.width(), frame.height()) * 0.5f;
        float desiredR;
        if (kind == POPUP) desiredR = 32f * d;
        else if (kind == CONTROL_DECK) desiredR = (watch ? 24f : 34f) * d;
        else if (kind == CARD_BATT) desiredR = (watch ? 20f : 30f) * d;
        else if (kind == GROUP || kind == HERO) desiredR = (watch ? 24f : 30f) * d;
        else desiredR = 999f * d;
        radius = Math.min(maxR, desiredR);
        clipPath.addRoundRect(frame, radius, radius, Path.Direction.CW);

        fill = NeoStyle.pageBg(style);
        if (kind == PAGE) {
            if (!solid) base = new LinearGradient(x, y, x, y + h,
                    dark ? 0xFF070A12 : 0xFFF6FAFF, dark ? 0xFF030509 : 0xFFE1ECFA, EDGE);
            return;
        }
        if (kind == BAR) {
            if (!solid) {
                int topCol = dark ? 0xCC060C16 : 0xD8F2F8FE;
                barFade = new LinearGradient(x, y, x, y + h,
                        new int[]{topCol, topCol & 0x00FFFFFF}, null, EDGE);
            }
            return;
        }

        boolean active = kind == PRIMARY;
        fill = active ? (dark ? 0xFF344958 : 0xFFE1EDF4) : NeoStyle.cardColor(style);
        if (solid) return;

        shadowRect.set(frame);
        shadowRect.offset(0f, thickLens ? 2.6f * d : 2f * d);
        if (thickLens) {
            lipRect.set(frame);
            lipRect.offset(0f, 1.3f * d);
        }
        edgeHeight = Math.min(radius, frame.height() * 0.30f);
        topEdge.set(frame.left + 0.5f * d, frame.top + 0.7f * d, frame.right - 0.5f * d, frame.bottom);
        bottomEdge.set(frame.left + 0.5f * d, frame.top, frame.right - 0.5f * d, frame.bottom - 0.9f * d);

        // Translation preserves the original diagonal endpoints and the shoulder's radial stops.
        if (frame.width() > 24f * d) {
            float bandHalf = Math.max(26f * d, frame.width() * 0.22f);
            int peak = dark ? (active ? 0x2EFFFFFF : 0x1EE0F6FF)
                    : (active ? 0x52FFFFFF : 0x36FFFFFF);
            glintShader = new LinearGradient(-bandHalf, frame.top, bandHalf, frame.bottom,
                    new int[]{0x00FFFFFF, peak, 0x00FFFFFF}, new float[]{0f, 0.5f, 1f}, EDGE);
        }
        flareBaseX = frame.left + Math.min(radius * 0.9f, frame.width() * 0.24f);
        flareY = frame.top + 1.2f * d;
        flareW = Math.min(frame.width() * 0.34f, 44f * d);
        flareShader = new RadialGradient(0f, 0f, Math.max(4f, flareW),
                dark ? new int[]{0x8AFFFFFF, 0x26A8ECFF, 0x00A8ECFF}
                        : new int[]{0xCCFFFFFF, 0x38FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.45f, 1f}, EDGE);

        // 1. Exact HTML crystal-clear body fill (NO milky haze!)
        if (kind == POPUP) {
            popup = new ConnectionGlass(frame, material, dark, d);
            base = popup.ground;
        } else if (active) {
            // Exact .mode-lens / .w7-seg-pill floating crystal lens
            base = new LinearGradient(frame.left, frame.top, frame.left + frame.width() * 0.35f, frame.bottom,
                    dark ? new int[]{0x2EFFFFFF, 0x08FFFFFF, 0x2652E8E0}
                            : new int[]{0xD8FFFFFF, 0x70FFFFFF, 0xB8E2F5FF},
                    new float[]{0f, 0.48f, 1f}, EDGE);
        } else if (dive && dark) {
            // Exact HTML .dive-extension lower abyssal dark obsidian glass (rgba(140,214,248,0.12) -> rgba(8,22,38,0.36) -> rgba(2,8,18,0.56))
            base = new LinearGradient(frame.left, frame.top, frame.left + frame.width() * 0.32f, frame.bottom,
                    new int[]{0x1F8CD6F8, 0x5C081626, 0x8F020812},
                    new float[]{0f, 0.46f, 1f}, EDGE);
        } else if (kind == WARNING) {
            base = new LinearGradient(frame.left, frame.top, frame.right, frame.bottom,
                    dark ? new int[]{0x32FFB84D, 0x1E201408} : new int[]{0x3CFFCF80, 0x1EFFF2DC}, null, EDGE);
        } else if (material == AppPrefs.GLASS_MAT_LENS
                && (kind == GROUP || kind == CARD_BATT || kind == CONTROL_DECK || kind == HERO || kind == LENS)) {
            float rx = Math.max(1f, frame.width() * 0.72f);
            base = new RadialGradient(frame.left + frame.width() * 0.44f, frame.top + frame.height() * 0.18f, rx,
                    dark ? new int[]{0x30FFFFFF, 0x6E24344A, 0x9C0C121E, 0xB5060A12}
                            : new int[]{0xB0FFFFFF, 0x62F8FCFF, 0x6CE8F2FC, 0x82DCEAF8},
                    new float[]{0f, 0.46f, 0.84f, 1f}, EDGE);
        } else if (material == AppPrefs.GLASS_MAT_AZURE && dark) {
            // Exact Image 1 Abyssal Pelagic Dark Glass (--glass-bg: 9% -> 22% -> 38% -> 7%)
            base = new LinearGradient(frame.left, frame.top, frame.left + frame.width() * 0.32f, frame.bottom,
                    new int[]{0x178CD6F8, 0x38081626, 0x61020812, 0x1238AED8},
                    new float[]{0f, 0.42f, 0.72f, 1f}, EDGE);
        } else {
            // Exact Crystal / Soundwave / Azure Light glass (ultra-clean center, zero fog!)
            base = new LinearGradient(frame.left, frame.top, frame.left + frame.width() * 0.35f, frame.bottom,
                    dark ? new int[]{0x1CFFFFFF, 0x05FFFFFF, 0x2E0E1624, 0x14A0DAFF}
                            : new int[]{0x57FFFFFF, 0x0AFFFFFF, 0x10FFFFFF, 0x3DFFFFFF},
                    new float[]{0f, 0.42f, 0.68f, 1f}, EDGE);
        }

        // 2. Crisp crystalline top-left specular crescent (jewel highlight!)
        float glowR = Math.max(1f, Math.min(frame.width(), frame.height()) * 0.90f);
        domeGlow = new RadialGradient(frame.left + frame.width() * 0.22f, frame.top + frame.height() * 0.12f, glowR,
                dark ? new int[]{0x48DCF6FF, 0x1A58DEFF, 0x0058DEFF}
                        : new int[]{0x96FFFFFF, 0x2AD2F2FF, 0x00D2F2FF},
                new float[]{0f, 0.40f, 1f}, EDGE);

        // 3. Luminous 165-deg optical glass sheen
        sheen = new LinearGradient(frame.left, frame.top, frame.left + frame.width() * 0.22f, frame.bottom,
                dark ? new int[]{0x34FFFFFF, 0x10C4EEFF, 0x00FFFFFF, 0x268AEBFF}
                        : new int[]{0x7AFFFFFF, 0x1CFFFFFF, 0x00FFFFFF, 0x4CFFFFFF},
                new float[]{0f, 0.19f, 0.48f, 1f}, EDGE);

        // 4. Lens-exclusive subtle sheen + whisper-fine 2.6dp micro-Fresnel rings
        if (material == AppPrefs.GLASS_MAT_LENS
                && (kind == GROUP || kind == CARD_BATT || kind == CONTROL_DECK || kind == POPUP || kind == HERO)) {
            float cx = frame.centerX(), cy = frame.centerY();
            conic = new SweepGradient(cx, cy,
                    dark ? new int[]{0x12FFFFFF, 0x0D4EECE4, 0x00FFFFFF, 0x00FFFFFF, 0x10D8F0FF, 0x0D8EB2FF, 0x00FFFFFF, 0x00FFFFFF, 0x12FFFFFF}
                            : new int[]{0x14FFFFFF, 0x0AA6E4FA, 0x00FFFFFF, 0x00FFFFFF, 0x12FFFFFF, 0x0ABAF0E8, 0x00FFFFFF, 0x00FFFFFF, 0x14FFFFFF},
                    new float[]{0f, 0.10f, 0.22f, 0.39f, 0.50f, 0.60f, 0.73f, 0.90f, 1f});
            float pitch = Math.max(2.6f, 2.6f * d);
            fresnel = new RadialGradient(cx, cy, pitch,
                    dark ? new int[]{0x0AD8F4FF, 0x01FFFFFF, 0x0E000000, 0x00FFFFFF}
                            : new int[]{0x0BFFFFFF, 0x01FFFFFF, 0x020F2448, 0x00FFFFFF},
                    new float[]{0f, 0.35f, 0.68f, 1f}, Shader.TileMode.REPEAT);
        }

        // 5. Single jewel-like directional 135-deg glass rim
        rim = new LinearGradient(frame.left, frame.top, frame.right, frame.bottom,
                NeoStyle.glassRim(material, dark), null, EDGE);
        shellKey = (solid || kind == POPUP) ? 0L
                : GlassMotion.surfaceKey(Math.round(w), Math.round(h), style, kind, material, dive, d);
    }

    private Bitmap resolveShell(Rect b) {
        if (shellKey == 0L || b.width() <= 0 || b.height() <= 0) return null;
        Bitmap cached = SHELL_CACHE.get(shellKey);
        if (cached != null && !cached.isRecycled()) return cached;
        int w = b.width(), h = b.height();
        int bytes = GlassMotion.surfaceBytes(w, h, SHELL_CACHE.budget());
        if (bytes <= 0) return null;
        try {
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(bmp);
            if (b.left != 0 || b.top != 0) sc.translate(-b.left, -b.top);
            int inner = sc.save();
            sc.clipPath(clipPath);
            drawStaticInterior(sc);
            drawStaticEdges(sc);
            sc.restoreToCount(inner);
            drawRim(sc, false);
            bmp.prepareToDraw();
            SHELL_CACHE.put(shellKey, bmp, bytes);
            return bmp;
        } catch (OutOfMemoryError oom) {
            SHELL_CACHE.clear();
            return null;
        }
    }

    private void drawStaticInterior(Canvas c) {
        p.setStyle(Paint.Style.FILL);
        p.setShader(base);
        p.setColor(base == null ? fill : 0xFFFFFFFF);
        c.drawRoundRect(frame, radius, radius, p);

        if (popup != null) popup.draw(c, frame);
        if (domeGlow != null) {
            p.setShader(domeGlow);
            p.setColor(0xFFFFFFFF);
            c.drawRect(frame, p);
        }
        if (sheen != null) {
            p.setShader(sheen);
            c.drawRect(frame, p);
        }
        if (conic != null) {
            p.setShader(conic);
            c.drawRect(frame, p);
        }
        if (fresnel != null) {
            p.setShader(fresnel);
            c.drawRect(frame, p);
        }
        p.setShader(null);
    }

    private void drawStaticEdges(Canvas c) {
        p.setStyle(Paint.Style.STROKE);
        int topCol = dark ? (kind == PRIMARY ? 0xD4FFFFFF : 0xB0FFFFFF) : 0xF5FFFFFF;
        p.setStrokeWidth(1.35f * d);
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0f, frame.top, 0f, frame.top + Math.max(4f, edgeHeight),
                new int[]{topCol, topCol & 0x00FFFFFF}, new float[]{0f, 1f}, EDGE));
        c.drawRoundRect(topEdge, radius, radius, p);

        int botCol = dark ? (kind == PRIMARY ? 0x8054F2E8 : 0x5E52D8F8) : 0xB0BEE6FF;
        p.setStrokeWidth(1.75f * d);
        p.setShader(new LinearGradient(0f, frame.bottom, 0f, frame.bottom - Math.max(4f, edgeHeight),
                new int[]{botCol, botCol & 0x00FFFFFF}, new float[]{0f, 1f}, EDGE));
        c.drawRoundRect(bottomEdge, radius, radius, p);
        p.setShader(null);
    }

    private void drawRim(Canvas c, boolean isFocused) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, d * (isFocused ? 1.7f : 1.15f)));
        p.setShader(isFocused ? null : rim);
        p.setColor(isFocused ? NeoStyle.accentColor(style) : solid ? NeoStyle.glassEdge(style) : 0xFFFFFFFF);
        c.drawRoundRect(frame, radius, radius, p);
        p.setShader(null);
    }

    @Override public void draw(Canvas c) {
        if (kind == PAGE) {
            p.setStyle(Paint.Style.FILL);
            p.setShader(base);
            p.setColor(base == null ? fill : 0xFFFFFFFF);
            c.drawRect(getBounds(), p);
            return;
        }
        if (kind == BAR) {
            Rect b = getBounds();
            p.setStyle(Paint.Style.FILL);
            p.setShader(barFade);
            p.setColor(barFade == null ? fill : 0xFFFFFFFF);
            c.drawRect(b, p);
            p.setShader(null);
            return;
        }
        if (frame.isEmpty() || c.quickReject(frame.left - d, frame.top - d, frame.right + d,
                frame.bottom + 3f * d)) return;

        // A. Floating suspension shadow / Lens 3D double bottom lip
        if (!solid) {
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            if (thickLens) {
                p.setColor(dark ? 0xD0060C16 : 0x5EA4C4E4);
                c.drawRoundRect(shadowRect, radius, radius, p);

                p.setColor(dark ? 0x3872D6EE : 0xA8FFFFFF);
                c.drawRoundRect(lipRect, radius, radius, p);
            } else {
                p.setColor(dark ? 0x5C000000 : 0x160E264E);
                c.drawRoundRect(shadowRect, radius, radius, p);
            }
        }

        // B. Inside rounded capsule clip: real frosted backdrop + cached static glass shell + live sweep highlights
        GlassBackdropView bd = null;
        if (!solid) {
            View host = hostRef == null ? null : hostRef.get();
            bd = resolveBackdrop(host);
        }
        float sweep = bd != null ? bd.opticalSweep() : 0.5f;
        Bitmap shell = solid ? null : resolveShell(getBounds());

        int save = c.save();
        c.clipPath(clipPath);
        if (!solid && bd != null) {
            View host = hostRef == null ? null : hostRef.get();
            bd.drawRefracted(c, host, frame, localOffsetX, localOffsetY,
                    material == AppPrefs.GLASS_MAT_LENS);
        }

        if (shell == null) {
            drawStaticInterior(c);
        }

        if (!solid && bd != null && glintShader != null) {
            float glintX = frame.left + frame.width() * (0.12f + 0.76f * sweep);
            shaderMatrix.setTranslate(glintX, 0f);
            glintShader.setLocalMatrix(shaderMatrix);
            p.setStyle(Paint.Style.FILL);
            p.setShader(glintShader);
            p.setColor(0xFFFFFFFF);
            c.drawRect(frame, p);
            p.setShader(null);
        }

        if (pressed) {
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setColor(dark ? 0x36FFFFFF : 0x20011526);
            c.drawRect(frame, p);
        }

        if (!solid && shell == null) {
            drawStaticEdges(c);
        }

        if (!solid && flareShader != null) {
            float flareX = flareBaseX + (sweep - 0.5f) * frame.width() * 0.14f;
            shaderMatrix.setTranslate(flareX, flareY);
            flareShader.setLocalMatrix(shaderMatrix);
            p.setStyle(Paint.Style.FILL);
            p.setShader(flareShader);
            c.drawOval(flareX - flareW, flareY - 2.6f * d, flareX + flareW, flareY + 2.6f * d, p);
            p.setShader(null);
        }

        c.restoreToCount(save);

        if (shell != null) {
            Rect b = getBounds();
            c.drawBitmap(shell, b.left, b.top, null);
            if (focused) drawRim(c, true);
        } else {
            drawRim(c, focused);
        }
    }

    @Override public boolean isStateful() { return kind == BUTTON || kind == PRIMARY || kind == LENS; }
    @Override protected boolean onStateChange(int[] states) {
        boolean down = false, focus = false;
        for (int value : states) {
            down |= value == android.R.attr.state_pressed;
            focus |= value == android.R.attr.state_focused;
        }
        if (pressed == down && focused == focus) return false;
        pressed = down;
        focused = focus;
        invalidateSelf();
        return true;
    }

    @Override public void getOutline(Outline o) {
        o.setRoundRect(Math.round(frame.left), Math.round(frame.top),
                Math.round(frame.right), Math.round(frame.bottom), radius);
    }
    @Override public void setAlpha(int alpha) { p.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { p.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return kind == PAGE ? PixelFormat.OPAQUE : PixelFormat.TRANSLUCENT; }
}
