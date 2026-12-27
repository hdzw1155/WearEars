package com.hdz.wearcontrol.desktop;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import com.hdz.wearcontrol.desktop.WindowsBluetoothBridge.BtDevice;

/** Offline comparison against either release JAR. Does not enumerate or connect to devices. */
public final class RegistryBenchmark {
    private static volatile int sink;
    private final DesktopDriverRegistry registry = new DesktopDriverRegistry();
    private final List<BtDevice> devices = new ArrayList<>();

    private RegistryBenchmark() {
        int n = 0;
        for (String name : new String[]{"vivo TWS Air3 Pro", "QCY MeloBuds N65", "TOZO NC9 Pro",
                "WF-1000XM5", "Galaxy Watch7", "iQOO 12", "Generic TWS", "Mouse",
                "HUAWEI FreeBuds Pro 3", "Galaxy Buds2 Pro", "WH-1000XM4", "Studio pair"}) {
            devices.add(new BtDevice(String.format("10:00:00:00:00:%02X", n++), name, true, true));
        }
    }

    private long sample(int count, boolean ranking) {
        int sum = 0;
        long start = System.nanoTime();
        for (int i = 0; i < count; i++) {
            if (ranking) {
                sum += registry.rankDevices(devices, "").get(0).mac.hashCode();
            } else {
                // During a live connection the same name is resolved on successive UI reports.
                String name = devices.get((i / 256) % 4).name;
                var brand = registry.resolve(name, "auto");
                if (brand == null) throw new AssertionError(name);
                sum += brand.key.hashCode();
            }
        }
        sink = sum;
        return (System.nanoTime() - start) / count;
    }

    public static void main(String[] args) {
        RegistryBenchmark bench = new RegistryBenchmark();
        for (boolean ranking : new boolean[]{false, true}) {
            int iterations = ranking ? 150 : 16000;
            for (int i = 0; i < 4; i++) bench.sample(iterations, ranking);
            long[] samples = new long[9];
            for (int i = 0; i < samples.length; i++) samples[i] = bench.sample(iterations, ranking);
            Arrays.sort(samples);
            System.out.println((ranking ? "rank-12" : "repeat-256") + " median ns/op " + samples[4]
                    + " samples " + Arrays.toString(samples) + " checksum " + sink);
        }
    }
}
