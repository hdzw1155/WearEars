package com.hdz.wearcontrol;

import android.util.Log;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Bound goAsync independently of the UI handler, the Bluetooth callbacks and the serial paint queue. */
final class WidgetBroadcast {
    private static final ScheduledThreadPoolExecutor deadlines = new ScheduledThreadPoolExecutor(1, work -> {
        Thread thread = new Thread(work, "WidgetDeadline");
        thread.setDaemon(true);
        return thread;
    });
    static {
        deadlines.setRemoveOnCancelPolicy(true);
        deadlines.setKeepAliveTime(12, TimeUnit.SECONDS);
        deadlines.allowCoreThreadTimeOut(true);
    }

    private WidgetBroadcast() {}

    static void run(Runnable finish, Consumer<Runnable> work) {
        run(finish, work, 8300L);
    }

    static void run(Runnable finish, Consumer<Runnable> work, long timeoutMs) {
        AtomicReference<Runnable> pending = new AtomicReference<>(finish);
        Runnable complete = () -> {
            Runnable result = pending.getAndSet(null);
            if (result != null) result.run();
        };
        Runnable done = complete;
        try {
            var deadline = finish == null ? null : deadlines.schedule(complete, timeoutMs, TimeUnit.MILLISECONDS);
            done = () -> {
                if (deadline != null) deadline.cancel(false);
                complete.run();
            };
            work.accept(done);
        } catch (RuntimeException failure) {
            Log.w("PhoneWidget", "Widget dispatch failed", failure);
            done.run();
        }
    }
}
