package com.hdz.wearcontrol;

/** Portable graphic EQ curve. Frequencies are mapped to the actual bands on the playback device. */
final class LocalEqCurve {
    private static final int[] CENTERS_HZ = {60, 230, 910, 3600, 14000};
    static final int BANDS = CENTERS_HZ.length;
    static final int RANGE_DB = 6;
    private final int[] gains = new int[BANDS];

    static int centerHz(int band) {
        return CENTERS_HZ[band];
    }

    int gain(int band) {
        return gains[band];
    }

    void set(int band, int db) {
        gains[band] = Math.max(-RANGE_DB, Math.min(RANGE_DB, db));
    }

    /** Offset positive boosts to preserve relative balance without asking the HAL to amplify. */
    int attenuationDb() {
        int peak = 0;
        for (int db : gains) peak = Math.max(peak, db);
        return peak;
    }

    short levelMillibels(int centerMillihertz, short minMb, short maxMb) {
        if (centerMillihertz <= 0 || minMb > 0 || maxMb < 0) {
            throw new IllegalArgumentException("Invalid native EQ band");
        }
        double hz = centerMillihertz / 1000.0;
        double gain = gains[0];
        for (int i = 1; i < BANDS && hz > CENTERS_HZ[i - 1]; i++) {
            double span = (double) CENTERS_HZ[i] / CENTERS_HZ[i - 1];
            double t = Math.min(1.0, Math.log(hz / CENTERS_HZ[i - 1]) / Math.log(span));
            gain = gains[i - 1] + t * (gains[i] - gains[i - 1]);
        }
        int relativeMb = (int) Math.round(100.0 * (gain - attenuationDb()));
        return (short) Math.max(minMb, Math.min(0, relativeMb));
    }
}
