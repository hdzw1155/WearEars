package com.hdz.wearcontrol;

import android.os.Handler;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class LifecycleChecks {
    private static int checks;
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }

    public static void main(String[] args) throws InterruptedException {
        Handler clock = new Handler();
        long base = 10_000_000L, ttl = PeerBatteryPacket.MAX_AGE_MS;
        MemorySettings prefs = new MemorySettings();
        List<String> events = new ArrayList<>();
        WatchPhoneBattery pill = new WatchPhoneBattery(prefs, clock, () -> base + clock.now(),
                (level, charge) -> events.add(level + (charge ? "+" : "")));
        pill.active(true);
        pill.active(true);
        check(prefs.observerCount() == 1 && events.isEmpty() && clock.pendingCount() == 0, "unknown, no polling");
        prefs.edit().putInt("form", PeerBatteryPacket.WATCH).putLong("time", base).putInt("level", 82).apply();
        check(events.isEmpty(), "reject watch packets");
        prefs.edit().putInt("form", PeerBatteryPacket.PHONE).putBoolean("charging", true).apply();
        check(events.equals(List.of("82+")) && clock.pendingIn(ttl) == 1, "one visible charging pill");
        clock.advance(100);
        prefs.edit().putLong("time", base + 100).apply();
        pill.refresh();
        check(events.size() == 1 && clock.pendingCount() == 1 && clock.pendingIn(ttl) == 1, "renew without redraw");
        prefs.edit().putBoolean("charging", false).apply();
        check(events.get(1).equals("82") && clock.pendingCount() == 1, "update charging alone");
        clock.advance(ttl - 1);
        check(events.size() == 2 && clock.pendingIn(1) == 1, "ignore superseded expiry");
        clock.advance(1);
        check(events.get(2).equals("-1") && clock.pendingCount() == 0, "exact expiry hides");
        long now = base + clock.now();
        prefs.edit().putLong("time", now + 1).apply();
        check(clock.pendingCount() == 0 && events.size() == 3, "future timestamp");
        prefs.edit().putLong("time", now).putInt("level", 101).apply();
        check(clock.pendingCount() == 0 && events.size() == 3, "reject invalid percentage");
        prefs.edit().putInt("level", 0).apply();
        check(events.get(3).equals("0"), "zero is real");
        prefs.edit().remove("level").apply();
        check(events.get(4).equals("-1") && clock.pendingCount() == 0, "unknown clears immediately");
        prefs.edit().putInt("level", 100).apply();
        check(events.get(5).equals("100") && clock.pendingCount() == 1, "full battery");
        pill.active(false);
        pill.active(false);
        check(clock.pendingCount() == 0 && prefs.observerCount() == 0, "pause or detach releases both");
        prefs.edit().putInt("level", 34).apply();
        pill.onSharedPreferenceChanged(prefs, "level");
        clock.advance(ttl);
        check(events.size() == 6 && clock.pendingCount() == 0, "late notification after pause");
        pill.active(true);
        check(events.get(6).equals("-1") && clock.pendingCount() == 0, "resume drops expired sample");
        prefs.edit().putLong("time", base + clock.now() - ttl + 20).apply();
        check(events.get(7).equals("34") && clock.pendingIn(20) == 1, "remaining TTL on delivery");
        pill.active(false);

        AtomicInteger finishes = new AtomicInteger();
        WidgetBroadcast.run(finishes::incrementAndGet, done -> { done.run(); done.run(); });
        check(finishes.get() == 1, "idempotent completion");
        WidgetBroadcast.run(finishes::incrementAndGet, done -> { throw new SecurityException("revoked"); });
        check(finishes.get() == 2, "permission loss");
        WidgetBroadcast.run(finishes::incrementAndGet, done -> { done.run(); throw new IllegalStateException("off"); });
        check(finishes.get() == 3, "exception after completion");
        CountDownLatch deadline = new CountDownLatch(1);
        AtomicReference<Runnable> late = new AtomicReference<>();
        WidgetBroadcast.run(() -> { finishes.incrementAndGet(); deadline.countDown(); }, late::set, 20L);
        check(deadline.await(2, TimeUnit.SECONDS), "deadline independent of blocked launcher work");
        late.get().run();
        check(finishes.get() == 4, "late paint cannot finish twice");
        WidgetBroadcast.run(finishes::incrementAndGet, late::set);
        Thread worker = new Thread(late.get());
        worker.start();
        late.get().run();
        worker.join();
        check(finishes.get() == 5, "racing completions");
        System.out.println("PASS " + checks + " phone pill and widget broadcast lifecycle checks");
    }
}
