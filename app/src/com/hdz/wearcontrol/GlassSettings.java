package com.hdz.wearcontrol;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Both settings screens keep their native controls and original event listeners. */
final class GlassSettings {
    private GlassSettings() {}

    static GlassBackdropView apply(Activity activity, int style, boolean developer) {
        GlassWidgets ui = new GlassWidgets(activity,style);
        View root = activity.findViewById(developer ? R.id.dev_settings_root : R.id.settings_root);
        LinearLayout list = activity.findViewById(developer ? R.id.dev_settings_list : R.id.settings_list);
        TextView title = activity.findViewById(developer ? R.id.dev_settings_title : R.id.settings_title);
        GlassBackdropView backdrop = developer
                ? GlassBackdropView.installSecondary((android.view.ViewGroup)root,list,ui)
                : GlassBackdropView.install((android.view.ViewGroup)root,list,ui,false);
        ui.insets(list);
        heading(activity,title,ui);
        for (int i=0; i<list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (child instanceof LinearLayout) {
                GlassSurface.bind(child,style,GlassSurface.GROUP);
                int pad = ui.dp(ui.watch ? 10 : 16);
                child.setPadding(pad,pad,pad,pad);
                styleGroup((LinearLayout)child,ui,true);
            } else if (child instanceof TextView && child!=title) {
                TextView hint = (TextView)child;
                if (NeoStyle.dive(activity,style)) {
                    GlassSurface.bind(hint,style,GlassSurface.GROUP);
                    hint.setPadding(ui.dp(14),ui.dp(12),ui.dp(14),ui.dp(12));
                }
                hint.setTextSize(ui.watch ? 12 : 14);
                hint.setTextColor(NeoStyle.textDim(style));
            }
        }
        return backdrop;
    }

    static void heading(Activity activity, TextView title, GlassWidgets ui) {
        title.setTextColor(NeoStyle.textPrimary(ui.style));
        title.setTextSize(ui.watch ? 16 : 24);
        title.setLetterSpacing(-.02f);
        title.setGravity(ui.watch ? Gravity.CENTER : Gravity.START | Gravity.CENTER_VERTICAL);
        title.setMinHeight(ui.dp(48));
        if (!ui.watch) title.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.glass_back,0,0,0);
        title.setCompoundDrawableTintList(ColorStateList.valueOf(NeoStyle.accentColor(ui.style)));
        title.setCompoundDrawablePadding(ui.dp(8));
        title.setContentDescription(activity.getString(R.string.glass_back) + ", " + title.getText());
        title.setOnClickListener(v -> activity.finish());
    }

    private static void styleGroup(LinearLayout group, GlassWidgets ui, boolean top) {
        boolean pair = group.getId() == R.id.style_mode_row
                || group.getId() == R.id.glass_material_top || group.getId() == R.id.glass_material_bottom
                || group.getId() == R.id.glass_palette || group.getId() == R.id.glass_depth;
        if (ui.stack && !pair && group.getOrientation()==LinearLayout.HORIZONTAL) ui.stack(group);
        for (int i=0; i<group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof LinearLayout) {
                styleGroup((LinearLayout)child,ui,false);
            } else if (child instanceof Switch) {
                ui.toggle((Switch)child);
            } else if (child instanceof TextView) {
                TextView v = (TextView)child;
                if ((top || group.getId() == R.id.glass_materials) && i==0) {
                    v.setLetterSpacing(0);
                    v.setTextSize(ui.watch ? 14 : 17);
                    v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
                    v.setTextColor(NeoStyle.textPrimary(ui.style));
                    if (ui.watch) v.setGravity(Gravity.CENTER);
                } else if (v.isClickable()) {
                    ui.action(v);
                    if (pair && ui.stack) {
                        v.setPadding(ui.dp(2), ui.dp(6), ui.dp(2), ui.dp(6));
                        v.setMaxLines(2);
                        v.setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
                    }
                } else {
                    v.setTextColor(NeoStyle.textDim(ui.style));
                    v.setTextSize(ui.watch ? 12 : 14);
                }
            }
        }
    }
}
