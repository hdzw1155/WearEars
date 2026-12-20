package android.bluetooth.le;

public class ScanRecord {
    private final int company;
    private final byte[] data;
    public ScanRecord(int company, byte[] data) { this.company = company; this.data = data; }
    public byte[] getManufacturerSpecificData(int id) { return id == company ? data : null; }
}
