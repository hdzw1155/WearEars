package com.hdz.wearcontrol;

import android.animation.ValueAnimator;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.ArrayMap;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import java.lang.ref.WeakReference;

/**
 * 1:1 Android port of the approved WearEars HTML Liquid Glass backdrop engine:
 *   - backdrop.js: multi-orb luminous ambient glows (electric blue / turquoise / violet in Dark,
 *     sky / peach / mint in Light) & abyssal sea-snow for Azure
 *   - bubbles.js: large blown-crystal spheres (4 iridescent palettes) with tilted specular window,
 *     diagonal rim gradient, buoyant clusters, volume-driven Soundwave turbulence, and top-surface
 *     elastic swell + gossamer burst ring + sparkling mist dissolve
 *   - optical-prism-light.js: physical 7-wavelength Cauchy rainbow dispersion fan on Polarized
 *     and 3 volumetric god-rays on Azure
 *   - soundwave.js: 21-strand (3 multi-fiber) glowing silk acoustic wave on Soundwave
 *   - Real-time low-resolution blurred backdrop buffer so foreground GlassSurface cards genuinely
 *     refract and frost-blur the moving colorful bubbles behind them.
 */
final class GlassBackdropView extends View {
    private static final Shader.TileMode EDGE = Shader.TileMode.CLAMP;
    private static final int MAX_BUBBLES = 28;
    private static final float[] LANES = {0.22f, 0.76f, 0.48f, 0.16f, 0.82f, 0.36f, 0.64f};
    private static final int WAVE_SAMPLES = 56;
    private static final float[] WAVE_DIRS = {1f, -1f, 1f};
    private static final float[] WAVE_F1 = {1.9f, 2.4f, 2.9f};
    private static final float[] WAVE_F2 = {3.1f, 3.9f, 4.5f};
    private static final float[] WAVE_P1 = {0.4f, 2.3f, 4.1f};
    private static final float[] WAVE_P2 = {1.7f, 0.8f, 2.6f};
    private static final float[] WAVE_SPEED = {1.05f, 1.28f, 1.48f};
    private static final float[] WAVE_AMP = {0.94f, 0.84f, 0.72f};
    private static final float[] WAVE_THICK = {0.36f, 0.28f, 0.20f};
    private static final int[] WAVE_FIBERS = {7, 8, 6};
    private static final float[] WAVE_ALPHA = {0.52f, 0.78f, 0.96f};
    private static final float[] WAVE_U = new float[WAVE_SAMPLES + 1];
    private static final float[] WAVE_WIN = new float[WAVE_SAMPLES + 1];
    static {
        for (int i = 0; i <= WAVE_SAMPLES; i++) {
            float u = i / (float) WAVE_SAMPLES;
            WAVE_U[i] = u;
            WAVE_WIN[i] = (float) Math.pow(Math.sin(Math.PI * u), 1.5);
        }
    }

    private static final class Bubble {
        float x, y, baseX, r, vy, vx, curVy;
        float swayA, swayF, phase, phB, phC;
        float age, popY, dieT, dieDur;
        int pal;
        boolean dying;
        final float[] sparkCos = new float[7], sparkSin = new float[7];
        float dissolveK, dissolveEase, dissolveFade;
        boolean swelling;
        final float[] sparkDist = new float[7];
        final float[] sparkSize = new float[7];
        int sparkCount;
    }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint imagePaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint screenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint refractPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final RectF dst = new RectF();
    private final Rect srcRect = new Rect();
    private final Path wavePath = new Path();
    private final Path rayPath = new Path();
    private final float[] topPts = new float[WAVE_SAMPLES + 1];
    private final float[] botPts = new float[WAVE_SAMPLES + 1];
    private final GlassMotion.Cadence cadence;

    private final Bubble[] bubbles = new Bubble[MAX_BUBBLES];
    private int bubbleCount;
    private float elapsed, turbClock, nextClusterAt = 1.15f;
    private int clusterCursor;
    private boolean initialized;

    private final int material;
    private final boolean dark, dive, watch, still, waveOnly, overexpose;
    private boolean secondary;
    private boolean overexposeSeeded;
    private final float d;
    private ViewGroup foregroundRef;
    private final WeakReference<GlassBackdropView> self = new WeakReference<>(this);
    private final ArrayMap<View, GlassNode> nodes = new ArrayMap<>();
    private boolean nodesDirty = true;
    private int layoutGeneration;
    private final GlassMotion.RefractionCadence refraction = new GlassMotion.RefractionCadence();
    private final GlassMotion.BoxBlur blur;
    private long scrollAt = -1000L;
    private float sweepElapsed = Float.NaN, sweepValue;
    private int sweepScroll;
    private View scrollRef;
    private View contentRef;
    private int cachedScrollY;
    private float cachedTranslation;
    private int cachedContentHeight;
    private int cachedRowScrollSum;

    // Pre-rendered static base + pre-blurred Dive strip + 4 iridescent bubble sprites + prism/god-rays + blur frame
    private Bitmap baseBmp;
    private Bitmap diveBlurBmp;
    private final Bitmap[] sprites = new Bitmap[4];
    private final Bitmap[] spritesDark = new Bitmap[4];
    private Bitmap raysBmp;
    private Bitmap blurBmp;
    private Canvas blurCanvas;
    private int[] blurPixels, blurTemp;
    private int blurW, blurH;
    private boolean blurDirty = true;
    private boolean allocationFailed;

    // Silk soundwave state
    private float speedMul, chaosScale, smooth, smoothDt, smoothRate;
    private float targetAmp, targetFreq, targetSpeed, targetGlow, waveSmooth, waveDt;
    private float swT, swAmp = 0.72f, swFreq = 1.25f, swSpeed = 1.15f, swGlow = 0.82f;
    private final Shader[] swGrad = new Shader[3];
    private Shader swMist;

    private boolean resumed, posted, visible, focused, screenOn = true;
    private float volume = 0.72f;
    private int mode = TwsClient.MODE_ANC;
    private boolean connected = true;

    private static void removeBackdrop(ViewGroup parent) {
        if (parent == null) return;
        for (int i = parent.getChildCount() - 1; i >= 0; i--) {
            View child = parent.getChildAt(i);
            if (child instanceof GlassBackdropView) {
                ((GlassBackdropView) child).active(false);
                parent.removeViewAt(i);
            }
        }
    }

    static GlassBackdropView find(View v) {
        if (v == null) return null;
        View cur = v;
        while (cur.getParent() instanceof View) {
            View parent = (View) cur.getParent();
            if (parent instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) parent;
                if (g.getChildCount() > 0 && g.getChildAt(0) instanceof GlassBackdropView) {
                    GlassBackdropView candidate = (GlassBackdropView) g.getChildAt(0);
                    if (!candidate.waveOnly) return candidate;
                }
            }
            cur = parent;
        }
        return null;
    }

    static GlassBackdropView install(ViewGroup root, View column, GlassWidgets ui, boolean home) {
        return install(root, column, ui, home, false);
    }

    static GlassBackdropView installSecondary(ViewGroup root, View column, GlassWidgets ui) {
        return install(root, column, ui, false, true);
    }

    private static GlassBackdropView install(ViewGroup root, View column, GlassWidgets ui,
                                             boolean home, boolean secondary) {
        android.widget.LinearLayout hero = column.findViewById(R.id.neo_battery_card);
        removeBackdrop(root);
        removeBackdrop(hero);
        Context ctx = root.getContext();
        root.setBackgroundColor(NeoStyle.pageBg(ui.style));
        GlassSurface.configureCache(ui.watch);
        if (StyleChoice.solid(ui.style)) return null;
        GlassBackdropView view = new GlassBackdropView(ctx, ui, home, false);
        view.secondary = secondary;
        view.foregroundRef = root;
        view.contentRef = column;
        view.scrollRef = column.getParent() instanceof View ? (View) column.getParent() : null;
        root.addView(view, 0, new ViewGroup.LayoutParams(-1, -1));
        if (home && AppPrefs.glassMaterial(ctx) == AppPrefs.GLASS_MAT_WAVE && hero != null) {
            GlassBackdropView ribbonView = new GlassBackdropView(ctx, ui, true, true);
            int idx = hero.indexOfChild(hero.findViewById(R.id.glass_levels));
            hero.addView(ribbonView, Math.max(0, idx),
                    new android.widget.LinearLayout.LayoutParams(-1, ui.dp(ui.watch ? 24 : 52)));
            view.waveChild = ribbonView;
        }
        return view;
    }

    private GlassBackdropView waveChild;

    private GlassBackdropView(Context ctx, GlassWidgets ui, boolean home, boolean waveOnly) {
        super(ctx);
        this.waveOnly = waveOnly;
        dark = StyleChoice.night(ui.style);
        dive = NeoStyle.dive(ctx, ui.style);
        material = AppPrefs.glassMaterial(ctx);
        watch = ui.watch;
        d = ui.d;
        still = !NeoStyle.motion(ctx, ui.style);
        overexpose = !waveOnly && AppPrefs.glassOverexpose(ctx);
        cadence = new GlassMotion.Cadence(watch ? 30 : 60, !watch);
        blur = waveOnly ? null : new GlassMotion.BoxBlur(
                GlassMotion.blurRadius(material == AppPrefs.GLASS_MAT_LENS, watch));
        if (!waveOnly) {
            for (int i = 0; i < bubbles.length; i++) bubbles[i] = new Bubble();
        }
        if (material == AppPrefs.GLASS_MAT_WAVE) updateWaveTargets();
        screenPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN));

        // Saturation lift without fogging dark obsidian glass
        ColorMatrix sat = new ColorMatrix();
        sat.setSaturation(material == AppPrefs.GLASS_MAT_LENS ? 1.32f : 1.38f);
        float b = overexpose ? 1.14f : (dark ? 1.02f : 1.03f);
        ColorMatrix bright = new ColorMatrix(new float[]{
                b, 0, 0, 0, 0,
                0, b, 0, 0, 0,
                0, 0, b, 0, 0,
                0, 0, 0, 1, 0
        });
        sat.postConcat(bright);
        refractPaint.setColorFilter(new ColorMatrixColorFilter(sat));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void volume(float value) {
        float clamped = Math.max(0f, Math.min(1f, value));
        if (waveChild != null) waveChild.volume(clamped);
        if (material != AppPrefs.GLASS_MAT_WAVE || volume == clamped) return;
        volume = clamped;
        updateWaveTargets();
        stateChanged();
    }

    void mode(int value) {
        if (waveChild != null) waveChild.mode(value);
        connected = value >= 0;
        if (material != AppPrefs.GLASS_MAT_WAVE || mode == value) return;
        mode = value;
        updateWaveTargets();
        stateChanged();
    }

    private void stateChanged() {
        invalidate();
        if (!waveOnly) {
            refraction.changeScene();
            requestRefraction();
        }
    }

    void active(boolean foreground) {
        resumed = foreground;
        if (foreground) restoreIfNeeded();
        schedule();
    }

    private boolean running() {
        // The ribbon uses the main backdrop clock. There is only one callback per page.
        return !waveOnly && !still && resumed && visible && focused && screenOn && isAttachedToWindow()
                && isShown() && getWindowVisibility() == VISIBLE && ValueAnimator.areAnimatorsEnabled();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            posted = false;
            if (!running()) { cadence.reset(); return; }
            long now = SystemClock.uptimeMillis();
            int elapsedMs = cadence.advance(now);
            if (elapsedMs > 0) {
                float dt = Math.min(0.05f, elapsedMs * 0.001f);
                stepBubbles(dt);
                invalidate();
                if (waveChild != null && waveChild.visible) {
                    waveChild.stepSoundwave(dt);
                    GlassNode ribbon = nodes.get(waveChild);
                    if (ribbon == null || ribbon.visible(waveChild)) waveChild.invalidate();
                }
                boolean scrolling = now - scrollAt < 100L;
                if (refraction.advanceAmbient(now, scrolling)) requestRefraction();
                cadence.recordFrameWork(SystemClock.uptimeMillis() - now);
            }
            postTick();
        }
    };

    float opticalSweep() {
        if (still) return 0.28f;
        int scroll = scrollRef == null ? 0 : scrollRef.getScrollY();
        if (sweepElapsed != elapsed || sweepScroll != scroll) {
            sweepElapsed = elapsed;
            sweepScroll = scroll;
            float scrollNorm = scroll / Math.max(1f, 320f * d);
            sweepValue = (float) (0.5 + 0.5 * GlassMotion.sin(elapsed * 0.72 + scrollNorm * 1.45));
        }
        return sweepValue;
    }

    boolean isAnimated() {
        return !still;
    }

    WeakReference<GlassBackdropView> reference() { return self; }

    boolean owns(View host) { return nodes.containsKey(host); }

    // setBackground can replace a plain drawable without requesting layout (including
    // in Reduce Motion). Coalesce such bindings before the next display list is recorded.
    private ViewTreeObserver bindingObserver;

    private void clearBindingSync() {
        ViewTreeObserver observer = bindingObserver;
        bindingObserver = null;
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(bindingSync);
    }

    private final ViewTreeObserver.OnPreDrawListener bindingSync = new ViewTreeObserver.OnPreDrawListener() {
        @Override public boolean onPreDraw() {
            clearBindingSync();
            if (nodesDirty) requestRefraction();
            return true;
        }
    };

    void hostAdded() {
        if (nodesDirty) return;
        nodesDirty = true;
        if (!isAttachedToWindow() || bindingObserver != null) return;
        ViewTreeObserver observer = getViewTreeObserver();
        if (observer.isAlive()) {
            bindingObserver = observer;
            observer.addOnPreDrawListener(bindingSync);
        }
    }

    private void requestRefraction() {
        refraction.synced();
        blurDirty = true;
        invalidateGlassHost();
    }

    // Direct notification covers touch, flings, crown and overscroll. Tree notifications
    // additionally cover horizontal scrolling in SnapChipRow and ordinary scroll parents.
    private final ViewTreeObserver.OnScrollChangedListener scrollSync = this::onTreeScroll;
    private final ViewTreeObserver.OnGlobalLayoutListener layoutSync = this::onHostLayout;
    private boolean verticalNotified;

    void onHostScroll() {
        int sy = scrollRef == null ? 0 : scrollRef.getScrollY();
        float shift = contentRef == null ? 0f : contentRef.getTranslationY();
        if (sy == cachedScrollY && shift == cachedTranslation) return;
        if (sy != cachedScrollY) {
            verticalNotified = true;
            if (dive) {
                invalidate();
                if (diveBlurBmp == null) {
                    refraction.scroll(true);
                    blurDirty = true;
                }
            }
        }
        cachedScrollY = sy;
        cachedTranslation = shift;
        scrollAt = SystemClock.uptimeMillis();
        // Never trigger CPU BoxBlur on every scroll frame; cards slice the cached blur/Dive strip directly.
        invalidateGlassHost();
    }

    private void onTreeScroll() {
        onHostScroll();
        if (!verticalNotified) {
            int rowSum = 0;
            for (int i = 0; i < nodes.size(); i++) {
                SnapChipRow row = nodes.valueAt(i).row;
                if (row != null) rowSum += row.getScrollX();
            }
            if (rowSum != cachedRowScrollSum) {
                cachedRowScrollSum = rowSum;
                scrollAt = SystemClock.uptimeMillis();
                invalidateGlassHost();
            }
        }
        verticalNotified = false;
    }

    private void onHostLayout() {
        nodesDirty = true;
        if (contentRef != null && cachedContentHeight != contentRef.getHeight()) {
            cachedContentHeight = contentRef.getHeight();
            if (dive) {
                refraction.changeScene();
                invalidate();
            }
        }
        requestRefraction();
    }

    // Static offsets are collected once per layout. Read the changing scroll and translation
    // at use time, including the watch's elastic overscroll and nested horizontal chips.
    private final class GlassNode {
        int generation;
        float left, top, rowLeft;
        boolean inColumn, inScroll;
        SnapChipRow row;

        float x(View host) {
            return left + host.getTranslationX() - (inScroll ? scrollRef.getScrollX() : 0)
                    - (row == null ? 0 : row.getScrollX());
        }

        float y(View host) {
            return top + host.getTranslationY() + (inColumn ? contentRef.getTranslationY() : 0f)
                    - (inScroll ? scrollRef.getScrollY() : 0);
        }

        boolean visible(View host) {
            return intersects(x(host), y(host), host.getWidth(), host.getHeight()) && host.isShown();
        }

        boolean intersects(float x, float y, float w, float h) {
            float pad = 8f * d;
            float top = inScroll ? scrollRef.getTop() : 0;
            int height = inScroll ? scrollRef.getHeight() : getHeight();
            if (!GlassMotion.inViewport(y, h, top, height, pad)
                    || !GlassMotion.inViewport(x, w, 0, getWidth(), pad)) return false;
            return row == null || GlassMotion.inViewport(x, w, rowLeft, row.getWidth(), pad);
        }

    }

    private final OnAttachStateChangeListener nodeLifecycle = new OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) { nodesDirty = true; }

        @Override public void onViewDetachedFromWindow(View view) {
            nodes.remove(view);
            view.removeOnAttachStateChangeListener(this);
            if (view == waveChild) waveChild = null;
            nodesDirty = true;
        }
    };

    private void collectGlass(View v, float x, float y, boolean scrolling, boolean column,
                              SnapChipRow row, float rowLeft) {
        if (v == this) return;
        x += v.getLeft();
        y += v.getTop();
        if (v instanceof GlassBackdropView && ((GlassBackdropView) v).waveOnly) {
            waveChild = (GlassBackdropView) v;
        }
        if (v == waveChild || v.getBackground() instanceof GlassSurface || v instanceof GlassLevelsView
                || v instanceof NoiseSegmentedView || v instanceof VolumeBarView) {
            GlassNode node = nodes.get(v);
            if (node == null) {
                node = new GlassNode();
                nodes.put(v, node);
                v.addOnAttachStateChangeListener(nodeLifecycle);
            }
            node.generation = layoutGeneration;
            node.left = x;
            node.top = y;
            node.inScroll = scrolling;
            node.inColumn = column;
            node.row = row;
            node.rowLeft = rowLeft;
        }
        if (!(v instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) v;
        x += v.getTranslationX();
        if (v != contentRef) y += v.getTranslationY();
        if (v instanceof SnapChipRow) {
            row = (SnapChipRow) v;
            rowLeft = x;
        } else if (v != scrollRef) x -= v.getScrollX();
        if (v != scrollRef) y -= v.getScrollY();
        for (int i = 0; i < group.getChildCount(); i++) {
            collectGlass(group.getChildAt(i), x, y, scrolling || v == scrollRef,
                    column || v == contentRef, row, rowLeft);
        }
    }

    private void rebuildNodes() {
        layoutGeneration++;
        for (int i = 0; i < foregroundRef.getChildCount(); i++) {
            collectGlass(foregroundRef.getChildAt(i), 0f, 0f, false, false, null, 0f);
        }
        for (int i = nodes.size() - 1; i >= 0; i--) {
            if (nodes.valueAt(i).generation != layoutGeneration) {
                nodes.keyAt(i).removeOnAttachStateChangeListener(nodeLifecycle);
                nodes.removeAt(i);
            }
        }
        nodesDirty = false;
    }

    private void invalidateGlassHost() {
        if (foregroundRef == null || !isAttachedToWindow()) return;
        if (nodesDirty) rebuildNodes();
        for (int i = 0; i < nodes.size(); i++) {
            View host = nodes.keyAt(i);
            if (nodes.valueAt(i).visible(host)) host.invalidate();
        }
    }

    private void schedule() {
        if (!running()) {
            if (posted) removeCallbacks(tick);
            posted = false;
            cadence.reset();
            refraction.synced();
        } else if (!posted) {
            cadence.advance(SystemClock.uptimeMillis());
            postTick();
        }
    }

    private void postTick() {
        posted = true;
        postOnAnimation(tick);
    }

    static boolean isScreenOn(View view) {
        Display display = view.getDisplay();
        int state = display == null ? Display.STATE_UNKNOWN : display.getState();
        return state != Display.STATE_OFF && state != Display.STATE_DOZE
                && state != Display.STATE_DOZE_SUSPEND;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        screenOn = isScreenOn(this);
        if (!waveOnly && foregroundRef != null) {
            nodesDirty = true;
            getViewTreeObserver().addOnGlobalLayoutListener(layoutSync);
            getViewTreeObserver().addOnScrollChangedListener(scrollSync);
            if (scrollRef instanceof AppScrollView) ((AppScrollView) scrollRef).bindGlassBackdrop(this);
        }
        focused = hasWindowFocus();
        visible = isShown();
        restoreIfNeeded();
        schedule();
    }

    @Override public void onScreenStateChanged(int state) {
        super.onScreenStateChanged(state);
        screenOn = state == SCREEN_STATE_ON;
        restoreIfNeeded();
        schedule();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        focused = hasFocus;
        schedule();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        visible = visibility == VISIBLE && isShown();
        schedule();
        if (visibility != VISIBLE) releaseBitmaps();
        else restoreIfNeeded();
    }

    @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        visible = visibility == VISIBLE && isShown();
        schedule();
    }

    @Override public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        visible = isVisible;
        schedule();
        if (isVisible) restoreIfNeeded();
        else releaseBitmaps();
    }

    private void restoreIfNeeded() {
        if (waveOnly || !visible || !screenOn || !isAttachedToWindow() || getWindowVisibility() != VISIBLE
                || getWidth() <= 0 || getHeight() <= 0 || baseBmp != null) return;
        ensureBitmaps(getWidth(), getHeight());
        invalidate();
        requestRefraction();
    }

    void trimMemory(int level) {
        if (level < ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return;
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN || !screenOn || !visible
                || getWindowVisibility() != VISIBLE || !resumed) {
            releaseBitmaps();
        }
    }

    @Override protected void onDetachedFromWindow() {
        clearBindingSync();
        if (!waveOnly) {
            ViewTreeObserver observer = getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnScrollChangedListener(scrollSync);
                observer.removeOnGlobalLayoutListener(layoutSync);
            }
            if (scrollRef instanceof AppScrollView) ((AppScrollView) scrollRef).unbindGlassBackdrop(this);
            for (int i = 0; i < nodes.size(); i++) {
                nodes.keyAt(i).removeOnAttachStateChangeListener(nodeLifecycle);
            }
            nodes.clear();
            nodesDirty = true;
        }
        visible = false;
        schedule();
        releaseBitmaps();
        super.onDetachedFromWindow();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        releaseBitmaps();
        if (w <= 0 || h <= 0) return;
        if (waveOnly) {
            buildSoundwaveShaders(w, h);
            return;
        }
        if (!initialized) {
            seedBubbles(w, h);
            initialized = true;
        } else if (oldW > 0 && oldH > 0) {
            float sx = w / (float) oldW, sy = h / (float) oldH;
            for (int i = 0; i < bubbleCount; i++) {
                bubbles[i].baseX *= sx;
                bubbles[i].x *= sx;
                bubbles[i].y *= sy;
                bubbles[i].popY *= sy;
            }
        }
        nodesDirty = true;
        if (isAttachedToWindow() && visible && screenOn) ensureBitmaps(w, h);
    }

    private void releaseBitmaps() {
        // Recorded HWUI display lists can still reference these pixels. Drop our ownership
        // instead of recycling a Bitmap that another render thread may be consuming.
        baseBmp = diveBlurBmp = raysBmp = blurBmp = null;
        for (int i = 0; i < sprites.length; i++) {
            sprites[i] = spritesDark[i] = null;
        }
        allocationFailed = false;
        blurDirty = true;
        overexposeSeeded = false;
        refraction.changeScene();
        blurCanvas = null;
        blurPixels = blurTemp = null;
        blurW = blurH = 0;
    }

    private void ensureBitmaps(int w, int h) {
        if (waveOnly || w <= 0 || h <= 0 || allocationFailed) return;
        try {
            if (baseBmp == null || baseBmp.isRecycled()) {
                int bw, bh;
                float drawW = w, drawH = h;
                if (dive) {
                    bw = Math.max(96, Math.min(256, w / 2));
                    bh = Math.max(384, Math.min(896, Math.round(h * 1.1f)));
                    drawW = bw;
                    drawH = bh;
                } else {
                    double scale = Math.min(1.0, Math.sqrt((512d * 512d) / ((long) w * h)));
                    bw = Math.max(1, (int) Math.round(w * scale));
                    bh = Math.max(1, (int) Math.round(h * scale));
                }
                baseBmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(baseBmp);
                if (!dive) c.scale(bw / (float) w, bh / (float) h);
                GlassBackdropArt.renderBaseBackdrop(c, p, drawW, drawH, material, dark, dive);
                // These pages have no volume ribbon. Bake its strands once into the refracted scene.
                if (secondary && material == GlassOptions.WAVE) {
                    int band = Math.max(1, Math.round(Math.min(drawW * .48f, drawH * .39f)));
                    buildSoundwaveShaders((int) drawW, band);
                    int save = c.save();
                    c.translate(0, drawH * (dive ? .32f : .44f) - band * .5f);
                    drawSoundwave(c, drawW, band);
                    c.restoreToCount(save);
                    p.setAlpha(255);
                    p.setStyle(Paint.Style.FILL);
                }
                baseBmp.prepareToDraw();
            }
            if (sprites[0] == null || sprites[0].isRecycled()) {
                int[][][] pal = (material == AppPrefs.GLASS_MAT_AZURE && dark)
                        ? GlassBackdropArt.PAL_AZURE_DARK : (dark ? GlassBackdropArt.PAL_DARK : GlassBackdropArt.PAL_LIGHT);
                int size = watch ? 96 : 128;
                for (int i = 0; i < 4; i++) {
                    sprites[i] = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                    Canvas sc = new Canvas(sprites[i]);
                    GlassBackdropArt.renderBubbleSprite(sc, size, pal[i], dark);
                    sprites[i].setHasMipMap(true);
                    sprites[i].prepareToDraw();
                }
                if (dive) {
                    for (int i = 0; i < 4; i++) {
                        spritesDark[i] = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                        Canvas sc = new Canvas(spritesDark[i]);
                        GlassBackdropArt.renderBubbleSprite(sc, size, GlassBackdropArt.PAL_AZURE_DARK[i], true);
                        spritesDark[i].setHasMipMap(true);
                        spritesDark[i].prepareToDraw();
                    }
                }
            }
            if ((material == AppPrefs.GLASS_MAT_POLAR || material == AppPrefs.GLASS_MAT_AZURE)
                    && (raysBmp == null || raysBmp.isRecycled())) {
                int rw = Math.max(96, Math.min(240, w / 2));
                int rh = Math.max(96, Math.min(360, h / 2));
                raysBmp = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888);
                Canvas rc = new Canvas(raysBmp);
                rc.scale(rw / (float) w, rh / (float) h);
                if (material == AppPrefs.GLASS_MAT_POLAR) {
                    GlassBackdropArt.renderCauchyPrism(rc, rayPath, w, h, dark, watch);
                } else {
                    GlassBackdropArt.renderOceanGodRays(rc, rayPath, w, h, dark);
                }
                raysBmp.prepareToDraw();
            }
            if (blurBmp == null || blurBmp.isRecycled()) {
                int div = watch ? 6 : 8;
                blurW = Math.max(48, Math.min(140, w / div));
                blurH = Math.max(48, Math.min(260, h / div));
                blurBmp = Bitmap.createBitmap(blurW, blurH, Bitmap.Config.ARGB_8888);
                blurCanvas = new Canvas(blurBmp);
                blurPixels = new int[blurW * blurH];
                blurTemp = new int[blurW * blurH];
                blurDirty = true;
            }
            if (dive && (diveBlurBmp == null || diveBlurBmp.isRecycled())) {
                int dh = Math.max(96, Math.min(520, Math.round(blurH * 2.4f)));
                diveBlurBmp = GlassBackdropArt.bakeBlurredStrip(baseBmp, blurW, dh, blur);
            }
        } catch (OutOfMemoryError oom) {
            releaseBitmaps();
            allocationFailed = true;
            android.util.Log.w("GlassBackdrop", "Cannot allocate scene buffers until next resize or resume", oom);
        }
    }

    /** Seed lush visible bubbles immediately (first frame already looks gorgeous!) + rising vanguards */
    private void seedBubbles(float w, float h) {
        bubbleCount = 0;
        elapsed = 0f;
        turbClock = 0f;
        nextClusterAt = 0.9f;
        clusterCursor = 0;
        float unit = Math.min(w, h);
        // Immediate crystal snapshot across the viewport (matches bubbles.js getStillSnapshot)
        float[][] initial = {
                {0.24f, 0.72f, 0.165f, 0, 0.5f},
                {0.37f, 0.80f, 0.082f, 1, 1.3f},
                {0.76f, 0.54f, 0.175f, 1, 2.1f},
                {0.64f, 0.62f, 0.082f, 2, 3.0f},
                {0.20f, 0.34f, 0.145f, 2, 4.1f},
                {0.80f, 0.25f, 0.125f, 3, 5.0f},
                {0.50f, 0.92f, 0.095f, 0, 1.7f}
        };
        for (float[] it : initial) {
            Bubble b = addBubble();
            if (b == null) break;
            b.baseX = b.x = w * it[0];
            b.y = h * it[1];
            b.r = unit * it[2];
            b.vy = (0.20f + 0.05f * (bubbleCount % 3)) * unit;
            b.curVy = -b.vy;
            b.vx = 0f;
            b.swayA = unit * 0.032f;
            b.swayF = 0.78f + (bubbleCount % 3) * 0.22f;
            b.phase = it[4];
            b.phB = it[4] * 1.4f;
            b.phC = it[4] * 2.1f;
            b.pal = (int) it[3];
            b.age = 1.6f;
            b.popY = h * (0.02f + (bubbleCount % 5) * 0.011f);
            b.dying = false;
        }
    }

    private Bubble addBubble() {
        if (bubbleCount >= MAX_BUBBLES) return null;
        Bubble b = bubbles[bubbleCount];
        bubbleCount++;
        return b;
    }

    private void spawnCluster(float w, float h, boolean sparse) {
        float unit = Math.min(w, h);
        float anchor = LANES[clusterCursor % LANES.length];
        int palBase = clusterCursor % 4;
        clusterCursor++;

        float cx = w * anchor + (float) GlassMotion.sin(clusterCursor * 2.4) * (unit * 0.055f);
        int count = sparse ? (2 + (clusterCursor % 2)) : (3 + (clusterCursor % 3));
        for (int i = 0; i < count; i++) {
            Bubble b = addBubble();
            if (b == null) break;
            boolean hero = i == 0;
            boolean mid = i == 1 || i == 2;
            float r = hero
                    ? unit * (0.140f + ((clusterCursor * 9) % 16) * 0.0038f)
                    : mid
                    ? unit * (0.065f + ((clusterCursor * 7 + i * 7) % 13) * 0.0032f)
                    : unit * (0.026f + ((clusterCursor * 5 + i * 5) % 8) * 0.003f);
            float spreadX = hero ? 0f : (float) Math.cos(i * 2.25 + clusterCursor) * (unit * (0.08f + i * 0.045f));
            float spreadY = (i * 0.08f + (i % 2) * 0.05f) * unit;
            b.baseX = b.x = Math.max(r * 0.6f, Math.min(w - r * 0.6f, cx + spreadX));
            b.y = h + r + spreadY;
            b.r = r;
            float spd = (hero ? 0.22f : mid ? 0.27f : 0.33f) * unit;
            b.vy = spd + ((i * 7 + clusterCursor * 3) % 12) * (unit * 0.004f);
            b.curVy = -b.vy;
            b.vx = 0f;
            b.swayA = unit * (0.025f + (i % 3) * 0.015f);
            b.swayF = 0.72f + (i % 4) * 0.22f;
            b.phase = clusterCursor * 1.4f + i * 1.8f;
            b.phB = clusterCursor * 2.3f + i * 1.1f;
            b.phC = clusterCursor * 0.9f + i * 2.9f;
            b.pal = (palBase + (i == 2 ? 1 : i == 3 ? 2 : 0)) % 4;
            b.age = 0f;
            b.popY = h * (0.015f + ((clusterCursor * 3 + i * 5) % 10) * 0.006f);
            b.dying = false;
            b.dieT = 0f;
        }
    }

    private void triggerDissolve(Bubble b) {
        if (b.dying) return;
        b.dying = true;
        b.dieT = 0f;
        b.dieDur = b.r >= 28f * d ? 0.50f : 0.40f;
        updateDissolve(b);
        b.sparkCount = b.r >= 24f * d ? 7 : 5;
        for (int i = 0; i < b.sparkCount; i++) {
            float angle = (float) ((i / (double) b.sparkCount) * Math.PI * 2 + b.phase * 0.7 + (i % 2) * 0.25);
            b.sparkCos[i] = (float) Math.cos(angle);
            b.sparkSin[i] = (float) Math.sin(angle);
            b.sparkDist[i] = 0.95f + (i % 3) * 0.38f;
            b.sparkSize[i] = Math.max(1.2f * d, Math.min(3.0f * d, b.r * (0.065f + (i % 2) * 0.025f)));
        }
    }

    // Compute once per simulation step, even if several scroll frames draw the same burst.
    private static void updateDissolve(Bubble b) {
        float u = Math.min(1f, b.dieT / Math.max(0.01f, b.dieDur));
        b.swelling = u < 0.36f;
        float k = b.swelling ? u / 0.36f : (u - 0.36f) / 0.64f;
        b.dissolveK = k;
        b.dissolveEase = 1f - (float) Math.pow(1f - k, b.swelling ? 2.2 : 2.4);
        b.dissolveFade = b.swelling ? 1f - 0.35f * k : (float) Math.pow(1f - k, 1.75);
    }

    private void removeBubble(int index) {
        Bubble dead = bubbles[index];
        System.arraycopy(bubbles, index + 1, bubbles, index, bubbleCount - 1 - index);
        bubbles[--bubbleCount] = dead;
    }

    private void stepBubbles(float dt) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (material == AppPrefs.GLASS_MAT_WAVE) {
            float vNorm = connected ? volume : 0.1f;
            float chaosPx = chaosScale * Math.min(w, h);
            elapsed += dt * (0.7f + 1.8f * vNorm);
            turbClock += dt * (0.9f + 2.5f * vNorm);
            if (elapsed >= nextClusterAt) {
                spawnCluster(w, h, false);
                nextClusterAt = elapsed + Math.max(0.65f, 1.65f - 0.9f * vNorm);
            }
            if (smoothDt != dt) {
                smoothDt = dt;
                smooth = 1f - (float) Math.exp(-dt * smoothRate);
            }
            for (int i = bubbleCount - 1; i >= 0; i--) {
                Bubble b = bubbles[i];
                if (b.dying) {
                    b.dieT += dt;
                    b.y -= 14f * d * dt;
                    if (b.dieT >= b.dieDur) removeBubble(i);
                    else updateDissolve(b);
                    continue;
                }
                b.age += dt;
                float ix = (float) (GlassMotion.sin(turbClock * 1.45 + b.phase)
                        + 0.65 * GlassMotion.sin(turbClock * 2.55 + b.phB + 1.5708)
                        + 0.42 * GlassMotion.sin(turbClock * 4.10 + b.phC));
                float iy = (float) (GlassMotion.sin(turbClock * 2.15 + b.phB + 1.5708) * 0.65
                        + 0.45 * GlassMotion.sin(turbClock * 3.65 + b.phase));
                b.vx += (ix * chaosPx - b.vx) * smooth;
                b.curVy += (-(b.vy * speedMul) + iy * chaosPx * 0.48f - b.curVy) * smooth;
                b.x += b.vx * dt;
                b.y += b.curVy * dt;
                if (b.x < b.r * 0.5f) { b.x = b.r * 0.5f; b.vx = Math.abs(b.vx) * 0.85f; }
                if (b.x > w - b.r * 0.5f) { b.x = w - b.r * 0.5f; b.vx = -Math.abs(b.vx) * 0.85f; }
                if (b.y <= b.popY) triggerDissolve(b);
            }
            return;
        }
        boolean sparse = material == AppPrefs.GLASS_MAT_AZURE && dark;
        float stepDt = dt * (sparse ? 0.54f : 0.92f);
        elapsed += stepDt;
        if (elapsed >= nextClusterAt) {
            spawnCluster(w, h, sparse);
            nextClusterAt = elapsed + (sparse ? 2.1f : 1.55f);
        }
        for (int i = bubbleCount - 1; i >= 0; i--) {
            Bubble b = bubbles[i];
            if (b.dying) {
                b.dieT += dt;
                b.y -= 12f * d * dt;
                if (b.dieT >= b.dieDur) removeBubble(i);
                else updateDissolve(b);
                continue;
            }
            b.age += stepDt;
            b.y -= b.vy * stepDt;
            b.x = b.baseX + (float) GlassMotion.sin(b.age * b.swayF + b.phase) * b.swayA;
            if (b.y <= b.popY) triggerDissolve(b);
        }
    }

    private void drawScene(Canvas c, float w, float h, boolean fullDetail) {
        float diveDepth = 0f;
        int baseAlphaPaint = (!fullDetail && overexpose) ? 28 : 255;
        if (dive) {
            float canvasH = h * 2.4f;
            diveDepth = GlassMotion.diveDepth(h, contentRef == null ? 0 : contentRef.getHeight(),
                    scrollRef == null ? 0 : scrollRef.getScrollY());
            float offsetY = -diveDepth * (canvasH - h);
            if (baseBmp != null && !baseBmp.isRecycled()) {
                dst.set(0f, offsetY, w, offsetY + canvasH);
                imagePaint.setAlpha(baseAlphaPaint);
                c.drawBitmap(baseBmp, null, dst, imagePaint);
            } else {
                c.save();
                c.translate(0f, offsetY);
                GlassBackdropArt.renderBaseBackdrop(c, p, w, canvasH, material, dark, true);
                c.restore();
            }
        } else if (baseBmp != null && !baseBmp.isRecycled()) {
            dst.set(0, 0, w, h);
            imagePaint.setAlpha(baseAlphaPaint);
            c.drawBitmap(baseBmp, null, dst, imagePaint);
        } else {
            GlassBackdropArt.renderBaseBackdrop(c, p, w, h, material, dark, false);
        }

        // Sea-snow motes for Azure Dark or Dive lower abyssal scroll zone
        if (fullDetail && ((material == AppPrefs.GLASS_MAT_AZURE && dark) || (dive && diveDepth > 0.25f))) {
            float abyssA = dive ? Math.min(1f, (diveDepth - 0.25f) / 0.55f) : 1f;
            screenPaint.setStyle(Paint.Style.FILL);
            for (int m = 0; m < 22; m++) {
                float mx = ((m * 97.3f + (float) GlassMotion.sin(elapsed * 0.25 + m) * 18f) % w + w) % w;
                float my = ((m * 131.7f - elapsed * (4.2f + (m % 5) * 1.4f) * d) % h + h) % h;
                float df = Math.max(0.06f, 1f - (my / h) * 0.88f);
                float tw = 0.45f + 0.55f * (float) GlassMotion.sin(elapsed * 0.85 + m * 1.7);
                screenPaint.setColor(((int) (106 * df * tw * abyssA) << 24) | 0xB0EAFF);
                c.drawCircle(mx, my, (0.85f + (m % 3) * 0.45f) * d * 0.65f, screenPaint);
            }
        }

        // Blown-crystal bubbles (smoothly crossfade shallow -> bioluminescent deep-sea bubbles in Dive!)
        float baseAlpha = (material == AppPrefs.GLASS_MAT_AZURE && dark) ? 0.76f : 1.0f;
        int[][][] palList = (material == AppPrefs.GLASS_MAT_AZURE && dark)
                ? GlassBackdropArt.PAL_AZURE_DARK
                : ((dark || (dive && diveDepth > 0.52f)) ? GlassBackdropArt.PAL_DARK : GlassBackdropArt.PAL_LIGHT);
        for (int i = 0; i < bubbleCount; i++) {
            Bubble b = bubbles[i];
            if (b.dying) {
                if (fullDetail) drawDissolvingBubble(c, b, palList[b.pal & 3], baseAlpha);
                continue;
            }
            float entry = Math.min(1f, Math.max(0.15f, (h + b.r * 0.9f - b.y) / Math.max(1f, b.r * 1.4f)));
            int alpha = Math.min(255, Math.max(0, Math.round(255f * baseAlpha * entry)));
            Bitmap sp = (dive && diveDepth > 0.52f && spritesDark[b.pal & 3] != null && !spritesDark[b.pal & 3].isRecycled())
                    ? spritesDark[b.pal & 3] : sprites[b.pal & 3];
            if (sp != null && !sp.isRecycled()) {
                float squish = 1f + (float) GlassMotion.sin(b.age * 2.1 + b.phase) * 0.018f;
                float rx = b.r / squish, ry = b.r * squish;
                dst.set(b.x - rx, b.y - ry, b.x + rx, b.y + ry);
                imagePaint.setAlpha(alpha);
                c.drawBitmap(sp, null, dst, imagePaint);
            }
        }

        // Cauchy prism sunbeam (Polarized) or volumetric god-rays (Azure) with gentle water-refraction sway
        if (raysBmp != null && !raysBmp.isRecycled()) {
            float swayX = still ? 0f : (float) GlassMotion.sin(elapsed * 0.52) * w * 0.022f;
            float breath = still ? 1f : 0.82f + 0.18f * (float) GlassMotion.sin(elapsed * 0.68);
            dst.set(swayX, 0, w + swayX, h);
            Paint rp = (dark || (dive && diveDepth > 0.45f)) ? screenPaint : imagePaint;
            rp.setAlpha(Math.round(255 * breath));
            c.drawBitmap(raysBmp, null, dst, rp);
        }
    }

    private void drawDissolvingBubble(Canvas c, Bubble b, int[][] pal, float baseAlpha) {
        float k = b.dissolveK;
        float ease = b.dissolveEase;
        float fade = b.dissolveFade * baseAlpha;
        p.setShader(null);
        if (b.swelling) {
            float r = b.r * (1f + 0.16f * ease);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1.2f * d, b.r * 0.055f * (1f - 0.3f * k)));
            p.setColor((Math.round((dark ? 210 : 245) * fade) << 24) | 0xFFFFFF);
            c.drawCircle(b.x, b.y, r, p);
        } else {
            float easeOut = ease;
            int[] rgb = pal[dark ? 2 : 1];
            float ringR = b.r * (1.16f + 0.36f * easeOut);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(0.8f * d, (2.2f - 1.5f * k) * d));
            p.setColor((Math.round((dark ? 148 : 132) * fade) << 24)
                    | (rgb[0] << 16) | (rgb[1] << 8) | rgb[2]);
            c.drawCircle(b.x, b.y, ringR, p);

            p.setStyle(Paint.Style.FILL);
            p.setColor((Math.round((dark ? 218 : 242) * fade) << 24) | (dark ? 0xE8F8FF : 0xFFFFFF));
            for (int i = 0; i < b.sparkCount; i++) {
                float dist = b.r * (0.98f + easeOut * 0.62f * b.sparkDist[i]);
                float sx = b.x + b.sparkCos[i] * dist;
                float sy = b.y + b.sparkSin[i] * dist - easeOut * 6f * d;
                float sr = b.sparkSize[i] * (1f - 0.55f * k);
                c.drawCircle(sx, sy, sr, p);
            }
        }
    }

    /** Refresh low-res blurred backdrop snapshot for foreground GlassSurface refraction */
    private void updateBlurFrame() {
        if (!blurDirty || blurBmp == null || blurBmp.isRecycled() || blurCanvas == null) return;
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        blurDirty = false;
        // Scrolling a stationary non-Dive scene changes the sample rect, not its pixels.
        if (!refraction.consumeScene()) return;
        blurCanvas.save();
        blurCanvas.scale(blurW / (float) w, blurH / (float) h);
        if (overexpose && !overexposeSeeded) {
            overexposeSeeded = true;
            blurCanvas.drawColor(NeoStyle.pageBg(StyleChoice.glass(dark, false)));
            for (int pass = 0; pass < 4; pass++) drawScene(blurCanvas, w, h, false);
        } else {
            drawScene(blurCanvas, w, h, false);
        }
        blurCanvas.restore();
        blurBmp.getPixels(blurPixels, 0, blurW, 0, 0, blurW, blurH);
        blur.apply(blurPixels, blurTemp, blurW, blurH);
        blurBmp.setPixels(blurPixels, 0, blurW, 0, 0, blurW, blurH);
    }

    /** Called by GlassSurface inside its rounded clip to draw real frosted/magnified backdrop refraction */
    boolean drawRefracted(Canvas c, View host, RectF cardFrame, float offsetX, float offsetY, boolean convex) {
        if (waveOnly || host == null || getWidth() <= 0 || getHeight() <= 0) return false;
        GlassNode node = nodes.get(host);
        if (node == null) return false;
        float rx = offsetX + cardFrame.left + node.x(host);
        float ry = offsetY + cardFrame.top + node.y(host);
        if (!node.intersects(rx, ry, cardFrame.width(), cardFrame.height())) return false;

        boolean scrolling = SystemClock.uptimeMillis() - scrollAt < 100L;
        // During Dive scroll, slice directly from the pre-blurred 2.4x strip: zero CPU blur on UI thread.
        if (dive && (scrolling || still) && diveBlurBmp != null && !diveBlurBmp.isRecycled()) {
            int dw = diveBlurBmp.getWidth(), dh = diveBlurBmp.getHeight();
            float vh = getHeight();
            float diveDepth = GlassMotion.diveDepth(vh, contentRef == null ? 0 : contentRef.getHeight(),
                    scrollRef == null ? 0 : scrollRef.getScrollY());
            float canvasH = vh * 2.4f;
            float offsetInCanvas = diveDepth * (canvasH - vh);
            float sx = dw / (float) getWidth();
            float sy = dh / canvasH;
            float mag = convex ? 0.94f : 0.97f;
            float cx = (rx + cardFrame.width() * 0.5f) * sx;
            float cy = (ry + offsetInCanvas + cardFrame.height() * 0.5f) * sy;
            float hw = cardFrame.width() * 0.5f * sx * mag;
            float hh = cardFrame.height() * 0.5f * sy * mag;
            int l = Math.max(0, Math.min(dw - 1, Math.round(cx - hw)));
            int t = Math.max(0, Math.min(dh - 1, Math.round(cy - hh)));
            int r = Math.max(l + 1, Math.min(dw, Math.round(cx + hw)));
            int b = Math.max(t + 1, Math.min(dh, Math.round(cy + hh)));
            srcRect.set(l, t, r, b);
            c.drawBitmap(diveBlurBmp, srcRect, cardFrame, refractPaint);
            if (secondary) c.drawColor(0xB3E6F4FF);
            return true;
        }

        if (blurBmp == null || blurBmp.isRecycled()) return false;
        if (blurDirty && !scrolling) updateBlurFrame();

        float sx = blurW / (float) getWidth();
        float sy = blurH / (float) getHeight();
        float mag = convex ? 0.94f : 0.97f; // slight convex magnification zooms source inward
        float cx = (rx + cardFrame.width() * 0.5f) * sx;
        float cy = (ry + cardFrame.height() * 0.5f) * sy;
        float hw = cardFrame.width() * 0.5f * sx * mag;
        float hh = cardFrame.height() * 0.5f * sy * mag;

        int l = Math.max(0, Math.min(blurW - 1, Math.round(cx - hw)));
        int t = Math.max(0, Math.min(blurH - 1, Math.round(cy - hh)));
        int r = Math.max(l + 1, Math.min(blurW, Math.round(cx + hw)));
        int b = Math.max(t + 1, Math.min(blurH, Math.round(cy + hh)));
        srcRect.set(l, t, r, b);
        c.drawBitmap(blurBmp, srcRect, cardFrame, refractPaint);
        // Secondary forms keep dark ink along the whole Dive scroll, even over the abyss.
        if (secondary && dive) c.drawColor(0xB3E6F4FF);
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (waveOnly) {
            drawSoundwave(c, w, h);
            return;
        }
        if (baseBmp == null) ensureBitmaps(w, h);
        drawScene(c, w, h, true);
        // The first visible refracting card consumes the snapshot. With no consumers
        // we skip the software draw, pixel transfer and both rounds of filtering.
    }

    // ---------------- 21-strand multi-fiber silk soundwave (soundwave.js) ----------------

    private void buildSoundwaveShaders(int w, int h) {
        int[][] cols = dark ? new int[][]{
                {0x003C96F0, 0xFF1C64EB, 0xFF22B8EE, 0xFF88DCFF, 0xFF3B82FF, 0x003C96F0},
                {0x003C96F0, 0xFF248EFF, 0xFF38E0F8, 0xFFC8F0FF, 0xFF4898FF, 0x003C96F0},
                {0x003C96F0, 0xFF44B0FF, 0xFF78ECFF, 0xFFF0FAFF, 0xFF62C4FF, 0x003C96F0}
        } : new int[][]{
                {0x003C96F0, 0xFF2482F2, 0xFF22BCE8, 0xFF68D8F2, 0xFF4C7EF0, 0x003C96F0},
                {0x003C96F0, 0xFF0074EA, 0xFF00B4E8, 0xFF4AD4EE, 0xFF3A72EC, 0x003C96F0},
                {0x003C96F0, 0xFF0064DA, 0xFF00A4E6, 0xFF38C8EE, 0xFF3268E6, 0x003C96F0}
        };
        float[] stops = {0f, 0.12f, 0.38f, 0.64f, 0.88f, 1f};
        for (int i = 0; i < 3; i++) {
            swGrad[i] = new LinearGradient(w * 0.04f, 0, w * 0.96f, 0, cols[i], stops, EDGE);
        }
        swMist = new RadialGradient(w * 0.5f, h * 0.5f, Math.max(1f, w * 0.42f),
                0x3630B4F8, 0x0030B4F8, EDGE);
    }

    private void updateWaveTargets() {
        if (!waveOnly) {
            float vNorm = connected ? volume : 0.1f;
            speedMul = 0.45f + 2.6f * (float) Math.pow(vNorm, 1.3);
            chaosScale = 0.05f + 0.55f * (float) Math.pow(vNorm, 1.45);
            smoothRate = 5f + 7f * vNorm;
            smoothDt = -1f;
            return;
        }
        float vNorm = connected ? volume : 0.08f;
        targetAmp = connected
                ? (mode == TwsClient.MODE_TRANS ? 1.05f : mode == TwsClient.MODE_ANC ? 0.84f : 0.44f)
                * (0.28f + 1.05f * (float) Math.pow(vNorm, 0.9))
                : 0.14f;
        targetFreq = (mode == TwsClient.MODE_ANC ? 1.28f : mode == TwsClient.MODE_TRANS ? 0.92f : 0.72f) + 0.34f * vNorm;
        targetSpeed = (0.58f + 1.48f * (float) Math.pow(vNorm, 1.15)) * (mode == TwsClient.MODE_ANC ? 1.1f : 0.95f);
        targetGlow = 0.45f + 0.65f * vNorm;
    }

    private void stepSoundwave(float dt) {
        if (waveDt != dt) {
            waveDt = dt;
            waveSmooth = 1f - (float) Math.exp(-dt * 6.5);
        }
        float s = waveSmooth;
        swAmp += (targetAmp - swAmp) * s;
        swFreq += (targetFreq - swFreq) * s;
        swSpeed += (targetSpeed - swSpeed) * s;
        swGlow += (targetGlow - swGlow) * s;
        swT += dt * swSpeed;
    }

    private void drawSoundwave(Canvas c, float w, float h) {
        float midY = h * 0.5f;
        float maxLift = h * 0.42f;

        p.setStyle(Paint.Style.FILL);
        p.setShader(swMist);
        p.setAlpha(Math.round(255 * swGlow * (connected ? 1f : 0.25f)));
        c.drawRect(0, 0, w, h, p);

        // 3 ribbons with 6-8 silky intertwined fibers each (21 strands total!)

        p.setStyle(Paint.Style.STROKE);
        for (int r = 0; r < 3; r++) {
            float f1 = WAVE_F1[r] * swFreq, f2 = WAVE_F2[r] * swFreq;
            float ph = swT * WAVE_SPEED[r] * WAVE_DIRS[r];
            float ampScale = Math.max(0.14f, Math.min(1.15f, swAmp + 0.16f));
            for (int i = 0; i <= WAVE_SAMPLES; i++) {
                float u = WAVE_U[i];
                float win = WAVE_WIN[i];
                double ang = u * Math.PI * 2.0;
                double w1 = GlassMotion.sin(ang * f1 + ph + WAVE_P1[r]);
                double w2 = GlassMotion.sin(ang * f2 - ph * 0.72 + WAVE_P2[r]) * 0.42;
                float center = (float) ((w1 + w2) * 0.56 * win * maxLift * swAmp * WAVE_AMP[r]);
                double twist = GlassMotion.sin(ang * (f1 * 0.65) - ph * 0.88 + WAVE_P2[r]);
                float halfW = (float) ((0.32 + 0.68 * Math.abs(twist)) * maxLift * WAVE_THICK[r] * win * ampScale);
                float dir = twist >= 0 ? 1f : -1f;
                topPts[i] = midY + center - halfW * dir;
                botPts[i] = midY + center + halfW * dir;
            }
            p.setShader(swGrad[r]);
            int fc = WAVE_FIBERS[r];
            for (int f = 0; f < fc; f++) {
                float frac = f / (float) Math.max(1, fc - 1);
                float edgeBoost = 1f - Math.abs(frac - 0.5f) * 1.1f;
                p.setAlpha(Math.min(255, Math.round((secondary ? 106 : 255) * WAVE_ALPHA[r] * (0.34f + 0.66f * edgeBoost))));
                p.setStrokeWidth((f == 0 || f == fc - 1 ? 1.2f : 0.75f) * d);
                wavePath.rewind();
                for (int i = 0; i <= WAVE_SAMPLES; i++) {
                    float x = WAVE_U[i] * w;
                    float y = topPts[i] + (botPts[i] - topPts[i]) * frac;
                    if (i == 0) wavePath.moveTo(x, y);
                    else wavePath.lineTo(x, y);
                }
                c.drawPath(wavePath, p);
            }
        }
        p.setShader(null);
    }
}
