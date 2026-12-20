package com.hdz.wearcontrol;

import java.util.Arrays;

/** Bounded GAIA v3 reports whose supported payloads contain only status, text and valid levels. */
final class GaiaV3Reports {
    interface Sink {
        boolean accepts(int vendor, int command, int size);
        void receive(int vendor, int command, byte[] data);
    }

    private final byte[] buffer = new byte[72];
    private int used;
    void feed(byte[] stream, Sink sink) {
        for (byte b : stream) {
            if (b == -1) { buffer[0] = b; used = 1; continue; }
            if (used == 0) continue;
            buffer[used++] = b;
            int size = buffer[3] & 255;
            if ((used == 2 && b != 3) || (used == 3 && b != 0)
                    || (used == 4 && (size == 0 || size > buffer.length - 8))) {
                used = 0;
            } else if (used >= 8) {
                int vendor = (buffer[4] & 255) << 8 | (buffer[5] & 255);
                int command = (buffer[6] & 255) << 8 | (buffer[7] & 255);
                if (used == 8 && !sink.accepts(vendor, command, size)) used = 0;
                else if (used == 8 + size) {
                    byte[] data = Arrays.copyOfRange(buffer, 8, used);
                    used = 0;
                    sink.receive(vendor, command, data);
                }
            }
        }
    }

    static byte[] request(int id) { return new byte[]{-1, 4, 0, 0, 0, 10, 3, (byte) id}; }
    static byte[] setting(int id, int value) { return new byte[]{-1, 4, 0, 1, 0, 10, 3, (byte) id, (byte) value}; }
}
