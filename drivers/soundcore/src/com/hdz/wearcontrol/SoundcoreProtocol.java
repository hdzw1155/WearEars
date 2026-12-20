package com.hdz.wearcontrol;

import java.util.Arrays;
import java.util.Locale;

/** Model layouts measured from Soundcore status records. Offsets refer to the payload. */
final class SoundcoreProtocol {
    static final int STATUS = 0x0101, MODES = 0x0601, SET_MODES = 0x0681, SET_EQ = 0x0281;
    static final String VENDOR = "0cf12d31-fac3-4553-bd80-d6832e7";

    enum Model {
        // Product ID, observed body length, mode offset/width, case battery offset, battery scale.
        Q20I("3004", 39, 35, 4, -1, 5, "q20i"),
        Q30("3028", 70, 35, 4, -1, 5, "q30", "life q30"),
        Q35("3027", 61, 35, 4, -1, 5, "q35", "life q35"),
        SPACE_ONE("3035", 95, 69, 6, -1, 5, "space one"),
        SPACE_Q45("3040", 142, 49, 6, -1, 5, "space q45"),
        SPACE_ONE_PRO("3062", 95, 69, 6, -1, 10, "space one pro"),
        SPACE_2("1402", 103, 71, 6, -1, 0, "space 2"),
        SPACE_A40("3936", 143, 117, 6, 124, 5, "space a40"),
        LIBERTY_4_NC("3947", 159, 126, 7, 139, 5, "liberty 4 nc"),
        P20I("3949", 88, -1, 0, -1, 5, "p20i", "p25i", "r50i"),
        P40I("3955", 155, 119, 7, 37, 5, "p40i"),
        LIBERTY_5("3957", 154, 119, 7, 37, 10, "liberty 5"),
        P30I("3959", 91, 64, 7, -1, 10, "p30i", "r50i nc"),
        P31I("1202", 152, -1, 0, 37, 10, "p31i", "r60i nc");

        final String id;
        final int bodyLength, modesOffset, modesWidth, caseOffset, batterySteps;
        final String[] names;

        Model(String id, int length, int mode, int width, int box, int steps, String... names) {
            this.id = id;
            this.bodyLength = length;
            this.modesOffset = mode;
            this.modesWidth = width;
            this.caseOffset = box;
            this.batterySteps = steps;
            this.names = names;
        }
        boolean earbuds() { return id.startsWith("39") || this == P31I; }
        boolean nativeEq() { return this == Q30 || this == Q35; }
        boolean zeroBasedBattery() { return this == SPACE_ONE_PRO || this == LIBERTY_5 || this == P31I; }
        boolean acceptsLength(int n) {
            return n == bodyLength || (this == Q30 && (n == 60 || n == 67)) || (this == Q35 && n == 62);
        }
        String serviceSuffix() {
            switch (this) {
                case Q30: return "b302a";
                case LIBERTY_5: return "b3957";
                case SPACE_ONE_PRO: return "b3062";
                case SPACE_2: return "d1402";
                default: return null;
            }
        }
        boolean identity(byte[] d) {
            if (!acceptsLength(d.length)) return false;
            if (this == SPACE_2) return true; // No serial field established for D1402.
            int fw = nativeEq() ? 39 : earbuds() ? 6 : 2;
            if (!firmware(d, fw) || (earbuds() && !firmware(d, fw + 5))) return false;
            int serial = fw + (earbuds() ? 10 : 5);
            for (int i = 0; i < 4; i++) {
                if (this == Q30 && i == 3 && d[serial + i] == '9') continue;
                if (d[serial + i] != id.charAt(i)) return false;
            }
            return true;
        }
    }

    static Model model(String name) {
        if (name == null) return null;
        String n = name.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        if (n.startsWith("anker ")) n = n.substring(6);
        if (!n.startsWith("soundcore ")) return null;
        String product = n.substring(10);
        for (Model model : Model.values()) {
            for (String known : model.names) if (known.equals(product)) return model;
        }
        return null;
    }
    private static boolean firmware(byte[] data, int off) {
        for (int i = 0; i < 5; i++) {
            byte b = data[off + i];
            if (i == 2 ? b != '.' : b < '0' || b > '9') return false;
        }
        return true;
    }
    static int wireMode(int mode) {
        switch (mode) {
            case Controls.MODE_ANC: return 0;
            case Controls.MODE_TRANS: return 1;
            case Controls.MODE_OFF: return 2;
            default: return -1;
        }
    }
    static int uiMode(byte wire) {
        switch (wire) {
            case 0: return Controls.MODE_ANC;
            case 1: return Controls.MODE_TRANS;
            case 2: return Controls.MODE_OFF;
            default: return -1;
        }
    }
    static byte[] outgoing(int command, byte[] body) {
        byte[] frame = new byte[10 + body.length];
        frame[0] = 8;
        frame[1] = (byte) 0xee;
        frame[5] = (byte) (command >> 8);
        frame[6] = (byte) command;
        frame[7] = (byte) frame.length;
        frame[8] = (byte) (frame.length >> 8);
        System.arraycopy(body, 0, frame, 9, body.length);
        frame[frame.length - 1] = sum(frame, frame.length - 1);
        return frame;
    }
    private static byte sum(byte[] data, int n) {
        int sum = 0;
        for (int i = 0; i < n; i++) sum += data[i];
        return (byte) sum;
    }

    interface FrameListener { void frame(int command, byte[] body); }
    static final class Decoder {
        private final byte[] buffer = new byte[512];
        private final boolean acceptsAlternatePrefix;
        private int count;
        Decoder(boolean acceptsAlternatePrefix) { this.acceptsAlternatePrefix = acceptsAlternatePrefix; }
        private boolean start(byte b) { return b == 9 || (acceptsAlternatePrefix && b == 8); }
        void feed(byte[] chunk, FrameListener sink) {
            for (byte b : chunk) {
                if (count == 0 && !start(b)) continue;
                buffer[count++] = b;
                while (count >= 9) {
                    int total = (buffer[7] & 255) | ((buffer[8] & 255) << 8);
                    boolean direction = buffer[0] == 9 ? buffer[1] == (byte) 0xff && buffer[4] == 1
                            : buffer[1] == (byte) 0xee && buffer[4] == 0;
                    boolean header = direction && buffer[2] == 0 && buffer[3] == 0;
                    if (header && total >= 10 && total <= buffer.length) {
                        if (count < total) break;
                        if (sum(buffer, total - 1) == buffer[total - 1]) {
                            int command = ((buffer[5] & 255) << 8) | (buffer[6] & 255);
                            byte[] body = Arrays.copyOfRange(buffer, 9, total - 1);
                            discard(total);
                            sink.frame(command, body);
                            continue;
                        }
                    }
                    discard(1);
                }
            }
        }
        private void discard(int n) {
            while (n < count && !start(buffer[n])) n++;
            count -= n;
            if (count > 0) System.arraycopy(buffer, n, buffer, 0, count);
        }
    }
}
