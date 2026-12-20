package com.hdz.wearcontrol;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import java.io.IOException;
import java.util.function.Consumer;

/** One incoming battery notification on a paired peer's advertised secure RFCOMM service. */
final class FastPairBatteryRead {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final BluetoothSocket socket;
    private final Consumer<FastPairBattery> callback;
    private final Runnable timeout = () -> complete(null);
    private boolean closed;

    private FastPairBatteryRead(BluetoothSocket socket, Consumer<FastPairBattery> callback) {
        this.socket = socket;
        this.callback = callback;
    }

    static FastPairBatteryRead start(BluetoothDevice peer, Consumer<FastPairBattery> callback) {
        try {
            ParcelUuid[] services = peer.getUuids();
            if (services != null) for (ParcelUuid service : services) {
                if (service == null || !FastPairBattery.SERVICE.equals(service.getUuid())) continue;
                BluetoothSocket socket = peer.createRfcommSocketToServiceRecord(FastPairBattery.SERVICE);
                FastPairBatteryRead request = new FastPairBatteryRead(socket, callback);
                request.main.postDelayed(request.timeout, 5000);
                new Thread(request::read, "WearEars-FastPair-Battery").start();
                return request;
            }
        } catch (IOException | RuntimeException unavailable) { /* Keep Android's battery path. */ }
        return null;
    }

    private void read() {
        FastPairBattery result = null;
        try {
            socket.connect();
            result = FastPairBattery.read(socket.getInputStream());
        } catch (IOException | RuntimeException closedOrOccupied) { /* Timeout or another service owns the stream. */ }
        FastPairBattery sample = result;
        main.post(() -> complete(sample));
    }

    private void complete(FastPairBattery sample) {
        if (closed) return;
        close();
        callback.accept(sample);
    }

    void close() {
        closed = true;
        main.removeCallbacks(timeout);
        try { socket.close(); } catch (IOException ignored) { }
    }
}
