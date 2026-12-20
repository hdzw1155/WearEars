package com.hdz.wearcontrol;

public final class LocalEqChecks {
    public static void main(String[] args) {
        LocalEqCurve curve = new LocalEqCurve();
        short min = -1500, max = 1500;
        for (int band = 0; band < LocalEqCurve.BANDS; band++) {
            assert curve.levelMillibels(LocalEqCurve.centerHz(band) * 1000, min, max) == 0;
        }
        curve.set(0, 99);
        curve.set(1, -99);
        assert curve.gain(0) == 6 && curve.gain(1) == -6;
        assert curve.attenuationDb() == 6;
        assert curve.levelMillibels(20_000, min, max) == 0;
        assert curve.levelMillibels(230_000, min, max) == -1200;
        int midpoint = (int) Math.round(1000 * Math.sqrt(60 * 230));
        assert curve.levelMillibels(midpoint, min, max) == -600;
        assert curve.levelMillibels(230_000, (short) -400, max) == -400;
        assert curve.levelMillibels(20_000_000, min, max) == -600;
        for (int hz = 1; hz <= 24000; hz++) {
            short level = curve.levelMillibels(hz * 1000, min, max);
            assert level >= -1200 && level <= 0;
        }
        curve.set(0, 0);
        assert curve.attenuationDb() == 0;
        assert curve.levelMillibels(230_000, min, max) == -600;
        curve.set(1, 0);
        assert curve.levelMillibels(midpoint, min, max) == 0;
        System.out.println("PASS local EQ interpolation, headroom, native range and flat reset");
    }
}
