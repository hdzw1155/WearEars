package android.bluetooth;

public final class BluetoothClass {
    private final int deviceClass;
    public BluetoothClass(int deviceClass) { this.deviceClass = deviceClass; }
    public int getDeviceClass() { return deviceClass; }
    public int getMajorDeviceClass() { return deviceClass & 0x1f00; }
}
