package com.hdz.wearcontrol;

/** An immutable description of the image requested by a Wear timeline, independent of live preferences. */
final class TileArtwork {
    final TileSnapshot snapshot;
    final int style, material;
    final String lang;

    private TileArtwork(TileSnapshot snapshot, int style, int material, String lang) {
        this.snapshot = snapshot;
        this.style = style;
        this.material = material;
        this.lang = lang;
    }

    static String version(TileSnapshot s, int style, String lang, int material) {
        boolean glass = StyleChoice.glass(style);
        boolean square = glass || style == StyleChoice.SUPREME;
        int caps = square ? s.caps : s.isSingleBattery() ? Controls.CAP_BATTERY_SINGLE : 0;
        String prefix = glass ? "art21g" : square ? "art18" : "art17n";
        String v = prefix + "~" + style + "~" + lang + "~" + caps + "~" + s.battL + "~"
                + s.battR + "~" + s.battC + "~" + s.battTotal + "~" + s.chargeFlags;
        if (square) v += "~" + s.confirmedMode + "~" + s.pendingMode + "~" + s.pendingExpiresAt();
        v += "~" + s.connection;
        return glass ? v + "~" + GlassOptions.material(material) : v;
    }

    static TileArtwork parse(String version) {
        if (version == null || version.length() > 256) return null;
        String[] p = version.split("~", -1);
        if (p.length < 9 || (!"zh".equals(p[2]) && !"en".equals(p[2]))) return null;
        try {
            int style = Integer.parseInt(p[1]);
            boolean neo = "art17n".equals(p[0]);
            int material = GlassOptions.LENS;
            if (neo) {
                if (style < StyleChoice.MINIMAL || style > StyleChoice.LIQUID || p.length > 10) return null;
            } else if ("art18".equals(p[0])) {
                if (style != StyleChoice.SUPREME || p.length != 13) return null;
            } else if ("art19g".equals(p[0]) || "art20g".equals(p[0])) {
                if (!StyleChoice.glass(style) || p.length != 13) return null;
            } else if ("art21g".equals(p[0])) {
                if (!StyleChoice.glass(style) || p.length != 14) return null;
                material = Integer.parseInt(p[13]);
                if (material != GlassOptions.material(material)) return null;
            } else {
                return null;
            }
            int connection = p.length == 9 ? LinkState.CONNECTED : Integer.parseInt(p[neo ? 9 : 12]);
            TileSnapshot snapshot = TileSnapshot.forResources(Integer.parseInt(p[4]), Integer.parseInt(p[5]),
                    Integer.parseInt(p[6]), Integer.parseInt(p[7]), Integer.parseInt(p[8]),
                    neo ? TileSnapshot.UNKNOWN : Integer.parseInt(p[9]), Integer.parseInt(p[3]),
                    neo ? TileSnapshot.UNKNOWN : Integer.parseInt(p[10]), neo ? 0L : Long.parseLong(p[11]), connection);
            return new TileArtwork(snapshot, style, material, p[2]);
        } catch (NumberFormatException invalidVersion) {
            return null;
        }
    }

    static String cacheKey(String revision, TileSnapshot s, int style, int material) {
        String key = revision + "-s" + style + "-" + s.batteryVersion();
        if (s.chargeFlags != TileSnapshot.UNKNOWN) key += "_c" + s.chargeFlags;
        if (style == StyleChoice.SUPREME || StyleChoice.glass(style)) {
            // Both the active button and the pending dots are visible. The deadline is timeline-only.
            key += "_m" + s.confirmedMode + "_p" + s.pendingMode + "_caps" + s.caps + "_link" + s.connection;
        }
        return StyleChoice.glass(style) ? key + "_g" + GlassOptions.material(material) : key;
    }
}
