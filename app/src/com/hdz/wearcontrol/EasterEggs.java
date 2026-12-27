package com.hdz.wearcontrol;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

/**
 * Benign-bug Easter Egg vault at the bottom of Settings.
 * Enforces two explicit confirmations (once to enter, once to enable) with visual/hearing warnings.
 * Enabled eggs stay active across restarts until manually turned off.
 */
final class EasterEggs {
    private EasterEggs() {}

    static void open(Activity activity, Runnable onChanged) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        int theme = NeoStyle.dialogTheme(activity);
        new AlertDialog.Builder(activity, theme)
                .setTitle(R.string.easter_egg_title)
                .setMessage(R.string.easter_egg_enter_warn)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.easter_egg_enter_ok, (d, w) -> showVault(activity, onChanged))
                .show();
    }

    private static void showVault(Activity activity, Runnable onChanged) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        boolean on = AppPrefs.glassOverexpose(activity);
        String state = activity.getString(on ? R.string.easter_egg_state_on : R.string.easter_egg_state_off);
        String item = activity.getString(R.string.easter_egg_overexpose_item, state);
        String[] entries = {item};
        new AlertDialog.Builder(activity, NeoStyle.dialogTheme(activity))
                .setTitle(R.string.easter_egg_vault_title)
                .setItems(entries, (d, which) -> {
                    if (which == 0) toggleOverexpose(activity, on, onChanged);
                })
                .setNegativeButton(R.string.dialog_ok, null)
                .show();
    }

    private static void toggleOverexpose(Activity activity, boolean currentlyOn, Runnable onChanged) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        if (currentlyOn) {
            AppPrefs.setGlassOverexpose(activity, false);
            Toast.makeText(activity, R.string.easter_egg_overexpose_disabled, Toast.LENGTH_SHORT).show();
            if (onChanged != null) onChanged.run();
            return;
        }
        new AlertDialog.Builder(activity, NeoStyle.dialogTheme(activity))
                .setTitle(R.string.easter_egg_overexpose_confirm_title)
                .setMessage(R.string.easter_egg_overexpose_confirm_msg)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.easter_egg_enable_ok, (d, w) -> {
                    AppPrefs.setGlassOverexpose(activity, true);
                    Toast.makeText(activity, R.string.easter_egg_overexpose_enabled, Toast.LENGTH_SHORT).show();
                    if (onChanged != null) onChanged.run();
                })
                .show();
    }
}
