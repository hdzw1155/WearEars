package com.hdz.wearcontrol;

import android.content.Context;
import android.media.audiofx.Equalizer;
import android.os.Looper;
import java.util.Arrays;

public final class LocalEqualizerPlatformChecks {
    public static void main(String[] args) {
        Context ctx = new Context();
        ctx.preferences = new MemorySettings();
        LocalEqualizer eq = new LocalEqualizer(ctx);
        eq.sync(11, false);
        assert !eq.enabled() && Equalizer.allocations == 0;
        eq.setEnabled(true);
        eq.sync(0, false);
        assert eq.status() == LocalEqualizer.Status.WAITING && Equalizer.allocations == 0;
        int[] notifications = {0};
        Runnable observer = () -> notifications[0]++;
        eq.addListener(observer);
        eq.sync(11, false);
        Equalizer first = Equalizer.latest;
        assert eq.status() == LocalEqualizer.Status.ACTIVE && first.enabled;
        assert Arrays.equals(first.levels, new short[]{0, 0, 0});
        eq.sync(11, false);
        assert Equalizer.allocations == 1 && first.writes == 1;
        eq.setGain(0, 4);
        assert Arrays.equals(first.levels, new short[]{0, -400, -400});
        LocalEqualizer reload = new LocalEqualizer(ctx);
        assert reload.gain(0) == 4 && reload.enabled() && reload.previouslyEnabled();
        eq.sync(12, true);
        assert first.released && !first.enabled && Arrays.equals(first.levels, new short[]{100, 200, 300});
        assert eq.status() == LocalEqualizer.Status.PREVIEW;
        eq.removeListener(observer);
        Looper.getMainLooper().handler().advance(0);
        assert notifications[0] == 0;
        first.controlListener.onControlStatusChange(first, false);
        assert eq.status() == LocalEqualizer.Status.PREVIEW;
        eq.resetCurve();
        assert Arrays.equals(Equalizer.latest.levels, new short[]{0, 0, 0});

        Equalizer.alreadyEnabled = true;
        eq.sync(22, false);
        Equalizer busy = Equalizer.latest;
        assert eq.status() == LocalEqualizer.Status.BUSY && busy.writes == 0;
        eq.sync(0, false);
        assert busy.enabled && busy.released && busy.writes == 0;
        Equalizer.alreadyEnabled = false;
        eq.sync(23, false);
        Equalizer lost = Equalizer.latest;
        lost.control = false;
        lost.controlListener.onControlStatusChange(lost, false);
        assert eq.status() == LocalEqualizer.Status.BUSY;
        eq.setGain(2, -4);
        int writesBeforeRelease = lost.writes;
        eq.sync(-1, false);
        assert lost.released && lost.writes == writesBeforeRelease && lost.enabled;

        Equalizer.fail = true;
        eq.sync(30, false);
        int allocations = Equalizer.allocations;
        eq.sync(30, false);
        assert Equalizer.allocations == allocations && eq.status() == LocalEqualizer.Status.UNAVAILABLE;
        Equalizer.fail = false;
        eq.sync(31, false);
        assert eq.status() == LocalEqualizer.Status.ACTIVE;
        Equalizer.rejectSettings = true;
        eq.setGain(1, 1);
        assert eq.status() == LocalEqualizer.Status.UNAVAILABLE && Equalizer.latest.released;
        eq.setEnabled(false);
        eq.sync(31, false);
        assert eq.status() == LocalEqualizer.Status.OFF;
        System.out.println("PASS EQ session, ownership, playback, persistence and recovery fixtures");
    }
}
