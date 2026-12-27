package com.hdz.wearcontrol;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Same small, self-contained view for Settings previews and Bluetooth events. */
final class ConnectionCard extends LinearLayout {
    private static final int INK = 0xff17253b, MUTED = 0xff526578, BLUE = 0xff1454ca;
    private GlassLevelsView glassLevels;
    private final TextView unknown;
    private final Meter[] meters = new Meter[3];

    ConnectionCard(Context context, String name, boolean sample, Runnable dismiss, Runnable open) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setPadding(dp(18), dp(12), dp(18), dp(16));
        int style = NeoStyle.current(context);
        if (StyleChoice.glass(style)) {
            unknown = null;
            buildGlass(style, name, sample, dismiss, open);
            return;
        }
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xffedf4ff, 0xffffffff, 0xfff8fbff});
        bg.setCornerRadius(dp(28));
        bg.setStroke(dp(1), 0xffd1ddeb);
        setBackground(bg);
        setElevation(dp(9));

        LinearLayout head = new LinearLayout(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = label("WearEars", 14, BLUE, true);
        brand.setTypeface(Typeface.DEFAULT, Typeface.BOLD_ITALIC);
        brand.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        head.addView(brand, new LayoutParams(0, dp(40), 1));
        TextView status = label("●  " + context.getString(sample ? R.string.card_sample : R.string.card_connected),
                12, 0xff087053, true);
        head.addView(status);
        TextView close = label("×", 23, MUTED, false);
        close.setContentDescription(context.getString(R.string.card_close));
        close.setOnClickListener(v -> dismiss.run());
        head.addView(close, new LayoutParams(dp(42), dp(42)));
        addView(head, new LayoutParams(-1, -2));

        String title = name == null || name.trim().isEmpty() ? context.getString(R.string.card_headset) : name;
        TextView model = label(title, 22, INK, true);
        model.setMaxLines(1);
        model.setEllipsize(TextUtils.TruncateAt.END);
        addView(model, new LayoutParams(-1, -2));
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER);
        int screen = context.getResources().getConfiguration().screenHeightDp;
        int size = screen < 420 ? 58 : 88;
        for (int i = 0; i < 3; i++) {
            meters[i] = new Meter(context, i);
            row.addView(meters[i], new LayoutParams(0, dp(size + 40), 1));
        }
        LayoutParams layout = new LayoutParams(-1, -2);
        layout.setMargins(0, dp(10), 0, dp(10));
        addView(row, layout);
        unknown = label(context.getString(R.string.card_unknown), 14, MUTED, false);
        unknown.setPadding(0, 0, 0, dp(12));
        addView(unknown);
        TextView action = label(context.getString(sample ? R.string.card_close : R.string.card_open), 15, 0xffffffff, true);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(BLUE);
        pill.setCornerRadius(dp(24));
        action.setBackground(pill);
        action.setOnClickListener(v -> open.run());
        addView(action, new LayoutParams(-1, dp(46)));
        levels(false, -1, -1, -1, -1);
    }

    private void buildGlass(int style, String name, boolean sample, Runnable dismiss, Runnable open) {
        Context c = getContext();
        boolean round = getResources().getConfiguration().isScreenRound();
        if (round) setPadding(dp(6), dp(5), dp(6), dp(5));
        GlassSurface.bind(this, style, GlassSurface.POPUP);
        setElevation(dp(10));
        boolean compact = getResources().getConfiguration().screenHeightDp < 500
                || getResources().getConfiguration().fontScale > 1.35f;
        int ink = NeoStyle.textPrimary(style);
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView status = label(c.getString(sample ? R.string.card_sample : R.string.card_connected),
                14, NeoStyle.textDim(style), false);
        status.setGravity(round ? Gravity.CENTER : Gravity.START | Gravity.CENTER_VERTICAL);
        if (round) {
            status.setSingleLine();
            status.setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        } else status.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.glass_mark,0,0,0);
        status.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(NeoStyle.accentColor(style)));
        status.setCompoundDrawablePadding(dp(8));
        head.addView(status,new LayoutParams(0,-2,1));
        TextView close = label("×",22,ink,false);
        close.setContentDescription(c.getString(R.string.card_close));
        close.setOnClickListener(v -> dismiss.run());
        GlassSurface.bind(close,style,GlassSurface.BUTTON);
        if (!round) head.addView(close,new LayoutParams(dp(48),dp(48)));
        addView(head,new LayoutParams(-1,-2));

        String title = name == null || name.trim().isEmpty() ? c.getString(R.string.card_headset) : name;
        TextView model = label(title,round ? 12 : compact ? 17 : 22,ink,true);
        model.setMaxLines(compact ? 1 : 2);
        model.setEllipsize(TextUtils.TruncateAt.END);
        model.setPadding(0,dp(round ? 1 : 4),0,dp(round ? 2 : 6));
        addView(model,new LayoutParams(-1,-2));

        glassLevels = new GlassLevelsView(c,null);
        LayoutParams lp = new LayoutParams(-1,-2);
        if (round) lp.height = dp(Math.min(90, getResources().getConfiguration().screenHeightDp * 2 / 5));
        else lp.setMargins(0,dp(5),0,dp(14));
        addView(glassLevels,lp);
        TextView action = label(c.getString(sample ? R.string.card_close : R.string.card_open),
                round ? 12 : 15, NeoStyle.ctaTextColor(style), true);
        GlassSurface.bind(action,style,GlassSurface.PRIMARY);
        action.setMinHeight(dp(round ? 38 : 48));
        action.setOnClickListener(v -> open.run());
        addView(action,new LayoutParams(-1,-2));
        levels(false,-1,-1,-1,-1);
    }

    int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView v = new TextView(getContext());
        v.setText(text);
        v.setGravity(Gravity.CENTER);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
        v.setIncludeFontPadding(false);
        return v;
    }

    void levels(boolean single, int left, int right, int box, int flags) {
        if (glassLevels != null) {
            glassLevels.levels(single,left,right,box,flags);
            return;
        }
        boolean any = DeviceState.known(left) || (!single && (DeviceState.known(right) || DeviceState.known(box)));
        unknown.setVisibility(any ? GONE : VISIBLE);
        for (int i = 0; i < 3; i++) {
            Meter meter = meters[i];
            meter.setVisibility(single && i > 0 ? GONE : VISIBLE);
            int id = single ? R.string.label_total : i == 0 ? R.string.label_left
                    : i == 1 ? R.string.label_right : R.string.label_case;
            int value = i == 0 ? left : i == 1 ? right : box;
            meter.update(single, getContext().getString(id), value, flags >= 0 && (flags & (1 << i)) != 0);
        }
    }

    private final class Meter extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final LinearGradient shell = new LinearGradient(-17, -12, 19, 13,
                new int[]{0xff8095ac, 0xff354966, 0xff192536, 0xff0e1829}, null, Shader.TileMode.CLAMP);
        private final int index;
        private String unit = "", amount = "";
        private int level;
        private boolean total;

        Meter(Context context, int index) { super(context); this.index = index; }

        void update(boolean single, String label, int value, boolean charging) {
            total = single;
            level = DeviceState.known(value) ? value : -1;
            unit = label;
            amount = level < 0 ? "—" : (charging ? "ϟ " : "") + level + "%";
            setContentDescription(unit + " " + amount);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float x = getWidth() * .5f, y = (getHeight() - dp(40)) * .5f;
            float scale = Math.min(x, y) / 46f;
            canvas.save();
            canvas.translate(x, y);
            canvas.scale(scale, scale);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(4);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(0xffe1eaf4);
            canvas.drawCircle(0, 0, 37, p);
            if (level > 0) {
                p.setColor(level <= 20 ? 0xffd74c25 : 0xff0ca879);
                canvas.drawArc(-37, -37, 37, 37, -90, level * 3.6f, false, p);
            }
            p.setStyle(Paint.Style.FILL);
            if (total) {
                canvas.scale(.73f, .73f);
                canvas.translate(-19, 0);
                bud(canvas);
                canvas.translate(38, 0);
                canvas.scale(-1, 1);
                bud(canvas);
            } else if (index == 2) {
                p.setShader(shell);
                canvas.drawRoundRect(-23, -17, 23, 17, 11, 11, p);
                p.setShader(null);
                p.setColor(0xff091425);
                canvas.drawRect(-23, -6, 23, -4, p);
                p.setColor(0xff7dffd0);
                canvas.drawCircle(0, 4, 1.7f, p);
            } else {
                if (index == 1) canvas.scale(-1, 1);
                bud(canvas);
            }
            canvas.restore();
            p.setTextAlign(Paint.Align.CENTER);
            p.setColor(MUTED);
            p.setTextSize(dp(12));
            p.setTypeface(Typeface.DEFAULT);
            canvas.drawText(unit, x, getHeight() - dp(26), p);
            p.setColor(INK);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(dp(17));
            canvas.drawText(amount, x, getHeight() - dp(5), p);
        }

        private void bud(Canvas canvas) {
            canvas.save();
            canvas.rotate(23);
            p.setShader(shell);
            canvas.drawRoundRect(-9, -9, 1, 23, 5, 5, p);
            canvas.drawOval(-16, -22, 13, 3, p);
            p.setShader(null);
            p.setColor(0xff0a1326);
            canvas.drawRoundRect(6, -15, 18, -3, 4, 4, p);
            canvas.drawCircle(-9, -11, 3, p);
            p.setColor(0xff9eafc4);
            canvas.drawRoundRect(-7, 18, -1, 20, 1, 1, p);
            canvas.restore();
        }
    }
}
