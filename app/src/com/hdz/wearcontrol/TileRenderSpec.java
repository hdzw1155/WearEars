package com.hdz.wearcontrol;

import android.content.Context;
import androidx.wear.tiles.ResourceBuilders;

/** 布局与图片共用的可还原版本，进程重建后仍按原请求返回图片。 */
final class TileRenderSpec {
    static String version(TileSnapshot s, int style, String lang) {
        return version(s, style, lang, GlassOptions.LENS);
    }

    static String version(TileSnapshot s, int style, String lang, int material) {
        return TileArtwork.version(s, style, lang, material);
    }

    static ResourceBuilders.Resources resources(Context ctx, String version) {
        TileArtwork art = TileArtwork.parse(version);
        if (art == null) return TileResources.empty(version == null ? "fallback" : version);
        Context localized = AppLocale.forLanguage(ctx, art.lang);
        if (art.snapshot.isSingleBattery() && !StyleChoice.glass(art.style)) {
            return TileResources.buildSingle(localized, art.snapshot, art.style, version);
        }
        return TileResources.build(localized, art.snapshot, art.style, version, art.material);
    }

    private TileRenderSpec() {}
}
