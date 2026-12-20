package com.hdz.wearcontrol;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class SpatialMusicChecks {
    private static int count;

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
        count++;
    }

    public static void main(String[] args) throws IOException {
        for (int rate : new int[]{44100, 48000}) {
            reflectedArrival(rate);
            stereoScene(rate);
            for (int channels : new int[]{1, 2}) waveDecoding(rate, channels);
        }
        malformedFiles();
        System.out.println("PASS " + count + " spatial music checks");
    }

    private static float[][] early(int rate, float azimuth, float yaw) {
        ImageSourceRoom room = new ImageSourceRoom(rate);
        room.reset(azimuth, yaw, 0.0875f, WearEarsBinauralKernel.SCENE_WIDE);
        float[][] ir = new float[2][2048];
        for (int i = 0; i < ir[0].length; i++) {
            room.process(i == 0 ? 1 : 0);
            ir[0][i] = room.left;
            ir[1][i] = room.right;
        }
        return ir;
    }

    private static int firstArrival(float[] ir) {
        for (int i = 0; i < ir.length; i++) if (Math.abs(ir[i]) > 1e-6f) return i;
        throw new AssertionError("Missing first reflection");
    }

    private static void reflectedArrival(int rate) {
        float[][] right = early(rate, 90, 0);
        float[][] left = early(rate, -90, 0);
        // Listener at center, sidewall at 2.4 m, source at 1.4 m. The image is at x=3.4 m.
        int rightEar = firstArrival(right[1]);
        int leftEar = firstArrival(right[0]);
        check(Math.abs(rightEar - (3.4 - 0.0875 - 1.4) * rate / 343.0) < 1,
                "Incorrect near-ear wall reflection in samples");
        check(Math.abs(leftEar - (3.4 + 0.0875 - 1.4) * rate / 343.0) < 1,
                "Incorrect far-ear wall reflection in samples");
        check(Arrays.equals(right[0], left[1]) && Arrays.equals(right[1], left[0]),
                "Mirrored positions should swap both ears");
        float[][] turned = early(rate, -90, 90); // source still in front of the room
        float[][] facing = early(rate, 0, 0);
        check(firstArrival(turned[0]) < firstArrival(facing[0])
                        && firstArrival(turned[1]) > firstArrival(facing[1]),
                "Turned head must change the propagation path from the fixed front wall");
    }

    private static void stereoScene(int rate) {
        int n = rate / 12;
        float[] in = new float[n], inv = new float[n], left = new float[n], right = new float[n];
        WearEarsBinauralKernel k = new WearEarsBinauralKernel(rate);
        for (int i = 0; i < n; i++) in[i] = (float) Math.sin(2 * Math.PI * 6000 * i / rate) * .25f;
        k.setAzimuthDeg(90);
        k.reset();
        k.processStereo(in, in, left, right, n);
        double l = 0, r = 0;
        for (int i = 256; i < n; i++) {
            l += left[i] * left[i];
            r += right[i] * right[i];
        }
        check(r > 1.6 * l, "Both stereo speakers must move right with their center");
        Arrays.fill(in, 0);
        in[0] = 0.5f;
        inv[0] = -0.5f;
        k.setAzimuthDeg(0);
        k.reset();
        k.processStereo(in, inv, left, right, n);
        double reflectedEnergy = 0;
        for (int i = rate / 200; i < rate / 50; i++) {
            reflectedEnergy += left[i] * left[i] + right[i] * right[i];
        }
        check(reflectedEnergy > 1e-7, "Anti-phase stereo must retain distinct early reflections");

        Arrays.fill(in, 16f);
        k.setOutputGainCeiling(0.25f);
        k.processStereo(in, in, left, right, n);
        for (int i = 0; i < n; i++) {
            if (Math.abs(left[i]) > 0.25f || Math.abs(right[i]) > 0.25f
                    || !Float.isFinite(left[i]) || !Float.isFinite(right[i]))
                throw new AssertionError("Ceiling exceeded after an immediate volume-guard cut");
        }
        check(Math.abs(left[n - 1]) > .2f, "Overdrive fixture must engage the limiter");
    }

    private static byte[] wav(int rate, int channels) {
        int frames = 257, bytes = frames * 2 * channels;
        ByteBuffer b = ByteBuffer.allocate(54 + bytes).order(ByteOrder.LITTLE_ENDIAN);
        b.put(ascii("RIFF")).putInt(b.capacity() - 8).put(ascii("WAVE"));
        b.put(ascii("JUNK")).putInt(1).put((byte) 42).put((byte) 0);
        b.put(ascii("fmt ")).putInt(16).putShort((short) 1).putShort((short) channels);
        b.putInt(rate).putInt(rate * 2 * channels).putShort((short) (2 * channels)).putShort((short) 16);
        b.put(ascii("data")).putInt(bytes);
        for (int i = 0; i < frames; i++) {
            b.putShort((short) (i == 0 ? -32768 : 8192));
            if (channels == 2) b.putShort((short) 16384);
        }
        return b.array();
    }

    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.US_ASCII); }

    private static void waveDecoding(int rate, int channels) throws IOException {
        PcmWaveSource source = new PcmWaveSource(new ByteArrayInputStream(wav(rate, channels)));
        float[] left = new float[256], right = new float[256];
        check(source.channels == channels && source.sampleRate == rate, "Native PCM format");
        check(source.read(left, right) == 256 && source.framesLeft() == 1, "Short final block");
        check(left[0] == -1f && left[255] == .25f, "Signed little-endian PCM");
        if (channels == 2) check(right[255] == .5f, "Stereo channel order");
        check(source.read(left, right) == 1 && source.read(left, right) == 0, "Exact EOF boundary");
    }

    private static void malformedFiles() {
        byte[] valid = wav(44100, 2);
        for (int i : new int[]{0, 4, 8, 16, 30, 32, 34, 38, 42, 44, 50}) {
            byte[] damaged = valid.clone();
            damaged[i] = (byte) (i == 4 ? 0 : 0xff);
            if (i == 16) damaged[19] = (byte) 0x80;
            reject(damaged, "Corrupt WAVE field at " + i);
        }
        reject(Arrays.copyOf(valid, valid.length - 1), "Truncated final PCM frame");
        reject(Arrays.copyOf(valid, 13), "Truncated chunk header");
    }

    private static void reject(byte[] bytes, String message) {
        try {
            PcmWaveSource source = new PcmWaveSource(new ByteArrayInputStream(bytes));
            float[] left = new float[256], right = new float[256];
            while (source.read(left, right) > 0) { }
            throw new AssertionError(message);
        } catch (IOException expected) {
            count++;
        }
    }
}
