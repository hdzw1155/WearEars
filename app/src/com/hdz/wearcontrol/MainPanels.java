package com.hdz.wearcontrol;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class MainPanels {
    interface OptionSelectListener {
        void onOptionSelected(OptionItem option);
    }

    private final List<MainPanel> panels;
    private final NoiseSegmentedView segment;

    MainPanels(Activity activity, MainPanel.Actions actions) {
        segment = activity.findViewById(R.id.noise_seg);
        panels = Arrays.asList(
                new BatteryPanel(activity, actions),
                new NoisePanel(activity, actions),
                new VolumePanel(activity, actions),
                new EffectsPanel(activity, actions),
                new DeviceFeaturesPanel(activity, actions));
    }

    void render(DeviceState state, int pending) { for (MainPanel panel : panels) panel.render(state, pending); }
    void resume() {
        if (segment != null) segment.setPanelActive(true);
        for (MainPanel panel : panels) panel.resume();
    }
    void pause() {
        if (segment != null) segment.setPanelActive(false);
        for (MainPanel panel : panels) panel.pause();
    }
    void volume(int level, int max) { for (MainPanel panel : panels) panel.volume(level, max); }
    void refreshVolume() { for (MainPanel panel : panels) panel.refreshVolume(); }

    private static final OptionItem[] EMPTY = new OptionItem[0];

    /** One listener per physical chip. Options and actions may both change between reports. */
    private static final class ChipBinding implements View.OnClickListener {
        OptionItem item;
        OptionSelectListener action;
        int style = Integer.MIN_VALUE, material;
        boolean selected, dive;

        @Override public void onClick(View v) {
            if (item != null && action != null && v.isEnabled()) action.onOptionSelected(item);
        }
    }

    private static final class ChipRow {
        final List<TextView> chips = new ArrayList<>();
        SnapChipRow scroller;
        int color;
        int gridSize = -1;
    }

    /** Renders OptionItem chips into horizontal SnapChipRow or vertical multi-row grid containers. */
    static int renderOptionChips(Context ctx, LinearLayout row, SnapChipRow scroller,
                                 OptionItem[] options, int activeId, boolean enabled,
                                 boolean pending, int uiStyle, boolean english,
                                 boolean compact, int lastSelection,
                                 final OptionSelectListener listener) {
        if (row == null) return -1;
        OptionItem[] items = options == null ? EMPTY : options;
        Object tag = row.getTag(R.id.deepx_row);
        ChipRow state;
        if (tag instanceof ChipRow) {
            state = (ChipRow)tag;
        } else {
            state = new ChipRow();
            row.setTag(R.id.deepx_row,state);
            collectTextViews(row,state.chips);
        }
        int color = NeoStyle.cardColor(uiStyle);
        if (scroller != null && (state.scroller != scroller || state.color != color)) {
            state.scroller = scroller;
            state.color = color;
            scroller.setCardColor(color);
        }
        List<TextView> chips = state.chips;
        if (row.getOrientation() == LinearLayout.VERTICAL) {
            // A grid's geometry depends on its count. Ordered IDs and actions are rebound below.
            if (state.gridSize != items.length) {
                if (state.gridSize >= 0 || items.length > 5 || chips.size() < items.length)
                    buildGrid(ctx,row,items.length,chips);
                state.gridSize = items.length;
            }
        } else {
            while (chips.size() < items.length) {
                TextView chip = createHorizontalChip(ctx,compact,!chips.isEmpty());
                row.addView(chip);
                chips.add(chip);
            }
        }
        int material = StyleChoice.glass(uiStyle) ? AppPrefs.glassMaterial(ctx) : -1;
        boolean dive = NeoStyle.dive(ctx,uiStyle);
        boolean clickable = enabled && !pending;
        float alpha = enabled ? 1f : .45f;
        int selectedIndex = -1;
        for (int i = 0; i < items.length; i++) {
            OptionItem opt = items[i];
            TextView chip = chips.get(i);
            boolean selected = opt.id == activeId;
            Object previous = chip.getTag(R.id.deepx_row);
            ChipBinding binding;
            if (previous instanceof ChipBinding) {
                binding = (ChipBinding)previous;
            } else {
                binding = new ChipBinding();
                chip.setTag(R.id.deepx_row,binding);
                chip.setOnClickListener(binding);
            }
            binding.item = opt;
            binding.action = listener;
            if (chip.getVisibility() != View.VISIBLE) chip.setVisibility(View.VISIBLE);
            String label = opt.label(english);
            if (!TextUtils.equals(chip.getText(),label)) chip.setText(label);
            if (chip.isEnabled() != clickable) chip.setEnabled(clickable);
            if (chip.getAlpha() != alpha) chip.setAlpha(alpha);
            if (binding.style != uiStyle || binding.selected != selected
                    || binding.material != material || binding.dive != dive) {
                NeoStyle.styleChip(chip,uiStyle,selected);
                binding.style = uiStyle;
                binding.selected = selected;
                binding.material = material;
                binding.dive = dive;
            }
            if (selected) selectedIndex = i;
        }
        for (int i = items.length; i < chips.size(); i++) {
            TextView extra = chips.get(i);
            if (extra.getVisibility() != View.GONE) extra.setVisibility(View.GONE);
            Object binding = extra.getTag(R.id.deepx_row);
            if (binding instanceof ChipBinding) {
                ((ChipBinding)binding).item = null;
                ((ChipBinding)binding).action = null;
            }
        }
        if (scroller != null && selectedIndex != lastSelection)
            scroller.select(selectedIndex, NeoStyle.motion(ctx,uiStyle));
        return selectedIndex;
    }

    private static void buildGrid(Context ctx, LinearLayout grid, int count, List<TextView> chips) {
        chips.clear();
        grid.removeAllViews();
        float d = ctx.getResources().getDisplayMetrics().density;
        int cols = count > 6 ? 4 : 3;
        int gap = Math.round(3f * d);
        int h = Math.round(22f * d);
        LinearLayout currentLine = null;
        for (int i = 0; i < count; i++) {
            if (i % cols == 0) {
                currentLine = new LinearLayout(ctx);
                currentLine.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rowLp.topMargin = gap;
                grid.addView(currentLine, rowLp);
            }
            TextView chip = new TextView(ctx);
            chip.setGravity(Gravity.CENTER);
            chip.setMaxLines(1);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setTextSize(9f);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            int pad = Math.round(4f * d);
            chip.setPadding(pad, 0, pad, 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, h, 1f);
            boolean lastInRow = (i % cols == cols - 1) || (i == count - 1);
            if (!lastInRow) lp.setMarginEnd(gap);
            currentLine.addView(chip, lp);
            chips.add(chip);
        }
    }

    private static void collectTextViews(ViewGroup group, List<TextView> out) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof TextView) out.add((TextView) child);
            else if (child instanceof ViewGroup) collectTextViews((ViewGroup)child,out);
        }
    }

    private static TextView createHorizontalChip(Context ctx, boolean compact, boolean hasBefore) {
        float d = ctx.getResources().getDisplayMetrics().density;
        TextView chip = new TextView(ctx);
        chip.setGravity(Gravity.CENTER);
        chip.setMaxLines(1);
        chip.setEllipsize(TextUtils.TruncateAt.END);
        chip.setMinWidth(Math.round((compact ? 48f : 58f) * d));
        int hPad = Math.round((compact ? 11f : 14f) * d);
        chip.setPadding(hPad, 0, hPad, 0);
        boolean glass = AppPrefs.uiStyle(ctx) == StyleChoice.GLASS;
        chip.setTextSize(glass ? (compact ? 13f : 15f) : (compact ? 10f : 11f));
        if (AppPrefs.uiStyle(ctx) == AppPrefs.STYLE_SUPREME) chip.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Math.round((glass ? Math.max(48, 32 * ctx.getResources().getConfiguration().fontScale) : (compact ? 28f : 34f)) * d));
        int side = Math.round((compact ? 4f : 6f) * d);
        if (hasBefore) lp.setMarginStart(side);
        lp.setMarginEnd(side);
        chip.setLayoutParams(lp);
        return chip;
    }
}
