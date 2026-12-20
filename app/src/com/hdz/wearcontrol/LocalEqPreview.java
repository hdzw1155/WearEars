package com.hdz.wearcontrol;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** User-selected audio. Only a foreground editor owns playback and audio focus. */
final class LocalEqPreview {
    private final Context app;
    private final WearEarsSpatialEffect host;
    private final Runnable changed;
    private final Runnable failed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final AuditionAudioFocus focus;
    private final AudioAttributes attributes = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    private CancellationSignal pending;
    private MediaPlayer player;

    LocalEqPreview(Context context, WearEarsSpatialEffect host, Runnable changed, Runnable failed) {
        this.app = context.getApplicationContext();
        this.host = host;
        this.changed = changed;
        this.failed = failed;
        this.focus = new AuditionAudioFocus(app);
    }

    boolean active() { return pending != null || player != null; }

    void start(Uri document) {
        stop();
        final CancellationSignal request = new CancellationSignal();
        pending = request;
        changed.run();
        io.execute(() -> {
            MediaPlayer opened = null;
            try (AssetFileDescriptor source = app.getContentResolver().openAssetFileDescriptor(document, "r", request)) {
                if (source == null) throw new IOException("No audio data");
                opened = new MediaPlayer();
                opened.setAudioAttributes(attributes);
                opened.setDataSource(source);
                opened.prepare();
            } catch (IOException | RuntimeException error) {
                if (opened != null) opened.release();
                opened = null;
            }
            final MediaPlayer ready = opened;
            main.post(() -> prepared(request, ready));
        });
    }

    private void prepared(CancellationSignal request, MediaPlayer ready) {
        if (pending != request) {
            if (ready != null) ready.release();
            return;
        }
        pending = null;
        player = ready;
        try {
            if (player == null) throw new IllegalStateException("No player");
            if (!focus.acquire(attributes, () -> { if (player == ready) stop(); })) {
                throw new IllegalStateException("Audio focus unavailable");
            }
            player.setOnCompletionListener(done -> { if (player == done) stop(); });
            player.setOnErrorListener((source, what, extra) -> {
                if (player == source) { stop(); failed.run(); }
                return true;
            });
            player.setVolume(0.25f, 0.25f);
            host.setEqPreviewSession(player.getAudioSessionId());
            player.start();
        } catch (RuntimeException error) {
            stop();
            failed.run();
        }
        changed.run();
    }

    void stop() {
        if (pending != null) {
            pending.cancel();
            pending = null;
        }
        if (player != null) {
            MediaPlayer old = player;
            player = null;
            host.setEqPreviewSession(0);
            old.release();
        }
        focus.release();
        changed.run();
    }

    void close() {
        stop();
        io.shutdownNow();
    }
}
