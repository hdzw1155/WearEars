package com.hdz.wearcontrol;

/** Presentation decisions shared by the four hotspots and the painter. */
final class PhoneWidgetLogic {
    private static final int[] ORDER = {Controls.MODE_ANC, Controls.MODE_TRANS, Controls.MODE_OFF};
    static final long DEBOUNCE_MS = 1500L;
    static final long PEER_TTL_MS = PeerBatteryPacket.MAX_AGE_MS;
    final int buds, fourth, mode, next;
    final boolean single, showCase, budsCharging, fourthCharging, pending;

    PhoneWidgetLogic(TileSnapshot s, int systemBuds, int phone, boolean charging, long now) {
        boolean connected = s.connection == LinkState.CONNECTED;
        single = s.isSingleBattery();
        int value = single ? s.singleBatteryLevel() :
                s.battL < 0 ? s.battR : s.battR < 0 ? s.battL : Math.min(s.battL, s.battR);
        buds = !connected ? -1 : value >= 0 ? value : TileSnapshot.saneBattery(systemBuds);
        boolean budsInCase = s.charging(TileSnapshot.FLAG_CHARGE_LEFT | TileSnapshot.FLAG_CHARGE_RIGHT);
        budsCharging = buds >= 0 && budsInCase;
        showCase = connected && !single && s.battC >= 0 && budsInCase;
        fourth = showCase ? s.battC : TileSnapshot.saneBattery(phone);
        fourthCharging = fourth >= 0 && (showCase ? s.charging(TileSnapshot.FLAG_CHARGE_CASE) : charging);
        mode = connected && Controls.canControlNoise(s.caps, s.confirmedMode) ? s.confirmedMode : -1;
        pending = connected && s.pendingMode >= 0 && waiting(now, s.pendingExpiresAt());
        next = pending ? -1 : nextMode(s.caps, mode);
    }

    static int nextMode(int caps, int confirmed) {
        if (!Controls.canControlNoise(caps, confirmed)) return -1;
        int[] visible = Controls.visibleNoiseModes(caps, ORDER);
        if (visible.length > 1) {
            for (int i = 0; i < visible.length; i++) {
                if (visible[i] == confirmed) return visible[(i + 1) % visible.length];
            }
        }
        return -1;
    }

    static boolean waiting(long now, long until) {
        return now >= 0 && until > now && until - now <= 12_000L;
    }

    static boolean fresh(long now, long then, long limit) {
        return then >= 0 && now >= then && now - then < limit;
    }
}
