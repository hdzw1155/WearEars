package com.hdz.wearcontrol.glasses.reference;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * 参考草稿 2：将 WearEars 安装在「Android 11+ 智能眼镜 / AR HUD」作为宿主端时的适配蓝图。
 *
 * 解决主项目现有 DeviceForm（仅区分 Watch 与 480dp 竖屏 Phone）的三个核心缺口：
 * 1. 形态识别：识别无触屏、横屏微显示（如 16:9 / 4:3）的 Android 智能眼镜环境。
 * 2. 横屏双栏布局：避免手机 480dp 窄列在横向视场里过长、需要频繁翻页。
 * 3. 非触屏焦点与按键导航：适配镜腿滑动条、DPAD 方向键与蓝牙遥控戒指（上/下/左/右/确认/返回）。
 *
 * 本文件仅作独立参考，未整合进主项目。
 */
public final class GlassesHostLayoutDraft {

    public enum HostForm {
        WATCH_ROUND,
        PHONE_PORTRAIT,
        GLASSES_HUD
    }

    private GlassesHostLayoutDraft() {
    }

    /**
     * 在原有 DeviceForm.isWatch() 判断基础上增加智能眼镜宿主探测。
     * 正式合入时建议同时在设置页提供手动切换开关，防止部分魔改 AOSP 眼镜自报为手机。
     */
    public static HostForm detectHostForm(Context ctx, boolean forceGlassesMode) {
        if (forceGlassesMode) {
            return HostForm.GLASSES_HUD;
        }
        if (ctx == null || ctx.getResources() == null) {
            return HostForm.PHONE_PORTRAIT;
        }
        Configuration cfg = ctx.getResources().getConfiguration();
        PackageManager pm = ctx.getPackageManager();

        boolean isWatch = (cfg != null && cfg.isScreenRound())
                || (pm != null && pm.hasSystemFeature(PackageManager.FEATURE_WATCH));
        if (isWatch) {
            return HostForm.WATCH_ROUND;
        }

        boolean noTouchScreen = pm != null
                && !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        boolean landscapeMicroDisplay = dm != null
                && dm.widthPixels > dm.heightPixels
                && dm.heightPixels <= 1080;

        if (noTouchScreen && landscapeMicroDisplay) {
            return HostForm.GLASSES_HUD;
        }
        return HostForm.PHONE_PORTRAIT;
    }

    /**
     * 为智能眼镜构造横屏双栏容器：
     * - 左栏（约 38% 宽度）：设备名、连接状态、单/三段电量（固定可见，无需滚动）
     * - 右栏（约 62% 宽度）：降噪、扩展功能与空间音频控制列表（支持 DPAD 焦点自动滚入视野）
     */
    public static LinearLayout createSplitHudContainer(
            Context ctx,
            View statusPane,
            View controlsPane
    ) {
        int pad = dp(ctx, 16);
        int gap = dp(ctx, 14);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setPadding(pad, pad, pad, pad);
        // 单绿/全彩光波导上纯黑底色最省电且不遮挡现实视野
        root.setBackgroundColor(Color.BLACK);

        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 0.38f);
        leftLp.setMarginEnd(gap);
        statusPane.setLayoutParams(leftLp);

        ScrollView rightScroll = new ScrollView(ctx);
        rightScroll.setFocusable(false);
        rightScroll.setVerticalScrollBarEnabled(true);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 0.62f);
        rightScroll.setLayoutParams(rightLp);
        rightScroll.addView(controlsPane, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(statusPane);
        root.addView(rightScroll);
        root.setGravity(Gravity.CENTER_VERTICAL);
        return root;
    }

    /**
     * 让可点击控件支持镜腿触控板 / 遥控器 DPAD 焦点浏览，并附加高对比聚焦描边（适配光波导）。
     */
    public static void enableDpadFocus(Context ctx, View target, int normalBgColor, int focusStrokeColor) {
        if (target == null) return;
        target.setFocusable(true);
        target.setFocusableInTouchMode(false);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(normalBgColor);
        normal.setCornerRadius(dp(ctx, 10));
        normal.setStroke(dp(ctx, 1), Color.argb(90, 255, 255, 255));

        GradientDrawable focused = new GradientDrawable();
        focused.setColor(normalBgColor);
        focused.setCornerRadius(dp(ctx, 10));
        focused.setStroke(dp(ctx, 2), focusStrokeColor);

        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, focused);
        bg.addState(new int[]{}, normal);
        target.setBackground(bg);
    }

    /**
     * 镜腿滑动/确认按键映射辅助：
     * - 很多 Android 眼镜的镜腿前滑/后滑会映射为 DPAD_LEFT/RIGHT 或 DPAD_UP/DOWN，
     *   单击镜腿为 DPAD_CENTER / ENTER。
     * - 针对音量条或旋钮控件，可在拿到焦点时直接响应左右键步进调节，避免需要触屏拖拽。
     */
    public static boolean handleHorizontalStepKey(KeyEvent event, Runnable stepDown, Runnable stepUp) {
        if (event == null || event.getAction() != KeyEvent.ACTION_DOWN) {
            return false;
        }
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (stepDown != null) stepDown.run();
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (stepUp != null) stepUp.run();
            return true;
        }
        return false;
    }

    private static int dp(Context ctx, int value) {
        float density = ctx.getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }
}
