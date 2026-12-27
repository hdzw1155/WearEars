package com.hdz.wearcontrol;

/** Monotonic suppression of duplicate profile and ACL events. Only successful shows count. */
final class PopupGate {
    private String address;
    private long shownAt, disconnectedAt = -1;

    boolean allows(String candidate, long now) {
        if (candidate == null || candidate.isEmpty()) return false;
        if (!candidate.equalsIgnoreCase(address)) return true;
        return disconnectedAt >= 0 ? now - disconnectedAt >= 1500 : now - shownAt >= 15_000;
    }

    void shown(String peer, long now) {
        address = peer;
        shownAt = now;
        disconnectedAt = -1;
    }

    void disconnected(String peer, long now) {
        if (address != null && (peer == null || address.equalsIgnoreCase(peer))) disconnectedAt = now;
    }
}
