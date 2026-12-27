package com.hdz.wearcontrol.desktop;

import com.hdz.wearcontrol.DesktopCoreBridge;
import com.hdz.wearcontrol.DriverProfile;
import com.hdz.wearcontrol.WireDriver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Registry of brand DriverModules from drivers/.
 * Supports automatic matching by Bluetooth device name plus manual brand override fallback.
 */
public final class DesktopDriverRegistry {
    public static final String BRAND_AUTO = "auto";

    private final List<DriverProfile> entries;
    private final Map<String, DriverProfile> byKey;

    public DesktopDriverRegistry() {
        DriverProfile[] raw = DesktopCoreBridge.allBrandModules();
        this.entries = Collections.unmodifiableList(Arrays.asList(raw));
        Map<String, DriverProfile> map = new LinkedHashMap<>();
        for (DriverProfile entry : raw) {
            map.put(entry.key.toLowerCase(Locale.ROOT), entry);
        }
        this.byKey = Collections.unmodifiableMap(map);
    }

    public List<DriverProfile> allBrands() {
        return entries;
    }

    public DriverProfile findByKey(String key) {
        if (key == null) return null;
        return byKey.get(key.trim().toLowerCase(Locale.ROOT));
    }

    // A connection emits many reports for one model. Cache only immutable name recognition,
    // never a live driver, MAC, battery reading or negotiated feature. Safe across scan and EDT.
    private static final class Match {
        final String name;
        final DriverProfile profile;
        Match(String name, DriverProfile profile) { this.name = name; this.profile = profile; }
    }
    private volatile Match recent;

    public DriverProfile matchByName(String deviceName) {
        Match last = recent;
        if (last != null && last.name.equals(deviceName)) return last.profile;
        DriverProfile result = identify(deviceName);
        if (deviceName != null && deviceName.length() <= 256) recent = new Match(deviceName, result);
        return result;
    }

    private DriverProfile identify(String deviceName) {
        if (deviceName == null || deviceName.trim().isEmpty()) return null;
        DriverProfile matched = null;
        for (DriverProfile entry : entries) {
            if (entry.module.matches(deviceName)) {
                if (matched != null) return null;
                matched = entry;
            }
        }
        return matched;
    }

    /**
     * Resolves a brand entry using manual override first, otherwise matching by device name.
     */
    public DriverProfile resolve(String deviceName, String forcedBrandKey) {
        if (BRAND_AUTO.equals(forcedBrandKey)) return matchByName(deviceName);
        if (forcedBrandKey != null && !forcedBrandKey.trim().isEmpty()
                && !BRAND_AUTO.equalsIgnoreCase(forcedBrandKey.trim())) {
            DriverProfile manual = findByKey(forcedBrandKey);
            if (manual != null && manual.modelRequired && !manual.module.matches(deviceName)) return null;
            if (manual != null) return manual;
        }
        return matchByName(deviceName);
    }

    public WireDriver createDriver(String deviceName, String forcedBrandKey) {
        DriverProfile entry = resolve(deviceName, forcedBrandKey);
        return entry == null ? null : entry.module.create();
    }

    /**
     * Scores a discovered Windows Bluetooth device so compatible TWS headsets always
     * float to the top and get auto-selected ahead of phones, PCs, watches, mice, or keyboards.
     */
    public int scoreDevice(WindowsBluetoothBridge.BtDevice dev, String lastMac) {
        if (dev == null) return Integer.MIN_VALUE;
        String name = dev.name == null ? "" : dev.name.trim();
        String lower = name.toLowerCase(Locale.ROOT);
        int score = 0;

        boolean hasAudioKeyword = hasAudioKeyword(lower);
        boolean looksLikeNonAudio = looksLikeNonAudio(lower, hasAudioKeyword);

        DriverProfile profile = looksLikeNonAudio ? null : matchByName(name);
        boolean brandMatched = profile != null && profile.canUseClassic();
        if (brandMatched) {
            score += 1000;
        }
        if (matchesMac(dev, lastMac)) {
            score += 260;
        }
        if (dev.connected) {
            score += 120;
        }
        if (hasAudioKeyword) {
            score += 180;
        }
        if (looksLikeNonAudio) {
            score -= 400;
        }
        return score;
    }

    private static boolean hasAudioKeyword(String lower) {
        return containsAny(lower, "tws", "buds", "airpods", "freebuds", "enco",
                "earphone", "earbud", "headphone", "headset", "linkbuds", "wf-", "wh-", "neobuds",
                "eah-", "ceramics", "orig", "耳机", "耳塞", "头戴", "音箱");
    }

    private static boolean looksLikeNonAudio(String lower, boolean hasAudioKeyword) {
        return !hasAudioKeyword && containsAny(lower,
                "iqoo", "iphone", "galaxy s", "galaxy z", "pixel",
                "xiaomi 1", "redmi k", "mate ", "pura ", "find x", "vivo x", "vivo s", "vivo y",
                "oneplus ", "phone", "手机",
                "watch", "band", "手表", "手环", "mouse", "keyboard", "鼠标", "键盘",
                "desktop-", "laptop-", "macbook", "ipad", "tablet", "平板", "controller", "gamepad", "手柄");

    }

    static boolean matchesMac(WindowsBluetoothBridge.BtDevice dev, String mac) {
        return dev != null && mac != null && !mac.isBlank() && dev.mac.equalsIgnoreCase(mac.trim());
    }

    /** Returns a new list ordered by headphone suitability (best match first). */
    public List<WindowsBluetoothBridge.BtDevice> rankDevices(
            List<WindowsBluetoothBridge.BtDevice> devices, String lastMac) {
        if (devices == null || devices.isEmpty()) return Collections.emptyList();
        List<WindowsBluetoothBridge.BtDevice> ranked = new ArrayList<>(devices);
        ranked.removeIf(java.util.Objects::isNull);
        // Each model is classified once per scan, never once per sort comparison.
        Map<WindowsBluetoothBridge.BtDevice, Integer> scores = new java.util.IdentityHashMap<>(ranked.size());
        for (WindowsBluetoothBridge.BtDevice device : ranked) scores.put(device, scoreDevice(device, lastMac));
        ranked.sort((a, b) -> {
            int sa = scores.get(a);
            int sb = scores.get(b);
            if (sa != sb) return Integer.compare(sb, sa);
            if (a.connected != b.connected) return a.connected ? -1 : 1;
            return a.name.compareToIgnoreCase(b.name);
        });
        return ranked;
    }

    /** Picks the highest ranked connected headphone or an explicitly remembered device. */
    public WindowsBluetoothBridge.BtDevice findAutoConnectCandidate(
            List<WindowsBluetoothBridge.BtDevice> ranked, String lastMac) {
        if (ranked == null) return null;
        for (WindowsBluetoothBridge.BtDevice device : ranked) {
            if (device == null || !device.connected) continue;
            DriverProfile profile = matchByName(device.name);
            if (profile != null && !profile.canUseClassic()) continue;
            if (matchesMac(device, lastMac)) return device;
            String lower = device.name.toLowerCase(Locale.ROOT);
            if (profile != null && !looksLikeNonAudio(lower, hasAudioKeyword(lower))) return device;
        }
        return null;
    }

    WindowsBluetoothBridge.BtDevice findReconnectCandidate(
            List<WindowsBluetoothBridge.BtDevice> ranked, String lastMac, String lastBrand) {
        for (WindowsBluetoothBridge.BtDevice device : ranked) {
            if (matchesMac(device, lastMac) && device.connected && direct(device.name, lastBrand)) return device;
        }
        return findAutoConnectCandidate(ranked, "");
    }

    boolean requiresRelay(String name, String brand) {
        DriverProfile identified = matchByName(name);
        if (identified != null && !identified.canUseClassic()) return true;
        DriverProfile forced = findByKey(brand);
        return forced != null && !forced.canUseClassic();
    }

    boolean direct(String name, String brand) {
        return !requiresRelay(name, brand) && resolve(name, brand) != null;
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }
}
