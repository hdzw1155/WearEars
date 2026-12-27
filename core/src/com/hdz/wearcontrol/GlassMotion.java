package com.hdz.wearcontrol;

/** Display-independent timing and pointer maths shared with the offline checks. */
final class GlassMotion {
    private GlassMotion() {}

    // The table is only initialized on screens that animate. The extra sample closes the seam.
    private static final class Sine {
        static final int COUNT = 1024;
        static final double SCALE = COUNT / (2 * Math.PI);
        static final float[] VALUES = new float[COUNT + 1];
        static {
            for (int i=0; i<COUNT; i++) VALUES[i] = (float)Math.sin(i / SCALE);
        }
    }

    static double sin(double radians) {
        // Extreme inputs need full library argument reduction. UI phases stay in the fast path.
        if (!(Math.abs(radians) < 1e7)) return Math.sin(radians);
        double position = radians * Sine.SCALE;
        int index = (int)position;
        if (position < index) index--;
        double fraction = position - index;
        int i = index & (Sine.COUNT - 1);
        float a = Sine.VALUES[i];
        return a + (Sine.VALUES[i+1] - a) * fraction;
    }

    static int spriteSize(float density, boolean watch) {
        float diameter = 2f * density * (watch ? 2.2f : 3.5f) * (1f + 10 * .39f);
        return diameter * 1.25f <= 64f ? 64 : 128;
    }

    /** Carry fractional milliseconds between vsyncs instead of rounding each interval up.
     *  Defaults to 30 Hz (watch / power-saving); phones opt into adaptive 60 Hz that
     *  smoothly steps down to 30 Hz under sustained heavy UI work and recovers once calm.
     */
    static final class Cadence {
        private final int maxHz;
        private final boolean adaptive;
        private int targetHz;
        private long origin = -1, last;
        private int frames;
        private int slowStreak, fastStreak;

        Cadence() { this(30, false); }

        Cadence(int maxHz, boolean adaptive) {
            this.maxHz = maxHz >= 60 ? 60 : 30;
            this.adaptive = adaptive && this.maxHz > 30;
            this.targetHz = this.maxHz;
        }

        int fps() { return targetHz; }

        void reset() {
            origin = -1;
            slowStreak = fastStreak = 0;
        }

        void recordFrameWork(long workMs) {
            if (!adaptive) return;
            if (targetHz > 30) {
                if (workMs >= 14L) {
                    fastStreak = 0;
                    if (++slowStreak >= 4) switchHz(30);
                } else {
                    slowStreak = 0;
                }
            } else {
                if (workMs <= 7L) {
                    slowStreak = 0;
                    if (++fastStreak >= 12) switchHz(maxHz);
                } else {
                    fastStreak = 0;
                }
            }
        }

        private void switchHz(int nextHz) {
            targetHz = nextHz;
            slowStreak = fastStreak = 0;
            if (origin >= 0) {
                origin = last;
                frames = 0;
            }
        }

        int advance(long now) { return advance(now, false); }

        int advance(long now, boolean scrollBusy) {
            if (origin < 0 || now < last) {
                origin = last = now;
                frames = 0;
                return 0;
            }
            // One millisecond of tolerance handles 16.667 ms / 33.333 ms vsync rounding.
            int due = (int)(((now - origin + 1) * targetHz) / 1000);
            // Both rates use the same clock. Switching rate never resets the phase.
            if (due - frames < (scrollBusy ? 2 : 1)) return 0;
            frames = due;
            int dt = (int)Math.min(100, now - last);
            last = now;
            return dt;
        }
    }

    /** Opaque RGB, two rounds of horizontal then vertical clamped-edge filtering.
     * Each channel sum is in [0, 255 * (2r + 1)]. Keep the original truncation after
     * every pass, including at the first and last pixels. Allocate once per backdrop.
     */
    static final class BoxBlur {
        private final int radius;
        private final char[] quotient;

        BoxBlur(int radius) {
            if (radius < 0 || radius > 4) throw new IllegalArgumentException("Glass blur radius");
            this.radius = radius;
            int divisor = radius * 2 + 1;
            quotient = new char[255 * divisor + 1];
            for (int i = 0; i < quotient.length; i++) quotient[i] = (char) (i / divisor);
        }

        int average(int sum) { return quotient[sum]; }

        void apply(int[] px, int[] tmp, int w, int h) {
            int r = radius;
            if (r == 0 || w < 4 || h < 4) return;
            char[] lut = quotient;
            for (int pass = 0; pass < 2; pass++) {
                // Horizontal pass
                for (int y = 0; y < h; y++) {
                    int row = y * w;
                    int sr = 0, sg = 0, sb = 0;
                    for (int i = -r; i <= r; i++) {
                        int c = px[row + Math.max(0, Math.min(w - 1, i))];
                        sr += (c >> 16) & 0xFF;
                        sg += (c >> 8) & 0xFF;
                        sb += c & 0xFF;
                    }
                    for (int x = 0; x < w; x++) {
                        tmp[row + x] = 0xFF000000 | (lut[sr] << 16) | (lut[sg] << 8) | lut[sb];
                        int add = px[row + Math.min(w - 1, x + r + 1)];
                        int rem = px[row + Math.max(0, x - r)];
                        sr += ((add >> 16) & 0xFF) - ((rem >> 16) & 0xFF);
                        sg += ((add >> 8) & 0xFF) - ((rem >> 8) & 0xFF);
                        sb += (add & 0xFF) - (rem & 0xFF);
                    }
                }
                // Vertical pass
                for (int x = 0; x < w; x++) {
                    int sr = 0, sg = 0, sb = 0;
                    for (int i = -r; i <= r; i++) {
                        int c = tmp[Math.max(0, Math.min(h - 1, i)) * w + x];
                        sr += (c >> 16) & 0xFF;
                        sg += (c >> 8) & 0xFF;
                        sb += c & 0xFF;
                    }
                    for (int y = 0; y < h; y++) {
                        px[y * w + x] = 0xFF000000 | (lut[sr] << 16) | (lut[sg] << 8) | lut[sb];
                        int add = tmp[Math.min(h - 1, y + r + 1) * w + x];
                        int rem = tmp[Math.max(0, y - r) * w + x];
                        sr += ((add >> 16) & 0xFF) - ((rem >> 16) & 0xFF);
                        sg += ((add >> 8) & 0xFF) - ((rem >> 8) & 0xFF);
                        sb += (add & 0xFF) - (rem & 0xFF);
                    }
                }
            }
        }
    }

    static int blurRadius(boolean lens, boolean watch) {
        return lens ? (watch ? 3 : 4) : 1;
    }

    /** Half-open intervals. Subtract in double precision before testing extreme scroll offsets. */
    static boolean inViewport(double start, double size, double scroll, double viewport, double margin) {
        if (!(size > 0 && viewport > 0)) return false;
        double relative = start - scroll;
        double pad = Math.max(0, margin);
        return relative < viewport + pad && relative + size > -pad;
    }

    /** The first frame and input changes are immediate. Only ambient refraction alternates. */
    static final class RefractionCadence {
        static final long AMBIENT_BLUR_MS = 66L;
        private boolean skipped;
        private boolean changed = true;
        private long lastBlurAt = -1000L;

        void synced() { skipped = false; }

        void changeScene() {
            changed = true;
            lastBlurAt = -1000L;
            synced();
        }

        void scroll(boolean dive) {
            if (dive) changed = true;
            synced();
        }

        boolean consumeScene() {
            boolean result = changed;
            changed = false;
            return result;
        }

        boolean advance(boolean scrolling) {
            changed = true;
            if (scrolling || skipped) {
                synced();
                return true;
            }
            skipped = true;
            return false;
        }

        /** Time-gated ambient blur cadence (<=15 Hz) that stays silent during active scroll
         *  so 60/120 Hz flings never stall on CPU BoxBlur. */
        boolean advanceAmbient(long now, boolean scrolling) {
            if (scrolling) {
                changed = true;
                return false;
            }
            if (now < lastBlurAt || now - lastBlurAt >= AMBIENT_BLUR_MS) {
                lastBlurAt = now;
                changed = true;
                synced();
                return true;
            }
            return false;
        }
    }

    static float diveDepth(float height, int contentHeight, int scrollY) {
        if (height <= 0f) return 0f;
        float maxScroll = Math.max(1f, (contentHeight > height + 4f ? contentHeight : height * 1.6f) - height);
        float y = Math.max(0f, Math.min(maxScroll, scrollY));
        return Math.max(0f, Math.min(1f, y / maxScroll));
    }

    static int surfaceBudget(boolean watch, long heapBytes) {
        return (int)Math.max(0, Math.min(watch ? 1024*1024 : 8*1024*1024, heapBytes / (watch ? 64 : 32)));
    }

    // All texture layers and the shadow overhang count toward the pixel and byte limits.
    static int surfaceBytes(int w, int h, int budget) {
        if (w <= 0 || h <= 0 || w > 4095 || h > 4095) return 0;
        int pixels = w * h;
        return pixels <= 512*1024 && pixels <= budget/4 ? pixels*4 : 0;
    }

    // Quantized density (10b) | dive (1b) | material (2b) | kind (4b: 1..10) | style (2b) | w (12b) | h (12b).
    // Only the four glass styles and card kinds 1..10 (excluding BAR=8) can enter this cache.
    static long surfaceKey(int w, int h, int style, int kind, int material, boolean dive, float d) {
        if (w <= 0 || w > 4095 || h <= 0 || h > 4095 || !StyleChoice.glass(style)
                || kind < 1 || kind > 10 || kind == 8 || material < 0 || material > 3) return 0;
        long dq = Math.max(0L, Math.min(1023L, Math.round(d * 100f)));
        return (dq << 33) | (dive ? 1L << 32 : 0L)
                | ((long)material << 30) | ((long)kind << 26) | ((long)(style - StyleChoice.GLASS) << 24)
                | ((long)w << 12) | h;
    }

    /** Small, main-thread-only LRU. No boxed keys, map nodes or reference to the owning View. */
    static final class SurfaceCache<T> {
        private static final int LIMIT = 32;
        private final long[] keys = new long[LIMIT];
        private final int[] sizes = new int[LIMIT];
        private final Object[] images = new Object[LIMIT];
        private int count, bytes, budget;

        SurfaceCache(int budget) { resize(budget); }

        int bytes() { return bytes; }
        int budget() { return budget; }

        void resize(int limit) {
            budget = Math.max(0,limit);
            reserve(0);
        }

        void clear() {
            while (count > 0) discardLast();
        }

        private void discardLast() {
            bytes -= sizes[--count];
            images[count] = null;
        }

        // Release references before allocating a replacement. HWUI may still own old pixels.
        boolean reserve(int size) {
            if (size < 0 || size > budget) return false;
            while (bytes > budget-size) discardLast();
            return true;
        }

        @SuppressWarnings("unchecked")
        T get(long key) {
            for (int i=0; i<count; i++) {
                if (keys[i] != key) continue;
                T image = (T)images[i];
                if (i > 0) promote(i,key,image,sizes[i]);
                return image;
            }
            return null;
        }

        void put(long key, T image, int size) {
            if (key == 0 || image == null || size <= 0 || size > budget) return;
            if (get(key) != null) {
                bytes += size - sizes[0];
                sizes[0] = size;
                images[0] = image;
                reserve(0);
                return;
            }
            reserve(size);
            if (count == LIMIT) discardLast();
            promote(count++,key,image,size);
            bytes += size;
        }

        private void promote(int index, long key, T image, int size) {
            if (index > 0) {
                System.arraycopy(keys,0,keys,1,index);
                System.arraycopy(sizes,0,sizes,1,index);
                System.arraycopy(images,0,images,1,index);
            }
            keys[0] = key;
            sizes[0] = size;
            images[0] = image;
        }
    }

    /** Precomputed label-independent numeric geometry. All measurements use the bold font. */
    static final class NumberLayout {
        int from, to;
        boolean prefix;
        float size, digitsX, unitX, unitSize;

        void parse(String text) {
            prefix = text.charAt(0) == '%';
            from = prefix ? 1 : 0;
            to = text.length() - (text.endsWith("%") ? 1 : 0);
        }

        void position(float x, float limit, float align, float font, float digits, float unit, float d) {
            float width = digits+unit;
            float scale = width > 0 ? Math.max(0,Math.min(1,limit/width)) : 1;
            float start = x - align*width*scale;
            size = font*scale;
            digitsX = start+(prefix ? unit*scale : 0);
            unitSize = unit > 0 ? size*.55f : 0;
            unitX = prefix ? start : start+(digits+d)*scale;
        }
    }

    static float steps(long elapsedMs) {
        return Math.max(4L, Math.min(40L, elapsedMs)) * .06f;
    }

    static float approach(float fraction, float steps) {
        return (float)(1 - Math.pow(1 - fraction, steps));
    }

    static float decay(float factor, float steps) {
        return (float)Math.pow(factor, steps);
    }

    /** Integrate the decaying velocity, measured in pixels per 60 Hz frame. */
    static float travel(float velocity, float factor, float remaining) {
        return velocity * (1 - remaining) / (1 - factor);
    }

    static float pointer(float fraction, int max) {
        return Math.max(0f, Math.min(max, fraction * max));
    }

    static float shown(float pointer, int acceptedLevel, boolean unlocked) {
        return unlocked ? pointer : Math.min(pointer, acceptedLevel);
    }
}
