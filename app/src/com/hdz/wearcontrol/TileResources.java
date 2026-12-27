package com.hdz.wearcontrol;

import android.content.Context;

import androidx.wear.tiles.ResourceBuilders;

/**
 * 磁贴资源表: 1 张复合仪表盘 PNG(运行时画) + 3 个降噪图标(直接引用 drawable)。
 *
 * <p>图片按电量、充电标志、语言和画法缓存；布局资源版本由 TileRenderSpec 还原。
 * 改画法时递增 ART_REV，避免误用旧位图。
 *
 * <p>单电池设备(标准协议兜底/单电池头戴)走 {@link #buildSingle},
 * 至上与玻璃保留整张表盘，其余样式只放模式图标。
 */
final class TileResources {

    /** 复合仪表盘(三层环 + 全部文字) */
    static final String ID_DIAL = "dial";
    static final String ID_DIAL_PENDING = "dial_pending";
    static final String ID_IC_OFF = "ic_off";
    static final String ID_IC_TRANS = "ic_trans";
    static final String ID_IC_ANC = "ic_anc";

    /** 画法版本: 视觉规格一变就 bump(旧值 a1.0 对应三个独立圆环的旧磁贴) */
    static final String ART_REV = "a7.1";

    private static volatile byte[] cachePng;
    private static volatile String cacheVersion;

    private TileResources() {
    }

    static int styleOf(Context ctx) {
        return NeoStyle.resolve(ctx, AppPrefs.tileStyle(ctx));
    }

    static String version(TileSnapshot s, int style) {
        return version(s, style, GlassOptions.LENS);
    }

    static String version(TileSnapshot s, int style, int material) {
        return TileArtwork.cacheKey(ART_REV, s, style, material);
    }

    static ResourceBuilders.Resources build(Context ctx, TileSnapshot s, int style, String requestedVersion) {
        TileArtwork art = StyleChoice.glass(style) ? TileArtwork.parse(requestedVersion) : null;
        return build(ctx, s, style, requestedVersion, art == null ? GlassOptions.LENS : art.material);
    }

    static synchronized ResourceBuilders.Resources build(Context ctx, TileSnapshot s, int style,
                                                        String requestedVersion, int material) {
        String ver = version(s, style, material) + "_" + ctx.getResources().getConfiguration().locale.getLanguage();
        byte[] png = cachePng;
        if (png == null || !ver.equals(cacheVersion)) {
            png = pngFor(ctx, s, style, material);
            cachePng = png;
            cacheVersion = ver;
        }
        boolean square = style == StyleChoice.SUPREME || StyleChoice.glass(style);
        int imgW = square ? SuprematistTilePainter.SIZE : 444;
        int imgH = square ? SuprematistTilePainter.SIZE : 228;
        ResourceBuilders.Resources.Builder res = new ResourceBuilders.Resources.Builder()
                .setVersion(requestedVersion)
                .addIdToImageMapping(ID_DIAL, inline(square && s.pendingMode >= 0
                        ? pngFor(ctx, s.withoutPending(), style, material) : png, imgW, imgH))
                .addIdToImageMapping(ID_IC_OFF, androidImage(R.drawable.ic_off))
                .addIdToImageMapping(ID_IC_TRANS, androidImage(R.drawable.ic_trans))
                .addIdToImageMapping(ID_IC_ANC, androidImage(R.drawable.ic_anc));
        if (square && s.pendingMode >= 0) {
            res.addIdToImageMapping(ID_DIAL_PENDING, inline(png, imgW, imgH));
        }
        return res.build();
    }

    /**
     * 单电池设备的资源表: 至上和玻璃磁贴绘制总电量, 其余样式放模式图标。
     */
    static ResourceBuilders.Resources buildSingle(Context ctx, TileSnapshot s, int style, String requestedVersion) {
        if (style == StyleChoice.SUPREME || StyleChoice.glass(style)) {
            return build(ctx, s, style, requestedVersion);
        }
        ResourceBuilders.Resources.Builder res = new ResourceBuilders.Resources.Builder()
                .setVersion(requestedVersion)
                .addIdToImageMapping(ID_IC_OFF, androidImage(R.drawable.ic_off))
                .addIdToImageMapping(ID_IC_TRANS, androidImage(R.drawable.ic_trans))
                .addIdToImageMapping(ID_IC_ANC, androidImage(R.drawable.ic_anc));
        return res.build();
    }

    /**
     * 兜底资源表: 与 {@link TileLayouts#fallback}/{@link TileLayouts#minimal} 配套,
     * 布局里没有任何图, 只保留版本号(版本号必须与布局声明的 resourcesVersion 一致)。
     */
    static ResourceBuilders.Resources empty(String version) {
        return new ResourceBuilders.Resources.Builder()
                .setVersion(version)
                .build();
    }

    static byte[] pngFor(Context ctx, TileSnapshot s, int style) {
        return pngFor(ctx, s, style, StyleChoice.glass(style) ? AppPrefs.glassMaterial(ctx) : GlassOptions.LENS);
    }

    static byte[] pngFor(Context ctx, TileSnapshot s, int style, int material) {
        if (StyleChoice.glass(style)) return GlassTilePainter.png(ctx, s, style, material);
        return style == StyleChoice.SUPREME ? SuprematistTilePainter.png(ctx, s) : NeoTilePainter.png(ctx, s, style);
    }

    private static ResourceBuilders.ImageResource inline(byte[] png, int widthPx, int heightPx) {
        return new ResourceBuilders.ImageResource.Builder()
                .setInlineResource(new ResourceBuilders.InlineImageResource.Builder()
                        .setData(png)
                        .setWidthPx(widthPx)
                        .setHeightPx(heightPx)
                        .setFormat(ResourceBuilders.IMAGE_FORMAT_UNDEFINED)
                        .build())
                .build();
    }

    private static ResourceBuilders.ImageResource androidImage(int drawableResId) {
        return new ResourceBuilders.ImageResource.Builder()
                .setAndroidResourceByResId(new ResourceBuilders.AndroidImageResourceByResId.Builder()
                        .setResourceId(drawableResId)
                        .build())
                .build();
    }
}
