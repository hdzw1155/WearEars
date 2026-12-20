package android.bluetooth.le;

public class ScanSettings {
    public static final int SCAN_MODE_LOW_LATENCY = 2;
    int mode;
    public static final class Builder {
        private final ScanSettings settings = new ScanSettings();
        public Builder setScanMode(int mode) { settings.mode = mode; return this; }
        public ScanSettings build() { return settings; }
    }
}
