package android.media.audiofx;

public class Equalizer extends AudioEffect {
    public static int allocations;
    public static boolean alreadyEnabled, fail, rejectSettings;
    public static Equalizer latest;
    public short[] levels = {100, 200, 300};
    public int writes;
    public Equalizer(int priority, int session) {
        if (priority >= 0 || session <= 0) throw new AssertionError("Unsafe session or priority");
        allocations++;
        if (fail) throw new UnsupportedOperationException();
        enabled = alreadyEnabled;
        latest = this;
    }
    public static class Settings {
        public short curPreset = -1, numBands;
        public short[] bandLevels;
    }
    public Settings getProperties() {
        Settings ret = new Settings();
        ret.numBands = (short) levels.length;
        ret.bandLevels = levels.clone();
        return ret;
    }
    public short[] getBandLevelRange() { return new short[]{-1500, 1500}; }
    public int getCenterFreq(short i) { return new int[]{60_000, 910_000, 14_000_000}[i]; }
    public void setProperties(Settings s) {
        if (!control) throw new AssertionError("Changed another owner's settings");
        if (rejectSettings) throw new IllegalStateException("HAL rejected curve");
        writes++;
        levels = s.bandLevels.clone();
    }
}
