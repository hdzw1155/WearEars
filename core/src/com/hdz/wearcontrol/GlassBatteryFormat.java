package com.hdz.wearcontrol;

/** Keep the unit next to the centre of a round dial. Spoken values always use a suffix. */
final class GlassBatteryFormat {
    private GlassBatteryFormat() {}

    static String format(int value, boolean watch, boolean single, int slot) {
        if (!DeviceState.known(value)) return "—";
        return watch && (single || slot != 0) ? "%" + value : value + "%";
    }
}
