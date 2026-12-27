package com.hdz.wearcontrol;

/** Only facts confirmed for the selected audio connection may reach the system shade. */
final class QuickTileState {
    static final int LEFT = 1, RIGHT = 2, TOTAL = 4, MODE = 8;
    enum Status { CONSENT, PERMISSION, OFF, UNKNOWN, IDLE, CONNECTED }

    final Status status;
    final int battery, mode;

    QuickTileState(Status access, TileSnapshot snapshot, int seen) {
        if (access != Status.CONNECTED || snapshot == null || snapshot.connection != LinkState.CONNECTED) {
            status = access != Status.CONNECTED ? access :
                    snapshot == null || snapshot.connection == LinkState.UNKNOWN ? Status.UNKNOWN : Status.IDLE;
            battery = mode = -1;
            return;
        }
        status = Status.CONNECTED;
        mode = (seen & MODE) != 0 && Controls.canControlNoise(snapshot.caps, snapshot.confirmedMode)
                ? snapshot.confirmedMode : -1;
        int left = (seen & LEFT) == 0 ? -1 : snapshot.battL;
        int right = (seen & RIGHT) == 0 ? -1 : snapshot.battR;
        if (snapshot.isSingleBattery()) {
            battery = (seen & TOTAL) != 0 && snapshot.battTotal >= 0 ? snapshot.battTotal : left;
        } else {
            battery = left < 0 ? right : right < 0 ? left : Math.min(left, right);
        }
    }

    static int parts(int seen, int left, int right, boolean complete) {
        int result = complete ? seen & ~(LEFT | RIGHT | TOTAL) : seen;
        if (TileSnapshot.batteryKnown(left)) result |= LEFT;
        if (TileSnapshot.batteryKnown(right)) result |= RIGHT;
        return result;
    }
}
