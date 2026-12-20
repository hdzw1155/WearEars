package com.hdz.wearcontrol;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;

/** Google device-information example plus stream framing and full-snapshot regressions. */
public final class FastPairChecks {
    private static FastPairBattery read(String hex) throws IOException {
        byte[] input = new byte[hex.length()/2];
        for (int i = 0; i < input.length; i++) input[i] = (byte) Integer.parseInt(hex.substring(i*2, i*2+2), 16);
        return FastPairBattery.read(new ByteArrayInputStream(input) {
            @Override public synchronized int read(byte[] dst, int off, int size) {
                return super.read(dst, off, Math.min(size, 1));
            }
        });
    }
    public static void main(String[] args) throws IOException {
        FastPairBattery official = read("0303000357417F");
        assert official.left == 87 && official.right == 65 && official.box == 255 && official.charge == 0;
        FastPairBattery charged = read("0301000303030303030005FFFFFFFFFF03030003E400FF");
        assert charged.left == 100 && charged.right == 0 && charged.box == 255 && charged.charge == 5;
        assert read("03030003656667") == null; // Reserved percentages 101–126.
        assert read("030300037FFFFF").right == 255;
        assert read("0303000157") == null;
        assert read("0302FFFE") == null;
        try { read("030300038081"); throw new AssertionError("partial report accepted"); }
        catch (EOFException expected) { }
        DeviceState state = new DeviceState();
        state.begin("peer", "Fast Pair", Controls.CAP_BATTERY, Controls.CAP_BATTERY);
        state.connected = true;
        state.battery(89, 65, 90, 4);
        state.replaceBattery(87, 65, 255, 0);
        assert state.box == -1 && state.charge == 0;
        state.battery(255, 42, 31, 0);
        assert state.left == 87 && state.right == 42; // Other drivers still merge separate ear reports.
        System.out.println("PASS Fast Pair battery framing, Google sample, unknowns, charge flags and snapshot replacement");
    }
}
