package com.hdz.wearcontrol;

/** Six bytes shared by BLE service data and the optional Mesh frame. No device IDs or commands. */
public final class PeerBatteryPacket {
    public static final int PHONE = 1, WATCH = 2;
    static final long MAX_AGE_MS = 30 * 60_000L;
    public static final byte MAGIC = 0x57, VERSION = 1;
    public final int form, level, left, right, mode;
    public final boolean charging;

    public PeerBatteryPacket(int form, int level, boolean charging, int left, int right, int mode) {
        if (form != PHONE && form != WATCH) throw new IllegalArgumentException("Peer form");
        this.form = form;
        this.level = battery(level);
        this.charging = charging;
        this.left = battery(left);
        this.right = battery(right);
        this.mode = mode >= 0 && mode <= 2 ? mode : -1;
    }

    public static int battery(int value) {
        return value >= 0 && value <= 100 ? value : -1;
    }

    public byte[] encode() {
        // Bits 0..1 form, 2..3 confirmed mode (3 unknown), 4..6 reserved, 7 charging.
        int flags = form | ((mode & 3) << 2) | (charging ? 128 : 0);
        return new byte[]{MAGIC, VERSION, (byte) flags, (byte) level, (byte) left, (byte) right};
    }

    public static PeerBatteryPacket decode(byte[] data) {
        if (data == null || data.length != 6 || data[0] != MAGIC || data[1] != VERSION) return null;
        int flags = data[2] & 255, form = flags & 3;
        if ((flags & 0x70) != 0 || (form != PHONE && form != WATCH)) return null;
        return new PeerBatteryPacket(form, data[3] & 255, (flags & 128) != 0,
                data[4] & 255, data[5] & 255, (flags >> 2) & 3);
    }
}
