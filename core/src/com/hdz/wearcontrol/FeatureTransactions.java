package com.hdz.wearcontrol;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Per-lane confirmed-write transaction engine for extended device features.
 * Main-actor owned; only receipt(), dispatched(), claim(), and written() touch the protocol actor.
 */
final class FeatureTransactions {
    interface Host extends FindBudsGuard.Scheduler {
        boolean live();
        default boolean canStartFind(int target) { return false; }
        default void stopUnconfirmed() {}
        boolean writable(FeatureId id, int value);
        default boolean featureReady(FeatureId id) { return true; }
        Integer currentValue(FeatureId id);
        void read(FeatureId id);
        void write(FeatureId id, int value, BooleanSupplier claim, Runnable flushed);
        void changed(FeatureId id, int value, boolean active, boolean success);
    }

    static final long TIMEOUT = 7000L;
    static final long FIND_TIMEOUT = FindBudsGuard.STOP_ACK_MS;
    static final long FIND_RING_MAX_MS = FindBudsGuard.MAX_MS;
    static final long READBACK_DELAY_MS = 1000L;
    private static final int WEAR_UNKNOWN = DeviceState.WEAR_UNKNOWN;

    private enum Phase { WAIT, QUEUED, WRITING, SENT }

    static final class Request {
        final FeatureId id;
        final int value;
        volatile Phase phase = Phase.WAIT;
        boolean force;
        Runnable timer;
        Runnable readback;

        Request(FeatureId id, int value) {
            this.id = id;
            this.value = value;
        }
    }

    private final Host host;
    private final EnumMap<FeatureId, Request> lanes = new EnumMap<>(FeatureId.class);
    private final EnumMap<FeatureId, Integer> unresolved = new EnumMap<>(FeatureId.class);
    private int wearStatus = WEAR_UNKNOWN;
    private boolean findRinging;
    private volatile Request findIntent;
    private final FindBudsGuard guard;

    FeatureTransactions(Host host) {
        this.host = host;
        guard = new FindBudsGuard(host, this::stopFindBuds);
    }

    synchronized boolean busy() {
        return !lanes.isEmpty();
    }

    synchronized boolean busy(FeatureId id) {
        return id != null && lanes.containsKey(id);
    }

    synchronized int pending(FeatureId id) {
        if (id == null) return -1;
        Request r = lanes.get(id);
        return r == null ? -1 : r.value;
    }

    synchronized boolean isFindBudsRinging() {
        return findRinging;
    }

    FindBudsGuard.Stop findStopStatus() { return guard.stopStatus(); }
    Request findIntent() { return findIntent; }
    void checkDeadline() { guard.checkDeadline(); }

    synchronized Request receipt(FeatureId id) {
        return id == null ? null : lanes.get(id);
    }

    static boolean dispatched(Request request) {
        return request != null && request.phase == Phase.SENT;
    }

    boolean begin(FeatureId id, int value) {
        if (id == null || (id == FeatureId.FIND_MY_BUDS && value < 0)) return false;
        boolean startFind = id == FeatureId.FIND_MY_BUDS && value > 0;
        long requested = startFind ? host.nowMs() : 0;
        if (startFind && (value > 3 || findRinging || busy(id) || FindBudsGuard.inEar(wearStatus)
                || !host.canStartFind(value))) return false;
        if (host.live() && !host.writable(id, value)) return false;

        Request old;
        Request next = new Request(id, value);
        synchronized (this) {
            old = lanes.get(id);
            if (old != null && old.value == value) return false;
            if (startFind && !guard.armAt(requested)) return false;
            lanes.put(id, next);
            next.force = unresolved.containsKey(id);
        }
        if (old != null) cancelTimers(old);

        if (id == FeatureId.SPATIAL_AUDIO && value == 0) {
            cancelLane(FeatureId.SPATIAL_SCENE);
            cancelLane(FeatureId.HEAD_TRACKING);
        }
        if (id == FeatureId.FIND_MY_BUDS) {
            findIntent = next;
            if (value > 0) {
                findRinging = true;
            } else {
                guard.requestStop();
                findRinging = false;
            }
        }

        next.timer = () -> timeout(next);
        host.changed(id, value, true, false);
        if (host.live()) startLane(next);
        return true;
    }

    void resetWearStatus() {
        wearStatus = WEAR_UNKNOWN;
    }

    void onFeatureReady(FeatureId id) {
        if (id == null || !host.live()) return;
        Request r;
        synchronized (this) {
            r = lanes.get(id);
            if (r == null || r.phase != Phase.WAIT) return;
        }
        startLane(r);
    }

    void connected() {
        List<Request> snapshot;
        synchronized (this) {
            if (lanes.isEmpty()) return;
            snapshot = new ArrayList<>(lanes.values());
        }
        for (Request r : snapshot) {
            boolean stillActive;
            synchronized (this) { stillActive = lanes.get(r.id) == r; }
            if (stillActive) startLane(r);
        }
    }

    private void startLane(Request r) {
        synchronized (this) {
            if (lanes.get(r.id) != r || r.phase != Phase.WAIT) return;
        }
        if (!host.featureReady(r.id)) {
            host.cancel(r.timer);
            host.later(r.timer, r.id == FeatureId.FIND_MY_BUDS ? FIND_TIMEOUT : TIMEOUT);
            return;
        }
        if (!host.writable(r.id, r.value)) {
            finish(r.id, false);
            return;
        }
        if (r.id == FeatureId.FIND_MY_BUDS && r.value > 0) {
            if (wearStatus != DeviceState.WEAR_NONE || !host.canStartFind(r.value) || !guard.withinDeadline()) {
                finish(r.id, false);
                return;
            }
        }
        host.cancel(r.timer);
        host.later(r.timer, r.id == FeatureId.FIND_MY_BUDS ? FIND_TIMEOUT : TIMEOUT);
        progress(r, host.currentValue(r.id), false);
    }

    private void progress(Request r, Integer reported, boolean afterSend) {
        synchronized (this) {
            if (lanes.get(r.id) != r) return;
        }
        boolean matchesCurrent = r.id != FeatureId.FIND_MY_BUDS && reported != null && reported == r.value;
        boolean matchesAfterSend = afterSend && reported != null && reported == r.value;
        if (matchesAfterSend || (matchesCurrent && r.phase == Phase.WAIT && !r.force)) {
            synchronized (this) { unresolved.remove(r.id); }
            finish(r.id, true);
        } else if (r.phase == Phase.WAIT) {
            r.phase = Phase.QUEUED;
            host.write(r.id, r.value, () -> claim(r), () -> written(r));
        }
    }

    private synchronized boolean claim(Request r) {
        if (lanes.get(r.id) != r || r.phase != Phase.QUEUED) return false;
        if (r.id == FeatureId.FIND_MY_BUDS && r.value > 0 && !guard.withinDeadline()) return false;
        r.phase = Phase.WRITING;
        unresolved.put(r.id, r.value);
        return true;
    }

    private synchronized boolean isSent(Request r) {
        return lanes.get(r.id) == r && r.phase == Phase.SENT;
    }

    private void written(Request r) {
        synchronized (this) {
            if (lanes.get(r.id) != r || r.phase != Phase.WRITING) return;
            r.phase = Phase.SENT;
            Runnable rb = () -> {
                if (isSent(r)) host.read(r.id);
            };
            r.readback = rb;
            host.later(rb, READBACK_DELAY_MS);
        }
    }

    /** Check before publishing to DeviceState as well as before completing a transaction.
     * A native packet which cannot be attributed to the current write is not a new request. */
    synchronized boolean acceptsFindReport(Request request, int value, boolean afterSend) {
        return afterSend && dispatched(request) && lanes.get(FeatureId.FIND_MY_BUDS) == request
                && request.value == value && (value == 0 ? guard.stopStatus() == FindBudsGuard.Stop.REQUESTED
                : findRinging && guard.withinDeadline());
    }

    void report(Request receipt, FeatureId id, int value, boolean afterSend) {
        if (id == FeatureId.WEAR_STATUS && (receipt == null || receipt(id) == receipt)) onWearStatus(value);
        if (id == FeatureId.FIND_MY_BUDS) {
            if (!acceptsFindReport(receipt, value, afterSend)) {
                if (receipt != null && receipt == receipt(id)) guard.checkDeadline();
                return;
            }
            if (value == 0) {
                guard.reportStop();
                findIntent = null;
            }
        }
        synchronized (this) {
            if (receipt == null || id == null || lanes.get(id) != receipt) return;
        }
        progress(receipt, value, afterSend);
    }

    void onTopModeBegin(int mode) {
        cancelLane(FeatureId.ANC_LEVEL);
        cancelLane(FeatureId.TRANS_MODE);
        if (mode != Controls.MODE_ANC) {
            cancelLane(FeatureId.WIND_REDUCTION);
        }
    }

    void onWearStatus(int status) {
        wearStatus = status;
        guard.wear(status);
    }

    void stopFindBuds() {
        FeatureId id = FeatureId.FIND_MY_BUDS;
        Integer cur = host.currentValue(id);
        Request active = receipt(id);
        if (active != null && active.value == 0) return;
        if (!findRinging && (cur == null || cur <= 0) && !guard.needsStop()) return;
        // Cancellation and the protocol actor's claim must be ordered under the same lock.
        boolean cancelled = false;
        synchronized (this) {
            if (active != null && (active.phase == Phase.WAIT || active.phase == Phase.QUEUED)
                    && (cur == null || cur <= 0)) {
                lanes.remove(id);
                unresolved.remove(id);
                cancelled = true;
            }
        }
        guard.clear();
        findRinging = false;
        if (cancelled) {
            findIntent = null;
            cancelTimers(active);
            host.changed(id, active.value, false, false);
            return;
        }
        guard.requestStop();
        if (host.live() && host.writable(id, 0) && begin(id, 0)) return;
        cancelLane(id);
        if (guard.failStop()) host.stopUnconfirmed();
    }

    private void timeout(Request r) {
        synchronized (this) {
            if (lanes.get(r.id) != r) return;
        }
        finish(r.id, false);
    }

    void abortQueued(FeatureId id, BooleanSupplier claim) {
        if (id != null && claim != null && claim.getAsBoolean()) {
            // claim() reserves the write, but an aborted queue never touched the driver.
            synchronized (this) {
                unresolved.remove(id);
                Request r = lanes.get(id);
                if (r != null) r.phase = Phase.QUEUED;
            }
            finish(id, false);
        }
    }

    // A fresh binding may keep ordinary waiting lanes, never a prior find request.
    void findLinkEnded() {
        Request r;
        synchronized (this) {
            r = lanes.remove(FeatureId.FIND_MY_BUDS);
            unresolved.remove(FeatureId.FIND_MY_BUDS);
        }
        endFind(r);
        if (r != null) {
            cancelTimers(r);
            host.changed(r.id, r.value, false, false);
        }
    }

    private void endFind(Request r) {
        if (r != null && r.value > 0 && (r.phase == Phase.WAIT || r.phase == Phase.QUEUED)) guard.clear();
        findIntent = null;
        findRinging = false;
        wearStatus = WEAR_UNKNOWN;
        if (guard.endLink()) host.stopUnconfirmed();
    }

    void linkEnded() {
        List<Request> active;
        synchronized (this) {
            unresolved.clear();
            active = new ArrayList<>(lanes.values());
            lanes.clear();
        }
        endFind(findIntent);
        for (Request r : active) {
            cancelTimers(r);
            host.changed(r.id, r.value, false, false);
        }
    }

    private void cancelLane(FeatureId id) {
        Request r;
        synchronized (this) {
            r = lanes.remove(id);
            unresolved.remove(id);
        }
        if (r == null) return;
        cancelTimers(r);
        host.changed(r.id, r.value, false, false);
    }

    private void finish(FeatureId id, boolean success) {
        Request r;
        synchronized (this) {
            if (!lanes.containsKey(id)) return;
            r = lanes.remove(id);
        }
        if (r == null) return;
        cancelTimers(r);
        if (id == FeatureId.FIND_MY_BUDS && r.value > 0 && !success
                && (r.phase == Phase.WAIT || r.phase == Phase.QUEUED)) {
            guard.clear();
            findIntent = null;
            findRinging = false;
        }
        if (id == FeatureId.FIND_MY_BUDS && r.value == 0 && !success
                && guard.failStop()) host.stopUnconfirmed();
        host.changed(r.id, r.value, false, success);
    }

    private synchronized void cancelTimers(Request r) {
        if (r.timer != null) host.cancel(r.timer);
        if (r.readback != null) host.cancel(r.readback);
    }
}
