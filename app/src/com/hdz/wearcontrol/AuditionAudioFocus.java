package com.hdz.wearcontrol;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/** Main-thread ownership of transient media focus and the headphone-unplug broadcast. */
final class AuditionAudioFocus {
    private final Context app;
    private final AudioManager audio;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AudioFocusRequest request;
    private BroadcastReceiver receiver;

    AuditionAudioFocus(Context context) {
        app = context.getApplicationContext();
        audio = app.getSystemService(AudioManager.class);
    }

    boolean acquire(AudioAttributes attributes, Runnable lost) {
        release();
        if (audio == null) return false;
        BroadcastReceiver candidate = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (receiver == this && AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) lost.run();
            }
        };
        AudioFocusRequest focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(change -> {
                    if (change < 0 && receiver == candidate) lost.run();
                }, main).build();
        try {
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false;
            request = focus;
            IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(candidate, filter, Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(candidate, filter);
            receiver = candidate;
            return true;
        } catch (RuntimeException unavailable) {
            release();
            return false;
        }
    }

    void release() {
        if (receiver != null) {
            app.unregisterReceiver(receiver);
            receiver = null;
        }
        if (request != null) {
            audio.abandonAudioFocusRequest(request);
            request = null;
        }
    }
}
