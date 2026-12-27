package com.hdz.wearcontrol;

import java.util.Arrays;
import static com.hdz.wearcontrol.Controls.*;
import static com.hdz.wearcontrol.LocalMeshProtocol.*;

public final class PeerBatteryChecks {
    private static int count;

    private static void check(boolean result, String label) {
        if (!result) throw new AssertionError(label);
        count++;
    }

    private static void packets() {
        for (int form = 1; form <= 2; form++) {
            for (int mode = -1; mode <= 2; mode++) {
                for (int bit = 0; bit <= 1; bit++) {
                    PeerBatteryPacket p = new PeerBatteryPacket(form, 0, bit == 1, 100, 74, mode);
                    byte[] data = p.encode();
                    check(data.length == 6 && data[0] == 0x57 && data[1] == 1
                            && data[2] == (byte) (form | (mode & 3) << 2 | bit << 7)
                            && data[3] == 0 && data[4] == 100 && data[5] == 74, "wire layout");
                    PeerBatteryPacket q = PeerBatteryPacket.decode(data);
                    check(q.form == form && q.charging == (bit == 1) && q.mode == mode
                            && q.level == 0 && q.left == 100 && q.right == 74, "decoded fields");
                    Frame frame = parseFrame(encodePeerBattery(p));
                    check(frame.type == FrameType.PEER_BATT && frame.featureId == null && frame.noiseMode == -1
                            && Arrays.equals(frame.peerBattery.encode(), data), "mesh round trip");
                }
            }
        }
        byte[] bytes = new PeerBatteryPacket(2, 101, true, -2, 255, 4).encode();
        check(Arrays.equals(bytes, new byte[]{0x57, 1, (byte) 0x8e, -1, -1, -1}), "unknown sentinels");
        check(PeerBatteryPacket.decode(null) == null, "null");
        for (int size = 0; size <= 7; size++) {
            if (size != 6) check(PeerBatteryPacket.decode(Arrays.copyOf(bytes, size)) == null, "size " + size);
        }
        for (int bad : new int[]{0, 3, 0x11, 0x21, 0x42, 0xff}) {
            byte[] invalid = bytes.clone();
            invalid[2] = (byte) bad;
            check(PeerBatteryPacket.decode(invalid) == null, "form or reserved bits");
        }
        for (int i = 0; i < 2; i++) {
            byte[] invalid = bytes.clone();
            invalid[i]++;
            check(PeerBatteryPacket.decode(invalid) == null, "magic/version");
        }
        for (int i = 0; i < 256; i++) {
            bytes[3] = bytes[4] = bytes[5] = (byte) i;
            int value = i > 100 ? -1 : i;
            PeerBatteryPacket q = PeerBatteryPacket.decode(bytes);
            check(q.level == value && q.left == value && q.right == value && q.charging && q.mode == -1,
                    "level independent of charge bit " + i);
        }
        String old = encodeState(StateSnapshot.disconnected());
        Frame state = parseFrame(old);
        check(state.type == FrameType.STATE && state.peerBattery == null && old.equals(encodeState(state.state)),
                "V1 state unchanged");
        check(parseFrame(old + "|84|1") == null, "legacy field count");
        for (String invalid : new String[]{"", "5701021122", "57010211223344", "570x02112233",
                "570202112233", "570102112233|", "570103112233", "FIND_MY_BUDS"}) {
            check(parseFrame("PEER_BATT|" + invalid) == null, "malformed peer telemetry");
        }
        LocalMeshFirewall firewall = new LocalMeshFirewall();
        firewall.setEnabled(true);
        firewall.setReadOnlyMode(true);
        check(firewall.checkCommand("192.168.0.2", parseFrame("PEER_BATT|570182640000")).allowed,
                "read-only telemetry");
        check(!firewall.checkCommand("192.168.0.2", parseFrame(encodeCmdNoise(MODE_ANC))).allowed,
                "read-only cannot write");
        check(!isAllowedRemoteFeature(FeatureId.FIND_MY_BUDS), "no ringing");
    }

    private static void widget() {
        check(PhoneWidgetLogic.nextMode(CAP_NOISE, MODE_ANC) == MODE_TRANS, "ANC to transparency");
        check(PhoneWidgetLogic.nextMode(CAP_NOISE, MODE_TRANS) == MODE_OFF, "transparency to off");
        check(PhoneWidgetLogic.nextMode(CAP_NOISE, MODE_OFF) == MODE_ANC, "off to ANC");
        check(PhoneWidgetLogic.nextMode(0, MODE_OFF) == -1, "unsupported");
        check(PhoneWidgetLogic.nextMode(CAP_NOISE, -1) == -1, "unknown does not guess");
        check(PhoneWidgetLogic.nextMode(CAP_NOISE | (3 << 8), MODE_ANC) == MODE_OFF, "skip transparency");
        check(PhoneWidgetLogic.nextMode(CAP_NOISE | (5 << 8), MODE_TRANS) == MODE_ANC, "skip off");
        check(PhoneWidgetLogic.nextMode(CAP_NOISE | (1 << 8), MODE_ANC) == -1, "no second mode");
        check(PhoneWidgetLogic.nextMode(CAP_NOISE | (3 << 8), MODE_TRANS) == -1, "invalid current mode");
        TileSnapshot pairInCase = TileSnapshot.forResources(92, 86, 64, -1, 5, MODE_OFF, CAP_NOISE | CAP_BATTERY,
                MODE_ANC, 2000, LinkState.CONNECTED);
        PhoneWidgetLogic d = new PhoneWidgetLogic(pairInCase, 30, 45, false, 1999);
        check(d.buds == 86 && d.budsCharging && d.showCase && d.fourth == 64 && d.fourthCharging, "pair in case");
        TileSnapshot pairOut = TileSnapshot.forResources(92, 86, 64, -1, 4, MODE_OFF, CAP_NOISE | CAP_BATTERY,
                MODE_ANC, 2000, LinkState.CONNECTED);
        PhoneWidgetLogic out = new PhoneWidgetLogic(pairOut, 30, 45, true, 1999);
        check(out.buds == 86 && !out.budsCharging && !out.showCase && out.fourth == 45 && out.fourthCharging,
                "pair out of case falls back to phone");
        check(d.pending && d.mode == MODE_OFF && d.next < 0, "no reentrant or optimistic write");
        d = new PhoneWidgetLogic(pairInCase, 30, 45, true, 2000);
        check(!d.pending && d.mode == MODE_OFF && d.next == MODE_ANC, "deadline rollback");
        check(!PhoneWidgetLogic.waiting(1, 12002) && PhoneWidgetLogic.waiting(1, 12001), "clock change");
        TileSnapshot single = TileSnapshot.forResources(10, 22, 65, 0, -1, -1, CAP_BATTERY_SINGLE,
                -1, 0, LinkState.CONNECTED);
        d = new PhoneWidgetLogic(single, 90, 100, true, 1000);
        check(d.buds == 0 && !d.showCase && d.fourth == 100 && d.fourthCharging && !d.budsCharging,
                "single zero, hide stale case");
        d = new PhoneWidgetLogic(TileSnapshot.forResources(255, 81, 101, -1, 2, -1, CAP_BATTERY,
                -1, 0, LinkState.CONNECTED), 46, -1, true, 0);
        check(d.buds == 81 && d.budsCharging && d.fourth == -1 && !d.fourthCharging, "partial and invalid");
        d = new PhoneWidgetLogic(TileSnapshot.forResources(-1, -1, -1, -1, -1, -1, 0,
                -1, 0, LinkState.CONNECTED), 46, 18, false, 0);
        check(d.buds == 46 && d.fourth == 18, "system fallback");
        d = new PhoneWidgetLogic(pairInCase.forConnection(LinkState.DISCONNECTED), 46, 18, false, 0);
        check(d.buds == -1 && !d.pending && d.mode == -1 && d.next == -1 && !d.showCase, "disconnect");
        check(PhoneWidgetLogic.fresh(1500, 1, PhoneWidgetLogic.DEBOUNCE_MS)
                && !PhoneWidgetLogic.fresh(1501, 1, PhoneWidgetLogic.DEBOUNCE_MS), "tap boundary");
        check(!PhoneWidgetLogic.fresh(0, -1, 10) && !PhoneWidgetLogic.fresh(100, 101, 10)
                && !PhoneWidgetLogic.fresh(PhoneWidgetLogic.PEER_TTL_MS, 0, PhoneWidgetLogic.PEER_TTL_MS),
                "missing, future or expired data");
    }

    public static void main(String[] args) {
        packets();
        int packetChecks = count;
        widget();
        System.out.println("PASS " + packetChecks + " peer battery and Mesh checks, "
                + (count - packetChecks) + " phone widget checks");
    }
}
