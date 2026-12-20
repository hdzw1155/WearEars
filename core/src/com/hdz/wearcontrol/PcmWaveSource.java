package com.hdz.wearcontrol;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;

/** Streaming RIFF/WAVE reader for the lab's mono/stereo 16-bit integer PCM inputs. */
final class PcmWaveSource {
    private final DataInputStream input;
    private final byte[] header = new byte[16];
    private final byte[] block = new byte[WearEarsBinauralKernel.BLOCK_SIZE * 4];
    private long remaining;
    int channels, sampleRate;

    PcmWaveSource(InputStream stream) throws IOException {
        input = new DataInputStream(stream);
        input.readFully(header, 0, 12);
        if (!tag(0, "RIFF") || !tag(8, "WAVE")) throw new IOException("Expected RIFF WAVE");
        long left = u32(4) - 4;
        while (left >= 8) {
            checkInterrupted();
            input.readFully(header, 0, 8);
            long length = u32(4);
            long padded = length + (length & 1);
            left -= 8;
            if (padded > left) throw new IOException("Chunk exceeds RIFF length");
            if (tag(0, "fmt ")) {
                if (channels != 0 || length < 16) throw new IOException("Invalid format chunk");
                input.readFully(header, 0, 16);
                channels = u16(2);
                long rate = u32(4);
                if (u16(0) != 1 || (channels != 1 && channels != 2) || u16(14) != 16
                        || (rate != 44100 && rate != 48000) || u16(12) != 2 * channels
                        || u32(8) != rate * 2 * channels) throw new IOException("Unsupported PCM format");
                sampleRate = (int) rate;
                skip(padded - 16);
            } else if (tag(0, "data")) {
                if (channels == 0 || length == 0 || length % (2 * channels) != 0)
                    throw new IOException("Invalid audio data chunk");
                remaining = length;
                return;
            } else {
                skip(padded);
            }
            left -= padded;
        }
        throw new IOException("Missing audio data");
    }

    int read(float[] left, float[] right) throws IOException {
        checkInterrupted();
        int frames = (int) Math.min(remaining / (2 * channels),
                Math.min(WearEarsBinauralKernel.BLOCK_SIZE, Math.min(left.length, right.length)));
        int count = frames * 2 * channels;
        input.readFully(block, 0, count);
        remaining -= count;
        for (int i = 0, p = 0; i < frames; i++) {
            left[i] = sample(p);
            p += 2;
            if (channels == 2) {
                right[i] = sample(p);
                p += 2;
            }
        }
        return frames;
    }

    long framesLeft() {
        return remaining / (2 * channels);
    }

    private float sample(int p) {
        return (short) ((block[p] & 255) | (block[p + 1] << 8)) / 32768f;
    }

    private boolean tag(int p, String name) {
        for (int i = 0; i < 4; i++) if (header[p + i] != name.charAt(i)) return false;
        return true;
    }

    private int u16(int p) {
        return (header[p] & 255) | ((header[p + 1] & 255) << 8);
    }

    private long u32(int p) {
        return u16(p) | ((long) u16(p + 2) << 16);
    }

    private void skip(long size) throws IOException {
        while (size > 0) {
            checkInterrupted();
            long skipped = input.skip(size);
            if (skipped == 0) {
                if (input.read() == -1) throw new EOFException("Truncated WAVE header");
                skipped = 1;
            }
            size -= skipped;
        }
    }

    private static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }
}
