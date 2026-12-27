package com.hdz.wearcontrol;

import android.content.Context;
import android.widget.TextView;

/**
 * 全应用五套界面风格的统一视觉令牌中心。
 * 主界面、设置页、360° 空间实验室与安全确认弹窗全部从这里取色与取背景，保持全端视觉一致。
 */
final class NeoStyle {

    private NeoStyle() {
    }

    static int current(Context context) {
        return resolve(context, AppPrefs.uiStyle(context));
    }

    static int resolve(Context context, int choice) {
        if (choice != StyleChoice.GLASS) return choice;
        int mode = AppPrefs.glassAppearance(context);
        boolean watch = DeviceForm.isWatch(context, AppPrefs.hostFormOverride(context));
        int uiMode = context.getResources().getConfiguration().uiMode;
        boolean systemDark = (uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        return StyleChoice.glass(GlassOptions.dark(mode, watch, systemDark), AppPrefs.glassOpaque(context));
    }

    static boolean canDive(Context context) {
        return DeviceForm.isPhone(context) && DeviceForm.isPhone(context, AppPrefs.hostFormOverride(context));
    }

    static boolean dive(Context context, int style) {
        return StyleChoice.glass(style) && !StyleChoice.solid(style)
                && AppPrefs.glassAppearance(context) == AppPrefs.GLASS_DIVE && canDive(context);
    }

    static int glassEdge(int style) {
        if (StyleChoice.solid(style)) return light(style) ? 0xFF526479 : 0xFFB9D3E2;
        return light(style) ? 0xFFFFFFFF : 0xC7CEF7FF;
    }

    static int[] glassRim(int material, boolean dark) {
        switch (material) {
            case AppPrefs.GLASS_MAT_POLAR:
                return dark
                        ? new int[]{0xFFFFFCF0, 0xB8FFE0A8, 0x8A60EEFF, 0x6BB694FF, 0x5CFFA8D6, 0xC780F4F2, 0xFAFFFFFF}
                        : new int[]{0xFFFFFFFF, 0xEBFFEECA, 0x9472EAFF, 0x6BC4A8FF, 0x66FFCCE4, 0xB8FFE8B8, 0xFFFFFFFF};
            case AppPrefs.GLASS_MAT_WAVE:
                return dark
                        ? new int[]{0xFAFFFFFF, 0xA8BAF0FF, 0x3D60E4F8, 0x12FFFFFF, 0x57AE9AFF, 0xE0C8F6FF, 0xFAFFFFFF}
                        : new int[]{0xFFFFFFFF, 0xE6FFFFFF, 0x6B9ADEFF, 0x26FFFFFF, 0x61FFDCC2, 0xFFFFFFFF};
            case AppPrefs.GLASS_MAT_AZURE:
                return dark
                        ? new int[]{0xE0D2F4FF, 0x7A70D6F6, 0x292A94C6, 0x0DFFFFFF, 0x2E2686B8, 0xA894E2FA}
                        : new int[]{0xFFFFFFFF, 0xE6FFFFFF, 0x709ADEFF, 0x26FFFFFF, 0x66B5E9F8, 0xFFFFFFFF};
            default:
                return dark
                        ? new int[]{0xF5FFFFFF, 0xA3BAF0FF, 0x3860E4F8, 0x10FFFFFF, 0x52AE9AFF, 0xE0C8F6FF, 0xF5FFFFFF}
                        : new int[]{0xFFFFFFFF, 0xE6FFFFFF, 0x6B9ADEFF, 0x28FFFFFF, 0x61FFDCC2, 0xFFFFFFFF};
        }
    }

    static boolean motion(Context context, int style) {
        return android.animation.ValueAnimator.areAnimatorsEnabled()
                && (!StyleChoice.glass(style) || !StyleChoice.solid(style) && !AppPrefs.glassStill(context));
    }

    static int theme(int style) {
        if (StyleChoice.glass(style)) return light(style) ? R.style.Theme_Glass_Day : R.style.Theme_Glass_Night;
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC: return R.style.Theme_Neo_Classic;
            case AppPrefs.STYLE_LIQUID: return R.style.Theme_Neo_Liquid;
            default: return R.style.Theme_Neo_Minimal;
        }
    }

    static boolean light(int style) {
        return style == AppPrefs.STYLE_SUPREME || (StyleChoice.glass(style) && !StyleChoice.night(style));
    }

    static int pageBg(int style) {
        if (StyleChoice.glass(style)) return light(style) ? 0xFFE6F4FC : 0xFF020812;
        return style == AppPrefs.STYLE_SUPREME ? 0xFFF4F3EE : 0xFF000000;
    }

    static int cardDrawable(int style) {
        if (style == AppPrefs.STYLE_SUPREME) return R.drawable.bg_sup_card_paper;
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC: return R.drawable.bg_neo_card_classic;
            case AppPrefs.STYLE_LIQUID: return R.drawable.bg_neo_card_liquid;
            default: return R.drawable.bg_neo_card_line;
        }
    }

    static int pillDrawable(int style) {
        if (style == AppPrefs.STYLE_SUPREME) return R.drawable.bg_sup_btn_paper;
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC: return R.drawable.bg_neo_pill_classic;
            case AppPrefs.STYLE_LIQUID: return R.drawable.bg_neo_pill_liquid;
            default: return R.drawable.bg_neo_pill_line;
        }
    }

    static int ctaDrawable(int style) {
        if (style == AppPrefs.STYLE_SUPREME) return R.drawable.bg_sup_cta_blue;
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC: return R.drawable.bg_neo_cta_classic;
            case AppPrefs.STYLE_LIQUID: return R.drawable.bg_neo_cta_liquid;
            default: return R.drawable.bg_neo_cta_mono;
        }
    }

    static int ctaTextColor(int style) {
        if (StyleChoice.glass(style)) return accentColor(style);
        if (style == AppPrefs.STYLE_SUPREME) return 0xFFF4F3EE;
        return AppPrefs.family(style) == AppPrefs.STYLE_NEW ? 0xFF111317 : 0xFFFFFFFF;
    }

    static int textPrimary(int style) {
        if (StyleChoice.glass(style)) return light(style) ? 0xFF0B1324 : 0xFFF5F8FF;
        return style == AppPrefs.STYLE_SUPREME ? 0xFF111317 : 0xFFFFFFFF;
    }

    static int textDim(int style) {
        if (StyleChoice.glass(style)) return light(style) ? 0xFF31415A : 0xFFD1E5F5;
        if (style == AppPrefs.STYLE_SUPREME) return 0xFF4A505C;
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC: return 0xFFB8CEEE;
            case AppPrefs.STYLE_LIQUID: return 0xFFB8D8CA;
            default: return 0xFFD8C79A;
        }
    }

    static int textFaint(int style) {
        if (StyleChoice.glass(style)) return light(style) ? 0xFF475E76 : 0xFFB3CDDF;
        if (style == AppPrefs.STYLE_SUPREME) return 0xFF666C78;
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC: return 0xFF7E96BA;
            case AppPrefs.STYLE_LIQUID: return 0xFF7EA393;
            default: return 0xFF9E906B;
        }
    }

    static int accentColor(int style) {
        if (StyleChoice.glass(style)) return light(style) ? 0xFF005AAB : 0xFF9EEBFF;
        if (style == AppPrefs.STYLE_SUPREME) return 0xFF0D4FB8;
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC: return 0xFF4C8DFF;
            case AppPrefs.STYLE_LIQUID: return 0xFF5EDDA6;
            default: return 0xFFF5B841;
        }
    }

    static int pulseColor(int style) {
        if (StyleChoice.glass(style)) return accentColor(style);
        if (style == AppPrefs.STYLE_SUPREME) return 0xFFDF1B22;
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC: return 0xFF5EDDA6;
            case AppPrefs.STYLE_LIQUID: return 0xFF3DDC97;
            default: return 0xFFF5B841;
        }
    }

    static int warnBannerBg(int style) {
        return style == AppPrefs.STYLE_SUPREME ? R.drawable.bg_sup_chip : R.drawable.bg_chip_warn;
    }

    static int warnTextColor(int style) {
        if (StyleChoice.glass(style)) return light(style) ? 0xFF84400A : 0xFFFFD39A;
        if (style == AppPrefs.STYLE_SUPREME) return 0xFFB45309;
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC: return 0xFFFF9F0A;
            case AppPrefs.STYLE_LIQUID: return 0xFFFFB547;
            default: return 0xFFF5A524;
        }
    }

    static int dialogTheme(Context ctx) {
        boolean isLight = ctx != null && light(current(ctx));
        return dialogTheme(isLight);
    }

    static int dialogTheme(boolean isLight) {
        return isLight
                ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Dialog_Alert;
    }

    /** 降噪滑档器: 槽色 / 滑块 / 未选中字 / 选中字 / 描边 / 圆角 */
    static void styleNoise(NoiseSegmentedView v, int style) {
        if (StyleChoice.glass(style)) {
            v.glass(style, !motion(v.getContext(), style));
            boolean isLight = light(style), isSolid = StyleChoice.solid(style);
            int trough = isSolid ? volumeTrack(style) : (isLight ? 0x140C1C38 : 0x5C000000);
            int stroke = isSolid ? glassEdge(style) : (isLight ? 0x1C0B162C : 0x26FFFFFF);
            v.setPalette(trough, volumeFill(style), textDim(style));
            v.setSelectedTextColor(accentColor(style));
            v.setTroughStroke(stroke, 0.8f);
            v.setCornerRadiusDp(999f);
            return;
        }
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC:
                v.setPalette(0xFF1B2436, 0xFF3A80F5, 0xFFB8CEEE);
                v.setSelectedTextColor(0xFFFFFFFF);
                v.setTroughStroke(0x2E4C8DFF, 1f);
                v.setCornerRadiusDp(22f);
                break;
            case AppPrefs.STYLE_LIQUID:
                v.setPalette(0xFF182620, 0xFF22996A, 0xFFB8D8CA);
                v.setSelectedTextColor(0xFFFFFFFF);
                v.setTroughStroke(0x2E3DDC97, 1f);
                v.setCornerRadiusDp(22f);
                break;
            default:
                v.setPalette(0xFF241F14, 0xFFF5B841, 0xFFD8C79A);
                v.setSelectedTextColor(0xFF111317);
                v.setTroughStroke(0x2EF5B841, 1f);
                v.setCornerRadiusDp(22f);
                break;
        }
    }

    static int chipBg(int style, boolean selected) {
        if (style == AppPrefs.STYLE_SUPREME) {
            return selected ? R.drawable.bg_sup_chip_sel : R.drawable.bg_sup_chip;
        }
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC:
                return selected ? R.drawable.bg_neo_chip_sel_blue : R.drawable.bg_neo_chip_classic;
            case AppPrefs.STYLE_LIQUID:
                return selected ? R.drawable.bg_neo_chip_sel_green : R.drawable.bg_neo_chip_liquid;
            default:
                return selected ? R.drawable.bg_neo_chip_sel_white : R.drawable.bg_neo_chip_line;
        }
    }

    static int chipText(int style, boolean selected) {
        if (style == AppPrefs.STYLE_SUPREME) {
            return selected ? 0xFFFFFFFF : 0xFF101316;
        }
        if (AppPrefs.family(style) == AppPrefs.STYLE_NEW) {
            return selected ? 0xFF111317 : 0xFFD8C79A;
        }
        return selected ? 0xFFFFFFFF : (AppPrefs.family(style) == AppPrefs.STYLE_CLASSIC ? 0xFFB8CEEE : 0xFFB8D8CA);
    }

    /** Applies uniform chip background and text color for Neo styles and Supreme. */
    static void styleChip(TextView chip, int style, boolean selected) {
        if (chip == null) return;
        if (StyleChoice.glass(style)) {
            GlassSurface.control(chip, style, selected);
            return;
        }
        if (style == AppPrefs.STYLE_SUPREME) {
            chip.setBackgroundResource(selected ? R.drawable.bg_sup_chip_sel : R.drawable.bg_sup_chip);
            chip.setTextColor(selected ? 0xFFFFFFFF : 0xFF101316);
            return;
        }
        if (AppPrefs.isNeo(style)) {
            chip.setBackgroundResource(chipBg(style, selected));
            chip.setTextColor(chipText(style, selected));
            return;
        }
        chip.setBackgroundResource(selected ? R.drawable.bg_chip_sel : R.drawable.bg_chip);
        chip.setTextColor(selected ? 0xFFFFFFFF : 0x99F2F2F5);
    }

    static int cardColor(int style) {
        if (StyleChoice.glass(style)) return light(style) ? 0xFFFAFCFF : 0xFF121824;
        if (style == AppPrefs.STYLE_SUPREME) return 0xFFFFFFFF;
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC: return 0xFF121824;
            case AppPrefs.STYLE_LIQUID: return 0xFF111A16;
            default: return 0xFF18150E;
        }
    }

    /** 音量条锁定图标与主题配色 */
    static int lockColor(int style) {
        if (StyleChoice.glass(style)) return light(style) ? 0xFF38383D : 0xFFDADADF;
        return 0xFFF2F2F5;
    }

    static int volumeFill(int style) {
        if (StyleChoice.glass(style)) {
            if (StyleChoice.solid(style)) return light(style) ? 0xFF34465B : 0xFFF4FCFF;
            return light(style) ? 0xA318263E : 0xDBFFFFFF;
        }
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC: return 0xFF4C8DFF;
            case AppPrefs.STYLE_LIQUID: return 0xFF4CC38A;
            default: return 0xFFF5B841;
        }
    }

    static int volumeTrack(int style) {
        if (StyleChoice.glass(style)) {
            if (StyleChoice.solid(style)) return light(style) ? 0xFFCFDBE5 : 0xFF273847;
            return light(style) ? 0x1D0C1A36 : 0x26FFFFFF;
        }
        switch (AppPrefs.family(style)) {
            case AppPrefs.STYLE_CLASSIC: return 0xFF1B2436;
            case AppPrefs.STYLE_LIQUID: return 0xFF182620;
            default: return 0xFF241F14;
        }
    }
}
