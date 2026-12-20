package com.hdz.wearcontrol;

import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

/** Nothing X / NT Link over the vendor RFCOMM service, including its event frame direction. */
final class NothingProtocol {
    static final UUID NT_LINK = UUID.fromString("aeac4a03-dff5-498f-843a-34487cf133eb");
    static final int INFO = 0xc006, BATTERY = 0xc007, NOISE = 0xc01e, EQ = 0xc01f, LATENCY = 0xc041;
    enum Model {
        EAR1("nothing ear (1)",0), STICK("nothing ear (stick)",15), EAR2("nothing ear (2)",15),
        EAR("nothing ear",15), EAR_A("nothing ear (a)",15), EAR_OPEN("nothing ear (open)",0),
        EAR3("nothing ear (3)",0), HEADPHONE1("nothing headphone (1)",15),
        CMF_BUDS("cmf buds",0), CMF_PRO("cmf buds pro",0), CMF_PRO2("cmf buds pro 2",0),
        CMF_BUDS2("cmf buds 2",16), CMF_PLUS("cmf buds 2 plus",0), CMF_2A("cmf buds 2a",0),
        CMF_HEADPHONE("cmf headphone pro",28), NECKBAND("cmf neckband pro",0);
        final String name;
        final int channel;
        Model(String name, int channel) { this.name = name; this.channel = channel; }
        boolean singleBattery() { return this == HEADPHONE1 || this == CMF_HEADPHONE || this == NECKBAND; }
        boolean hasNoise() { return this != EAR_OPEN && this != STICK; }
        boolean basicEq() {
            switch (this) {
                case EAR1: case STICK: case EAR2: case EAR: case EAR_A: case EAR_OPEN: case EAR3:
                case CMF_PRO: case NECKBAND: return true;
                default: return false;
            }
        }
        boolean fourStrengths() { return this == CMF_BUDS2 || this == CMF_HEADPHONE || this == EAR_A; }
        boolean compactLatencyCommand() { return this == EAR_A || this == CMF_HEADPHONE || this == CMF_BUDS2; }
        boolean listeningEq() {
            return this == CMF_BUDS || this == CMF_PRO2 || this == CMF_BUDS2
                    || this == CMF_PLUS || this == CMF_2A || this == CMF_HEADPHONE;
        }
    }
    static Model model(String name) {
        if (name == null) return null;
        String n = name.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        if (n.startsWith("ear (")) n = "nothing " + n;
        if (n.startsWith("cmf by nothing ")) n = "cmf " + n.substring("cmf by nothing ".length());
        for (Model m : Model.values()) if (n.equals(m.name)) return m;
        return null;
    }
    static byte[] frame(int command, byte... payload) {
        byte[] f = new byte[10 + payload.length];
        f[0] = 0x55;
        f[1] = 0x60;
        f[2] = 1;
        f[3] = (byte) command;
        f[4] = (byte) (command >> 8);
        f[5] = (byte) payload.length;
        f[6] = (byte) (payload.length >> 8);
        f[7] = 1;
        System.arraycopy(payload, 0, f, 8, payload.length);
        int crc = crc(f, f.length - 2);
        f[f.length - 2] = (byte) crc;
        f[f.length - 1] = (byte) (crc >> 8);
        return f;
    }
    private static int crc(byte[] f, int length) {
        int crc = 0xffff;
        for (int i = 0; i < length; i++) {
            crc ^= f[i] & 255;
            for (int bit = 0; bit < 8; bit++) crc = (crc >>> 1) ^ ((crc & 1) == 0 ? 0 : 0xa001);
        }
        return crc;
    }
    interface Reports { void frame(int command, byte[] payload); }
    static final class Decoder {
        private final byte[] bytes = new byte[1024];
        private final boolean acceptsPlainEvents;
        private int count;
        Decoder(boolean acceptsPlainEvents) { this.acceptsPlainEvents = acceptsPlainEvents; }
        void feed(byte[] chunk, Reports listener) {
            for (byte b : chunk) {
                if (count == 0 && b != 0x55) continue;
                bytes[count++] = b;
                while (count >= 8) {
                    int payloadLength = (bytes[5] & 255) + ((bytes[6] & 255) << 8);
                    boolean plain = acceptsPlainEvents && bytes[1] == 0 && bytes[2] == 3 && bytes[4] == (byte)0xe0
                            && bytes[7] == 0 && (bytes[3] == 1 || bytes[3] == 3);
                    int size = (plain ? 8 : 10) + payloadLength;
                    boolean header = plain || (bytes[2] == 1 && (bytes[1] == 0x60 || bytes[1] == 0x20));
                    if (header && size <= bytes.length) {
                        if (count < size) break;
                        int raw = (bytes[size-2] & 255) | ((bytes[size-1] & 255) << 8);
                        if (plain || crc(bytes, size - 2) == raw) {
                            int cmd = (bytes[3] & 255) | ((bytes[4] & 255) << 8);
                            byte[] payload = Arrays.copyOfRange(bytes, 8, 8 + payloadLength);
                            discard(size);
                            listener.frame(cmd, payload);
                            continue;
                        }
                    }
                    discard(1);
                }
            }
        }
        private void discard(int n) {
            while (n < count && bytes[n] != 0x55) n++;
            count -= n;
            if (count > 0) System.arraycopy(bytes, n, bytes, 0, count);
        }
    }
}
