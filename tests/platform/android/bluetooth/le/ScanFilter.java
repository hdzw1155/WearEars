package android.bluetooth.le;

public class ScanFilter {
    int manufacturer;
    byte[] data;
    public static final class Builder {
        private final ScanFilter filter = new ScanFilter();
        public Builder setManufacturerData(int id, byte[] data) {
            filter.manufacturer = id;
            filter.data = data;
            return this;
        }
        public ScanFilter build() { return filter; }
    }
}
