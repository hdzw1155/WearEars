package com.hdz.wearcontrol;

/** Preferences are independent of the persisted style and tile rendering bits. */
final class GlassOptions {
    static final int AUTO = 0, DAY = 1, NIGHT = 2, DIVE = 3;
    static final int POLAR = 0, WAVE = 1, AZURE = 2, LENS = 3;

    private GlassOptions() {}

    static int material(int value) {
        return value >= POLAR && value <= LENS ? value : LENS;
    }

    static int appearance(int value, boolean phone) {
        return value >= AUTO && value <= (phone ? DIVE : NIGHT) ? value : AUTO;
    }

    static boolean dark(int mode, boolean watch, boolean systemDark) {
        int effective = appearance(mode, !watch);
        return effective == NIGHT || effective == AUTO && (watch || systemDark);
    }
}
