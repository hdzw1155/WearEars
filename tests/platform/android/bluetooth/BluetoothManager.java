package android.bluetooth;

public class BluetoothManager {
    public BluetoothAdapter adapter = new BluetoothAdapter();
    public BluetoothAdapter getAdapter() { return adapter; }
    public final java.util.Set<BluetoothDevice> connectedGatt = new java.util.HashSet<>();
    public int getConnectionState(BluetoothDevice device, int profile) {
        if (profile != BluetoothProfile.GATT) throw new AssertionError("Expected GATT only");
        return connectedGatt.contains(device) ? BluetoothProfile.STATE_CONNECTED : BluetoothProfile.STATE_DISCONNECTED;
    }
}
