package com.hdz.wearcontrol;

import java.util.Locale;
import java.util.regex.Pattern;

/** Reuse the same name separators across driver probes. Protocol matching remains driver-specific. */
public final class ModelName {
    private static final Pattern SEPARATORS = Pattern.compile("[\\s_-]+");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private ModelName() { }

    public static String ascii(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        StringBuilder kept = null;
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                if (kept != null) kept.append(c);
            } else if (kept == null) {
                kept = new StringBuilder(lower.length()).append(lower, 0, i);
            }
        }
        return kept == null ? lower : kept.toString();
    }

    public static String compact(String name) {
        return SEPARATORS.matcher(name.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    public static String words(String name) {
        return SPACES.matcher(name.trim().toLowerCase(Locale.ROOT)).replaceAll(" ");
    }
}
