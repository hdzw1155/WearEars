package android.bluetooth.le;

import java.util.List;

public class BluetoothLeScanner {
    public ScanCallback last;
    public int starts, stops;
    public boolean failStart;
    public void startScan(List<ScanFilter> filters, ScanSettings settings, ScanCallback callback) {
        if (filters.size() != 1 || filters.get(0).manufacturer != 0x521c
                || filters.get(0).data == null || settings.mode != ScanSettings.SCAN_MODE_LOW_LATENCY)
            throw new AssertionError("Expected a scoped manufacturer scan");
        if (failStart) throw new SecurityException("Scan permission revoked");
        starts++;
        last = callback;
    }
    public void stopScan(ScanCallback callback) {
        if (callback == last) stops++;
    }
}
