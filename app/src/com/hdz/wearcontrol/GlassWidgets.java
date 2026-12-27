package com.hdz.wearcontrol;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewPropertyAnimator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Layout rules shared by Glass screens. Called at inflation, not on Bluetooth updates. */
final class GlassWidgets {
    private static final DecelerateInterpolator PRESS = new DecelerateInterpolator();
    private static final OvershootInterpolator RELEASE = new OvershootInterpolator(2.0f);
    final int style;
    final boolean watch, stack;
    final float d, scale;
    final int width;

    GlassWidgets(Context c, int style) {
        this.style = style;
        watch = DeviceForm.isWatch(c, AppPrefs.hostFormOverride(c));
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        d = dm.density;
        scale = c.getResources().getConfiguration().fontScale;
        width = c.getResources().getConfiguration().screenWidthDp;
        stack = watch || width < 350 || scale > 1.28f;
    }

    int dp(float value) { return Math.round(value * d); }

    void insets(View list) {
        // Generous circular bezel chord inset on Watch so cards & icons never clip on the round edge
        int side = dp(watch ? Math.max(18, width * 0.10f) : 16);
        int top = dp(watch ? Math.max(18, width * 0.095f) : 14);
        int bottom = dp(watch ? Math.max(46, width * 0.23f) : 28);
        list.setPaddingRelative(side, top, side, bottom);
    }

    void stack(LinearLayout line) {
        if (line == null || line.getOrientation() == LinearLayout.VERTICAL) return;
        line.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < line.getChildCount(); i++) {
            View v = line.getChildAt(i);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
            lp.weight = 0;
            lp.width = LinearLayout.LayoutParams.MATCH_PARENT;
            lp.height = LinearLayout.LayoutParams.WRAP_CONTENT;
            lp.setMarginEnd(0);
            lp.setMarginStart(0);
            if (i > 0 || lp.topMargin > 0) lp.topMargin = dp(8);
            v.setLayoutParams(lp);
        }
    }

    void action(TextView v) {
        ViewGroup.LayoutParams params = v.getLayoutParams();
        if (params != null && params.height >= 0) {
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            v.setLayoutParams(params);
        }
        v.setMinHeight(dp(watch ? 42 : 48));
        v.setSingleLine(false);
        v.setMaxLines(5);
        v.setGravity(Gravity.CENTER);
        v.setTextSize(watch ? 13 : 15);
        v.setLetterSpacing(0);
        int pad = dp(watch ? 8 : 12);
        v.setPadding(pad, dp(7), pad, dp(7));
        v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        springTouch(v, style);
    }

    /** Crisp Apple Liquid Glass tactile spring-press feedback (respects Reduce Motion) */
    static void springTouch(View v, int style) {
        if (v == null || !StyleChoice.glass(style)) return;
        v.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            boolean down = action == MotionEvent.ACTION_DOWN;
            if (!down && action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) return false;
            if (!NeoStyle.motion(view.getContext(), style) || !view.hasWindowFocus()) {
                if (view.getScaleX() != 1f || view.getScaleY() != 1f) {
                    view.animate().cancel();
                    view.setScaleX(1f);
                    view.setScaleY(1f);
                }
                return false;
            }
            // Cancel first so rapid reversal starts at the current scale, without a jump.
            ViewPropertyAnimator motion = view.animate();
            motion.cancel();
            float scale = down ? 0.962f : 1f;
            motion.scaleX(scale).scaleY(scale).setDuration(down ? 85L : 260L)
                    .setInterpolator(down ? PRESS : RELEASE).start();
            return false;
        });
    }

    /** Sleek Apple visionOS frosted crystal toggle (exact .ios-switch proportions: 46x26 Watch / 48x28 Phone) */
    void toggle(Switch v) {
        int tw = watch ? 44 : 48;
        int th = watch ? 26 : 28;
        int thumbD = watch ? 20 : 22;
        v.setMinHeight(dp(watch ? 40 : 48));
        v.setMinWidth(dp(tw));
        v.setSwitchMinWidth(dp(tw));
        v.setSwitchPadding(dp(8));
        v.setShowText(false);
        v.setSplitTrack(false);
        v.setTrackTintList(null);
        v.setThumbTintList(null);
        StateListDrawable track = new StateListDrawable();
        boolean light = NeoStyle.light(style), solid = StyleChoice.solid(style);

        GradientDrawable on = rounded(tw, th, solid ? NeoStyle.volumeFill(style)
                : (light ? 0x7518263E : 0x4DFFFFFF));
        on.setStroke(Math.max(1, dp(1)), solid ? NeoStyle.glassEdge(style)
                : (light ? 0x2A18263E : 0x90FFFFFF));

        GradientDrawable off = rounded(tw, th, solid ? NeoStyle.volumeTrack(style)
                : (light ? 0x160C1C38 : 0x5C000000));
        off.setStroke(Math.max(1, dp(0.8f)), solid ? NeoStyle.glassEdge(style)
                : (light ? 0x200B162C : 0x28FFFFFF));

        track.addState(new int[]{android.R.attr.state_checked}, on);
        track.addState(new int[0], off);
        v.setTrackDrawable(track);

        GradientDrawable thumb = rounded(thumbD, thumbD, 0xFFFFFFFF);
        thumb.setStroke(Math.max(1, dp(0.5f)), light ? 0x18000000 : 0x22000000);
        v.setThumbDrawable(new InsetDrawable(thumb, dp(3)));
        v.setTextColor(NeoStyle.textPrimary(style));
        v.setTextSize(watch ? 13 : 15);
    }

    private GradientDrawable rounded(int w, int h, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setSize(dp(w), dp(h));
        g.setCornerRadius(dp(h / 2f));
        return g;
    }

    void panel(View v) {
        if (v == null) return;
        GlassSurface.bind(v, style, GlassSurface.GROUP);
        int pad = dp(watch ? 12 : 16);
        v.setPadding(pad, pad, pad, pad);
        if (v instanceof ViewGroup) content((ViewGroup) v);
    }

    private void content(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View v = group.getChildAt(i);
            if (v instanceof Switch) {
                toggle((Switch) v);
            } else if (v instanceof TextView) {
                TextView label = (TextView) v;
                label.setLetterSpacing(0);
                int curCol = label.getCurrentTextColor();
                boolean isWarn = curCol == NeoStyle.warnTextColor(style)
                        || (StyleChoice.night(style) && curCol == NeoStyle.warnTextColor(StyleChoice.glass(false, false)));
                if (isWarn) {
                    label.setTextSize(watch ? 10 : 12);
                    label.setTextColor(NeoStyle.warnTextColor(style));
                    GlassSurface.bind(label, style, GlassSurface.WARNING);
                } else {
                    boolean title = curCol == NeoStyle.textPrimary(style)
                            || (StyleChoice.night(style) && curCol == NeoStyle.textPrimary(StyleChoice.glass(false, false)))
                            || label.getId() == R.id.equalizer_title
                            || (i == 0 && (group.getId() == R.id.noise_card || group.getParent() instanceof View
                            && ((View) group.getParent()).getId() == R.id.volume_card));
                    label.setTextSize(title ? (watch ? 13.5f : 15.5f) : (watch ? 11.5f : 13.5f));
                    if (title) {
                        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                        label.setTextColor(NeoStyle.textPrimary(style));
                    } else if (StyleChoice.night(style)) {
                        label.setTextColor(NeoStyle.textDim(style));
                    }
                }
            } else if (v instanceof SnapChipRow) {
                ((SnapChipRow) v).useGlass();
            } else if (v instanceof ViewGroup) {
                content((ViewGroup) v);
            }
        }
    }
}
