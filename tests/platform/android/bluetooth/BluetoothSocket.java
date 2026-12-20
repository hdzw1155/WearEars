package android.bluetooth;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class BluetoothSocket {
    public InputStream input = new ByteArrayInputStream(new byte[0]);
    private Thread worker;
    private final CountDownLatch connecting = new CountDownLatch(1);
    public final CountDownLatch closed = new CountDownLatch(1);
    public boolean block;
    public void connect() throws IOException {
        worker = Thread.currentThread();
        connecting.countDown();
        if (block) {
            try { closed.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            throw new IOException("cancelled");
        }
    }
    public InputStream getInputStream() { return input; }
    public void close() { closed.countDown(); }
    public void awaitWorker() throws InterruptedException {
        if (!connecting.await(2, TimeUnit.SECONDS)) throw new AssertionError("no RFCOMM attempt");
        worker.join(2000);
        if (worker.isAlive()) throw new AssertionError("RFCOMM worker still active");
    }
}
