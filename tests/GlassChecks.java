package com.hdz.wearcontrol;

public final class GlassChecks {
    private static int checks;

    private static void check(boolean result) {
        if (!result) throw new AssertionError("Glass check " + (checks + 1));
        checks++;
    }

    private static void timing() {
        check(Math.abs(GlassMotion.steps(-1)-.24f) < .00001f);
        check(Math.abs(GlassMotion.steps(1000)-2.4f) < .00001f);
        for (int hz : new int[]{60,90,120}) {
            GlassMotion.Cadence cadence = new GlassMotion.Cadence();
            int rendered = 0, lastVsync = 0;
            long previous = 0;
            float displacement = 0, velocity = 12, chase = 0, spring = 1;
            check(cadence.advance(0) == 0);
            boolean even = true;
            for (int i=1; i<=hz*3; i++) {
                long ms = Math.round(i*1000.0/hz);
                int delta = cadence.advance(ms);
                if (delta != 0) {
                    even &= i-lastVsync == hz/30 && delta >= 33 && delta <= 34;
                    lastVsync = i;
                    rendered++;
                }
                if (ms <= 200) {
                    float steps = GlassMotion.steps(ms-previous);
                    float decay = GlassMotion.decay(.90f,steps);
                    displacement += GlassMotion.travel(velocity,.90f,decay);
                    velocity *= decay;
                    chase += (1-chase)*GlassMotion.approach(.42f,steps);
                    spring += (0-spring)*GlassMotion.approach(.24f,steps);
                }
                previous = ms;
            }
            check(even && rendered == 90);
            check(Math.abs(velocity - 12*Math.pow(.90,12)) < .00001);
            check(Math.abs(displacement - 120*(1-Math.pow(.90,12))) < .0001);
            check(Math.abs(chase - (1-Math.pow(.58,12))) < .00001);
            check(Math.abs(spring - Math.pow(.76,12)) < .00001);
            check(cadence.advance(5000) == 100 && cadence.advance(5001) == 0);
            cadence.reset();
            check(cadence.advance(9000) == 0 && cadence.advance(9017) == 0);
            check(cadence.advance(9033) == 33);
        }
    }

    private static void volume() {
        check(GlassMotion.pointer(-.1f,15) == 0);
        check(GlassMotion.pointer(1.2f,15) == 15);
        check(GlassMotion.pointer(.5f,0) == 0);
        check(GlassMotion.pointer(.5f,15) == 7.5f);
        check(GlassMotion.shown(7.5f,7,true) == 7.5f);
        check(GlassMotion.shown(7.5f,7,false) == 7);
        check(GlassMotion.shown(6.75f,7,false) == 6.75f);
        check(GlassMotion.shown(.1f,0,false) == 0);
        VolumeGuard guard = new VolumeGuard();
        guard.unlock();
        int safe = guard.limit(8,14,15);
        check(safe == 10 && !guard.isUnlocked() && guard.needsHighConfirmation());
        check(GlassMotion.shown(14.2f,safe,guard.isUnlocked()) == 10);
        check(guard.limit(10,14,15) == 10);
        guard.unlock();
        check(guard.limit(10,14,15) == 14);
    }

    // Independent oracle: sample every tap with integer division, never a running sum or LUT.
    private static int[] referenceBlur(int[] input, int w, int h, int radius) {
        int[] pixels = input.clone();
        if (radius == 0 || w < 4 || h < 4) return pixels;
        int divisor = 2 * radius + 1;
        for (int axis = 0; axis < 4; axis++) {
            int[] next = new int[pixels.length];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int red = 0, green = 0, blue = 0;
                    for (int k = -radius; k <= radius; k++) {
                        int col = (axis & 1) == 0 ? Math.min(w - 1, Math.max(0, x + k)) : x;
                        int row = (axis & 1) == 1 ? Math.min(h - 1, Math.max(0, y + k)) : y;
                        int value = pixels[row * w + col];
                        red += (value >>> 16) & 255;
                        green += (value >>> 8) & 255;
                        blue += value & 255;
                    }
                    next[y * w + x] = 0xff000000 | (red / divisor << 16)
                            | (green / divisor << 8) | (blue / divisor);
                }
            }
            pixels = next;
        }
        return pixels;
    }

    private static void blur() {
        check(GlassMotion.blurRadius(true, false) == 4);
        check(GlassMotion.blurRadius(true, true) == 3);
        check(GlassMotion.blurRadius(false, false) == 1);
        check(GlassMotion.blurRadius(false, true) == 1);
        java.util.Random random = new java.util.Random(0x57454152L);
        int[][] sizes = {{0, 0}, {0, 7}, {5, 0}, {3, 5}, {5, 3}, {4, 4},
                {5, 13}, {17, 6}, {48, 48}, {72, 72}, {140, 260}};
        for (int radius = 0; radius <= 4; radius++) {
            GlassMotion.BoxBlur filter = new GlassMotion.BoxBlur(radius);
            int div = 2 * radius + 1;
            for (int sum = 0; sum <= 255 * div; sum++) {
                if (filter.average(sum) != sum / div) {
                    throw new AssertionError("Blur quotient mismatch at " + sum + "/" + div);
                }
            }
            check(filter.average(255 * div) == 255);
            for (int[] size : sizes) {
                int w = size[0], h = size[1];
                int[] pixels = new int[w * h], scratch = new int[w * h];
                for (int pattern = 0; pattern < 4; pattern++) {
                    for (int i = 0; i < pixels.length; i++) {
                        pixels[i] = pattern == 0 ? random.nextInt() : pattern == 1 ? -1
                                : pattern == 2 ? 0 : (i == 0 || i == pixels.length - 1 ? 0xff01fe7f : 0);
                    }
                    int[] expected = referenceBlur(pixels, w, h, radius);
                    filter.apply(pixels, scratch, w, h);
                    check(java.util.Arrays.equals(pixels, expected));
                }
            }
        }
    }

    private static void viewport() {
        check(!GlassMotion.inViewport(0, 0, 0, 100, 8));
        check(!GlassMotion.inViewport(0, 100, 0, 0, 8));
        check(!GlassMotion.inViewport(0, -1, 0, 100, 8));
        check(!GlassMotion.inViewport(0, 100, 0, -1, 8));
        check(GlassMotion.inViewport(0, 30, -12, 32, 0));
        check(!GlassMotion.inViewport(0, 30, 30, 100, 0));
        check(GlassMotion.inViewport(0, 30, 30, 100, 1));
        check(!GlassMotion.inViewport(100, 4, 0, 100, 0));
        check(GlassMotion.inViewport(99.99, 4, 0, 100, 0));
        check(!GlassMotion.inViewport(108, 4, 0, 100, 8));
        check(GlassMotion.inViewport(107.99, 4, 0, 100, 8));
        check(GlassMotion.inViewport(-200, 500, 0, 100, 0));
        check(!GlassMotion.inViewport(0, 100, Integer.MAX_VALUE, 100, 12));
        check(!GlassMotion.inViewport(0, 100, Integer.MIN_VALUE, 100, 12));
        check(GlassMotion.inViewport(Integer.MAX_VALUE, 1, Integer.MAX_VALUE, 400, 0));
        check(!GlassMotion.inViewport(Integer.MIN_VALUE, 1, Integer.MAX_VALUE, 400, 0));
        check(GlassMotion.diveDepth(0, 800, 1) == 0f);
        check(GlassMotion.diveDepth(400, 1200, -120) == 0f);
        check(GlassMotion.diveDepth(400, 1200, 400) == 0.5f);
        check(GlassMotion.diveDepth(400, 1200, 800) == 1f);
        check(GlassMotion.diveDepth(400, 1200, Integer.MAX_VALUE) == 1f);
        check(GlassMotion.diveDepth(400, 0, 120) == 0.5f);
        check(GlassMotion.diveDepth(400, 404, 120) == 0.5f);
        check(GlassMotion.diveDepth(400, 405, 1) == 0.2f);
    }

    private static void refraction() {
        for (int hz : new int[]{60, 90, 120}) {
            GlassMotion.Cadence clock = new GlassMotion.Cadence();
            GlassMotion.RefractionCadence blur = new GlassMotion.RefractionCadence();
            check(blur.consumeScene() && !blur.consumeScene());
            clock.advance(0);
            int ticks = 0, textures = 0;
            for (int frame = 1; frame <= hz * 4; frame++) {
                if (clock.advance(Math.round(frame * 1000.0 / hz)) == 0) continue;
                ticks++;
                boolean due = blur.advance(false);
                if (due != (ticks % 2 == 0)) throw new AssertionError("Uneven blur cadence");
                if (due && blur.consumeScene()) textures++;
            }
            check(ticks == 120 && textures == 60);
            blur.scroll(false);
            check(!blur.consumeScene());
            check(!blur.advance(false));
            blur.scroll(false);
            check(blur.consumeScene() && !blur.consumeScene());
            check(blur.advance(true) && blur.consumeScene());
            check(!blur.advance(false));
            blur.changeScene();
            check(blur.consumeScene() && !blur.advance(false));
            // Every Dive scroll, even between consecutive physics ticks, needs fresh pixels.
            for (int frame = 0; frame < hz; frame++) {
                blur.scroll(true);
                if (!blur.consumeScene() || blur.consumeScene()) {
                    throw new AssertionError("Stale or duplicate Dive texture at frame " + frame);
                }
            }
            check(!blur.advance(false) && blur.advance(false) && blur.consumeScene());
            blur.synced();
            check(!blur.advance(false));
            clock.reset();
            check(clock.advance(10000) == 0 && clock.advance(10033) == 33);
        }
        // Adaptive 60 Hz phone cadence: 60 fps on 60/120 Hz, steps down to 30 Hz on sustained slow frames, recovers on light frames
        for (int hz : new int[]{60, 120}) {
            GlassMotion.Cadence phone = new GlassMotion.Cadence(60, true);
            check(phone.fps() == 60);
            check(phone.advance(0) == 0);
            int rendered = 0;
            for (int i = 1; i <= hz * 2; i++) {
                if (phone.advance(Math.round(i * 1000.0 / hz)) != 0) rendered++;
            }
            check(rendered == 120);
            for (int s = 0; s < 4; s++) phone.recordFrameWork(16L);
            check(phone.fps() == 30);
            for (int f = 0; f < 12; f++) phone.recordFrameWork(4L);
            check(phone.fps() == 60);
        }
        // Ambient refraction stays silent during active scroll and runs <=15 Hz when calm
        GlassMotion.RefractionCadence ambient = new GlassMotion.RefractionCadence();
        check(!ambient.advanceAmbient(1000L, true));
        check(!ambient.advanceAmbient(1016L, true));
        check(ambient.advanceAmbient(1032L, false));
        check(!ambient.advanceAmbient(1050L, false));
        check(!ambient.advanceAmbient(1090L, false));
        check(ambient.advanceAmbient(1100L, false));
        // SurfaceCache key & budget coverage including CARD_BATT (9) and CONTROL_DECK (10)
        int phoneBudget = GlassMotion.surfaceBudget(false, 256L * 1024 * 1024);
        check(phoneBudget == 8 * 1024 * 1024);
        check(GlassMotion.surfaceBytes(1000, 300, phoneBudget) == 1000 * 300 * 4);
        long kBatt = GlassMotion.surfaceKey(320, 240, StyleChoice.GLASS, 9, GlassOptions.POLAR, false, 3.0f);
        long kDeck = GlassMotion.surfaceKey(1000, 360, StyleChoice.GLASS, 10, GlassOptions.LENS, true, 3.0f);
        long kBar = GlassMotion.surfaceKey(1000, 80, StyleChoice.GLASS, 8, GlassOptions.POLAR, false, 3.0f);
        check(kBatt != 0L && kDeck != 0L && kBatt != kDeck && kBar == 0L);
        GlassMotion.SurfaceCache<String> cache = new GlassMotion.SurfaceCache<>(2048);
        cache.put(kBatt, "batt", 1024);
        cache.put(kDeck, "deck", 1024);
        check("batt".equals(cache.get(kBatt)) && "deck".equals(cache.get(kDeck)));
        cache.clear();
        check(cache.bytes() == 0 && cache.get(kBatt) == null);
    }

    private static void tileArtwork() {
        TileSnapshot base = TileSnapshot.forResources(86, 92, 64, TileSnapshot.UNKNOWN,
                TileSnapshot.FLAG_CHARGE_CASE, Controls.MODE_ANC, Controls.CAP_NOISE,
                Controls.MODE_TRANS, 123456L, LinkState.CONNECTED);
        int glassNight = StyleChoice.glass(true, false);
        int[] styles = {
                StyleChoice.glass(false, false), glassNight,
                StyleChoice.glass(false, true), StyleChoice.glass(true, true)
        };
        for (int mat = 0; mat < 4; mat++) {
            for (int style : styles) {
                String v = TileArtwork.version(base, style, "zh", mat);
                check(v.startsWith("art21g~"));
                TileArtwork parsed = TileArtwork.parse(v);
                check(parsed != null);
                check(parsed.style == style);
                check(parsed.material == mat);
                check("zh".equals(parsed.lang));
                check(parsed.snapshot.battL == 86 && parsed.snapshot.battR == 92 && parsed.snapshot.battC == 64);
                check(parsed.snapshot.confirmedMode == Controls.MODE_ANC && parsed.snapshot.pendingMode == Controls.MODE_TRANS);
            }
        }
        // Backward compatibility with legacy art19g/art20g (13-part) versions
        String legacy20 = "art20g~" + glassNight + "~en~" + Controls.CAP_NOISE
                + "~80~82~50~-1~0~2~-1~0~2";
        TileArtwork parsed20 = TileArtwork.parse(legacy20);
        check(parsed20 != null && parsed20.material == GlassOptions.LENS && "en".equals(parsed20.lang));
        String legacy19 = legacy20.replace("art20g~", "art19g~");
        TileArtwork parsed19 = TileArtwork.parse(legacy19);
        check(parsed19 != null && parsed19.material == GlassOptions.LENS);
        // Invalid materials rejected cleanly
        check(TileArtwork.parse(legacy20.replace("art20g~", "art21g~") + "~4") == null);
        check(TileArtwork.parse(legacy20.replace("art20g~", "art21g~") + "~-1") == null);
        // Cache keys distinguish both material and confirmedMode during pending transitions
        TileSnapshot fromOff = TileSnapshot.forResources(86, 92, 64, TileSnapshot.UNKNOWN,
                TileSnapshot.FLAG_CHARGE_CASE, Controls.MODE_OFF, Controls.CAP_NOISE,
                Controls.MODE_TRANS, 123456L, LinkState.CONNECTED);
        String kAncPolar = TileArtwork.cacheKey("a7.0", base, glassNight, GlassOptions.POLAR);
        String kAncAzure = TileArtwork.cacheKey("a7.0", base, glassNight, GlassOptions.AZURE);
        String kOffPolar = TileArtwork.cacheKey("a7.0", fromOff, glassNight, GlassOptions.POLAR);
        check(!kAncPolar.equals(kAncAzure));
        check(!kAncPolar.equals(kOffPolar));
    }

    public static void main(String[] args) {
        timing();
        volume();
        blur();
        viewport();
        refraction();
        tileArtwork();
        check("86%".equals(GlassBatteryFormat.format(86, true, false, 0)));
        check("%92".equals(GlassBatteryFormat.format(92, true, false, 1)));
        check("%64".equals(GlassBatteryFormat.format(64, true, false, 2)));
        check("%78".equals(GlassBatteryFormat.format(78, true, true, 0)));
        check("78%".equals(GlassBatteryFormat.format(78, false, true, 0)));
        for (int slot = 0; slot < 3; slot++) {
            for (int missing : new int[]{-1, 101, 255}) {
                check("—".equals(GlassBatteryFormat.format(missing, true, false, slot)));
                check("—".equals(GlassBatteryFormat.format(missing, false, false, slot)));
            }
            check("100%".equals(GlassBatteryFormat.format(100, false, false, slot)));
            check((slot == 0 ? "0%" : "%0").equals(GlassBatteryFormat.format(0, true, false, slot)));
        }
        for (int i = 0; i < 4; i++) {
            check(GlassOptions.material(i) == i);
            check(GlassOptions.appearance(i, true) == i);
            check(GlassOptions.appearance(i, false) == (i == 3 ? 0 : i));
        }
        for (int bad : new int[]{-1, 4, Integer.MAX_VALUE}) {
            check(GlassOptions.material(bad) == GlassOptions.LENS);
            check(GlassOptions.appearance(bad, true) == GlassOptions.AUTO);
        }
        check(GlassOptions.dark(GlassOptions.DIVE, true, false));
        check(!GlassOptions.dark(GlassOptions.DIVE, false, true));
        check(!GlassOptions.dark(GlassOptions.DAY, true, true));
        check(GlassOptions.dark(GlassOptions.NIGHT, false, false));
        check(GlassOptions.dark(GlassOptions.AUTO, true, false));
        check(GlassOptions.dark(GlassOptions.AUTO, false, true));
        check(!GlassOptions.dark(GlassOptions.AUTO, false, false));
        System.out.println("PASS " + checks + " Glass appearance, material, battery, timing, volume, blur and viewport checks");
    }
}
