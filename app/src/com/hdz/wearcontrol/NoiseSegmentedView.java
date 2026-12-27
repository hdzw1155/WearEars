package com.hdz.wearcontrol;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * 噪声控制: 一体式胶囊滑档器(与磁贴 segmented 同一套视觉).
 *
 * <p>交互:
 * <ul>
 *   <li>点一下: 选中被点的那一段, 滑块用弹簧滑过去(一次轻微回弹);</li>
 *   <li>按住左右拖: 滑块跟着手指走, 跨段时给一次触觉; 松手弹到最近的一段;</li>
 *   <li>没连过耳机(没有档位数据)时: 只画槽, 不画滑块, 三段全灰.</li>
 * </ul>
 * 纯 Java 8, 不引任何第三方库: 弹簧是手写的阻尼积分, 每帧由 Choreographer 推进.
 */
public class NoiseSegmentedView extends View {

    /** 三段顺序与磁贴一致: 关闭 / 通透 / 降噪 */
    private static final int[] MODES = {
            TwsClient.MODE_OFF, TwsClient.MODE_TRANS, TwsClient.MODE_ANC};
    private int[] visibleModes = MODES;
    private int noiseCaps;
    private static final int[] PRESSED = {android.R.attr.state_pressed};
    private static final int[] REST = {};
    private boolean glass, still, glassActive, panelActive, screenOn = true;
    private GlassSurface slider;

    /** 槽/滑块/未选中文字, 两套界面用 setPalette 切换 */
    private int colorTrough = 0xFF1E1E21;
    private int colorPill = 0xFF2B6CB0;
    private int colorSelected = 0xFFFFFFFF;
    private int colorIdle = 0x99F2F2F5;
    private int colorTroughStroke = 0;
    private float troughStrokeDp = 0f;
    private float cornerRadiusDp = 12f;

    private static final float PILL_INSET_DP = 2f;
    private static final float ICON_DP = 12f;
    private static final float ICON_GAP_DP = 2f;
    private static final float TEXT_SP = 10f;

    /** 弹簧: 阻尼比 0.5(轻微回弹), 刚度 1200(约 0.25s 落位) */
    private static final double SPRING_K = 1200.0;
    private static final double SPRING_DAMPING = 0.5;
    private static final double SPRING_STOP_V = 4.0;
    private static final double SPRING_STOP_X = 0.35;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF troughRect = new RectF();
    private final RectF pillRect = new RectF();
    private final Drawable[] icons = new Drawable[3];
    private final String[] labels = new String[3];
    private final float[] textSizes = new float[3], textX = new float[3], baselines = new float[3];

    private float density;
    private float textSizePx;
    private float pillInsetPx;
    private float iconPx;
    private float iconGapPx;
    private float pillHeightPx;

    private int mode = -1;
    private float pillCenter;
    private double pillVelocity;
    private long lastFrameNanos;

    private boolean dragging;
    private boolean tracking;
    private int dragIndex;
    private float downX;
    private float downY;
    private float draggingCenter;
    private int touchSlop;
    private boolean framePosted;

    private OnModeChangeListener listener;

    public interface OnModeChangeListener {
        void onModeSelected(int mode);
    }

    private final Choreographer.FrameCallback springFrame = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            framePosted = false;
            if (!canAnimate()) {
                settle();
                return;
            }
            double dt = lastFrameNanos == 0 ? 1.0 / 60.0
                    : Math.min(1.0 / 30.0, (frameTimeNanos - lastFrameNanos) / 1e9);
            lastFrameNanos = frameTimeNanos;
            float target = targetCenter();
            double accel = -SPRING_K * (pillCenter - target)
                    - 2.0 * SPRING_DAMPING * Math.sqrt(SPRING_K) * pillVelocity;
            pillVelocity += accel * dt;
            pillCenter += (float) (pillVelocity * dt);
            if (Math.abs(pillVelocity) < SPRING_STOP_V
                    && Math.abs(pillCenter - target) < SPRING_STOP_X) {
                pillCenter = target;
                pillVelocity = 0;
                lastFrameNanos = 0;
                invalidate();
                return;
            }
            invalidate();
            if (!framePosted) {
                framePosted = true;
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    };

    public NoiseSegmentedView(Context context) {
        this(context, null);
    }

    public NoiseSegmentedView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public NoiseSegmentedView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = getResources().getDisplayMetrics().density;
        textSizePx = TEXT_SP * getResources().getDisplayMetrics().scaledDensity;
        pillInsetPx = PILL_INSET_DP * density;
        iconPx = ICON_DP * density;
        iconGapPx = ICON_GAP_DP * density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        icons[TwsClient.MODE_OFF] = context.getResources().getDrawable(R.drawable.ic_off, null);
        icons[TwsClient.MODE_TRANS] = context.getResources().getDrawable(R.drawable.ic_trans, null);
        icons[TwsClient.MODE_ANC] = context.getResources().getDrawable(R.drawable.ic_anc, null);
        labels[TwsClient.MODE_OFF] = context.getString(R.string.tile_mode_off);
        labels[TwsClient.MODE_TRANS] = context.getString(R.string.tile_mode_trans);
        labels[TwsClient.MODE_ANC] = context.getString(R.string.tile_mode_anc);
        paint.setTextSize(textSizePx);
        for (Drawable icon : icons) if (icon != null) icon.mutate();
        tintIcons();
        setClickable(true);
    }

    /** 经典界面用: 深色凹槽 + vivo 蓝滑块 + 灰色未选中文字 */
    public void setPalette(int trough, int pill, int idle) {
        colorTrough = trough;
        colorPill = pill;
        colorIdle = idle;
        tintIcons();
        invalidate();
    }

    public void setCornerRadiusDp(float dp) {
        cornerRadiusDp = Math.max(0f, dp);
        invalidate();
    }

    /** 新系列: 选中段文字色(白滑块需要黑字) */
    public void setSelectedTextColor(int color) {
        colorSelected = color;
        tintIcons();
        invalidate();
    }

    /** 新系列: 槽的描边; width 为 0 时不画 */
    public void setTroughStroke(int color, float widthDp) {
        colorTroughStroke = color;
        troughStrokeDp = Math.max(0f, widthDp);
        invalidate();
    }

    void glass(int style, boolean reduceMotion) {
        slider = new GlassSurface(getContext(),style,GlassSurface.PRIMARY);
        slider.attachHost(this, 0f, 0f);
        glass = true;
        still = reduceMotion;
        textSizePx = 11.5f * getResources().getDisplayMetrics().scaledDensity;
        pillInsetPx = 3 * density;
        iconPx = 17 * density;
        iconGapPx = 4 * density;
        layoutItems();
    }

    public void setOnModeChangeListener(OnModeChangeListener l) {
        listener = l;
    }

    /** 程序化设置档位(不触发回调); mode 传 -1 表示无数据 */
    void setNoiseCaps(int caps) {
        int subset = caps & Controls.NOISE_SUBSET_BITS;
        if (noiseCaps == subset) return;
        noiseCaps = subset;
        visibleModes = Controls.visibleNoiseModes(caps, MODES);
        releaseTouch();
        layoutItems();
        stopSpring();
        pillVelocity = 0;
        pillCenter = targetCenter();
        invalidate();
    }

    public void setMode(int newMode, boolean animate) {
        int index = indexOfMode(newMode);
        if (index < 0) {
            if (mode == -1 && !tracking && !dragging && !framePosted) return;
            mode = -1;
            releaseTouch();
            tintIcons();
            stopSpring();
            pillVelocity = 0;
            invalidate();
            return;
        }
        if (index == indexOfMode(mode)) {
            mode = newMode;
            return;
        }
        mode = newMode;
        tintIcons();
        if (dragging) {
            invalidate();
            return;
        }
        if (!animate || getWidth() == 0) {
            stopSpring();
            pillVelocity = 0;
            pillCenter = centerOf(index);
            invalidate();
            return;
        }
        startSpring();
        invalidate();
    }

    public int getMode() {
        return mode;
    }

    private void stopSpring() {
        if (framePosted) {
            Choreographer.getInstance().removeFrameCallback(springFrame);
            framePosted = false;
        }
        lastFrameNanos = 0;
    }

    void setPanelActive(boolean active) {
        panelActive = active;
        if (!active) settle();
    }

    void glassActive(boolean active) {
        glassActive = active;
        if (glass && !active) settle();
    }

    @Override public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (!enabled && (tracking || dragging)) settle();
    }

    private void releaseTouch() {
        if (dragging && getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        dragging = tracking = false;
        if (slider != null) slider.setState(REST);
    }

    private void settle() {
        stopSpring();
        releaseTouch();
        pillVelocity = 0;
        pillCenter = targetCenter();
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        screenOn = GlassBackdropView.isScreenOn(this);
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (!visible) settle();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) settle();
    }

    @Override public void onScreenStateChanged(int state) {
        super.onScreenStateChanged(state);
        screenOn = state == SCREEN_STATE_ON;
        if (!screenOn) settle();
    }

    private boolean canAnimate() {
        return !still && panelActive && (!glass || glassActive) && screenOn && hasWindowFocus()
                && isShown() && isAttachedToWindow() && getWindowVisibility() == VISIBLE
                && android.animation.ValueAnimator.areAnimatorsEnabled();
    }

    private void startSpring() {
        if (!canAnimate() || (pillCenter == targetCenter() && pillVelocity == 0)) {
            stopSpring();
            pillCenter = targetCenter();
            pillVelocity = 0;
            invalidate();
            return;
        }
        if (framePosted) {
            return;
        }
        framePosted = true;
        lastFrameNanos = 0;
        Choreographer.getInstance().postFrameCallback(springFrame);
    }

    private int indexOfMode(int m) {
        for (int i = 0; i < visibleModes.length; i++) {
            if (visibleModes[i] == m) {
                return i;
            }
        }
        return -1;
    }

    private float segmentWidth() {
        return getWidth() / (float) visibleModes.length;
    }

    private float centerOf(int index) {
        if (getWidth() == 0) {
            return 0;
        }
        return segmentWidth() * (index + 0.5f);
    }

    private int indexAt(float x) {
        if (getWidth() == 0) {
            return 0;
        }
        int index = (int) (x / segmentWidth());
        if (index < 0) {
            index = 0;
        }
        if (index >= visibleModes.length) {
            index = visibleModes.length - 1;
        }
        return index;
    }

    private float clampPillCenter(float c) {
        if (getWidth() == 0) {
            return 0;
        }
        float half = (segmentWidth() - 2 * pillInsetPx) / 2f;
        float min = pillInsetPx + half;
        float max = getWidth() - pillInsetPx - half;
        return Math.max(min, Math.min(max, c));
    }

    private float targetCenter() {
        if (dragging) {
            return clampPillCenter(draggingCenter);
        }
        int index = indexOfMode(mode);
        return index < 0 ? 0 : centerOf(index);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        troughRect.set(0, 0, w, h);
        layoutItems();
        if (framePosted) {
            return;
        }
        int index = indexOfMode(mode);
        if (index >= 0) {
            pillCenter = centerOf(index);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float radius = Math.min(getHeight() / 2f, cornerRadiusDp * density);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(colorTrough);
        canvas.drawRoundRect(troughRect, radius, radius, paint);
        if (troughStrokeDp > 0f && (colorTroughStroke >>> 24) != 0) {
            float sw = troughStrokeDp * density;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(sw);
            paint.setColor(colorTroughStroke);
            float r2 = Math.max(0f, radius - sw / 2f);
            pillRect.set(troughRect.left + sw / 2f, troughRect.top + sw / 2f,
                    troughRect.right - sw / 2f, troughRect.bottom - sw / 2f);
            canvas.drawRoundRect(pillRect, r2, r2, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        int selected = indexOfMode(mode);
        float pillW = segmentWidth() - 2 * pillInsetPx;
        float pillRadius = Math.min(pillHeightPx / 2f, cornerRadiusDp * density);
        if ((selected >= 0 || dragging) && pillW > 0) {
            float left = clampPillCenter(pillCenter) - pillW / 2f;
            pillRect.set(left, pillInsetPx, left + pillW, getHeight() - pillInsetPx);
            if (glass) {
                slider.offset(left, pillInsetPx);
                canvas.save();
                canvas.translate(left, pillInsetPx);
                slider.draw(canvas);
                canvas.restore();
            } else {
                paint.setColor(colorPill);
                canvas.drawRoundRect(pillRect, pillRadius, pillRadius, paint);
            }
        }

        for (int item : visibleModes) {
            paint.setTextSize(textSizes[item]);
            paint.setColor(item == mode ? colorSelected : colorIdle);
            if (icons[item] != null) icons[item].draw(canvas);
            canvas.drawText(labels[item],textX[item],baselines[item],paint);
        }
    }

    private void tintIcons() {
        for (int item : MODES) {
            if (icons[item] != null) icons[item].setTint(item == mode ? colorSelected : colorIdle);
        }
    }

    private void layoutItems() {
        if (getWidth() <= 0 || getHeight() <= 0) return;
        pillHeightPx = getHeight() - 2 * pillInsetPx;
        if (slider != null) slider.setBounds(0,0,Math.round(segmentWidth() - 2*pillInsetPx),Math.round(pillHeightPx));
        float segW = segmentWidth();
        for (int i = 0; i < visibleModes.length; i++) {
            int item = visibleModes[i];
            paint.setTextSize(textSizePx);
            float labelW = paint.measureText(labels[item]);
            boolean stacked = glass;
            if (stacked && labelW > segW - 6*density) {
                paint.setTextSize(textSizePx * Math.max(1,segW - 6*density) / labelW);
                labelW = paint.measureText(labels[item]);
            }
            float contentW = iconPx + iconGapPx + labelW;
            float startX = segW * i + (segW - contentW) / 2f;
            float iconTop = (getHeight() - iconPx) / 2f;
            if (stacked) {
                startX = segW*i + (segW-iconPx)/2;
                iconTop = getHeight()*.30f - iconPx/2;
            }
            Drawable icon = icons[item];
            if (icon != null) {
                icon.setBounds((int) startX, (int) iconTop,
                        (int) (startX + iconPx), (int) (iconTop + iconPx));
            }
            textSizes[item] = paint.getTextSize();
            baselines[item] = getHeight() * (stacked ? .73f : .5f) - (paint.ascent() + paint.descent()) / 2f;
            textX[item] = stacked ? segW*i + (segW-labelW)/2 : startX+iconPx+iconGapPx;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled() || !panelActive || !screenOn) {
            if (tracking || dragging) settle();
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                stopSpring();
                pillVelocity = 0;
                downX = event.getX();
                downY = event.getY();
                tracking = true;
                dragging = false;
                dragIndex = indexAt(downX);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!tracking && !dragging) return false;
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (tracking && !dragging) {
                    if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                        dragging = true;
                        if (slider != null) slider.setState(PRESSED);
                        draggingCenter = clampPillCenter(centerOf(indexAt(downX)));
                        pillCenter = draggingCenter;
                        if (getParent() != null) {
                            getParent().requestDisallowInterceptTouchEvent(true);
                        }
                    } else if (Math.abs(dy) > touchSlop && Math.abs(dy) > Math.abs(dx)) {
                        tracking = false;
                        resetSpringIfNeeded();
                        invalidate();
                        return false;
                    }
                }
                if (dragging) {
                    float target = clampPillCenter(event.getX());
                    int idx = indexAt(event.getX());
                    if (idx != dragIndex) {
                        dragIndex = idx;
                        performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE);
                    }
                    draggingCenter = target;
                    pillCenter += (draggingCenter - pillCenter) * 0.85f;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!tracking && !dragging) return false;
                int index = indexAt(event.getX());
                int newMode = visibleModes[index];
                boolean changed = newMode != mode;
                releaseTouch();
                // Only setMode from the panel can select a mode, including its pending state.
                if (changed) {
                    performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE);
                    if (listener != null) {
                        listener.onModeSelected(newMode);
                    }
                }
                resetSpringIfNeeded();
                invalidate();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                releaseTouch();
                resetSpringIfNeeded();
                invalidate();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    private void resetSpringIfNeeded() {
        if (indexOfMode(mode) >= 0) {
            startSpring();
        } else {
            stopSpring();
            pillVelocity = 0;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        settle();
        super.onDetachedFromWindow();
    }
}
