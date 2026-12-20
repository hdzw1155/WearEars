package com.hdz.wearcontrol;

import java.util.Arrays;

/** Four first-order wall images for one point source in a horizontal rectangular room. */
final class ImageSourceRoom {
    private static final double SOURCE_DISTANCE_M = 1.4;
    private static final double SOUND_SPEED = 343.0;
    private static final int MASK = 2047; // longest path difference < 11 m at 48 kHz
    private final float[] history = new float[MASK + 1];
    private final Tap[] taps = new Tap[8]; // left, right for each image
    private final int sampleRate;
    private int writeIndex;
    private float previousAzimuth = Float.NaN, previousYaw, previousRadius;
    private int previousScene;
    private float blend, blendStep;
    float left, right;

    ImageSourceRoom(int sampleRate) {
        this.sampleRate = sampleRate;
        for (int i = 0; i < taps.length; i++) taps[i] = new Tap();
    }

    void reset(float azimuth, float yaw, float radius, int scene) {
        Arrays.fill(history, 0);
        previousAzimuth = Float.NaN;
        prepare(azimuth, yaw, radius, scene, 0);
        left = right = 0;
    }

    void prepare(float azimuth, float yaw, float radius, int scene, float inverseFrames) {
        if (previousAzimuth == azimuth && previousYaw == yaw
                && previousRadius == radius && previousScene == scene) {
            blend = 1;
            return;
        }
        previousAzimuth = azimuth;
        previousYaw = yaw;
        previousRadius = radius;
        previousScene = scene;

        // azimuth is head-relative. Wall positions remain fixed while the listener turns.
        double sourceAngle = Math.toRadians(azimuth + yaw);
        double sourceX = SOURCE_DISTANCE_M * Math.sin(sourceAngle);
        double sourceZ = SOURCE_DISTANCE_M * Math.cos(sourceAngle);
        double yawRad = Math.toRadians(yaw);
        double earX = radius * Math.cos(yawRad);
        double earZ = -radius * Math.sin(yawRad);
        double scale = scene == WearEarsBinauralKernel.SCENE_CONCERT ? 1.45
                : scene == WearEarsBinauralKernel.SCENE_STUDIO ? 0.85 : 1.0;
        setImage(0, -4.8 * scale - sourceX, sourceZ, earX, earZ, 0.78);
        setImage(1,  4.8 * scale - sourceX, sourceZ, earX, earZ, 0.78);
        setImage(2, sourceX,  5.8 * scale - sourceZ, earX, earZ, 0.70);
        setImage(3, sourceX, -7.2 * scale - sourceZ, earX, earZ, 0.64);
        // Crossfade delay taps without sweeping a read head through unrelated audio.
        blendStep = inverseFrames;
        blend = inverseFrames == 0 ? 1 : 0;
    }

    private void setImage(int wall, double x, double z, double earX, double earZ, double reflection) {
        setEar(taps[wall * 2], Math.hypot(x + earX, z + earZ), reflection);
        setEar(taps[wall * 2 + 1], Math.hypot(x - earX, z - earZ), reflection);
    }

    private void setEar(Tap tap, double distance, double reflection) {
        // The dry renderer already places the direct arrival at the start of the signal.
        float delay = (float) ((distance - SOURCE_DISTANCE_M) * sampleRate / SOUND_SPEED);
        tap.set(delay, (float) (reflection * SOURCE_DISTANCE_M / distance));
    }

    void process(float input) {
        history[writeIndex] = input;
        float l = 0, r = 0;
        for (int i = 0; i < taps.length; i += 2) {
            l += taps[i].read(history, writeIndex, blend);
            r += taps[i + 1].read(history, writeIndex, blend);
        }
        left = l;
        right = r;
        writeIndex = (writeIndex + 1) & MASK;
        blend = Math.min(1, blend + blendStep);
    }

    private static final class Tap {
        private int lag, oldLag;
        private float first, second, oldFirst, oldSecond;

        void set(float delay, float gain) {
            oldLag = lag;
            oldFirst = first;
            oldSecond = second;
            lag = (int) delay;
            second = (delay - lag) * gain;
            first = gain - second;
        }

        float read(float[] data, int index, float blend) {
            float target = data[(index - lag) & MASK] * first + data[(index - lag - 1) & MASK] * second;
            if (blend >= 1) return target;
            float old = data[(index - oldLag) & MASK] * oldFirst + data[(index - oldLag - 1) & MASK] * oldSecond;
            return old + blend * (target - old);
        }
    }
}
