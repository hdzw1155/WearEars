package com.hdz.wearcontrol;

import android.bluetooth.*;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import java.util.*;

public final class PlatformChecks {
    private static int checks;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }
    private static final UUID SERVICE = UUID.fromString("000000fe-0000-1000-8000-00805f9b34fb");
    private static final UUID NOTIFY = UUID.fromString("000000f2-0000-1000-8000-00805f9b34fb");
    private static final UUID WRITE = UUID.fromString("000000f1-0000-1000-8000-00805f9b34fb");

    private static final class Rig implements GattLink.Events {
        final Handler actor = new Handler();
        final BluetoothDevice device = new BluetoothDevice();
        final BluetoothGatt gatt = device.stack;
        final BluetoothGattCharacteristic inbound, outbound;
        final GattLink link;
        final List<Integer> notifications = new ArrayList<>();
        int opens, failures;
        Rig(boolean anyService, boolean indicate) {
            this(anyService, indicate ? 32 : 16, 4);
        }
        Rig(boolean anyService, int inboundFlags, int outboundFlags) { this(anyService, inboundFlags, outboundFlags, 0); }
        Rig(boolean anyService, int inboundFlags, int outboundFlags, int mtu) {
            inbound = new BluetoothGattCharacteristic(NOTIFY, inboundFlags);
            outbound = new BluetoothGattCharacteristic(WRITE, outboundFlags);
            BluetoothGattService unrelated = new BluetoothGattService(WRITE);
            if (!anyService) unrelated.characteristics.put(NOTIFY, new BluetoothGattCharacteristic(NOTIFY, 16));
            gatt.services.add(unrelated);
            BluetoothGattService target = new BluetoothGattService(SERVICE);
            target.characteristics.put(NOTIFY, inbound);
            target.characteristics.put(WRITE, outbound);
            gatt.services.add(target);
            link = new GattLink(actor, this, anyService ? null : SERVICE, NOTIFY, WRITE, 250, 30, true);
            link.open(new Context(), device, 5000, mtu);
        }
        void discover() {
            link.onConnectionStateChange(gatt, 0, 2);
            actor.advance(0);
            check(gatt.discoveries == 1, "discover one service set");
            link.onServicesDiscovered(gatt, 0);
            actor.advance(0);
        }
        void subscribe() { link.onDescriptorWrite(gatt, inbound.cccd, 0); actor.advance(0); }
        void ready() { discover(); subscribe(); actor.advance(250); }
        public void opened() { opens++; }
        public void receive(byte[] value) { notifications.add((int)value[0]); }
        public void failed(String message) { failures++; }
        void bytes(int v) {
            byte[] data = {(byte)v};
            if (Build.VERSION.SDK_INT >= 33) link.onCharacteristicChanged(gatt, inbound, data);
            else { inbound.setValue(data); link.onCharacteristicChanged(gatt, inbound); }
            data[0] = 99;
        }
        void ack(int status) { link.onCharacteristicWrite(gatt, outbound, status); actor.advance(0); }
    }

    private static void platform(int sdk) {
        Build.VERSION.SDK_INT = sdk;
        for (int path = 0; path < 3; path++) {
            Rig large = new Rig(false, 16, 4, 247);
            large.gatt.acceptMtu = path != 2;
            large.link.onConnectionStateChange(large.gatt, 0, 2);
            large.actor.advance(0);
            check(large.gatt.requestedMtu == 247 && large.gatt.discoveries == (path == 2 ? 1 : 0), "MTU before discovery");
            if (path == 0) large.link.onMtuChanged(large.gatt, 247, 0);
            large.actor.advance(1200);
            large.link.onMtuChanged(large.gatt, 23, 1);
            large.actor.advance(0);
            check(large.gatt.discoveries == 1, "MTU negotiated, timed out or rejected only discovers once");
            large.link.onServicesDiscovered(large.gatt, 0);
            large.actor.advance(0);
            large.subscribe();
            large.actor.advance(250);
            check(large.link.maxAtomicWrite() == (path == 0 ? 244 : 20), "only a negotiated MTU expands a write");
            large.link.send(new byte[84], null);
            check(path == 0 ? large.gatt.writes.size() == 1 && large.gatt.writes.get(0).length == 84
                            : large.gatt.writes.isEmpty() && large.failures == 1,
                    "QCY EQ reaches the controller in a single write or is rejected in full");
            large.link.close();
        }
        Rig r = new Rig(sdk < 33, sdk >= 33);
        r.discover();
        check(r.gatt.subscribed && r.gatt.descriptorStarts == 1 && r.gatt.descriptorValue[0] == (sdk < 33 ? 1 : 2),
                "subscribe using advertised properties");
        r.link.onDescriptorWrite(r.gatt, new BluetoothGattDescriptor(), 0);
        r.link.onDescriptorWrite(new BluetoothGatt(), r.inbound.cccd, 0);
        r.actor.advance(300);
        check(r.opens == 0 && r.gatt.writes.isEmpty(), "foreign descriptors and links grant no write access");
        r.bytes(3); r.actor.advance(0); r.subscribe(); r.bytes(5); r.actor.advance(249);
        check(r.opens == 0 && r.notifications.isEmpty(), "CCCD callback starts readiness delay");
        r.actor.advance(1);
        check(r.opens == 1 && r.notifications.equals(Arrays.asList(3,5)), "replay copied early fragments in order");
        r.link.onDescriptorWrite(r.gatt, r.inbound.cccd, 0); r.actor.advance(250);
        check(r.opens == 1, "duplicate subscription callback does not reopen protocol");

        int[] completed = {0};
        r.link.send(new byte[41], () -> completed[0]++);
        r.link.send(new byte[1], () -> completed[0]++);
        r.actor.advance(100);
        check(r.gatt.writes.size() == 1 && r.gatt.writes.get(0).length == 20, "one platform operation in flight");
        r.link.onCharacteristicWrite(new BluetoothGatt(), r.outbound, 0);
        r.link.onCharacteristicWrite(r.gatt, new BluetoothGattCharacteristic(WRITE, 4), 0);
        r.actor.advance(100);
        check(r.gatt.writes.size() == 1, "foreign completion cannot advance writer");
        r.ack(0); r.actor.advance(29);
        check(r.gatt.writes.size() == 1, "gap measured from acknowledgement");
        r.actor.advance(1); r.ack(0); r.actor.advance(30);
        check(r.gatt.writes.size() == 3 && r.gatt.writes.get(2).length == 1, "20/20/1 fragments");
        r.ack(0); r.actor.advance(29);
        check(completed[0] == 0 && r.gatt.writes.size() == 3, "last fragment also paced");
        r.actor.advance(1); r.ack(0); r.actor.advance(30);
        check(completed[0] == 2 && r.gatt.writes.size() == 4, "two frames flushed in order");
        check((sdk < 33 ? r.gatt.legacyWrites : r.gatt.modernWrites) == 4, "correct Android write overload");

        r.link.send(new byte[10], () -> completed[0]++);
        r.ack(1);
        check(r.gatt.closed && r.failures == 1 && completed[0] == 2, "failed callback closes session without flush");
        r.bytes(9); r.ack(0); r.actor.advance(6000);
        check(r.notifications.size() == 2 && r.failures == 1, "closed session ignores stale events");
        Rig next = new Rig(false, false);
        next.ready();
        // Repeated notifications with the right UUID from another GATT must not consume this mailbox's slots.
        for (int i = 0; i < 12; i++) next.link.onCharacteristicChanged(r.gatt, r.inbound, new byte[]{44});
        next.actor.advance(0); next.bytes(7); next.actor.advance(0);
        check(next.notifications.equals(Collections.singletonList(7)) && next.failures == 0,
                "foreign notifications do not exhaust active session inbox");
        next.gatt.rejectWrite = true;
        next.link.send(new byte[2], () -> { throw new AssertionError("rejected write flushed"); });
        check(next.failures == 1 && next.gatt.closed, "synchronously rejected write fails session");
    }

    private static void setupFailures() {
        for (Rig unavailable : Arrays.asList(new Rig(false, 2, 4), new Rig(false, 16, 2))) {
            unavailable.discover();
            check(!unavailable.gatt.subscribed && unavailable.gatt.descriptorStarts == 0
                    && unavailable.opens == 0 && unavailable.failures == 1,
                    "matching UUIDs still require subscription and write properties");
        }
        Rig bad = new Rig(false, false);
        bad.discover();
        bad.link.onDescriptorWrite(bad.gatt, bad.inbound.cccd, 3);
        bad.actor.advance(6000);
        check(bad.opens == 0 && bad.failures == 1 && bad.gatt.writes.isEmpty(), "failed CCCD aborts handshake");
        Rig timeout = new Rig(false,false);
        timeout.discover(); timeout.actor.advance(5000); timeout.subscribe(); timeout.actor.advance(1000);
        check(timeout.opens == 0 && timeout.failures == 1, "late descriptor cannot recover timed-out session");
        Rig closed = new Rig(false,false);
        closed.discover(); closed.subscribe(); closed.link.close(); closed.actor.advance(5000);
        check(closed.opens == 0 && closed.failures == 0, "active cancellation during settle suppresses open");
        Rig earlyWrite = new Rig(false,false);
        earlyWrite.discover(); earlyWrite.subscribe();
        earlyWrite.link.send(new byte[]{8}, null);
        check(earlyWrite.failures == 1 && earlyWrite.gatt.writes.isEmpty(), "premature business write fails closed");
        Rig full = new Rig(false,false); full.ready();
        for (int i = 0; i < 9; i++) full.bytes(1);
        full.actor.advance(0);
        check(full.failures == 1 && full.notifications.size() <= 8, "real producer overflow has a bounded queue");
    }

    private static void glassSettings() {
        Context c = new Context();
        MemorySettings p = new MemorySettings();
        c.preferences = p;
        check(AppPrefs.uiStyle(c) == StyleChoice.GLASS && !AppPrefs.glassStill(c) && !AppPrefs.glassOpaque(c)
                && !AppPrefs.glassOverexpose(c) && AppPrefs.glassAppearance(c) == AppPrefs.GLASS_AUTO,
                "Ocean is the default theme and Easter Egg stays off by default");
        check(AppPrefs.glassMaterial(c) == AppPrefs.GLASS_MAT_LENS, "default lens");
        AppPrefs.setGlassOverexpose(c, true);
        Context reopened = new Context();
        reopened.preferences = p;
        check(AppPrefs.glassOverexpose(reopened), "Overexposure Easter Egg stays on until manually disabled");
        AppPrefs.setGlassOverexpose(c, false);
        AppPrefs.toggleGlass(c, false);
        check(AppPrefs.uiStyle(reopened) == StyleChoice.MINIMAL, "switching from default Ocean falls back to Minimal");
        for (int material = 0; material < 4; material++) {
            AppPrefs.setGlassMaterial(c, material);
            for (int appearance = 0; appearance < 4; appearance++) {
                AppPrefs.setGlassAppearance(c, appearance);
                check(AppPrefs.glassAppearance(reopened) == appearance
                        && AppPrefs.glassMaterial(reopened) == material
                        && AppPrefs.uiStyle(reopened) == StyleChoice.MINIMAL, "independent Glass preferences");
            }
        }
        p.edit().putString("glass_material", "old").putInt("glass_appearance", 77).apply();
        check(AppPrefs.glassMaterial(c) == AppPrefs.GLASS_MAT_LENS
                && AppPrefs.glassAppearance(c) == AppPrefs.GLASS_AUTO, "safe legacy preferences");
        p.edit().putInt("glass_opaque", 1).putString("glass_still", "true")
                .putString("glass_appearance", "legacy").apply();
        check(!AppPrefs.glassOpaque(c) && !AppPrefs.glassStill(c)
                && AppPrefs.glassAppearance(c) == AppPrefs.GLASS_AUTO, "wrong preference types");
        for (int style : new int[]{3, 4, 5, 6}) {
            AppPrefs.setUiStyle(c, style);
            AppPrefs.setTileStyle(c, StyleChoice.SUPREME);
            AppPrefs.toggleGlass(c, false);
            check(AppPrefs.uiStyle(c) == style, "turning off twice does not reset a legacy theme");
            AppPrefs.toggleGlass(c, true);
            AppPrefs.toggleGlass(c, true);
            check(AppPrefs.uiStyle(c) == StyleChoice.GLASS && AppPrefs.tileStyle(c) == StyleChoice.SUPREME,
                    "independent tile selection survives Glass");
            AppPrefs.setGlassAppearance(c, AppPrefs.GLASS_NIGHT);
            AppPrefs.setGlassOpaque(c, true);
            AppPrefs.setGlassStill(c, true);
            AppPrefs.setTileStyle(c, StyleChoice.FOLLOW);
            Context restart = new Context();
            restart.preferences = p;
            check(AppPrefs.tileStyle(restart) == StyleChoice.GLASS && AppPrefs.glassStill(restart)
                    && AppPrefs.glassOpaque(restart) && AppPrefs.glassAppearance(restart) == AppPrefs.GLASS_NIGHT,
                    "automatic tile and accessibility preferences survive restart");
            AppPrefs.toggleGlass(restart, false);
            check(AppPrefs.uiStyle(c) == style && AppPrefs.tileStyle(c) == style,
                    "disable Glass restores the exact previous theme and follows it");
            AppPrefs.setTileStyle(c, StyleChoice.GLASS);
            check(AppPrefs.tileStyle(c) == StyleChoice.GLASS && AppPrefs.uiStyle(c) == style,
                    "Glass tile alone cannot switch the watch UI");
        }
        p.edit().putInt("ui_before_glass", StyleChoice.GLASS).putInt("ui_style", StyleChoice.GLASS).apply();
        AppPrefs.toggleGlass(c, false);
        check(AppPrefs.uiStyle(c) == StyleChoice.MINIMAL, "broken prior setting cannot trap user in Glass");
        check(!AppPrefs.hasDisclaimer(c) && !AppPrefs.connectionCard(c), "no implicit consent or overlay");
    }

    private static void consent() {
        final String address = "00:00:00:00:00:01";
        Context c = new Context();
        MemorySettings p = new MemorySettings();
        c.preferences = p;
        p.edit().putString("tile_address", address).apply();
        check(!AppPrefs.hasDisclaimer(c) && TileLedger.issue(c) == 0, "fresh installation blocks renders");
        AppPrefs.acceptDisclaimer(c);
        long token = TileLedger.issue(c);
        check(token > 0 && AppPrefs.hasDisclaimer(c), "current-version main acceptance enables issuance");
        String a = TileCommand.id(token,0,address), b = TileCommand.id(token,1,address), d = TileCommand.id(token,2,address);
        TileLedger.Click first = TileLedger.consume(c,a);
        check(first != null && TileLedger.current(c,first) && TileLedger.consume(c,a) == null, "action accepted once");
        TileLedger.Click second = TileLedger.consume(c,b);
        check(second != null && !TileLedger.current(c,first) && TileLedger.current(c,second), "new action supersedes waiting result");
        long undelivered = TileLedger.issue(c);
        c.packages.version++;
        check(!AppPrefs.hasDisclaimer(c) && TileLedger.issue(c) == 0 && !TileLedger.current(c,second), "upgrade invalidates previous consent");
        check(TileLedger.consume(c,d) == null, "locked action is consumed without dispatch");
        AppPrefs.acceptDisclaimer(c);
        Context reopened = new Context(); reopened.packages.version = c.packages.version; reopened.preferences = p;
        check(TileLedger.consume(reopened,d) == null && TileLedger.consume(reopened,TileCommand.id(undelivered,-1,address)) == null,
                "persisted consumption and acceptance floor defeat delivered and undelivered old IDs");
        long fresh = TileLedger.issue(c);
        String freshId = TileCommand.id(fresh,-1,address);
        p.edit().putString("device_address","00:00:00:00:00:02").apply();
        check(TileLedger.consume(c,freshId) == null, "stale target rejected");
        p.edit().remove("device_address").apply();
        check(TileLedger.consume(c,freshId) == null, "discarded target cannot replay after reselect");
        TileLedger.Click valid = TileLedger.consume(c,TileCommand.id(fresh,0,address));
        check(valid != null && TileLedger.current(c, valid), "new version remains operable");
        TileLedger.invalidate(c);
        check(!TileLedger.current(c,valid), "foreground action invalidates delayed tile selection");
        c.packages.version = -1;
        check(!AppPrefs.hasDisclaimer(c) && TileLedger.issue(c) == 0, "version lookup failure blocks");
        c.packages.version = 18; p.rejectDiskWrite = true;
        AppPrefs.acceptDisclaimer(c);
        check(!AppPrefs.hasDisclaimer(c), "failed acceptance commit stays blocked in memory");
        p.rejectDiskWrite = false; AppPrefs.acceptDisclaimer(c); long finalToken = TileLedger.issue(c);
        p.rejectDiskWrite = true;
        check(TileLedger.consume(c,TileCommand.id(finalToken,0,address)) == null, "disk failure cannot dispatch a command");
    }

    private static void api33DualNotificationGuard() {
        int savedSdk = Build.VERSION.SDK_INT;
        try {
            Build.VERSION.SDK_INT = 33;
            Rig openRig = new Rig(false, true);
            openRig.ready();
            openRig.inbound.setValue(new byte[]{11});
            openRig.link.onCharacteristicChanged(openRig.gatt, openRig.inbound);
            openRig.link.onCharacteristicChanged(openRig.gatt, openRig.inbound, new byte[]{22});
            openRig.actor.advance(0);
            check(openRig.notifications.equals(Collections.singletonList(22)) && openRig.failures == 0,
                    "API 33 suppresses 2-arg onCharacteristicChanged and delivers 3-arg notification once");

            openRig.inbound.setValue(new byte[]{33});
            openRig.link.onCharacteristicChanged(openRig.gatt, openRig.inbound, new byte[]{44});
            openRig.link.onCharacteristicChanged(openRig.gatt, openRig.inbound);
            openRig.actor.advance(0);
            check(openRig.notifications.equals(Arrays.asList(22, 44)) && openRig.failures == 0,
                    "API 33 delivers 3-arg notification once regardless of callback order");

            Rig settlingRig = new Rig(false, true);
            settlingRig.discover();
            settlingRig.subscribe();
            settlingRig.inbound.setValue(new byte[]{55});
            settlingRig.link.onCharacteristicChanged(settlingRig.gatt, settlingRig.inbound);
            settlingRig.link.onCharacteristicChanged(settlingRig.gatt, settlingRig.inbound, new byte[]{66});
            settlingRig.actor.advance(250);
            check(settlingRig.opens == 1 && settlingRig.notifications.equals(Collections.singletonList(66))
                    && settlingRig.failures == 0,
                    "API 33 dual callback during settle buffers only one notification");

            Build.VERSION.SDK_INT = 30;
            Rig legacyRig = new Rig(true, false);
            legacyRig.ready();
            legacyRig.inbound.setValue(new byte[]{77});
            legacyRig.link.onCharacteristicChanged(legacyRig.gatt, legacyRig.inbound);
            legacyRig.actor.advance(0);
            check(legacyRig.notifications.equals(Collections.singletonList(77)) && legacyRig.failures == 0,
                    "API < 33 continues delivering 2-arg onCharacteristicChanged");
        } finally {
            Build.VERSION.SDK_INT = savedSdk;
        }
    }

    public static void main(String[] args) {
        platform(30); platform(33); platform(34); api33DualNotificationGuard(); setupFailures(); consent(); glassSettings();
        System.out.println("PASS " + checks + " Android GATT and persisted consent checks");
    }
}
