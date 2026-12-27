package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

import static com.hdz.wearcontrol.FeatureId.FIND_MY_BUDS;

/** Deterministic fake clock and driver only. No Bluetooth socket, speaker or audio session. */
public final class FindBudsSafetyChecks {
    private static int checks;
    private static void check(boolean ok, String reason) {
        checks++;
        if (!ok) throw new AssertionError(reason);
    }

    private static final class Write {
        final int value;
        final long at;
        final FeatureTransactions.Request receipt;
        final BooleanSupplier claim;
        final Runnable flushed;
        Write(int value, long at, FeatureTransactions.Request receipt, BooleanSupplier claim, Runnable flushed) {
            this.value = value;
            this.at = at;
            this.receipt = receipt;
            this.claim = claim;
            this.flushed = flushed;
        }
        void flush() {
            check(claim.getAsBoolean(), "driver claimed the current request");
            flushed.run();
        }
    }

    private static final class Fake implements FeatureTransactions.Host {
        static final long START = 400_123_000L;
        final TreeMap<Long, List<Runnable>> queue = new TreeMap<>();
        final List<Write> writes = new ArrayList<>();
        final FeatureTransactions tx = new FeatureTransactions(this);
        long now = START;
        boolean live = true, ready = true, startEnabled = true;
        int warnings, reads;
        Fake() { tx.onWearStatus(DeviceState.WEAR_NONE); }
        public boolean live() { return live; }
        public boolean featureReady(FeatureId id) { return ready; }
        public boolean writable(FeatureId id, int value) { return live && (value == 0 || startEnabled); }
        public boolean canStartFind(int value) { return startEnabled; }
        public Integer currentValue(FeatureId id) { return null; }
        public void changed(FeatureId id, int value, boolean active, boolean success) { }
        public void stopUnconfirmed() { warnings++; }
        public void write(FeatureId id, int value, BooleanSupplier claim, Runnable flushed) {
            writes.add(new Write(value, now - START, tx.receipt(id), claim, flushed));
        }
        public void read(FeatureId id) { reads++; }
        public long nowMs() { return now; }
        public void later(Runnable task, long delay) {
            queue.computeIfAbsent(now + delay, key -> new ArrayList<>()).add(task);
        }
        public void cancel(Runnable task) {
            for (List<Runnable> jobs : queue.values()) jobs.remove(task);
        }
        void advance(long elapsed) {
            long until = START + elapsed;
            while (!queue.isEmpty() && queue.firstKey() <= until) {
                now = queue.firstKey();
                for (Runnable job : queue.pollFirstEntry().getValue()) job.run();
            }
            now = until;
        }
        void begin() { check(tx.begin(FIND_MY_BUDS, 3), "synthetic verified driver admitted"); }
        Write last() { return writes.get(writes.size() - 1); }
        void confirm(Write write) { tx.report(write.receipt, FIND_MY_BUDS, write.value, true); }
        void reconnect() {
            live = false;
            tx.linkEnded();
            live = true;
            tx.onWearStatus(DeviceState.WEAR_NONE);
        }
    }

    private static void fixedDeadline(int delay, boolean ack) {
        Fake f = new Fake();
        f.ready = delay == 0;
        f.begin();
        f.advance(delay);
        f.ready = true;
        f.tx.onFeatureReady(FIND_MY_BUDS);
        Write start = f.last();
        f.confirm(start);
        check(f.tx.busy() && !f.tx.acceptsFindReport(start.receipt, 3, true), "pre-flush report ignored");
        start.flush();
        if (ack) f.confirm(start);
        f.advance(29_000);
        check(!f.tx.begin(FIND_MY_BUDS, 2), "no overlapping starts or deadline extension");
        f.tx.report(null, FIND_MY_BUDS, 3, false);
        f.confirm(start);
        f.tx.report(start.receipt, FIND_MY_BUDS, 0, true);
        f.advance(29_999);
        check(f.writes.size() == 1 && f.tx.isFindBudsRinging(), "no premature cancellation");
        f.advance(30_000);
        Write stop = f.last();
        check(f.writes.size() == 2 && stop.at == 30_000 && stop.value == 0, "stop at request+30000");
        check(f.tx.findStopStatus() == FindBudsGuard.Stop.REQUESTED, "write request is not a stop report");
        f.confirm(stop);
        check(f.tx.busy(), "early zero is not a stop report");
        stop.flush();
        f.confirm(start);
        f.tx.report(start.receipt, FIND_MY_BUDS, 0, true);
        check(f.tx.busy() && !f.tx.isFindBudsRinging(), "old receipt cannot confirm a new stop");
        f.confirm(stop);
        check(f.tx.findStopStatus() == FindBudsGuard.Stop.REPORTED, "matched stop report");
        f.advance(60_000);
        f.reconnect();
        check(f.writes.size() == 2 && f.warnings == 0, "no rearm or duplicate stop");
    }

    private static void expiredOrCancelled() {
        Fake parked = new Fake();
        parked.live = false;
        parked.begin();
        parked.advance(30_001);
        parked.live = true;
        parked.tx.connected();
        check(!parked.tx.busy() && parked.writes.isEmpty() && parked.warnings == 0, "park wait consumes deadline");
        Fake stalled = new Fake();
        stalled.begin();
        stalled.now += FindBudsGuard.MAX_MS;
        check(!stalled.last().claim.getAsBoolean(), "blocked writer after actor stall");
        stalled.tx.checkDeadline();
        check(stalled.writes.size() == 1 && !stalled.tx.busy(), "unclaimed start never dispatched");
        Fake aborted = new Fake();
        aborted.begin();
        Write old = aborted.last();
        aborted.tx.abortQueued(FIND_MY_BUDS, old.claim);
        aborted.advance(60_000);
        check(aborted.writes.size() == 1 && !aborted.tx.isFindBudsRinging(), "aborted writes cannot ring");
        Fake stale = new Fake();
        stale.begin();
        stale.reconnect();
        check(!stale.last().claim.getAsBoolean() && stale.warnings == 0, "unclaimed old connection drops silently");
        Fake disabled = new Fake();
        disabled.startEnabled = false;
        disabled.live = false;
        check(!disabled.tx.begin(FIND_MY_BUDS, 1) && disabled.queue.isEmpty(), "no unverified request held in park");
    }

    private static void stopPriority(boolean insertion) {
        Fake f = new Fake();
        f.begin();
        Write start = f.last();
        check(start.claim.getAsBoolean(), "start entered writer");
        f.advance(700);
        if (insertion) f.tx.onWearStatus(DeviceState.WEAR_LEFT);
        else f.tx.stopFindBuds();
        start.flushed.run();
        f.confirm(start);
        f.tx.stopFindBuds();
        f.tx.onWearStatus(DeviceState.WEAR_NONE);
        check(f.writes.size() == 2 && f.last().value == 0 && f.last().at == 700, "immediate stop overrides write");
        check(!f.tx.begin(FIND_MY_BUDS, 3), "no restart before stop report");
        f.last().flush();
        f.advance(4_700);
        check(f.warnings == 1 && f.tx.findStopStatus() == FindBudsGuard.Stop.UNCONFIRMED,
                "stop timeout warning, even when a stop was flushed");
        check(!f.tx.begin(FIND_MY_BUDS, 3), "lost stop blocks restart");
        f.tx.stopFindBuds();
        check(f.writes.size() == 3 && f.last().value == 0, "manual retry available");
        f.last().flush();
        f.confirm(f.last());
        f.advance(40_000);
        check(f.warnings == 1 && f.writes.size() == 3, "no old automatic stop after retry");
    }

    private static void staleWork() {
        Fake f = new Fake();
        f.begin();
        Write first = f.last();
        first.flush();
        Runnable timer = f.queue.get(Fake.START + 30_000).get(0);
        Runnable readback = first.receipt.readback;
        Runnable timeout = first.receipt.timer;
        f.tx.stopFindBuds();
        Write oldStop = f.last();
        oldStop.flush();
        f.reconnect();
        check(f.warnings == 1 && f.tx.findStopStatus() == FindBudsGuard.Stop.UNCONFIRMED,
                "disconnect after stop request does not confirm silence");
        f.advance(5_000);
        f.begin();
        Write next = f.last();
        next.flush();
        first.flushed.run();
        oldStop.flushed.run();
        timer.run();
        readback.run();
        timeout.run();
        oldStop.receipt.timer.run();
        f.confirm(first);
        f.confirm(oldStop);
        check(f.tx.receipt(FIND_MY_BUDS) == next.receipt && f.reads == 0 && f.tx.isFindBudsRinging(),
                "old reports and callback identities cannot affect a new device");
        f.confirm(next);
        f.advance(30_000);
        check(f.writes.size() == 3, "old deadline cannot stop a new request");
        f.advance(35_000);
        check(f.writes.size() == 4 && f.last().at == 35_000, "new request keeps its own deadline");
        f.reconnect();
        f.begin();
        f.last().flush();
        f.confirm(f.last());
        f.tx.findLinkEnded();
        check(f.warnings == 3 && f.tx.findStopStatus() == FindBudsGuard.Stop.UNCONFIRMED,
                "fresh bind invalidates a previously acknowledged start");
        f.advance(75_000);
        check(f.writes.size() == 5 && !f.tx.busy(), "stale start never writes a stop on the replacement link");
    }

    private static void evidence() {
        for (int limit : new int[] {-1, 0, 30_001, Integer.MAX_VALUE}) {
            check(!FindBudsGuard.hasFailSafe(FeatureDescriptor.findBuds(Controls.VERIF_REAL, false, null, "", "", limit)),
                    "reject missing or excessive firmware limit");
        }
        check(!FindBudsGuard.hasFailSafe(FeatureDescriptor.findBuds(Controls.VERIF_UNTESTED, false, null, "", "", 20_000)),
                "unverified spec cannot self-certify");
        FeatureDescriptor spec = FeatureDescriptor.findBuds(Controls.VERIF_REAL, false,
                new OptionItem[]{new OptionItem(3, "双耳", "Both")}, "", "", 20_000);
        check(FindBudsGuard.canStart(spec, 3, DeviceState.WEAR_NONE), "synthetic verified descriptor");
        check(!FindBudsGuard.canStart(spec, 1, DeviceState.WEAR_NONE), "invalid target");
        for (int status : new int[]{-1, 1, 2, 3, 4}) {
            check(!FindBudsGuard.canStart(spec, 3, status), "wear must be explicitly clear");
        }
        // User-confirmed Find My Buds restores access on shipped drivers while still hard-blocking in-ear states
        FeatureDescriptor shipped = FeatureDescriptor.findBuds(Controls.VERIF_UNTESTED, false,
                new OptionItem[]{new OptionItem(3, "双耳", "Both")}, "", "");
        check(FindBudsGuard.isSupported(shipped), "shipped driver exposed with safety gates");
        check(FindBudsGuard.canStartConfirmed(shipped, 3, DeviceState.WEAR_NONE), "clear wear allowed");
        check(FindBudsGuard.canStartConfirmed(shipped, 3, DeviceState.WEAR_UNKNOWN), "confirmed unknown wear allowed");
        check(!FindBudsGuard.canStartConfirmed(shipped, 1, DeviceState.WEAR_NONE), "invalid target still blocked");
        for (int inEar : new int[]{DeviceState.WEAR_LEFT, DeviceState.WEAR_RIGHT, DeviceState.WEAR_BOTH}) {
            check(!FindBudsGuard.canStartConfirmed(shipped, 3, inEar), "in-ear always blocked");
        }
    }

    public static void main(String[] args) {
        evidence();
        for (int delay : new int[]{0, 1_000, 3_999}) {
            fixedDeadline(delay, true);
            fixedDeadline(delay, false);
        }
        expiredOrCancelled();
        stopPriority(false);
        stopPriority(true);
        staleWork();
        System.out.println("PASS " + checks + " Find My Buds monotonic deadline, request ownership and stop checks");
    }
}
