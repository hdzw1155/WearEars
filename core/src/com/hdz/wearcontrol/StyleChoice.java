package com.hdz.wearcontrol;

/** Preserve the persisted version-15 IDs and map the three retired styles to their successors. */
final class StyleChoice {
    static final int SUPREME = 3, MINIMAL = 4, CLASSIC = 5, LIQUID = 6, GLASS = 8, FOLLOW = -1;

    // Only GLASS is persisted. These render variants keep snapshots self-contained,
    // including Wear tile redraws after the service process has been reclaimed.
    private static final int NIGHT = 1, SOLID = 2;
    static boolean glass(int style) { return style >= GLASS && style <= (GLASS | NIGHT | SOLID); }
    static int glass(boolean dark, boolean solid) { return GLASS | (dark ? NIGHT : 0) | (solid ? SOLID : 0); }
    static boolean night(int style) { return glass(style) && (style & NIGHT) != 0; }
    static boolean solid(int style) { return glass(style) && (style & SOLID) != 0; }

    static int resolve(int saved) {
        switch (saved) {
            case 1: case CLASSIC: return CLASSIC;
            case 2: case LIQUID: return LIQUID;
            case 7: case SUPREME: return SUPREME;
            case GLASS: return GLASS;
            default: return MINIMAL;
        }
    }
    static int tile(int saved) { return saved == FOLLOW ? FOLLOW : resolve(saved); }
    private StyleChoice() { }
}
