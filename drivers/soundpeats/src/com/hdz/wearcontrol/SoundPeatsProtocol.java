package com.hdz.wearcontrol;

import java.nio.charset.StandardCharsets;

/** Wire facts from OpenPeats PROTOCOL.md section 7, recorded on the SoundPEATS H3. */
final class SoundPeatsProtocol {
    static final int LEFT = 0x06, RIGHT = 0x07, CASE = 0x23, FIRMWARE = 0x09;
    static final int MODE = 0x10, SCENE = 0x24, GAME = 0x0e, MULTIPOINT = 0x14;
    static final int EQ_ACK = 0x0f82;
    static final String H3_FIRMWARE = "S5_20250605_V0.4.9";

    static byte[] get(int id) {
        return GaiaV3Reports.request(id);
    }

    static byte[] set(int id, int value) {
        return GaiaV3Reports.setting(id, value);
    }

    // The two H3 settings measured on hardware use one 100 Hz band, Q 1, master gain 0.
    static byte[] bass(int decibels) {
        if (decibels != 0 && decibels != 6) return null;
        int gain = decibels * 60;
        return new byte[]{-1, 4, 0, 10, 0, 0x1d, 0x0e, 2, 1, 1,
                0, 0, 1, 0x2c, (byte) (gain >>> 8), (byte) gain, 0x10, 0};
    }

    static String firmware(byte[] data) {
        if (data[0] != 0) return "";
        int end = data.length;
        while (end > 1 && (data[end - 1] == 0 || data[end - 1] == ' ')) end--;
        for (int i = 1; i < end; i++) if (data[i] < 0x20 || data[i] > 0x7e) return "";
        return new String(data, 1, end - 1, StandardCharsets.US_ASCII);
    }

    interface Receiver { void report(int id, byte[] data); }

    static final class Decoder implements GaiaV3Reports.Sink {
        private final GaiaV3Reports decoder = new GaiaV3Reports();
        private Receiver receiver;
        void feed(byte[] stream, Receiver receiver) {
            this.receiver = receiver;
            decoder.feed(stream, this);
        }
        @Override public void receive(int vendor, int command, byte[] data) {
            receiver.report(vendor == 10 ? command & 255 : EQ_ACK, data);
        }
        @Override public boolean accepts(int vendor, int command, int size) {
            if (vendor == 0x1d) return command == EQ_ACK && size == 1;
            if (vendor != 10 || (command >>> 8) != 0x83) return false;
            switch (command & 255) {
                case LEFT: case RIGHT: case CASE: case MODE: case GAME: case MULTIPOINT:
                    return size == 2;
                case FIRMWARE: return size >= 2;
                case SCENE: return size >= 3 && size <= 9 && (size & 1) != 0;
                default: return false;
            }
        }
    }
}
