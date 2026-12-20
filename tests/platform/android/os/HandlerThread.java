package android.os;

/** Each transport has an independently advanceable actor queue. */
public class HandlerThread extends Thread {
    public static HandlerThread last;
    private final Looper looper = new Looper();
    public HandlerThread(String name) { super(name); }
    @Override public synchronized void start() { last = this; }
    public Looper getLooper() { return looper; }
    public boolean quitSafely() { return true; }
}
