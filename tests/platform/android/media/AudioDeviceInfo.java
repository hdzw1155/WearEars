package android.media;

public final class AudioDeviceInfo {
    public static final int TYPE_BLUETOOTH_A2DP = 8, TYPE_BLE_HEADSET = 26;
    private final int type;
    private final String address;
    public AudioDeviceInfo(int type, String address) { this.type = type; this.address = address; }
    public boolean isSink() { return true; }
    public int getType() { return type; }
    public String getAddress() { return address; }
}
