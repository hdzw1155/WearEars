package android.content;

import android.bluetooth.BluetoothManager;
import android.content.pm.PackageManager;
import java.util.ArrayList;
import java.util.List;

public class Context {
    public static final int RECEIVER_EXPORTED = 2;
    public static final String BLUETOOTH_SERVICE = "bluetooth";

    public final PackageManager packages = new PackageManager();
    public final List<BroadcastReceiver> receivers = new ArrayList<>();
    private final java.util.Map<BroadcastReceiver,IntentFilter> filters = new java.util.HashMap<>();
    public BluetoothManager bluetoothManager = new BluetoothManager();
    public android.media.AudioManager audioManager;
    public int bluetoothPermission = PackageManager.PERMISSION_GRANTED;
    public final java.util.Map<String,Integer> permissions = new java.util.HashMap<>();
    public SharedPreferences preferences;
    public SharedPreferences getSharedPreferences(String name, int mode) {
        if (!name.equals("cfg") || mode != 0) throw new AssertionError("Unexpected preference file");
        return preferences;
    }
    public PackageManager getPackageManager() { return packages; }
    public String getPackageName() { return "com.hdz.wearcontrol"; }
    public Context getApplicationContext() { return this; }
    public int checkSelfPermission(String permission) { return permissions.getOrDefault(permission, bluetoothPermission); }
    public Object getSystemService(String name) {
        if ("audio".equals(name)) return audioManager;
        return BLUETOOTH_SERVICE.equals(name) ? bluetoothManager : null;
    }
    public <T> T getSystemService(Class<T> type) {
        return type == BluetoothManager.class ? type.cast(bluetoothManager) : null;
    }
    public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter) {
        if (receiver != null && !receivers.contains(receiver)) receivers.add(receiver);
        if (receiver != null) filters.put(receiver, filter);
        return null;
    }
    public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter, int flags) {
        return registerReceiver(receiver, filter);
    }
    public void unregisterReceiver(BroadcastReceiver receiver) {
        receivers.remove(receiver);
        filters.remove(receiver);
    }
    public void sendBroadcast(Intent intent) {
        for (BroadcastReceiver receiver : new ArrayList<>(receivers)) {
            if (filters.get(receiver).hasAction(intent.getAction())) receiver.onReceive(this, intent);
        }
    }
}
