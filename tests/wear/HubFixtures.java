package com.hdz.wearcontrol;

import android.content.Context;

/** Isolate the real hub and connection owner from Android presentation and persistent tile I/O. */
final class DeviceForm {
    static boolean isPhone(Context app, int override) { return true; }
}
final class AppLocale {
    static Context localizedContext(Context app) { return app; }
}
final class LocalMeshManager {
    interface HostCommandSink {
        void onRemoteNoiseMode(int mode);
        void onRemoteRefresh();
        void onRemoteFeature(FeatureId id, int value);
    }
    static final int MODE_HOST = 1;
    private static final LocalMeshManager INSTANCE = new LocalMeshManager();
    static LocalMeshManager get(Context app) { return INSTANCE; }
    int mode() { return 0; }
    void pushSnapshot(DeviceState state, boolean live) { throw new AssertionError("Unexpected mesh host"); }
}
final class ConnectionPopup {
    static void battery(String address, boolean single, int left, int right, int box, int charge) { }
}
final class TileStore {
    static String address = "";
    static String deviceAddress(Context app) { return address; }
    static void selectDevice(Context app, String address, String name, int caps, int potential, int level) { }
    static void saveName(Context app, String name) { }
    static void noteQuickSettingsConnection(Context app, String address, boolean live) { }
    static boolean saveCaps(Context app, int caps, int potential, int level) { return false; }
    static void push(Context app) { }
    static void pending(Context app, int mode) { }
    static void saveBatterySingle(Context app, int level) { }
    static void saveBattery(Context app, int left, int right, int box, int charge, boolean complete) { }
    static void saveMode(Context app, int mode) { }
    static void noteOk(Context app) { }
}
