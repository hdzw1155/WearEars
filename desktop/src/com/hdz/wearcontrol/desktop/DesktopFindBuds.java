package com.hdz.wearcontrol.desktop;

import com.hdz.wearcontrol.FeatureDescriptor;
import com.hdz.wearcontrol.FindBudsGuard;

/** The desktop actor owns one find request. A write callback only marks its own ticket. */
final class DesktopFindBuds {
    interface Port extends FindBudsGuard.Scheduler {
        boolean write(int target, Runnable flushed);
        void unconfirmed();
    }

    private final Port port;
    private final FindBudsGuard guard;
    private Write pending;

    private final class Write implements Runnable {
        final int target;
        volatile boolean flushed;
        Write(int target) { this.target = target; }
        @Override public void run() {
            if (pending != this || target != 0) return;
            pending = null;
            if (guard.failStop()) port.unconfirmed();
        }
    }

    DesktopFindBuds(Port port) {
        this.port = port;
        guard = new FindBudsGuard(port, this::stop);
    }

    boolean start(FeatureDescriptor spec, int target, int wear, long requestedAt) {
        if (!FindBudsGuard.canStart(spec, target, wear) || !guard.armAt(requestedAt)) return false;
        Write ticket = new Write(target);
        pending = ticket;
        if (port.write(target, () -> ticket.flushed = true)) return true;
        pending = null;
        guard.clear();
        return false;
    }

    void wear(int value) { guard.wear(value); }

    void stop() {
        if (pending != null && pending.target == 0) return;
        guard.requestStop();
        Write ticket = new Write(0);
        pending = ticket;
        port.later(ticket, FindBudsGuard.STOP_ACK_MS);
        if (!port.write(0, () -> ticket.flushed = true)) {
            port.cancel(ticket);
            ticket.run();
        }
    }

    boolean report(int value) {
        guard.checkDeadline();
        Write ticket = pending;
        if (ticket == null || !ticket.flushed || ticket.target != value) return false;
        if (value == 0) {
            port.cancel(ticket);
            guard.reportStop();
        } else if (!guard.withinDeadline()) return false;
        pending = null;
        return true;
    }

    boolean needsStop() { return guard.needsStop(); }
    FindBudsGuard.Stop status() { return guard.stopStatus(); }

    void endLink() {
        if (pending != null && pending.target == 0) port.cancel(pending);
        pending = null;
        if (guard.endLink()) port.unconfirmed();
    }
}
