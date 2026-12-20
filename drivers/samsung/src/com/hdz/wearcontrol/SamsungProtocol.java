package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Samsung SPP profiles backed by per-model extended status captures. */
final class SamsungProtocol {
    static final int STATUS = 0x60, EXTENDED = 0x61, NOISE_UPDATE = 0x77, NOISE_SET = 0x78,
            ANC_LEVEL_SET = 0x83, EQ_SET = 0x86, MANAGER_INFO = 0x88, ACK = 0x42;
    private static final UUID LEGACY = UUID.fromString("00001102-0000-1000-8000-00805f9b34fd");
    private static final UUID STANDARD = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    private static final UUID NEW_SPP = UUID.fromString("2e73a4ad-332d-41fc-90e2-16bef06523f2");
    enum Model {
        BUDS(LEGACY, 0, 3, 15),
        PLUS(STANDARD, 0, 13, 24),
        LIVE(STANDARD, 1, 9, 25),
        PRO(STANDARD, 2, 10, 38),
        BUDS2(NEW_SPP, 3, 10, 37),
        BUDS2_PRO(NEW_SPP, 4, 13, 46),
        FE(NEW_SPP, 6, 2, 46),
        BUDS4_PRO(NEW_SPP, 13, 4, 62);

        final UUID service;
        final int earType, testedRevision, testedLength;
        Model(UUID service, int earType, int testedRevision, int testedLength) {
            this.service = service;
            this.earType = earType;
            this.testedRevision = testedRevision;
            this.testedLength = testedLength;
        }
        boolean hasThreeModes() { return this != BUDS && this != PLUS && this != LIVE; }
        boolean knownLayout(int revision, int length) {
            if (revision == testedRevision) return length >= testedLength;
            // Existing Buds2 profiles also have documented prefix layouts on older revisions.
            if (revision >= testedRevision) return false;
            if (this == BUDS2) return length >= 27;
            if (this == BUDS2_PRO) return length >= (revision >= 11 ? 44 : 34);
            return false;
        }
        int chargeOffset(int revision) {
            if (this == BUDS2 && revision >= 10) return 36;
            if (this == BUDS2_PRO && revision >= 11 || this == FE || this == BUDS4_PRO) return 43;
            return -1;
        }
        int spatialOffset(int revision) {
            if (this == LIVE) return 24;
            if (this == PRO) return 28;
            if (this == BUDS2 && revision >= 8 || this == BUDS2_PRO && revision >= 1
                    || this == FE || this == BUDS4_PRO) return 35;
            return -1;
        }
    }
    private static final Pattern NAME = Pattern.compile(
            "(?:samsung\\s+)?galaxy\\s+buds\\s*(\\+|plus|live|pro|fe|2\\s*pro|2|4\\s*pro)?(?:\\s*\\([0-9a-f]{4}\\)|[ _-]+[0-9a-f]{4})?",
            Pattern.CASE_INSENSITIVE);
    static Model model(String name) {
        if (name == null) return null;
        Matcher m = NAME.matcher(name.trim());
        if (!m.matches()) return null;
        if (m.group(1) == null) return Model.BUDS;
        switch (m.group(1).toLowerCase(Locale.ROOT).replaceAll("\\s+", "")) {
            case "+": case "plus": return Model.PLUS;
            case "live": return Model.LIVE;
            case "pro": return Model.PRO;
            case "fe": return Model.FE;
            case "2": return Model.BUDS2;
            case "2pro": return Model.BUDS2_PRO;
            case "4pro": return Model.BUDS4_PRO;
            default: return null;
        }
    }

    private static int crc(byte[] bytes, int offset, int length) {
        int crc = 0;
        for (int i = offset; i < offset + length; i++) {
            crc ^= (bytes[i] & 255) << 8;
            for (int bit = 0; bit < 8; bit++)
                crc = ((crc << 1) ^ ((crc & 0x8000) == 0 ? 0 : 0x1021)) & 0xffff;
        }
        return crc;
    }
    private static byte[] request(boolean legacy, int id, byte... data) {
        int size = data.length + 3;
        byte[] frame = new byte[size + 4];
        frame[0] = (byte) (legacy ? 0xfe : 0xfd);
        frame[legacy ? 2 : 1] = (byte) size;
        frame[3] = (byte) id;
        System.arraycopy(data, 0, frame, 4, data.length);
        int sum = crc(frame, 3, 1 + data.length);
        frame[frame.length - 3] = (byte) sum;
        frame[frame.length - 2] = (byte) (sum >> 8);
        frame[frame.length - 1] = (byte) (legacy ? 0xee : 0xdd);
        return frame;
    }
    // Companion protocol SDK level, shared by desktop and Android; Other = non-Samsung manager.
    static byte[] managerInfo() { return managerInfo(Model.BUDS2); }
    static byte[] managerInfo(Model model) {
        return request(model == Model.BUDS, MANAGER_INFO, (byte) 1, (byte) 2, (byte) 34);
    }
    static int noiseMode(int wire) {
        switch (wire) {
            case 0: return Controls.MODE_OFF;
            case 1: return Controls.MODE_ANC;
            case 2: return Controls.MODE_TRANS;
            default: return -1;
        }
    }
    static byte[] noise(int mode) {
        switch (mode) {
            case Controls.MODE_OFF: return request(false, NOISE_SET, (byte) 0);
            case Controls.MODE_ANC: return request(false, NOISE_SET, (byte) 1);
            case Controls.MODE_TRANS: return request(false, NOISE_SET, (byte) 2);
            default: return null;
        }
    }
    static byte[] ancLevel(int level) {
        return level == 0 || level == 1 ? request(false, ANC_LEVEL_SET, (byte) level) : null;
    }
    static byte[] equalizer(Model model, int preset, int lastLegacyPreset) {
        if (preset < 0 || preset > 5) return null;
        if (model == Model.BUDS) {
            int slot = preset == 0 ? lastLegacyPreset : preset - 1;
            return request(true, EQ_SET, (byte) (preset == 0 ? 0 : 1), (byte) (5 + slot));
        }
        return request(false, EQ_SET, (byte) preset);
    }

    static final class Frame {
        final int id;
        final byte[] data;
        Frame(int id, byte[] data) { this.id = id; this.data = data; }
    }
    static final class Decoder {
        private final byte[] buffer = new byte[1023 + 4];
        private final Model model;
        private final int start, end;
        private int count;
        Decoder() { this(Model.BUDS2); }
        Decoder(Model model) {
            this.model = model;
            start = model == Model.BUDS ? 0xfe : 0xfd;
            end = model == Model.BUDS ? 0xee : 0xdd;
        }
        List<Frame> feed(byte[] bytes) {
            List<Frame> frames = new ArrayList<>();
            for (byte b : bytes) {
                if (count == 0 && (b & 255) != start) continue;
                buffer[count++] = b;
                while (count >= 3) {
                    boolean legacy = model == Model.BUDS;
                    int flags = legacy ? buffer[1] & 255 : buffer[2] & 255;
                    int body = legacy ? buffer[2] & 255 : (buffer[1] & 255) | ((flags & 3) << 8);
                    int total = body + 4;
                    // The Buds Pro rev10 capture sets reserved bits 2/3 in the high header byte.
                    boolean validHeader = legacy ? flags <= 1 : (flags & ~(model == Model.PRO ? 0x3f : 0x33)) == 0;
                    if (validHeader && body >= 3) {
                        if (count < total) break;
                        int stored = (buffer[total - 3] & 255) | ((buffer[total - 2] & 255) << 8);
                        if ((buffer[total - 1] & 255) == end && crc(buffer, 3, body - 2) == stored) {
                            if ((flags & 0x20) == 0)
                                frames.add(new Frame(buffer[3] & 255, Arrays.copyOfRange(buffer, 4, total - 3)));
                            consume(total);
                            continue;
                        }
                    }
                    consume(1);
                }
            }
            return frames;
        }
        private void consume(int n) {
            while (n < count && (buffer[n] & 255) != start) n++;
            count -= n;
            if (count > 0) System.arraycopy(buffer, n, buffer, 0, count);
        }
    }
}
