package com.hdz.wearcontrol;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/** Google Fast Pair Message Stream, device information event 03/03. */
final class FastPairBattery {
    static final UUID SERVICE = UUID.fromString("df21fe2c-2515-4fdb-8886-f12c4d67927c");
    final int left, right, box, charge;

    private FastPairBattery(byte[] data) {
        left = percentage(data[0]);
        right = percentage(data[1]);
        box = percentage(data[2]);
        charge = (data[0] < 0 ? 1 : 0) | (data[1] < 0 ? 2 : 0) | (data[2] < 0 ? 4 : 0);
    }

    private static int percentage(byte value) {
        int level = value & 0x7f;
        return level == 127 ? 255 : level;
    }

    static FastPairBattery read(InputStream source) throws IOException {
        DataInputStream stream = new DataInputStream(source);
        byte[] scratch = new byte[64];
        // Enough for a burst of startup notifications. Discard unrelated payloads as opaque bytes.
        int budget = 8192;
        while (budget >= 4) {
            int group = stream.read();
            if (group < 0) return null;
            int code = stream.readUnsignedByte();
            int length = stream.readUnsignedShort();
            budget -= length + 4;
            if (budget < 0) return null;
            if (group == 3 && code == 3 && length == 3) {
                stream.readFully(scratch, 0, 3);
                FastPairBattery result = new FastPairBattery(scratch);
                if (valid(result.left) && valid(result.right) && valid(result.box)) return result;
            } else {
                while (length > 0) {
                    int n = Math.min(length, scratch.length);
                    stream.readFully(scratch, 0, n);
                    length -= n;
                }
            }
        }
        return null;
    }

    private static boolean valid(int level) { return level <= 100 || level == 255; }
}
