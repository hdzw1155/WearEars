package com.hdz.wearcontrol;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 1:1 Android layout port of WearEars HTML previews:
 *   - Phone (Image 1 / wearears-app.js):
 *       Compact device pill ([ ● Name ⌄ ]) + breathing gap + single circular notched gear (⚙)
 *       -> centered WEAREARS eyebrow + bold title + status line
 *       -> 3 wide pebble battery capsules (82dp, R=30dp, centered 44dp bar, tap to refresh)
 *       -> unified 34dp Control Deck (Listening Mode + right live mode label + divider + default-visible Volume!)
 *       -> 2-column Bento tiles (EQ with live 5-band blue curve | Spatial Audio with live status dot & scene)
 *   - Watch (手表端核心UI.html):
 *       Top frosted status pill ([ ● 已连接 ]) -> compact model -> 电量 + (↻) -> 2+1 mirrored cards
 *       -> Listening Mode -> Volume (default-visible!) -> Spatial Audio -> bottom frosted 设置 capsule.
 */
final class GlassHome {
    private final Activity host;
    private final GlassWidgets ui;
    private final TextView model, select, reconnect, sub;
    private TextView pillName, modeBadge, eqSubLabel, spatialChipLabel, spatialSubLabel;
    private MiniEqCurveView eqCurve;
    private StatusDotView pillDot;
    private static final int[] SCENES = {R.string.spatial_scene_wide, R.string.spatial_scene_cinema,
            R.string.spatial_scene_concert, R.string.spatial_scene_studio};
    private View volumeDivider;
    private TextView phonePill;
    private WatchPhoneBattery phoneMonitor;
    private boolean phoneForeground;
    private final View volumeCard;
    private int eqLabel, spatialLabel, sceneLabel, modeLabel = -1;
    private final boolean mesh;
    private final GlassBackdropView backdrop;
    private final NoiseSegmentedView segment;
    private final VolumeBarView volumeControl;
    private String name = "";
    private int state;

    /** Live 5-band cubic bezier mini EQ curve drawn inside the left Bento glass tile (exact Image 1!) */
    private static final class MiniEqCurveView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private static final float[] PREVIEW = {-0.6f, 0.8f, 2.6f, 2.0f, 0.7f};
        private final float[] pending = new float[5];
        private final float[] gains = {-1f, 1f, 3.5f, 2.5f, 1f};

        MiniEqCurveView(Context ctx, int color, float density) {
            super(ctx);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(2.1f * density);
            paint.setColor(color);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void sync(LocalEqualizer eq) {
            if (eq == null) return;
            boolean flat = true;
            for (int i = 0; i < gains.length && i < LocalEqCurve.BANDS; i++) {
                float g = eq.gain(i);
                pending[i] = g;
                if (Math.abs(g) > 0.01f) flat = false;
            }
            float[] next = flat && !eq.enabled() ? PREVIEW : pending;
            if (java.util.Arrays.equals(gains, next)) return;
            System.arraycopy(next, 0, gains, 0, gains.length);
            rebuildPath(getWidth(), getHeight());
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            rebuildPath(w, h);
        }

        private void rebuildPath(float w, float h) {
            if (w <= 4f || h <= 4f) return;
            float pad = paint.getStrokeWidth();
            float usableW = w - pad * 2f;
            float mid = h * 0.52f;
            float span = h * 0.38f;
            path.rewind();
            float prevX = pad;
            float prevY = mid - (gains[0] / 6f) * span;
            path.moveTo(prevX, prevY);
            for (int i = 1; i < gains.length; i++) {
                float x = pad + (i / (float) (gains.length - 1)) * usableW;
                float y = mid - Math.max(-1f, Math.min(1f, gains[i] / 6f)) * span;
                float mx = (prevX + x) * 0.5f;
                path.cubicTo(mx, prevY, mx, y, x, y);
                prevX = x;
                prevY = y;
            }
        }

        @Override protected void onDraw(Canvas c) {
            if (getWidth() > 4 && getHeight() > 4) c.drawPath(path, paint);
        }
    }

    GlassHome(Activity host, int style, boolean mesh) {
        this.host = host;
        this.mesh = mesh;
        ui = new GlassWidgets(host, style);
        LinearLayout col = host.findViewById(R.id.neo_content_column);
        col.setClipToPadding(false);
        col.setClipChildren(false);
        backdrop = GlassBackdropView.install((android.view.ViewGroup) col.getParent().getParent(), col, ui, true);
        segment = host.findViewById(R.id.noise_seg);
        volumeControl = host.findViewById(R.id.volume_bar);
        volumeControl.bindSoundwave(backdrop);
        ui.insets(col);
        View hero = host.findViewById(R.id.neo_battery_card);

        model = host.findViewById(R.id.glass_model);
        sub = host.findViewById(R.id.sub);
        select = host.findViewById(R.id.glass_select);
        reconnect = host.findViewById(R.id.cta_reconnect);
        select.setOnClickListener(v -> host.startActivity(SettingsActivity.chooseIntent(host)));
        host.findViewById(R.id.glass_settings).setOnClickListener(v -> host.startActivity(SettingsActivity.intent(host)));
        host.findViewById(R.id.glass_lab).setOnClickListener(v -> host.startActivity(SpatialLabActivity.intent(host)));
        host.findViewById(R.id.glass_eq).setOnClickListener(v -> host.startActivity(new Intent(host, LocalEqActivity.class)));

        for (int id : new int[]{R.id.refresh, R.id.glass_settings}) {
            View button = host.findViewById(id);
            GlassSurface.bind(button, style, GlassSurface.LENS);
        }
        for (int id : new int[]{R.id.glass_select, R.id.btn_find_buds, R.id.open_settings})
            GlassSurface.bind(host.findViewById(id), style, GlassSurface.BUTTON);
        GlassSurface.bind(reconnect, style, GlassSurface.PRIMARY);
        GlassSurface.bind(host.findViewById(R.id.status_chip), style, GlassSurface.WARNING);
        boolean diveMode = !ui.watch && NeoStyle.dive(host, style);
        GlassWidgets deepUi = diveMode ? new GlassWidgets(host, StyleChoice.glass(true, false)) : ui;
        for (int id : new int[]{R.id.volume_card, R.id.noise_card, R.id.equalizer_card})
            ui.panel(host.findViewById(id));
        for (int id : new int[]{R.id.spatial_card, R.id.local_spatial_card, R.id.extras_toggles_card,
                R.id.scope_limit_card}) deepUi.panel(host.findViewById(id));

        host.findViewById(R.id.btn_spatial_lab).setVisibility(View.GONE);
        host.findViewById(R.id.disclaimer_row).setVisibility(View.GONE);
        TextView notice = host.findViewById(R.id.open_settings);
        notice.setText(R.string.glass_notice);
        if (diveMode) GlassSurface.bind(notice, deepUi.style, GlassSurface.BUTTON);
        deepUi.action(notice);
        notice.setTextColor(NeoStyle.textDim(deepUi.style));
        host.findViewById(R.id.btn_find_buds).setMinimumHeight(ui.dp(44));
        volumeControl.getLayoutParams().height = ui.dp(44);
        segment.getLayoutParams().height = ui.dp(ui.watch ? 56 : 62);

        LinearLayout noise = host.findViewById(R.id.noise_card);
        LinearLayout volume = host.findViewById(R.id.volume_card);
        volumeCard = volume;
        TextView noiseTitle = (TextView) noise.getChildAt(0);
        noiseTitle.setText(R.string.glass_listening);
        col.removeView(noise);
        col.addView(noise, col.indexOfChild(volume));
        ((LinearLayout.LayoutParams) volumeControl.getLayoutParams()).topMargin = ui.dp(4);

        int pad = ui.dp(ui.watch ? 12 : 16);
        volume.setPadding(pad, pad, pad, ui.dp(8));
        LinearLayout tools = host.findViewById(R.id.glass_tools);
        col.removeView(tools);
        col.addView(tools, col.indexOfChild(volume) + 1);

        if (ui.stack) {
            ui.stack(host.findViewById(R.id.glass_actions));
            LinearLayout status = host.findViewById(R.id.glass_status_line);
            status.setOrientation(LinearLayout.VERTICAL);
            status.setGravity(Gravity.CENTER);
            View badge = host.findViewById(R.id.status_chip);
            ((LinearLayout.LayoutParams) badge.getLayoutParams()).setMarginStart(0);
        }

        LinearLayout toolbar = host.findViewById(R.id.glass_toolbar);
        // Both layouts reparent the refresh action. Resolve it from its own toolbar
        // before detaching anything from the Activity's view tree.
        View refreshBtn = toolbar.findViewById(R.id.refresh);
        View settingsBtn = toolbar.findViewById(R.id.glass_settings);

        if (!ui.watch) {
            // ---------------- PHONE: 1:1 EXACT COPY OF IMAGE 1 (wearears-app.js / wearears-shell.css) ----------------
            // 1) Top Bar inside scroll column: Compact Device Pill on left + breathing gap + ONLY single Notched Gear (⚙) on right!
            toolbar.removeAllViews();
            toolbar.setOrientation(LinearLayout.HORIZONTAL);
            toolbar.setGravity(Gravity.CENTER_VERTICAL);
            toolbar.setPadding(0, ui.dp(2), 0, ui.dp(8));

            // Keep R.id.refresh in tree (GONE) so tapping battery capsules calls refresh.performClick() cleanly
            refreshBtn.setVisibility(View.GONE);
            toolbar.addView(refreshBtn, new LinearLayout.LayoutParams(0, 0));

            LinearLayout devicePill = new LinearLayout(host);
            devicePill.setOrientation(LinearLayout.HORIZONTAL);
            devicePill.setGravity(Gravity.CENTER_VERTICAL);
            devicePill.setPadding(ui.dp(13), 0, ui.dp(13), 0);
            GlassSurface.bind(devicePill, style, GlassSurface.BUTTON);
            devicePill.setOnClickListener(v -> host.startActivity(SettingsActivity.chooseIntent(host)));

            pillDot = new StatusDotView(host);
            pillDot.setDotState(NeoStyle.pulseColor(style), true);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(-2, -2);
            dotLp.setMarginEnd(ui.dp(8));
            devicePill.addView(pillDot, dotLp);

            pillName = new TextView(host);
            pillName.setText(R.string.card_headset);
            pillName.setTextColor(NeoStyle.textPrimary(style));
            pillName.setTextSize(13.5f);
            pillName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            pillName.setSingleLine(true);
            pillName.setEllipsize(TextUtils.TruncateAt.END);
            pillName.setMaxWidth(ui.dp(Math.max(150, ui.width - 140)));
            devicePill.addView(pillName, new LinearLayout.LayoutParams(-2, -2));

            TextView chev = new TextView(host);
            chev.setText("⌄");
            chev.setTextColor(NeoStyle.textFaint(style));
            chev.setTextSize(14f);
            chev.setPadding(ui.dp(7), 0, 0, ui.dp(3));
            devicePill.addView(chev, new LinearLayout.LayoutParams(-2, -2));

            GlassWidgets.springTouch(devicePill, style);
            GlassWidgets.springTouch(settingsBtn, style);
            toolbar.addView(devicePill, new LinearLayout.LayoutParams(-2, ui.dp(44)));
            toolbar.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1f));

            int lensSz = ui.dp(44);
            settingsBtn.setPadding(ui.dp(11), ui.dp(11), ui.dp(11), ui.dp(11));
            toolbar.addView(settingsBtn, new LinearLayout.LayoutParams(lensSz, lensSz));

            // 2) Hero Stage: uppercase WEAREARS eyebrow -> big bold device title -> clean status meta
            LinearLayout heroCol = (LinearLayout) hero;
            TextView eyebrow = new TextView(host);
            eyebrow.setText("WEAREARS");
            eyebrow.setGravity(Gravity.CENTER);
            eyebrow.setTextSize(10.5f);
            eyebrow.setLetterSpacing(0.16f);
            eyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            eyebrow.setTextColor(NeoStyle.textFaint(style));
            LinearLayout.LayoutParams eyeLp = new LinearLayout.LayoutParams(-1, -2);
            eyeLp.topMargin = ui.dp(4);
            eyeLp.bottomMargin = ui.dp(2);
            heroCol.addView(eyebrow, 0, eyeLp);

            model.setTextSize(26f);
            model.setLetterSpacing(-0.03f);
            model.setTextColor(NeoStyle.textPrimary(style));

            // 3) Unified 34dp Master Control Deck (Listening Mode + right live mode label + hairline divider + Volume!)
            GlassSurface.bind(noise, style, GlassSurface.CONTROL_DECK);
            noise.setPadding(ui.dp(16), ui.dp(15), ui.dp(16), ui.dp(15));
            noise.removeView(noiseTitle);
            LinearLayout deckHead = new LinearLayout(host);
            deckHead.setOrientation(LinearLayout.HORIZONTAL);
            deckHead.setGravity(Gravity.CENTER_VERTICAL);
            noiseTitle.setTextSize(13.5f);
            noiseTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            deckHead.addView(noiseTitle, new LinearLayout.LayoutParams(0, -2, 1f));
            modeBadge = new TextView(host);
            modeBadge.setTextSize(12.5f);
            modeBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            modeBadge.setTextColor(NeoStyle.textDim(style));
            deckHead.addView(modeBadge, new LinearLayout.LayoutParams(-2, -2));
            noise.addView(deckHead, 0, new LinearLayout.LayoutParams(-1, -2));

            // Merge volume_card seamlessly inside noise_card below a 1px hairline divider (exact Image 1!)
            col.removeView(volume);
            volume.setBackground(null);
            volume.setPadding(0, ui.dp(11), 0, 0);
            if (volume.getChildCount() > 0 && volume.getChildAt(0) instanceof ViewGroup) {
                ViewGroup volHead = (ViewGroup) volume.getChildAt(0);
                if (volHead.getChildCount() > 0 && volHead.getChildAt(0) instanceof TextView) {
                    TextView vt = (TextView) volHead.getChildAt(0);
                    vt.setTextSize(13.5f);
                    vt.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                    vt.setTextColor(NeoStyle.textPrimary(style));
                }
                TextView vv = volume.findViewById(R.id.volume_value);
                if (vv != null) {
                    vv.setTextSize(12.5f);
                    vv.setTextColor(NeoStyle.textDim(style));
                }
            }
            volumeDivider = new View(host);
            volumeDivider.setBackgroundColor(NeoStyle.light(style) ? 0x160B162C : 0x1AFFFFFF);
            LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(-1, Math.max(1, ui.dp(0.8f)));
            divLp.topMargin = ui.dp(12);
            noise.addView(volumeDivider, divLp);
            LinearLayout.LayoutParams volLp = new LinearLayout.LayoutParams(-1, -2);
            volLp.topMargin = 0;
            noise.addView(volume, volLp);

            // 4) 2-Column Side-by-Side Bento Glass Tiles (EQ with live curve | Spatial with live status dot!)
            TextView eqView = host.findViewById(R.id.glass_eq);
            TextView labView = host.findViewById(R.id.glass_lab);
            tools.removeAllViews();
            tools.setBackground(null);
            tools.setOrientation(LinearLayout.HORIZONTAL);
            tools.setPadding(0, 0, 0, 0);
            ((LinearLayout.LayoutParams) tools.getLayoutParams()).topMargin = ui.dp(12);

            LinearLayout eqTile = buildEqBentoTile(style, eqView);
            LinearLayout labTile = buildSpatialBentoTile(style, labView);

            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, -1, 1f);
            leftLp.setMarginEnd(ui.dp(11));
            tools.addView(eqTile, leftLp);
            tools.addView(labTile, new LinearLayout.LayoutParams(0, -1, 1f));
        } else {
            // ---------------- WATCH: 1:1 EXACT COPY OF 手表端核心UI.html ----------------
            GlassSurface.bind(tools, style, GlassSurface.GROUP);
            for (int id : new int[]{R.id.glass_eq, R.id.glass_lab}) {
                TextView row = host.findViewById(id);
                row.setMinHeight(ui.dp(44));
                row.setTextSize(13f);
                row.setTypeface(Typeface.DEFAULT);
                row.setPadding(pad, ui.dp(6), pad, ui.dp(6));
                row.setBackground(new android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(0x2488888D), null,
                        new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
            }

            LinearLayout card = (LinearLayout) hero;
            LinearLayout statusLine = host.findViewById(R.id.glass_status_line);
            View pillInner = statusLine.getChildAt(0);
            if (pillInner != null) {
                GlassSurface.bind(pillInner, style, GlassSurface.BUTTON);
                pillInner.setPadding(ui.dp(14), ui.dp(7), ui.dp(14), ui.dp(7));
            }
            TextView statusTv = host.findViewById(R.id.status);
            statusTv.setIncludeFontPadding(false);
            statusTv.setTextSize(13.5f);
            statusTv.setTextColor(NeoStyle.textPrimary(style));
            statusTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));

            card.removeView(statusLine);
            card.addView(statusLine, 0);
            ((LinearLayout.LayoutParams) statusLine.getLayoutParams()).topMargin = 0;

            model.setTextSize(12f);
            model.setTypeface(Typeface.DEFAULT);
            model.setTextColor(NeoStyle.textDim(style));
            model.setIncludeFontPadding(false);
            int titleInset = ui.dp(Math.max(8, ui.width * 0.06f));
            model.setPadding(titleInset, ui.dp(5), titleInset, 0);

            toolbar.removeView(refreshBtn);
            col.removeView(toolbar);

            LinearLayout battHead = new LinearLayout(host);
            battHead.setOrientation(LinearLayout.HORIZONTAL);
            battHead.setGravity(Gravity.CENTER_VERTICAL);
            battHead.setPadding(ui.dp(4), ui.dp(4), ui.dp(2), ui.dp(2));
            TextView battTitle = new TextView(host);
            battTitle.setText(R.string.battery_title);
            battTitle.setTextSize(13.5f);
            battTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            battTitle.setTextColor(NeoStyle.textDim(style));
            battHead.addView(battTitle, new LinearLayout.LayoutParams(0, -2, 1f));
            int btnSz = ui.dp(38);
            refreshBtn.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
            battHead.addView(refreshBtn, new LinearLayout.LayoutParams(btnSz, btnSz));

            View levelsView = host.findViewById(R.id.glass_levels);
            int levelsIdx = card.indexOfChild(levelsView);
            card.addView(battHead, Math.max(0, levelsIdx), new LinearLayout.LayoutParams(-1, -2));
            ((LinearLayout.LayoutParams) levelsView.getLayoutParams()).topMargin = ui.dp(5);

            card.removeView(sub);
            card.addView(sub, card.indexOfChild(levelsView) + 1);
            sub.setTextSize(11.5f);

            ((LinearLayout.LayoutParams) hero.getLayoutParams()).topMargin = 0;
            hero.setPadding(0, 0, 0, ui.dp(4));

            LinearLayout actions = host.findViewById(R.id.glass_actions);
            int inset = ui.dp(ui.width < 190 ? 4 : 10);
            actions.setPadding(inset, 0, inset, 0);

            TextView chip = host.findViewById(R.id.status_chip);
            chip.setTextSize(11f);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(ui.dp(6), ui.dp(2), ui.dp(6), ui.dp(2));

            for (int id : new int[]{R.id.glass_select, R.id.cta_reconnect})
                ui.action(host.findViewById(id));

            addPhoneBattery(col, notice);
            TextView settingsCta = new TextView(host);
            settingsCta.setText(R.string.cta_settings);
            settingsCta.setTextColor(NeoStyle.textPrimary(style));
            settingsCta.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            settingsCta.setTextSize(14f);
            settingsCta.setGravity(Gravity.CENTER);
            settingsCta.setMinHeight(ui.dp(44));
            settingsCta.setMinWidth(ui.dp(124));
            settingsCta.setPadding(ui.dp(22), ui.dp(9), ui.dp(22), ui.dp(9));
            GlassSurface.bind(settingsCta, style, GlassSurface.BUTTON);
            settingsCta.setOnClickListener(v -> host.startActivity(SettingsActivity.intent(host)));
            LinearLayout.LayoutParams ctaLp = new LinearLayout.LayoutParams(-2, -2);
            ctaLp.gravity = Gravity.CENTER_HORIZONTAL;
            ctaLp.topMargin = ui.dp(12);
            int noticeIdx = col.indexOfChild(notice);
            col.addView(settingsCta, noticeIdx >= 0 ? noticeIdx : col.getChildCount(), ctaLp);
        }
        refreshBentoMetrics();
    }

    private void addPhoneBattery(LinearLayout column, View notice) {
        if (!ui.watch || column == null) return;
        TextView pill = new TextView(host);
        phonePill = pill;
        pill.setVisibility(View.GONE);
        pill.setTextColor(NeoStyle.textPrimary(ui.style));
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.setGravity(Gravity.CENTER);
        pill.setIncludeFontPadding(false);
        pill.setSingleLine();
        pill.setMinHeight(ui.dp(33));
        pill.setPadding(ui.dp(11), ui.dp(6), ui.dp(11), ui.dp(6));
        pill.setCompoundDrawablePadding(ui.dp(3));
        GlassSurface.bind(pill, ui.style, GlassSurface.BUTTON);
        pill.setFocusable(false);
        int width = ui.dp(Math.min(136, ui.width * .69f));
        Drawable bolt = host.getDrawable(R.drawable.ic_bolt);
        if (bolt != null) {
            bolt = bolt.mutate();
            bolt.setTint(NeoStyle.accentColor(ui.style));
            bolt.setBounds(0, 0, ui.dp(14), ui.dp(14));
        }
        final Drawable chargingIcon = bolt;
        phoneMonitor = PeerBatterySync.phoneMonitor(host, (level, charging) -> {
            if (level < 0) {
                pill.setVisibility(View.GONE);
                pill.setText("");
                pill.setContentDescription(null);
                return;
            }
            String label = host.getString(R.string.glass_phone_level, level);
            pill.setCompoundDrawablesRelative(null, null, charging ? chargingIcon : null, null);
            // Keep the full localized 100% label inside the safe chord at large font scales.
            pill.setTextSize(13f);
            float available = Math.max(1, width - pill.getCompoundPaddingLeft() - pill.getCompoundPaddingRight() - 2);
            float measured = pill.getPaint().measureText(label);
            if (measured > available) pill.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                    pill.getTextSize() * available / measured);
            pill.setText(label);
            pill.setContentDescription(charging ? label + " " + host.getString(R.string.glass_charging) : label);
            pill.setVisibility(View.VISIBLE);
        });
        pill.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { phoneMonitor.active(phoneForeground); }
            @Override public void onViewDetachedFromWindow(View v) { phoneMonitor.active(false); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = ui.dp(10);
        int at = notice == null ? -1 : column.indexOfChild(notice);
        column.addView(pill, at < 0 ? column.getChildCount() : at, lp);
    }

    void refreshPhoneBattery() {
        if (phoneMonitor != null) phoneMonitor.refresh();
    }

    private LinearLayout bentoShell(int style, int iconRes, Runnable onClick) {
        LinearLayout tile = new LinearLayout(host);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setMinimumHeight(ui.dp(116));
        tile.setPadding(ui.dp(15), ui.dp(14), ui.dp(15), ui.dp(14));
        GlassSurface.bind(tile, style, GlassSurface.GROUP);
        tile.setClickable(true);
        tile.setFocusable(true);
        tile.setOnClickListener(v -> onClick.run());

        LinearLayout topRow = new LinearLayout(host);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView ic = new ImageView(host);
        Drawable dIcon = host.getDrawable(iconRes);
        if (dIcon != null) {
            dIcon = dIcon.mutate();
            dIcon.setTint(NeoStyle.accentColor(style));
            ic.setImageDrawable(dIcon);
        }
        int icBox = ui.dp(30);
        ic.setPadding(ui.dp(7), ui.dp(7), ui.dp(7), ui.dp(7));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(NeoStyle.light(style) ? 0x1C0070F3 : 0x2938B8FF);
        ic.setBackground(badgeBg);
        topRow.addView(ic, new LinearLayout.LayoutParams(icBox, icBox));
        topRow.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1f));

        ImageView chev = new ImageView(host);
        Drawable dChev = host.getDrawable(R.drawable.glass_next);
        if (dChev != null) {
            dChev = dChev.mutate();
            dChev.setTint(NeoStyle.textFaint(style));
            chev.setImageDrawable(dChev);
        }
        topRow.addView(chev, new LinearLayout.LayoutParams(ui.dp(14), ui.dp(14)));
        tile.addView(topRow, new LinearLayout.LayoutParams(-1, -2));
        GlassWidgets.springTouch(tile, style);
        return tile;
    }

    private void attachBentoTitle(LinearLayout tile, TextView titleView, int style) {
        titleView.setCompoundDrawablesRelative(null, null, null, null);
        titleView.setBackground(null);
        titleView.setClickable(false);
        titleView.setFocusable(false);
        titleView.setMinHeight(0);
        titleView.setPadding(0, ui.dp(6), 0, ui.dp(2));
        titleView.setTextSize(13.5f);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleView.setTextColor(NeoStyle.textPrimary(style));
        titleView.setGravity(Gravity.START);
        tile.addView(titleView, new LinearLayout.LayoutParams(-1, -2));
    }

    private LinearLayout buildEqBentoTile(int style, TextView eqView) {
        LinearLayout tile = bentoShell(style, R.drawable.glass_eq,
                () -> host.startActivity(new Intent(host, LocalEqActivity.class)));
        eqCurve = new MiniEqCurveView(host, NeoStyle.accentColor(style), ui.d);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(-1, ui.dp(24));
        cLp.topMargin = ui.dp(10);
        cLp.bottomMargin = ui.dp(4);
        tile.addView(eqCurve, cLp);
        attachBentoTitle(tile, eqView, style);
        eqSubLabel = new TextView(host);
        eqSubLabel.setTextSize(11.5f);
        eqSubLabel.setTextColor(NeoStyle.textDim(style));
        eqSubLabel.setMaxLines(1);
        eqSubLabel.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(eqSubLabel, new LinearLayout.LayoutParams(-1, -2));
        return tile;
    }

    private LinearLayout buildSpatialBentoTile(int style, TextView labView) {
        LinearLayout tile = bentoShell(style, R.drawable.glass_lab,
                () -> host.startActivity(SpatialLabActivity.intent(host)));
        LinearLayout statusRow = new LinearLayout(host);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(host);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(NeoStyle.accentColor(style));
        dot.setBackground(dotBg);
        int dotSz = ui.dp(6.5f);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dotSz, dotSz);
        dLp.setMarginEnd(ui.dp(6));
        statusRow.addView(dot, dLp);
        spatialChipLabel = new TextView(host);
        spatialChipLabel.setTextSize(11f);
        spatialChipLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        spatialChipLabel.setTextColor(NeoStyle.textFaint(style));
        spatialChipLabel.setMaxLines(1);
        spatialChipLabel.setEllipsize(TextUtils.TruncateAt.END);
        statusRow.addView(spatialChipLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-1, ui.dp(24));
        sLp.topMargin = ui.dp(10);
        sLp.bottomMargin = ui.dp(4);
        tile.addView(statusRow, sLp);

        attachBentoTitle(tile, labView, style);
        spatialSubLabel = new TextView(host);
        spatialSubLabel.setTextSize(11.5f);
        spatialSubLabel.setTextColor(NeoStyle.textDim(style));
        spatialSubLabel.setMaxLines(1);
        spatialSubLabel.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(spatialSubLabel, new LinearLayout.LayoutParams(-1, -2));
        return tile;
    }

    void refreshBentoMetrics() {
        if (volumeDivider != null) {
            int visibility = volumeCard.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE;
            if (volumeDivider.getVisibility() != visibility) volumeDivider.setVisibility(visibility);
        }
        if (eqCurve != null) {
            LocalEqualizer eq = WearEarsSpatialEffect.get(host).equalizer;
            eqCurve.sync(eq);
            int next = eq.enabled() ? R.string.local_eq_active : R.string.local_eq_off;
            if (eqLabel != next) {
                eqLabel = next;
                eqSubLabel.setText(next);
            }
        }
        if (spatialChipLabel != null && spatialSubLabel != null) {
            int status = AppPrefs.localSpatialEnabled(host)
                    ? R.string.local_spatial_status_session : R.string.spatial_lab_title;
            if (spatialLabel != status) {
                spatialLabel = status;
                spatialChipLabel.setText(status);
            }
            int scene = SCENES[Math.max(0, Math.min(SCENES.length - 1, AppPrefs.localSpatialScene(host)))];
            if (sceneLabel != scene) {
                sceneLabel = scene;
                spatialSubLabel.setText(scene);
            }
        }
    }

    void trimMemory(int level) {
        if (backdrop != null) backdrop.trimMemory(level);
    }

    void active(boolean foreground) {
        if (phoneMonitor != null) {
            phoneForeground = foreground && AppPrefs.hasDisclaimer(host);
            phoneMonitor.active(phoneForeground && phonePill.isAttachedToWindow());
        }
        if (backdrop != null) backdrop.active(foreground);
        segment.glassActive(foreground);
        if (foreground) refreshBentoMetrics();
        if (!foreground) {
            volumeControl.stopInteraction();
            View refresh = host.findViewById(R.id.refresh);
            if (refresh != null) {
                refresh.animate().cancel();
                refresh.setRotation(0);
            }
        }
    }

    void listeningMode(int mode) {
        if (backdrop != null) backdrop.mode(mode);
        if (modeBadge != null) {
            int labelRes = mode == TwsClient.MODE_ANC ? R.string.tile_mode_anc
                    : mode == TwsClient.MODE_TRANS ? R.string.tile_mode_trans
                    : mode == TwsClient.MODE_OFF ? R.string.tile_mode_off : 0;
            if (modeLabel != labelRes) {
                modeLabel = labelRes;
                modeBadge.setText(labelRes == 0 ? "" : host.getString(labelRes));
            }
        }
        refreshBentoMetrics();
    }

    void state(int status, boolean connected, String title) {
        state = status;
        TextView badge = host.findViewById(R.id.status_chip);
        if (badge.getVisibility() == View.VISIBLE) fitBadge(badge);
        name = connected && title != null ? title.trim() : "";
        String label = name.isEmpty() ? host.getString(R.string.card_headset) : name;
        if (!label.contentEquals(model.getText())) model.setText(label);
        if (pillName != null && !label.contentEquals(pillName.getText())) pillName.setText(label);
        if (pillDot != null) pillDot.setDotState(connected ? NeoStyle.pulseColor(ui.style) : NeoStyle.textFaint(ui.style), !connected);
        boolean canSelect = !mesh && !connected && state != R.string.status_connecting
                && state != R.string.status_no_perm && state != R.string.status_bt_off;
        select.setVisibility(canSelect ? View.VISIBLE : View.GONE);
        if (state == R.string.status_no_perm) reconnect.setText(R.string.glass_permission);
        if (state == R.string.status_bt_off) reconnect.setText(R.string.glass_check_bluetooth);
        if (state == R.string.status_no_device) reconnect.setText(R.string.glass_pair);
        if (state == R.string.status_multiple_devices) reconnect.setText(R.string.cta_rescan);
    }

    void fitBadge(TextView chip) {
        LinearLayout row = host.findViewById(R.id.glass_status_line);
        TextView status = host.findViewById(R.id.status);
        float text = status.getPaint().measureText(status.getText().toString())
                + chip.getPaint().measureText(chip.getText().toString());
        int available = ui.dp(ui.width - (ui.watch ? Math.max(36, ui.width * 0.20f) + 14 : 64));
        boolean inline = !ui.watch && text + ui.dp(42) < available;
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) chip.getLayoutParams();
        int margin = ui.dp(inline ? 6 : 0), top = ui.dp(inline ? 0 : 4);
        if (lp.getMarginStart() != margin || lp.topMargin != top) {
            lp.setMarginStart(margin);
            lp.topMargin = top;
            chip.setLayoutParams(lp);
        }
        row.setOrientation(inline ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
    }

    void subtitle(String value) {
        if (state == R.string.status_parked && !name.isEmpty() && value.startsWith(name + " · "))
            value = value.substring(name.length() + 3);
        boolean hide = value.isEmpty() || value.equals(name) || value.equals(host.getString(R.string.sub_no_device_action))
                || (ui.watch && state == R.string.status_no_device && value.equals(host.getString(R.string.sub_connect_audio)));
        sub.setVisibility(hide ? View.GONE : View.VISIBLE);
        if (!hide && !value.contentEquals(sub.getText())) sub.setText(value);
    }

    boolean openBluetoothSettings() {
        if (state != R.string.status_bt_off && state != R.string.status_no_device) return false;
        try {
            host.startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            return true;
        } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            return false;
        }
    }
}
