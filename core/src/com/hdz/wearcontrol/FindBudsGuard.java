package com.hdz.wearcontrol;

import java.util.concurrent.TimeUnit;

/** One monotonic deadline per local request. Only the session actor may change the timer. */
public final class FindBudsGuard {
    public static final long MAX_MS = 30_000L;
    public static final long STOP_ACK_MS = 4_000L;

    public interface Scheduler {
        default long nowMs() { return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()); }
        void later(Runnable task, long delay);
        void cancel(Runnable task);
    }

    /** REPORTED is a protocol report. No transport event is proof of physical silence. */
    public enum Stop { NONE, REQUESTED, REPORTED, UNCONFIRMED }

    private final Scheduler clock;
    private final Runnable stop;
    private volatile Deadline deadline;
    private Stop status = Stop.NONE;
    private boolean stopFailed;

    public FindBudsGuard(Scheduler clock, Runnable stop) {
        this.clock = clock;
        this.stop = stop;
    }

    public static boolean inEar(int status) {
        return status == DeviceState.WEAR_LEFT || status == DeviceState.WEAR_RIGHT
                || status == DeviceState.WEAR_BOTH;
    }

    /** A known command or successful ACK alone is insufficient. Require a model/firmware
     * bound for autonomous stop even if the Bluetooth link disappears immediately. */
    public static boolean hasFailSafe(FeatureDescriptor spec) {
        return spec != null && spec.id == FeatureId.FIND_MY_BUDS
                && spec.kind == FeatureDescriptor.Kind.ACTION_TARGET
                && spec.safety == FeatureDescriptor.SAFETY_FIND_BUDS
                && spec.verif == Controls.VERIF_REAL
                && spec.autonomousStopMs > 0 && spec.autonomousStopMs <= MAX_MS;
    }

    /** Driver exposes Find My Buds with mandatory safety metadata and bounded timeout. */
    public static boolean isSupported(FeatureDescriptor spec) {
        return spec != null && spec.id == FeatureId.FIND_MY_BUDS
                && spec.kind == FeatureDescriptor.Kind.ACTION_TARGET
                && spec.safety == FeatureDescriptor.SAFETY_FIND_BUDS
                && spec.autonomousStopMs >= 0 && spec.autonomousStopMs <= MAX_MS;
    }

    public static boolean canStart(FeatureDescriptor spec, int target, int wear) {
        return hasFailSafe(spec) && target > 0 && target <= 3 && spec.isValidValue(target)
                && wear == DeviceState.WEAR_NONE;
    }

    /** Allowed after explicit user confirmation when neither earbud is reported in-ear. */
    public static boolean canStartConfirmed(FeatureDescriptor spec, int target, int wear) {
        return isSupported(spec) && target > 0 && target <= 3 && spec.isValidValue(target)
                && !inEar(wear);
    }

    private final class Deadline implements Runnable {
        final long start;
        Deadline(long start) { this.start = start; }
        long remaining() {
            long elapsed = clock.nowMs() - start;
            return elapsed < 0 ? 0 : MAX_MS - elapsed;
        }
        @Override public void run() {
            if (deadline != this) return;
            long left = remaining();
            if (left > 0) {
                clock.later(this, left);
                return;
            }
            fire(this);
        }
    }

    public boolean armed() { return deadline != null; }
    public Stop stopStatus() { return status; }

    public boolean arm() { return armAt(clock.nowMs()); }
    public boolean armAt(long requestedMs) {
        if (armed() || stopFailed || status == Stop.REQUESTED) return false;
        Deadline timer = new Deadline(requestedMs);
        long left = timer.remaining();
        if (left <= 0) return false;
        status = Stop.NONE;
        deadline = timer;
        clock.later(timer, left);
        return true;
    }

    /** Also checked by the writer if the session actor has not serviced a due timer. */
    public boolean withinDeadline() {
        Deadline timer = deadline;
        return timer != null && timer.remaining() > 0;
    }

    public void checkDeadline() {
        Deadline timer = deadline;
        if (timer != null && timer.remaining() <= 0) fire(timer);
    }

    public void wear(int wear) {
        if (inEar(wear)) fire(deadline);
        else checkDeadline();
    }

    private void fire(Deadline timer) {
        if (timer == null || timer != deadline) return;
        clear();
        stop.run();
    }

    public void clear() {
        Deadline old = deadline;
        deadline = null;
        if (old != null) clock.cancel(old);
    }

    public void requestStop() {
        clear();
        status = Stop.REQUESTED;
    }

    public void reportStop() {
        if (status == Stop.REQUESTED) {
            status = Stop.REPORTED;
            stopFailed = false;
        }
    }

    public boolean failStop() {
        if (status != Stop.REQUESTED) return false;
        status = Stop.UNCONFIRMED;
        stopFailed = true;
        return true;
    }

    public boolean needsStop() {
        return armed() || status == Stop.REQUESTED || stopFailed;
    }

    public boolean endLink() {
        boolean uncertain = armed() || status == Stop.REQUESTED;
        clear();
        stopFailed = false;
        if (uncertain) status = Stop.UNCONFIRMED;
        return uncertain;
    }
}
