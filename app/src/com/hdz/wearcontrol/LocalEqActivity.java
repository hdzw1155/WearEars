package com.hdz.wearcontrol;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.text.NumberFormat;

public final class LocalEqActivity extends AuditionActivity {
    private static final int PICK_AUDIO = 1;

    private final String[] frequencies = new String[LocalEqCurve.BANDS];
    private final SeekBar[] bands = new SeekBar[LocalEqCurve.BANDS];
    private final TextView[] labels = new TextView[LocalEqCurve.BANDS];
    private final Runnable refresh = this::refreshUi;
    private WearEarsSpatialEffect host;
    private LocalEqualizer eq;
    private LocalEqPreview preview;
    private AppScrollView scroll;
    private LinearLayout content;
    private Switch enabled;
    private TextView status;
    private TextView headroom;
    private Button previewButton;
    private int style;

    public LocalEqActivity() { super(PICK_AUDIO); }

    @Override protected void attachBaseContext(Context context) {
        super.attachBaseContext(AppLocale.wrap(context));
    }

    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        if (!AppPrefs.hasDisclaimer(this)) { finish(); return; }
        if (getActionBar() != null) getActionBar().hide();
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        style = AppPrefs.uiStyle(this);
        int bg = NeoStyle.pageBg(style);
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        if (NeoStyle.light(style)) getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        host = WearEarsSpatialEffect.get(this);
        eq = host.equalizer;

        scroll = new AppScrollView(this);
        scroll.setBackgroundColor(bg);
        DeviceForm.styleScrollContainer(this, scroll, null);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        boolean round = getResources().getConfiguration().isScreenRound();
        int side = dp(round ? 22 : 20);
        scroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int inset = Math.max(side, (r - l - DeviceForm.phoneColumnWidthPx(this)) / 2);
            content.setPadding(inset, dp(round ? 30 : 18), inset, dp(round ? 40 : 24));
        });
        scroll.addView(content);
        setContentView(scroll);

        TextView title = label(18, NeoStyle.textPrimary(style));
        title.setGravity(Gravity.CENTER);
        title.setTypeface(null, Typeface.BOLD);
        title.setText(R.string.local_eq_title);
        label(13, NeoStyle.textDim(style)).setText(R.string.local_eq_hint);
        enabled = new Switch(this);
        enabled.setMinHeight(dp(48));
        enabled.setText(R.string.local_eq_enable);
        enabled.setTextColor(NeoStyle.textPrimary(style));
        enabled.setOnClickListener(v -> toggle());
        content.addView(enabled, -1, -2);
        status = label(13, NeoStyle.textDim(style));
        for (int i = 0; i < bands.length; i++) addBand(i);
        headroom = label(13, NeoStyle.textDim(style));
        button(R.string.local_eq_reset, () -> { eq.resetCurve(); refreshUi(); });
        previewButton = button(R.string.local_eq_preview, this::togglePreview);
        preview = new LocalEqPreview(this, host, refresh, () -> toast(R.string.local_eq_preview_error));
        refreshUi();
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView label(int sp, int color) {
        TextView view = new TextView(this);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setPadding(0, dp(4), 0, dp(4));
        content.addView(view, -1, -2);
        return view;
    }

    private Button button(int caption, Runnable click) {
        Button button = new Button(this);
        button.setText(caption);
        button.setAllCaps(false);
        button.setTextColor(NeoStyle.textPrimary(style));
        button.setBackgroundResource(NeoStyle.pillDrawable(style));
        button.setMinHeight(dp(44));
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(8);
        content.addView(button, layout);
        button.setOnClickListener(v -> click.run());
        return button;
    }

    private void addBand(int i) {
        int hz = LocalEqCurve.centerHz(i);
        NumberFormat numbers = NumberFormat.getInstance(getResources().getConfiguration().getLocales().get(0));
        frequencies[i] = hz < 1000 ? hz + " Hz" : numbers.format(hz / 1000.0) + " kHz";
        labels[i] = label(14, NeoStyle.textPrimary(style));
        SeekBar bar = new SeekBar(this);
        bands[i] = bar;
        bar.setId(View.generateViewId());
        labels[i].setLabelFor(bar.getId());
        bar.setMax(LocalEqCurve.RANGE_DB * 2);
        ColorStateList tint = ColorStateList.valueOf(NeoStyle.accentColor(style));
        bar.setProgressTintList(tint);
        bar.setThumbTintList(tint);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar v, int n, boolean user) {
                if (user) {
                    eq.setGain(i, n - LocalEqCurve.RANGE_DB);
                    refreshUi();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar v) {}
            @Override public void onStopTrackingTouch(SeekBar v) {}
        });
        content.addView(bar, -1, dp(40));
    }

    private void toggle() {
        if (enabled.isChecked() && !eq.previouslyEnabled()) {
            enabled.setChecked(false);
            new AlertDialog.Builder(this, NeoStyle.dialogTheme(this))
                    .setTitle(R.string.local_eq_enable).setMessage(R.string.local_eq_confirm)
                    .setNegativeButton(R.string.dialog_cancel, null)
                    .setPositiveButton(R.string.dialog_ok, (d, which) -> setEnabled(true)).show();
        } else {
            setEnabled(enabled.isChecked());
        }
    }

    private void setEnabled(boolean on) {
        eq.setEnabled(on);
        host.syncEqualizer();
        refreshUi();
    }

    private void refreshUi() {
        if (eq == null || isDestroyed() || isFinishing()) return;
        enabled.setChecked(eq.enabled());
        status.setText(statusLabel(eq.status()));
        headroom.setText(getString(R.string.local_eq_headroom, eq.attenuationDb()));
        for (int i = 0; i < bands.length; i++) {
            labels[i].setText(getString(R.string.local_eq_band, frequencies[i], eq.gain(i)));
            bands[i].setProgress(eq.gain(i) + LocalEqCurve.RANGE_DB);
        }
        previewButton.setText(preview != null && preview.active() ? R.string.local_eq_stop : R.string.local_eq_preview);
    }

    private static int statusLabel(LocalEqualizer.Status status) {
        switch (status) {
            case OFF: return R.string.local_eq_off;
            case WAITING: return R.string.local_eq_waiting;
            case ACTIVE: return R.string.local_eq_active;
            case PREVIEW: return R.string.local_eq_active_preview;
            case BUSY: return R.string.local_eq_busy;
            default: return R.string.local_eq_unavailable;
        }
    }

    private void togglePreview() {
        if (preview.active()) { preview.stop(); return; }
        Intent choose = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*")
                .addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(choose, PICK_AUDIO); }
        catch (ActivityNotFoundException e) { toast(R.string.local_eq_pick_error); }
    }

    @Override void playDocument(Uri document) {
        preview.start(document);
    }

    private void toast(int message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }

    @Override public boolean onGenericMotionEvent(MotionEvent event) {
        return (scroll != null && scroll.onGenericMotionEvent(event)) || super.onGenericMotionEvent(event);
    }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        return (scroll != null && scroll.handleRotaryKey(code)) || super.onKeyDown(code, event);
    }

    @Override protected void onResume() {
        super.onResume();
        if (eq == null) return;
        scroll.setActive(true);
        eq.addListener(refresh);
        host.syncEqualizer();
        refreshUi();
    }

    @Override protected void onPause() {
        if (eq != null) {
            eq.removeListener(refresh);
            scroll.setActive(false);
            preview.stop();
        }
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (preview != null) preview.close();
        super.onDestroy();
    }
}
