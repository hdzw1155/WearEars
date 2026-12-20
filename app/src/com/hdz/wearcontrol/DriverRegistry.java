package com.hdz.wearcontrol;

import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.os.ParcelUuid;
import java.util.UUID;

/** Every included factory is a typed constructor reference in the generated InstalledDrivers class. */
final class DriverRegistry {
    private static DriverModule match(BluetoothDevice device) {
        if (device == null) return null;
        UUID[] advertised = null;
        ParcelUuid[] cache = device.getUuids();
        if (cache != null) {
            advertised = new UUID[cache.length];
            for (int i = 0; i < cache.length; i++) {
                if (cache[i] != null) advertised[i] = cache[i].getUuid();
            }
        }
        return DriverModule.resolve(InstalledDrivers.ALL, device.getName(), advertised);
    }
    static boolean known(BluetoothDevice device) { return match(device) != null; }
    static TwsClient create(Context app, BluetoothDevice device) {
        DriverModule module = match(device);
        if (module == null) {
            TwsClient client = new StandardClient();
            client.init(app);
            return client;
        }
        WireSession session = new WireSession(module.create());
        session.init(app);
        session.prebind(device.getName());
        return session;
    }
    private DriverRegistry() { }
}
