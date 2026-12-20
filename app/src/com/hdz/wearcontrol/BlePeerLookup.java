package com.hdz.wearcontrol;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Handler;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** Resolves a selected audio device to its advertised control address for one GATT connection. */
final class BlePeerLookup extends ScanCallback {
    private final Handler actor;
    private final WireDriver driver;
    private final String audioAddress;
    private final int manufacturerId;
    private final Runnable deadline = () -> finish(null);
    private BluetoothLeScanner scanner;
    private Consumer<BluetoothDevice> callback;

    BlePeerLookup(Handler actor, WireDriver driver, String audioAddress) {
        this.actor = actor;
        this.driver = driver;
        this.audioAddress = audioAddress;
        manufacturerId = driver.blePeerManufacturerId();
    }

    void start(Context app, Consumer<BluetoothDevice> found) {
        callback = found;
        try {
            BluetoothManager manager = app.getSystemService(BluetoothManager.class);
            if (manufacturerId >= 0 && manager != null && manager.getAdapter() != null) {
                scanner = manager.getAdapter().getBluetoothLeScanner();
            }
            if (scanner == null) { finish(null); return; }
            ScanFilter filter = new ScanFilter.Builder().setManufacturerData(manufacturerId, new byte[0]).build();
            ScanSettings settings = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
            scanner.startScan(Collections.singletonList(filter), settings, this);
            actor.postDelayed(deadline, 8000);
        } catch (RuntimeException unavailable) { finish(null); }
    }

    @Override public void onScanResult(int type, ScanResult result) {
        ScanRecord record = result == null ? null : result.getScanRecord();
        if (record == null || result.getDevice() == null) return;
        byte[] data = record.getManufacturerSpecificData(manufacturerId);
        if (data != null && driver.matchesBlePeer(audioAddress, manufacturerId, data)) {
            actor.post(() -> finish(result.getDevice()));
        }
    }
    @Override public void onBatchScanResults(List<ScanResult> results) {
        if (results != null) for (ScanResult result : results) onScanResult(0, result);
    }
    @Override public void onScanFailed(int reason) { actor.post(deadline); }

    private void finish(BluetoothDevice peer) {
        Consumer<BluetoothDevice> found = callback;
        if (found == null) return;
        close();
        found.accept(peer);
    }
    void close() {
        callback = null;
        actor.removeCallbacks(deadline);
        if (scanner != null) {
            try { scanner.stopScan(this); } catch (RuntimeException ignored) { }
            scanner = null;
        }
    }
}
