package com.hdz.wearcontrol;

import android.content.Context;

final class TileStore {
    static String deviceAddress(Context ctx) { return "11:22:33:44:55:68"; }
}
final class PhoneWidgetStore {
    static boolean installed = true;
    static int level = -1;
    static boolean active(Context ctx) { return installed; }
    static void systemBuds(Context ctx, String address, int value) { level = value; }
}
final class PeerBatterySync {
    static int level = -1;
    static void systemWatch(Context ctx, int value) { level = value; }
}
