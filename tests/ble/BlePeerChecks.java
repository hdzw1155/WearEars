package com.hdz.wearcontrol;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import java.util.Arrays;

/** Exercises the same scan-to-GATT chain as a user-selected QCY audio route. */
public final class BlePeerChecks {
    private static final int QCY = 0x521c;
    private static final class Rig implements Controls.Listener {
        final Context app = new Context();
        final BluetoothDevice audio = new BluetoothDevice("84:AC:60:83:27:E1", "QCY H3");
        final BluetoothDevice le = new BluetoothDevice("01:02:03:04:05:06", null);
        final BluetoothLeScanner scanner = new BluetoothLeScanner();
        final WireSession session = new WireSession(new QcyClient());
        Handler actor;
        int errors;
        Rig() { app.bluetoothManager.adapter.scanner = scanner; }
        void start() {
            session.init(app);
            session.addListener(this);
            session.connect(audio);
            actor = HandlerThread.last.getLooper().handler();
            advance(0);
        }
        void advance(long ms) {
            actor.advance(ms);
            Looper.getMainLooper().handler().advance(0);
        }
        public void onError(String reason) { errors++; }
        public void onConnected(String name) { throw new AssertionError("GATT discovery has not run"); }
        public void onDisconnected(String reason) { throw new AssertionError(reason); }
        public void onBattery(int l, int r, int c, int flags) { }
        public void onNoiseMode(int mode) { }
        public void onSpatial(Boolean value) { }
        public void onDeepX(Integer value) { }
        ScanResult result(int company, byte[] data) { return new ScanResult(le, new ScanRecord(company,data)); }
    }
    private static byte[] advert() {
        return new byte[]{0x41,0x73,0,0,0,0,0,0,0,0,0,(byte)0xac,(byte)0x84,0x60,(byte)0xe1,0x27,(byte)0x83};
    }
    private static void check(boolean condition, String detail) { if (!condition) throw new AssertionError(detail); }
    private static void correctPeerOnly() {
        Rig r = new Rig(); r.start();
        check(r.scanner.starts == 1 && r.audio.gattRequests == 0, "private BLE lookup before GATT");
        ScanCallback cb = r.scanner.last;
        byte[] otherModel = advert(), otherAudio = advert();
        otherModel[0] = (byte)0x80; otherModel[1] = 0x7e;
        otherAudio[15] ^= 1;
        cb.onBatchScanResults(Arrays.asList(null, r.result(QCY, otherModel), r.result(QCY, otherAudio),
                r.result(0x1234, advert()), r.result(QCY, new byte[0]), new ScanResult(r.le,null)));
        r.advance(7999);
        check(r.le.gattRequests == 0 && r.errors == 0, "wrong broadcasts and empty scan records ignored");
        ScanResult correct = r.result(QCY, advert());
        cb.onBatchScanResults(Arrays.asList(correct, correct));
        r.advance(0);
        check(r.le.gattRequests == 1 && r.audio.gattRequests == 0 && r.scanner.stops == 1,
                "open GATT once on advertising LE address; classic audio address differs");
        cb.onScanFailed(1);
        cb.onScanResult(1,correct);
        r.advance(1);
        check(r.le.gattRequests == 1 && r.errors == 0, "late result / failure and cancelled deadline");
        r.session.disconnect(); r.advance(15000);
        check(r.errors == 0 && r.le.stack.closed, "disconnect releases GATT");
    }
    private static void timeoutAndRetry() {
        Rig first = new Rig(); first.start();
        ScanCallback old = first.scanner.last;
        first.advance(8000);
        check(first.errors == 1 && first.scanner.stops == 1 && first.audio.gattRequests == 0, "timeout does not guess a peer");
        Rig retry = new Rig(); retry.start();
        old.onScanResult(1,first.result(QCY,advert()));
        old.onScanFailed(2);
        first.advance(8000);
        check(first.errors == 1 && first.le.gattRequests == 0 && retry.le.gattRequests == 0, "late old callbacks cannot restart a session");
        retry.scanner.last.onScanResult(1,retry.result(QCY,advert()));
        retry.advance(0);
        check(retry.le.gattRequests == 1, "fresh user retry scans again");
        retry.session.disconnect(); retry.advance(0);
    }
    private static void stopAndUnavailable() {
        Rig r = new Rig(); r.start();
        r.scanner.last.onScanResult(1,r.result(QCY,advert()));
        r.session.disconnect();
        r.advance(10000);
        check(r.scanner.stops == 1 && r.le.gattRequests == 0 && r.errors == 0, "cancel wins over queued result");
        Rig noScanner = new Rig(); noScanner.app.bluetoothManager.adapter.scanner = null; noScanner.start();
        check(noScanner.errors == 1 && noScanner.le.gattRequests == 0, "scanner absent");
        Rig revoked = new Rig(); revoked.scanner.failStart = true; revoked.start();
        check(revoked.errors == 1 && revoked.le.gattRequests == 0, "permission revoked at scan start");
        Rig failure = new Rig(); failure.start(); failure.scanner.last.onScanFailed(3); failure.advance(0);
        check(failure.errors == 1 && failure.scanner.stops == 1, "scan failure reaches connection owner");
    }
    public static void main(String[] args) {
        correctPeerOnly();
        timeoutAndRetry();
        stopAndUnavailable();
        System.out.println("PASS QCY private LE selection, timeout, retry, cancellation and GATT handoff");
    }
}
