package com.hdz.wearcontrol;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.MatrixCursor;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.CursorAdapter;
import android.widget.HeaderViewListAdapter;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.TextView;
import java.util.List;

/** 所有常用选项共用旧版设置页；布局、卡片和选择态沿用 0.3.5。 */
public class SettingsActivity extends Activity {
    private static final int REQUEST_BLUETOOTH = 1;
    private static final String DEVICE_LABEL = "device_label";
    private static final int[] STYLES = {
            StyleChoice.SUPREME, StyleChoice.MINIMAL, StyleChoice.CLASSIC, StyleChoice.LIQUID};
    private static final int[] UI_IDS = {
            R.id.style_supreme,
            R.id.style_neo_new, R.id.style_neo_classic, R.id.style_neo_liquid};
    private static final int[] TILE_IDS = {
            R.id.tile_supreme,
            R.id.tile_neo_new, R.id.tile_neo_classic, R.id.tile_neo_liquid};
    private static final int[] MATERIAL_IDS = {
            R.id.glass_polar, R.id.glass_wave, R.id.glass_azure, R.id.glass_lens};
    private AppScrollView scroll;
    private ArcIndicatorView indicator;
    private AlertDialog deviceDialog;
    private GlassBackdropView glassBackdrop;
    private boolean awaitingOverlay, resumed;
    private int appliedGlass = -1;

    static Intent chooseIntent(Context ctx) {
        return intent(ctx).putExtra("open_device_choice", true);
    }

    @Override protected void onDestroy() {
        if (deviceDialog != null) deviceDialog.dismiss();
        ConnectionPopup.closePreview(this);
        super.onDestroy();
    }

    @Override protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppLocale.wrap(newBase));
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!AppPrefs.hasDisclaimer(this)) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }
        setTitle(R.string.settings_title);
        if (AppPrefs.uiStyle(this) == StyleChoice.GLASS && !DeviceForm.isHud(this,AppPrefs.hostFormOverride(this)))
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        setContentView(R.layout.activity_settings);
        applyPhoneWindowChrome();
        scroll = (AppScrollView) findViewById(R.id.settings_scroll);
        indicator = (ArcIndicatorView) findViewById(R.id.settings_indicator);
        int formOverride = AppPrefs.hostFormOverride(this);
        DeviceForm.styleScrollContainer(this, scroll, indicator, formOverride);
        if (indicator != null && DeviceForm.isWatch(this, formOverride)) {
            indicator.attachTo(scroll);
        }
        for (int style = 0; style < UI_IDS.length; style++) {
            bindStyle(UI_IDS[style], STYLES[style], false);
            bindStyle(TILE_IDS[style], STYLES[style], true);
        }
        bindStyle(R.id.tile_glass, StyleChoice.GLASS, true);
        findViewById(R.id.style_mode_classic).setOnClickListener(view -> {
            if (AppPrefs.uiStyle(this) != StyleChoice.GLASS) return;
            AppPrefs.toggleGlass(this, false);
            TileStore.push(this);
            recreate();
        });
        findViewById(R.id.style_mode_glass).setOnClickListener(view -> {
            if (AppPrefs.uiStyle(this) == StyleChoice.GLASS) return;
            AppPrefs.toggleGlass(this, true);
            TileStore.push(this);
            recreate();
        });
        bindGlassMode(R.id.glass_auto, AppPrefs.GLASS_AUTO);
        bindGlassMode(R.id.glass_day, AppPrefs.GLASS_DAY);
        bindGlassMode(R.id.glass_night, AppPrefs.GLASS_NIGHT);
        bindGlassMode(R.id.glass_dive, AppPrefs.GLASS_DIVE);
        for (int i = 0; i < MATERIAL_IDS.length; i++) {
            final int material = i;
            findViewById(MATERIAL_IDS[i]).setOnClickListener(v -> {
                if (material == AppPrefs.glassMaterial(this)) return;
                AppPrefs.setGlassMaterial(this, material);
                TileStore.push(this);
                PhoneWidgetStore.changed(this);
                recreate();
            });
        }
        findViewById(R.id.glass_opaque).setOnClickListener(view -> {
            AppPrefs.setGlassOpaque(this, ((android.widget.Switch)view).isChecked());
            TileStore.push(this);
            recreate();
        });
        findViewById(R.id.glass_still).setOnClickListener(view -> {
            AppPrefs.setGlassStill(this, ((android.widget.Switch)view).isChecked());
            recreate();
        });
        bindStyle(R.id.tile_follow, AppPrefs.STYLE_FOLLOW, true);
        bindLanguage(R.id.lang_zh, AppPrefs.LANG_ZH);
        bindLanguage(R.id.lang_en, AppPrefs.LANG_EN);
        bindLanguage(R.id.lang_system, "system");
        bindScrollColor(R.id.scroll_color_dynamic, AppPrefs.SCROLL_COLOR_DYNAMIC);
        bindScrollColor(R.id.scroll_color_classic, AppPrefs.SCROLL_COLOR_CLASSIC);
        bindThemeChoice(R.id.theme_night, false);
        bindThemeChoice(R.id.theme_day, true);
        findViewById(R.id.device_choice).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { chooseDevice(); }
        });
        bindPhoneConnMode(R.id.conn_mode_burst, true);
        awaitingOverlay = savedInstanceState != null && savedInstanceState.getBoolean("overlay");
        findViewById(R.id.card_preview).setOnClickListener(v -> ConnectionPopup.preview(this));
        findViewById(R.id.card_enable).setOnClickListener(v -> toggleConnectionCard());
        findViewById(R.id.settings_eq).setOnClickListener(v ->
                startActivity(new Intent(this, LocalEqActivity.class)));
        findViewById(R.id.settings_lab).setOnClickListener(v -> startActivity(SpatialLabActivity.intent(this)));
        bindPhoneConnMode(R.id.conn_mode_keep, false);
        bindHostForm(R.id.form_auto, HostFormLogic.FORM_AUTO);
        bindHostForm(R.id.form_watch, HostFormLogic.FORM_WATCH);
        bindHostForm(R.id.form_phone, HostFormLogic.FORM_PHONE);
        bindHostForm(R.id.form_hud, HostFormLogic.FORM_HUD);
        findViewById(R.id.volume_choice).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                boolean cur = AppPrefs.showVolumeForStyle(SettingsActivity.this, NeoStyle.current(SettingsActivity.this));
                AppPrefs.setShowVolume(SettingsActivity.this, !cur);
                refreshChoices();
            }
        });
        View devEntry = findViewById(R.id.dev_options_entry);
        if (devEntry != null) {
            devEntry.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    startActivity(DeveloperSettingsActivity.intent(SettingsActivity.this));
                }
            });
        }
        View eggEntry = findViewById(R.id.easter_egg_entry);
        if (eggEntry != null) {
            eggEntry.setOnClickListener(v -> EasterEggs.open(this, () -> {
                appliedGlass = -1;
                refreshChoices();
                if (glassBackdrop != null) glassBackdrop.active(true);
            }));
        }
        refreshChoices();
        applyPhoneInsets();
        if (savedInstanceState == null && getIntent().getBooleanExtra("open_device_choice", false)) {
            scroll.post(() -> { if (!isFinishing() && !isDestroyed()) chooseDevice(); });
        }
        if (isHudMode()) {
            View list = findViewById(R.id.settings_list);
            if (list != null) {
                list.post(new Runnable() {
                    @Override public void run() { SwissHudHelper.requestInitialFocus(list); }
                });
            }
        }
    }

    private boolean isHudMode() {
        return DeviceForm.isHud(this, AppPrefs.hostFormOverride(this));
    }

    private boolean isLightSurface() {
        if (isHudMode()) return false;
        int style = NeoStyle.current(this);
        return NeoStyle.light(style) || (!StyleChoice.glass(style) && AppPrefs.settingsDayMode(this));
    }

    private void applyPhoneWindowChrome() {
        if (getResources().getConfiguration().isScreenRound()) {
            return;
        }
        boolean light = isLightSurface();
        int style = NeoStyle.current(this);
        int barCol = !isHudMode() && StyleChoice.glass(style) ? NeoStyle.pageBg(style) : light ? 0xFFF4F3EE : 0xFF000000;
        getWindow().setStatusBarColor(barCol);
        getWindow().setNavigationBarColor(barCol);
        View decor = getWindow().getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (light) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        decor.setSystemUiVisibility(flags);
    }

    private void applyPhoneInsets() {
        int formOverride = AppPrefs.hostFormOverride(this);
        DeviceForm.styleScrollContainer(this, scroll, indicator, formOverride);
        if (getResources().getConfiguration().isScreenRound()) {
            return;
        }
        final View root = findViewById(android.R.id.content);
        final View list = findViewById(R.id.settings_list);
        if (root == null || list == null) {
            return;
        }
        final int baseTop = list.getPaddingTop();
        final int baseBot = list.getPaddingBottom();
        float sides = AppPrefs.uiStyle(this)==StyleChoice.GLASS ? DeviceForm.isWatch(this,formOverride) ? 12f : 16f : 24f;
        final int phoneSide = Math.round(sides * getResources().getDisplayMetrics().density);
        final int maxColPx = DeviceForm.isWatch(this, formOverride) ? 0 : DeviceForm.phoneColumnWidthPx(this);
        final int[] lastInsets = new int[4];
        final Runnable syncPadding = new Runnable() {
            @Override
            public void run() {
                int avail = root.getWidth() > 0
                        ? root.getWidth()
                        : getResources().getDisplayMetrics().widthPixels;
                int contentAvail = Math.max(0, avail - lastInsets[2] - lastInsets[3]);
                int side = maxColPx > 0
                        ? Math.max(phoneSide, (contentAvail - maxColPx) / 2)
                        : phoneSide;
                int padL = lastInsets[2] + side;
                int padT = baseTop + lastInsets[0];
                int padR = lastInsets[3] + side;
                int padB = baseBot + lastInsets[1];
                if (list.getPaddingLeft() != padL || list.getPaddingTop() != padT
                        || list.getPaddingRight() != padR || list.getPaddingBottom() != padB) {
                    list.setPadding(padL, padT, padR, padB);
                }
            }
        };
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                lastInsets[0] = insets.getSystemWindowInsetTop();
                lastInsets[1] = insets.getSystemWindowInsetBottom();
                lastInsets[2] = insets.getSystemWindowInsetLeft();
                lastInsets[3] = insets.getSystemWindowInsetRight();
                syncPadding.run();
                if (indicator != null && indicator.getVisibility() == View.VISIBLE) {
                    indicator.setPadding(0, lastInsets[0], 0, lastInsets[1]);
                }
                return insets;
            }
        });
        if (maxColPx > 0) {
            root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int oldL, int oldT, int oldR, int oldB) {
                    if ((r - l) != (oldR - oldL)) {
                        syncPadding.run();
                    }
                }
            });
        }
        root.requestApplyInsets();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putBoolean("overlay", awaitingOverlay);
        super.onSaveInstanceState(out);
    }

    private void toggleConnectionCard() {
        ConnectionPopup.closePreview(this);
        if (android.provider.Settings.canDrawOverlays(this)) {
            boolean enable = !AppPrefs.connectionCard(this);
            AppPrefs.setConnectionCard(this, enable);
            if (!enable) ConnectionPopup.disconnected(null);
            refreshChoices();
            return;
        }
        new AlertDialog.Builder(this).setTitle(R.string.card_title).setMessage(R.string.card_permission)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    try {
                        awaitingOverlay = true;
                        startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:" + getPackageName())));
                    } catch (RuntimeException unavailable) {
                        awaitingOverlay = false;
                        android.widget.Toast.makeText(this, R.string.card_unavailable, android.widget.Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (awaitingOverlay) {
            awaitingOverlay = false;
            AppPrefs.setConnectionCard(this, android.provider.Settings.canDrawOverlays(this));
        }
        refreshChoices();
        if (glassBackdrop != null) glassBackdrop.active(hasWindowFocus());
        if (scroll != null) scroll.setActive(true);
        if (indicator != null && DeviceForm.isWatch(this, AppPrefs.hostFormOverride(this))) indicator.setActive(true);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (glassBackdrop != null) glassBackdrop.active(resumed && hasFocus);
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (glassBackdrop != null) glassBackdrop.trimMemory(level);
    }

    @Override protected void onPause() {
        resumed = false;
        if (glassBackdrop != null) glassBackdrop.active(false);
        super.onPause();
        PhoneWidgetStore.changed(this);
        ConnectionPopup.closePreview(this);
        if (scroll != null) scroll.setActive(false);
        if (indicator != null && DeviceForm.isWatch(this, AppPrefs.hostFormOverride(this))) indicator.setActive(false);
    }

    private void bindGlassMode(int id, int mode) {
        findViewById(id).setOnClickListener(v -> {
            if (mode == AppPrefs.glassAppearance(this)) return;
            if (mode == AppPrefs.GLASS_DIVE && !NeoStyle.canDive(this)) return;
            AppPrefs.setGlassAppearance(this,mode);
            TileStore.push(this);
            recreate();
        });
    }

    private void bindStyle(int id, final int style, final boolean tile) {
        findViewById(id).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                boolean leaveGlass = !tile && AppPrefs.uiStyle(SettingsActivity.this) == StyleChoice.GLASS;
                if (tile) AppPrefs.setTileStyle(SettingsActivity.this, style);
                else AppPrefs.setUiStyle(SettingsActivity.this, style);
                TileStore.push(SettingsActivity.this);
                if (leaveGlass) recreate();
                else refreshChoices();
            }
        });
    }

    private void bindLanguage(int id, final String language) {
        findViewById(id).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (language.equals(AppPrefs.langChoice(SettingsActivity.this))) return;
                AppPrefs.setLang(SettingsActivity.this, language);
                TileStore.push(SettingsActivity.this);
                recreate();
            }
        });
    }

    private void bindScrollColor(int id, final int colorStyle) {
        findViewById(id).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                AppPrefs.setScrollColorStyle(SettingsActivity.this, colorStyle);
                if (indicator != null && DeviceForm.isWatch(SettingsActivity.this,
                        AppPrefs.hostFormOverride(SettingsActivity.this))) {
                    indicator.refreshColorStyle();
                }
                refreshChoices();
            }
        });
    }

    private void bindThemeChoice(int id, final boolean day) {
        findViewById(id).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                AppPrefs.setSettingsDayMode(SettingsActivity.this, day);
                refreshChoices();
            }
        });
    }

    private void bindPhoneConnMode(int id, final boolean burst) {
        View btn = findViewById(id);
        if (btn == null) return;
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (AppPrefs.phoneBurstMode(SettingsActivity.this) == burst) return;
                AppPrefs.setPhoneBurstMode(SettingsActivity.this, burst);
                ControlHub.get(SettingsActivity.this).connectionModeChanged();
                refreshChoices();
            }
        });
    }

    private void bindHostForm(int id, final int form) {
        View btn = findViewById(id);
        if (btn == null) return;
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (AppPrefs.hostFormOverride(SettingsActivity.this) == form) return;
                AppPrefs.setHostFormOverride(SettingsActivity.this, form);
                ControlHub.get(SettingsActivity.this).connectionModeChanged();
                // Glass reflows the hierarchy for round screens. Rebuild on form changes
                // so the old stack and window chrome cannot leak into phone or HUD mode.
                if (AppPrefs.uiStyle(SettingsActivity.this) == StyleChoice.GLASS) recreate();
                else refreshChoices();
            }
        });
    }

    private void refreshChoices() {
        boolean hud = isHudMode();
        int choice = AppPrefs.uiStyle(this);
        int style = hud ? AppPrefs.STYLE_NEO_NEW : NeoStyle.current(this);
        boolean glass = StyleChoice.glass(style);
        boolean day = !hud && (glass ? NeoStyle.light(style) : AppPrefs.settingsDayMode(this));
        int tile = AppPrefs.tileStyleChoice(this);
        boolean glassOptions = glass || (!hud && tile == StyleChoice.GLASS);
        findViewById(R.id.traditional_options).setVisibility(glass ? View.GONE : View.VISIBLE);
        findViewById(R.id.glass_options).setVisibility(glassOptions ? View.VISIBLE : View.GONE);
        applySettingsTheme(day, style);
        boolean glassSelected = choice == StyleChoice.GLASS;
        setChoice(R.id.style_mode_classic, !glassSelected, day, style);
        setChoice(R.id.style_mode_glass, glassSelected, day, style);
        setChoice(R.id.tile_glass, tile == StyleChoice.GLASS, day, style);
        if (glassOptions) {
            boolean dive = glass && NeoStyle.canDive(this);
            int mode = GlassOptions.appearance(AppPrefs.glassAppearance(this), dive);
            findViewById(R.id.glass_dive).setVisibility(dive ? View.VISIBLE : View.GONE);
            setChoice(R.id.glass_dive, mode == AppPrefs.GLASS_DIVE, day, style);
            // The watch tile can use glass independently of the main screen.
            findViewById(R.id.glass_materials).setVisibility(View.VISIBLE);
            int material = AppPrefs.glassMaterial(this);
            for (int i = 0; i < MATERIAL_IDS.length; i++)
                setChoice(MATERIAL_IDS[i], material == i, day, style);
            setChoice(R.id.glass_auto, mode==AppPrefs.GLASS_AUTO, day, style);
            setChoice(R.id.glass_day, mode==AppPrefs.GLASS_DAY, day, style);
            setChoice(R.id.glass_night, mode==AppPrefs.GLASS_NIGHT, day, style);
            TextView hint = findViewById(R.id.glass_auto_hint);
            hint.setVisibility(mode==AppPrefs.GLASS_AUTO ? View.VISIBLE : View.GONE);
            hint.setTextColor(isLightSurface() ? 0xFF42546A : NeoStyle.textDim(style));
            int switchTextCol = isLightSurface() ? 0xFF101F36 : NeoStyle.textPrimary(style);
            android.widget.Switch opaque = findViewById(R.id.glass_opaque);
            opaque.setChecked(AppPrefs.glassOpaque(this));
            opaque.setTextColor(switchTextCol);
            android.widget.Switch still = findViewById(R.id.glass_still);
            still.setChecked(AppPrefs.glassStill(this));
            still.setTextColor(switchTextCol);
            still.setVisibility(glass ? View.VISIBLE : View.GONE);
        }
        setChoice(R.id.theme_night, !day, day, style);
        setChoice(R.id.theme_day, day, day, style);
        for (int i = 0; i < UI_IDS.length; i++) {
            setChoice(UI_IDS[i], choice == STYLES[i], day, style);
            setChoice(TILE_IDS[i], tile == STYLES[i], day, style);
        }
        setChoice(R.id.tile_follow, tile == AppPrefs.STYLE_FOLLOW, day, style);
        String language = AppPrefs.langChoice(this);
        setChoice(R.id.lang_zh, AppPrefs.LANG_ZH.equals(language), day, style);
        setChoice(R.id.lang_en, AppPrefs.LANG_EN.equals(language), day, style);
        setChoice(R.id.lang_system, "system".equals(language), day, style);
        int scrollColor = AppPrefs.scrollColorStyle(this);
        setChoice(R.id.scroll_color_dynamic, scrollColor == AppPrefs.SCROLL_COLOR_DYNAMIC, day, style);
        setChoice(R.id.scroll_color_classic, scrollColor == AppPrefs.SCROLL_COLOR_CLASSIC, day, style);

        int formOverride = AppPrefs.hostFormOverride(this);
        View phoneConnCard = findViewById(R.id.phone_conn_card);
        if (phoneConnCard != null) {
            phoneConnCard.setVisibility(DeviceForm.isPhone(this, formOverride) ? View.VISIBLE : View.GONE);
        }
        boolean phone = DeviceForm.isPhone(this) && DeviceForm.isPhone(this, formOverride);
        findViewById(R.id.connection_card_settings).setVisibility(phone ? View.VISIBLE : View.GONE);
        if (phone) {
            boolean enabled = AppPrefs.connectionCard(this) && android.provider.Settings.canDrawOverlays(this);
            ((TextView) findViewById(R.id.card_enable)).setText(enabled ? R.string.card_disable : R.string.card_enable);
            setChoice(R.id.card_enable, enabled, day, style);
            setChoice(R.id.card_preview, false, day, style);
        }
        boolean burstMode = AppPrefs.phoneBurstMode(this);
        setChoice(R.id.conn_mode_burst, burstMode, day, style);
        setChoice(R.id.conn_mode_keep, !burstMode, day, style);

        setChoice(R.id.form_auto, formOverride == HostFormLogic.FORM_AUTO, day, style);
        setChoice(R.id.form_watch, formOverride == HostFormLogic.FORM_WATCH, day, style);
        setChoice(R.id.form_phone, formOverride == HostFormLogic.FORM_PHONE, day, style);
        setChoice(R.id.form_hud, formOverride == HostFormLogic.FORM_HUD, day, style);

        TextView devSummary = (TextView) findViewById(R.id.dev_options_summary);
        if (devSummary != null) {
            boolean light = day || style == AppPrefs.STYLE_SUPREME;
            devSummary.setTextColor(light ? 0xFF5A606B : NeoStyle.textDim(style));
            int meshMode = AppPrefs.meshMode(this);
            String meshLabel = getString(meshMode == LocalMeshManager.MODE_HOST
                    ? R.string.settings_mesh_host
                    : (meshMode == LocalMeshManager.MODE_CLIENT
                            ? R.string.settings_mesh_client
                            : R.string.settings_mesh_off));
            String fwLabel = getString(AppPrefs.fwEnabled(this)
                    ? R.string.fw_state_on
                    : R.string.fw_state_off);
            devSummary.setText(getString(R.string.settings_dev_options_summary, meshLabel, fwLabel));
        }
        setChoice(R.id.dev_options_entry,
                AppPrefs.meshMode(this) != LocalMeshManager.MODE_OFF || AppPrefs.localIntentBridge(this),
                day, style);
        TextView eggSummary = findViewById(R.id.easter_egg_summary);
        boolean eggOn = AppPrefs.glassOverexpose(this);
        if (eggSummary != null) {
            boolean light = day || style == AppPrefs.STYLE_SUPREME;
            eggSummary.setTextColor(light ? 0xFF5A606B : NeoStyle.textDim(style));
            eggSummary.setText(eggOn ? R.string.easter_egg_summary_on : R.string.easter_egg_summary_off);
        }
        setChoice(R.id.easter_egg_entry, eggOn, day, style);

        boolean volume = AppPrefs.showVolumeForStyle(this, style);
        setChoice(R.id.volume_choice, volume, day, style);
        setChoice(R.id.settings_eq, false, day, style);
        setChoice(R.id.settings_lab, false, day, style);
        ((TextView) findViewById(R.id.volume_choice)).setText(
                volume ? R.string.settings_volume_hide : R.string.settings_volume_show);
        setChoice(R.id.device_choice, !AppPrefs.deviceAddress(this).isEmpty(), day, style);
        String address = AppPrefs.deviceAddress(this), label = getString(R.string.settings_device_auto);
        if (!address.isEmpty()) {
            label = address;
            if (hasBluetoothPermission()) {
                try {
                    BluetoothAdapter adapter = adapter();
                    if (adapter != null) {
                        String name = adapter.getRemoteDevice(address).getName();
                        if (name != null) label = name;
                    }
                } catch (RuntimeException e) { Log.w("Settings", "Cannot resolve selected device name", e); }
            }
        }
        ((TextView) findViewById(R.id.device_choice)).setText(label);

        if (hud) {
            View list = findViewById(R.id.settings_list);
            if (list != null) {
                SwissHudHelper.applyFocusTree(this, list);
            }
        }
    }

    private BluetoothAdapter adapter() {
        BluetoothManager manager = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        return manager == null ? null : manager.getAdapter();
    }

    private boolean hasBluetoothPermission() {
        return Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** 只读取已配对耳机，选择时不扫描也不建立后台连接。 */
    private void chooseDevice() {
        if (!hasBluetoothPermission()) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQUEST_BLUETOOTH);
            return;
        }
        if (isFinishing() || isDestroyed() || (deviceDialog != null && deviceDialog.isShowing())) return;
        try {
            final BluetoothAdapter adapter = adapter();
            final List<BluetoothDevice> devices = DeviceSelector.audioDevices(adapter);
            final AlertDialog picker = new AlertDialog.Builder(this, NeoStyle.dialogTheme(isLightSurface()))
                    .setTitle(R.string.settings_device)
                    .setSingleChoiceItems(deviceRows(devices), checkedDevice(devices), DEVICE_LABEL,
                            new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            try {
                                selectDevice(which == 0 ? null : devices.get(which - 1));
                            } catch (SecurityException e) {
                                Log.w("Settings", "Cannot select Bluetooth device", e);
                            }
                            refreshChoices();
                            dialog.dismiss();
                        }
                    }).setNegativeButton(R.string.dialog_cancel, null).show();
            deviceDialog = picker;
            // Native single-choice rows keep the dialog theme. Append discoveries so visible choices keep their indices.
            ListAdapter listAdapter = picker.getListView().getAdapter();
            if (listAdapter instanceof HeaderViewListAdapter) {
                listAdapter = ((HeaderViewListAdapter) listAdapter).getWrappedAdapter();
            }
            final CursorAdapter rows = listAdapter instanceof CursorAdapter ? (CursorAdapter) listAdapter : null;
            picker.setOnDismissListener(new DialogInterface.OnDismissListener() {
                @Override public void onDismiss(DialogInterface dialog) {
                    if (rows != null) rows.changeCursor(null);
                }
            });
            AudioConnections.query(this, 0, new AudioConnections.Callback() {
                @Override public void onResult(List<BluetoothDevice> connected, boolean complete) {
                    if (deviceDialog != picker || !picker.isShowing() || isFinishing() || isDestroyed()) return;
                    try {
                        int previousCount = devices.size();
                        for (BluetoothDevice device : DeviceSelector.audioDevices(adapter, connected)) {
                            if (!devices.contains(device)) devices.add(device);
                        }
                        if (rows != null && devices.size() != previousCount) {
                            rows.changeCursor(deviceRows(devices));
                            int checked = checkedDevice(devices);
                            if (checked >= 0) picker.getListView().setItemChecked(checked, true);
                        }
                    } catch (SecurityException e) {
                        Log.w("Settings", "Cannot add connected audio devices", e);
                    }
                }
            });
        } catch (SecurityException e) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQUEST_BLUETOOTH);
        }
    }

    private MatrixCursor deviceRows(List<BluetoothDevice> devices) {
        MatrixCursor rows = new MatrixCursor(new String[]{"_id", DEVICE_LABEL}, devices.size() + 1);
        rows.addRow(new Object[]{0, getString(R.string.settings_device_auto)});
        for (int i = 0; i < devices.size(); i++) {
            BluetoothDevice device = devices.get(i);
            String name = device.getName();
            rows.addRow(new Object[]{i + 1, name == null ? device.getAddress() : name});
        }
        return rows;
    }

    private int checkedDevice(List<BluetoothDevice> devices) {
        String selected = AppPrefs.deviceAddress(this);
        if (selected.isEmpty()) return 0;
        for (int i = 0; i < devices.size(); i++) {
            if (selected.equals(devices.get(i).getAddress())) return i + 1;
        }
        return -1;
    }

    private void selectDevice(BluetoothDevice device) {
        String address = device == null ? "" : device.getAddress();
        if (address.equals(AppPrefs.deviceAddress(this))) return;
        String name = device == null ? "" : device.getName();
        AppPrefs.setDeviceAddress(this, address);
        ControlHub.get(this).deviceChanged();
        // 切换到自动模式时，等主页选定新设备再绑定磁贴地址。
        if (!address.equals(TileStore.deviceAddress(this))) {
            TileStore.selectDevice(this, address, name, 0, TwsClient.VERIF_UNTESTED);
            TileStore.pushNow(this);
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == REQUEST_BLUETOOTH && results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED) chooseDevice();
    }

    private void applySettingsTheme(boolean day, int style) {
        applyPhoneWindowChrome();
        boolean light = day || style == AppPrefs.STYLE_SUPREME;
        if (StyleChoice.glass(style)) {
            if (style != appliedGlass) glassBackdrop = GlassSettings.apply(this, style, false);
            appliedGlass = style;
            return;
        }
        glassBackdrop = null;
        View root = findViewById(R.id.settings_root);
        if (root != null) {
            root.setBackgroundColor(light ? 0xFFF4F3EE : 0xFF000000);
        }
        TextView title = (TextView) findViewById(R.id.settings_title);
        if (title != null) {
            title.setTextColor(light ? 0xFF111317 : 0xFFFFFFFF);
        }
        TextView hint = (TextView) findViewById(R.id.settings_hint);
        if (hint != null) {
            hint.setTextColor(light ? 0xFF5A606B : NeoStyle.textFaint(style));
        }
        int cardBg = isHudMode()
                ? R.drawable.bg_swiss_hud_card
                : (light
                        ? (style == AppPrefs.STYLE_SUPREME ? R.drawable.bg_sup_card_paper : R.drawable.bg_set_card_day)
                        : NeoStyle.cardDrawable(style));
        int captionColor = light ? 0xFF5A606B : NeoStyle.textFaint(style);
        View list = findViewById(R.id.settings_list);
        if (list instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) list;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                if (child instanceof LinearLayout) {
                    child.setBackgroundResource(cardBg);
                    View caption = ((LinearLayout) child).getChildAt(0);
                    if (caption instanceof TextView) {
                        ((TextView) caption).setTextColor(captionColor);
                    }
                }
            }
        }
        View paletteBox = findViewById(R.id.settings_palette);
        if (paletteBox instanceof LinearLayout && ((LinearLayout) paletteBox).getChildCount() > 0) {
            View cap = ((LinearLayout) paletteBox).getChildAt(0);
            if (cap instanceof TextView) ((TextView) cap).setTextColor(captionColor);
        }
    }

    private void setChoice(int id, boolean selected, boolean day, int style) {
        TextView chip = (TextView) findViewById(id);
        if (chip == null) return;
        if (style == AppPrefs.STYLE_SUPREME) {
            chip.setBackgroundResource(selected ? R.drawable.bg_sup_chip_sel : R.drawable.bg_sup_chip);
            chip.setTextColor(selected ? 0xFFFFFFFF : 0xFF101316);
        } else if (day && !StyleChoice.glass(style)) {
            chip.setBackgroundResource(selected ? R.drawable.bg_set_choice_on_day : R.drawable.bg_set_choice_day);
            chip.setTextColor(selected ? 0xFFFFFFFF : 0xFF111317);
        } else {
            NeoStyle.styleChip(chip, style, selected);
        }
        chip.setSelected(selected);
    }

    @Override public boolean onGenericMotionEvent(MotionEvent event) {
        return scroll != null && scroll.onGenericMotionEvent(event) || super.onGenericMotionEvent(event);
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        return scroll != null && scroll.handleRotaryKey(keyCode) || super.onKeyDown(keyCode, event);
    }

    static Intent intent(Context ctx) { return new Intent(ctx, SettingsActivity.class); }
}
