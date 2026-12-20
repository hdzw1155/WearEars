package android.bluetooth;

import android.content.Context;
import android.os.Parcel;
import android.os.Parcelable;

public class BluetoothDevice implements Parcelable {
    public static final String ACTION_ACL_CONNECTED = "android.bluetooth.device.action.ACL_CONNECTED";
    public static final String ACTION_ACL_DISCONNECTED = "android.bluetooth.device.action.ACL_DISCONNECTED";
    public static final String EXTRA_DEVICE = "android.bluetooth.device.extra.DEVICE";
    public static final String ACTION_BOND_STATE_CHANGED = "android.bluetooth.device.action.BOND_STATE_CHANGED";
    public static final String EXTRA_BOND_STATE = "android.bluetooth.device.extra.BOND_STATE";
    public static final int BOND_NONE = 10, BOND_BONDED = 12;
    public static final String EXTRA_TRANSPORT = "android.bluetooth.device.extra.TRANSPORT";
    public static final int TRANSPORT_AUTO = 0;
    public static final int TRANSPORT_BREDR = 1;
    public static final int TRANSPORT_LE = 2;

    public String address = "00:11:22:33:44:55";
    public String name = "Standard headset";
    public boolean throwOnGetName;
    public boolean throwOnGetAddress;
    public static final int DEVICE_TYPE_CLASSIC = 1, DEVICE_TYPE_LE = 2, DEVICE_TYPE_DUAL = 3;
    public int type = DEVICE_TYPE_CLASSIC;
    public int bondState = BOND_BONDED;
    public int getBondState() { return bondState; }
    public BluetoothGattCallback lastGattCallback;
    public int gattRequests;
    public final BluetoothGatt stack = new BluetoothGatt();

    public BluetoothDevice() { }
    public BluetoothDevice(String address, String name) {
        this.address = address;
        this.name = name;
    }

    public String getAddress() {
        if (throwOnGetAddress) throw new SecurityException("BLUETOOTH_CONNECT revoked");
        return address;
    }
    public String getName() {
        if (throwOnGetName) throw new SecurityException("BLUETOOTH_CONNECT revoked");
        return name;
    }
    public BluetoothGatt connectGatt(Context ctx, boolean auto, BluetoothGattCallback callback, int transport) {
        if (auto || transport != 2) throw new AssertionError("Expected direct LE connection");
        lastGattCallback = callback;
        gattRequests++;
        stack.closed = false;
        return stack;
    }
    public int getType() { return type; }
    public BluetoothClass deviceClass;
    public BluetoothClass getBluetoothClass() { return deviceClass; }
    public android.os.ParcelUuid[] uuids;
    public BluetoothSocket socket;
    public java.util.UUID attemptedService;
    public android.os.ParcelUuid[] getUuids() { return uuids; }
    public BluetoothSocket createRfcommSocketToServiceRecord(java.util.UUID service) throws java.io.IOException {
        attemptedService = service;
        if (socket == null) throw new java.io.IOException("No endpoint");
        return socket;
    }
    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel dest, int flags) { }
}
