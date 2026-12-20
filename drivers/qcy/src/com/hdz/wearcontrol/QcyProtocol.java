package com.hdz.wearcontrol;

import java.util.Arrays;
import java.util.Locale;

/** BLE JieLi RCSP as captured on QCY H3 (0x4173) and MeloBuds N65 (0x807e). */
final class QcyProtocol {
    enum Model {
        H3(0x4173, "0.9.1.2"), N65(0x807e, "2.0.13");
        final int product;
        final String version;
        Model(int product, String version) { this.product = product; this.version = version; }
    }
    static Model model(String name) {
        if (name == null) return null;
        switch (name.trim().toLowerCase(Locale.ROOT)) {
            case "qcy h3": return Model.H3;
            case "qcy melobuds n65": return Model.N65;
            default: return null;
        }
    }
    static boolean matchesPeer(Model model, String address, int company, byte[] data) {
        if (model == null || company != 0x521c || data == null || data.length < 17 ||
                address == null || address.length() != 17 || u16(data, 0) != model.product) return false;
        int[] order = {12,11,13,16,15,14};
        int nonzero = 0;
        for (int i = 0; i < order.length; i++) {
            if (i != 0 && address.charAt(3*i - 1) != ':') return false;
            int high = Character.digit(address.charAt(3*i), 16), low = Character.digit(address.charAt(3*i+1),16);
            if (high < 0 || low < 0 || (high << 4 | low) != (data[order[i]] & 255)) return false;
            nonzero |= data[order[i]] & 255;
        }
        return nonzero != 0;
    }
    static int u16(byte[] bytes, int offset) { return ((bytes[offset] & 255) << 8) | (bytes[offset+1] & 255); }

    static byte[] request(int op, int seq, int... payload) {
        int len = 1 + payload.length;
        byte[] frame = new byte[8 + len];
        frame[0] = (byte) 0xfe; frame[1] = (byte) 0xdc; frame[2] = (byte) 0xba; frame[3] = (byte) 0xc0;
        frame[4] = (byte) op; frame[5] = (byte) (len >> 8); frame[6] = (byte) len; frame[7] = (byte) seq;
        for (int i = 0; i < payload.length; i++) frame[8+i] = (byte) payload[i];
        frame[frame.length-1] = (byte) 0xef;
        return frame;
    }
    interface Receiver { void accept(int flag, int opcode, byte[] body); }
    static final class Decoder {
        private final byte[] frame = new byte[538];
        private int n;
        void feed(byte[] stream, Receiver receiver) {
            for (byte b : stream) {
                frame[n++] = b;
                while (n > 0) {
                    if (frame[0] != (byte) 0xfe || (n > 1 && frame[1] != (byte) 0xdc)
                            || (n > 2 && frame[2] != (byte) 0xba)
                            || (n > 3 && frame[3] != 0 && frame[3] != (byte) 0x80)) { discard(1); continue; }
                    if (n < 7) break;
                    int length = u16(frame, 5);
                    if (length < (frame[3] == 0 ? 2 : 1) || length > 530) { discard(1); continue; }
                    if (n < length + 8) break;
                    if (frame[length+7] != (byte) 0xef) { discard(1); continue; }
                    int flag = frame[3] & 255, op = frame[4] & 255;
                    byte[] body = Arrays.copyOfRange(frame, 7, length+7);
                    discard(length+8);
                    receiver.accept(flag, op, body);
                }
            }
        }
        private void discard(int count) {
            n -= count;
            if (n > 0) System.arraycopy(frame, count, frame, 0, n);
        }
    }
}
