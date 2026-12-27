package com.hdz.wearcontrol;

import static com.hdz.wearcontrol.QuickTileState.*;

public final class SecondaryChecks {
    private static int checks;
    private static final int ALL = LEFT | RIGHT | TOTAL | MODE;
    private static final int CAPS = Controls.CAP_BATTERY | Controls.CAP_NOISE;

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Secondary check " + (checks + 1));
        checks++;
    }

    private static TileSnapshot snapshot(int caps, int l, int r, int total, int mode) {
        return TileSnapshot.forResources(l, r, 91, total, 4, mode, caps, Controls.MODE_TRANS, 1, LinkState.CONNECTED);
    }

    private static void expect(QuickTileState state, Status status, int battery, int mode) {
        check(state.status == status && state.battery == battery && state.mode == mode);
    }

    private static void shade() {
        TileSnapshot s = snapshot(CAPS, 90, 23, 67, Controls.MODE_ANC);
        check(s.mode == Controls.MODE_TRANS);
        for (Status access : Status.values()) {
            if (access != Status.CONNECTED) expect(new QuickTileState(access, s, ALL), access, -1, -1);
        }
        expect(new QuickTileState(Status.CONNECTED, null, ALL), Status.UNKNOWN, -1, -1);
        expect(new QuickTileState(Status.CONNECTED, s.forConnection(LinkState.UNKNOWN), ALL), Status.UNKNOWN, -1, -1);
        expect(new QuickTileState(Status.CONNECTED, s.forConnection(LinkState.DISCONNECTED), ALL), Status.IDLE, -1, -1);
        int single = Controls.CAP_BATTERY_SINGLE;
        for (int seen = 0; seen <= ALL; seen++) {
            int left = (seen & LEFT) == 0 ? -1 : 90;
            int min = (seen & RIGHT) != 0 ? 23 : left;
            expect(new QuickTileState(Status.CONNECTED, s, seen), Status.CONNECTED, min,
                    (seen & MODE) == 0 ? -1 : Controls.MODE_ANC);
            expect(new QuickTileState(Status.CONNECTED, snapshot(single, 90, 23, 67, 0), seen),
                    Status.CONNECTED, (seen & TOTAL) == 0 ? left : 67, -1);
            expect(new QuickTileState(Status.CONNECTED, snapshot(single, 90, 23, 255, 0), seen),
                    Status.CONNECTED, left, -1);
        }
        for (int mode = -1; mode <= 3; mode++) {
            expect(new QuickTileState(Status.CONNECTED, snapshot(CAPS, -1, 101, 34, mode), ALL),
                    Status.CONNECTED, -1, mode > 2 ? -1 : mode);
            int restricted = CAPS | Controls.restrictNoiseModes(1 << Controls.MODE_OFF);
            expect(new QuickTileState(Status.CONNECTED, snapshot(restricted, 0, 100, -1, mode), ALL),
                    Status.CONNECTED, 0, mode == Controls.MODE_OFF ? mode : -1);
        }
        expect(new QuickTileState(Status.CONNECTED, snapshot(single, 22, -1, 0, -1), ALL), Status.CONNECTED, 0, -1);
        expect(new QuickTileState(Status.CONNECTED, snapshot(CAPS, 100, -1, -1, -1), ALL), Status.CONNECTED, 100, -1);
        check(parts(ALL, -1, -1, true) == MODE);
        check(parts(ALL, 0, 255, true) == (MODE | LEFT));
        check(parts(0, 101, 100, false) == RIGHT);
        check(parts(RIGHT, 0, -1, false) == (LEFT | RIGHT));
        check(parts(ALL, -1, -1, false) == ALL);
    }

    private static void reconnect() {
        PopupGate gate = new PopupGate();
        check(!gate.allows(null, 0) && !gate.allows("", 0));
        check(gate.allows("AA", 0) && gate.allows("AA", 100));
        gate.shown("AA", 101);
        check(!gate.allows("aa", 101));
        check(gate.allows("BB", 102));
        gate.disconnected("BB", 103);
        check(!gate.allows("AA", 15100));
        check(gate.allows("AA", 15101));
        gate.shown("AA", 15102);
        gate.disconnected("aa", 15200);
        check(!gate.allows("AA", 16699));
        check(gate.allows("aa", 16700));
        gate.shown("BB", 16700);
        gate.disconnected(null, 17000);
        check(!gate.allows("bb", 18499));
        check(gate.allows("BB", 18500));
    }

    public static void main(String[] args) {
        shade();
        reconnect();
        System.out.println("PASS " + checks + " secondary quick tile and popup checks");
    }
}
