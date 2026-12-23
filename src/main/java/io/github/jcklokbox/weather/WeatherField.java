package io.github.jcklokbox.weather;

import java.util.Arrays;

/**
 * An analytic field, not a particle system. Every coordinate is reconstructed from
 * a world-space seed and the renderer clock. No live particles, world RNG, or
 * events to replay on a pause, teleport, fast/fancy toggle, or skipped frame.
 */
final class WeatherField {
    static final int SNOW = 1, RAIN = 2;
    private static final int SNOW_LANES = 12, RAIN_LANES = 9;
    private static final int[] FANCY = columns(10), FAST = columns(5);
    private static final float[] SINE = new float[4096];
    static {
        for (int i = 0; i < SINE.length; i++) SINE[i] = (float) Math.sin(i * Math.PI * 2 / SINE.length);
    }

    interface Scene {
        int climate(int column);
        int roof(int x, int z);
        float light(int x, int y, int z, boolean snow);
        default boolean loaded(int x, int z) { return true; }
        default boolean smoothSnow() { return true; }
        default float layer(int x, int y, int z) { return 0; }
        boolean visible(float x, float y, float z, float margin);
        default float lensDistanceSquared(float x, float y, float z) { return x * x + y * y + z * z; }
        void flake(float x, float y, float z, float size, int shape, float light, float alpha);
        void streak(float x, float y, float z, float width, float height, float dx, float dz, float light, float alpha);
    }

    private final SnowLight snowLight = new SnowLight();
    // Rain keeps the lighter-weight, one-column cache.
    private final float[] levels = new float[22];
    private final int[] slot = new int[SNOW_LANES];
    private final float[] offset = new float[SNOW_LANES];
    private final float[] slope = new float[RAIN_LANES];
    private final float[] coverage = new float[SNOW_LANES];
    private final int[] seed = new int[SNOW_LANES];

    void draw(Scene scene, double eyeX, double eyeY, double eyeZ, double time, int radius, float intensity, float snowFront, float rainFront) {
        if (intensity <= 0) return;
        int cx = (int) Math.floor(eyeX), cy = (int) Math.floor(eyeY), cz = (int) Math.floor(eyeZ);
        int side = 2 * radius + 1;
        snowLight.begin(cx, cy, cz);
        float lightSnow = Math.max(0, -snowFront), heavySnow = Math.max(0, snowFront);
        float lightRain = Math.max(0, -rainFront), heavyRain = Math.max(0, rainFront);
        float snowLayers = 8 - 5.5f * lightSnow + 4 * heavySnow;
        float rainLayers = 6 - 3.25f * lightRain + 3 * heavyRain;
        double breeze = time * .0045;
        float east = wave(breeze) * .082f + .026f;
        float south = wave(breeze * .73 + .18) * .064f;
        for (int index : radius == 10 ? FANCY : FAST) {
            int weather = scene.climate(index);
            if (weather == 0) continue;
            int x = cx + index / side - radius, z = cz + index % side - radius;
            float rx = (float) (x - eyeX), rz = (float) (z - eyeZ);
            // Retain Beta's square sample region. Soften its outermost row so
            // walking across a block boundary doesn't switch on a whole panel.
            float rim = clamp(radius + .5f - Math.max(Math.abs(rx + .5f), Math.abs(rz + .5f)));
            if (rim <= 0) continue;
            int roof = scene.roof(x, z);
            int top = (int) Math.ceil(eyeY) + radius;
            if (roof >= top) continue;
            int low = Math.max(cy - radius, roof);
            float patch = wave(x * .035 + z * .024 + time * .0019);
            int salt = mix(x * 0x7f4a7c15 ^ z * 0x9e3779b9);
            // Test both independently just as the two vanilla passes do.
            if ((weather & SNOW) != 0 && top > Math.max(0, low)) {
                column(scene, true, x, z, rx, rz, eyeY, time, Math.max(0, low), top, radius, salt,
                        intensity * rim, east, south, snowLayers, lightSnow, heavySnow);
            }
            if ((weather & RAIN) != 0) {
                Arrays.fill(levels, -1);
                column(scene, false, x, z, rx, rz, eyeY, time, low, top, radius, salt ^ 0x5ca1ab1e,
                        intensity * rim * (.96f + .04f * patch), east, south, rainLayers, lightRain, heavyRain);
            }
        }
    }

    private void column(Scene scene, boolean snow, int x, int z, float rx, float rz, double eyeY, double time, int low, int top, int radius, int salt, float baseAlpha, float east, float south, float layers, float calm, float heavy) {
        // Crossfade whole lanes. Never multiply elapsed time by a varying
        // speed: doing that would teleport particles when the front changes.
        int lanes = (int) Math.ceil(layers);
        float layer = snow ? scene.layer(x, low, z) : 0;
        float sizeScale = 1 - .09f * calm + .15f * heavy;
        float rainLength = 1 - .54f * calm + .34f * heavy;
        float rainWidth = 1 - .28f * calm + .10f * heavy;
        if (snow && heavy > 0) {
            double gust = time * .016 + x * .014 + z * .024;
            east += heavy * (.242f * wave(gust) - east);
            south += heavy * (.186f * wave(gust * .75 + .23) - south);
        }
        for (int i = 0; i < lanes; i++) {
            coverage[i] = baseAlpha * Math.min(1, layers - i);
            int key = seed[i] = mix(salt + i * 0x1b873593);
            double speed = snow ? .012 + .023 * unit(key) : .36 + .17 * unit(key);
            if (i >= (snow ? 8 : 6)) speed *= snow ? 1.55 : 1.25;
            if (!snow) slope[i] = (float) (2 * Math.PI * (.046 + .0038 / speed));
            double fall = time * speed;
            long whole = (long) Math.floor(fall);
            slot[i] = (int) whole;
            offset[i] = (float) (fall - whole);
        }

        // As the integer part of fall grows by one, the same seed now occurs
        // one cell lower. Identity and sub-block motion are continuous.
        for (int y = low; y <= top; y++) {
            float ry = (float) (y - eyeY);
            if (!scene.visible(rx + .5f, ry, rz + .5f, 1.5f)) continue;
            for (int i = 0; i < lanes; i++) {
                int h = mix(seed[i] + (slot[i] + y) * 0x85ebca6b);
                float yOff = unit(h) - offset[i];
                float above = y - low + yOff;
                if (above <= 0 || above >= top - low) continue;

                int k = mix(h ^ 0x4cf5ad43);
                float u = (h & 65535) / 65536f, v = unit(k);
                float py = ry + yOff;
                float px, pz, leanX = 0, leanZ = 0;
                if (snow) {
                    double phase = time * (.006 + .004 * u) + (k & 65535) / 65536.0;
                    px = rx + drift(u, east * (1 - .55f * calm) + (.10f - .027f * heavy) * wave(phase));
                    pz = rz + drift(v, south * (1 - .55f * calm) + .12f * wave(phase * .81 + .31));
                } else {
                    // The drop follows a shallow S-curve. Its short streak
                    // points along that same curve's tangent (dx, dz per Y).
                    double phase = time * .0038 - (y + yOff) * .046 + x * .006 + z * .011 + u * .143;
                    float bend = 1 - .67f * calm - heavy;
                    float a = .215f * bend * wave(phase);
                    float b = .125f * bend * wave(phase + .19);
                    leanX = slope[i] * .215f * bend * wave(phase + .25);
                    leanZ = slope[i] * .125f * bend * wave(phase + .44);
                    if (heavy > 0) {
                        // Blend two complete fixed trajectories, including the
                        // tangent, not the frequency of a long-running clock.
                        double gust = phase - (y + yOff) * .053;
                        float slope2 = slope[i] + .333009f;
                        a += .31f * heavy * wave(gust);
                        b += .21f * heavy * wave(gust + .19);
                        leanX += .31f * heavy * slope2 * wave(gust + .25);
                        leanZ += .21f * heavy * slope2 * wave(gust + .44);
                    }
                    px = rx + drift(u, a);
                    pz = rz + drift(v, b);
                    leanX *= edge(u);
                    leanZ *= edge(v);
                }
                if (!scene.visible(px, py, pz, snow ? .08f : .30f)) continue;
                float d2 = px * px + pz * pz;
                float distance = d2 / (radius * radius);
                // A flake is a cutout like snow debris, not translucent mist.
                // Keep its core opaque in settled weather. Fades are confined
                // to the boundary, the lens, transitions and weaker weather.
                float fade = snow ? clamp((1.45f - distance) / 1.09f) : 1 - .50f * distance;
                // Don't let a texel crossing the near plane fill the screen.
                fade *= clamp((scene.lensDistanceSquared(px, py, pz) - .19f) * 1.5f);
                fade *= clamp((radius - Math.abs(py)) * 1.4f);
                float alpha = coverage[i] * fade;
                if (alpha <= .01f) continue;
                int visual = mix(k + 0x299f31d0);
                float scale = unit(visual);
                if (snow) {
                    int shape = visual & 3;
                    float size = (shape == 0 ? .018f + .016f * scale : .043f + .027f * scale) * sizeScale;
                    if (above - layer < size * .5f) continue;
                    float light = snowLight.sample(scene, x, low, z, px - rx, above, pz - rz, layer);
                    scene.flake(px, py, pz, size, shape, light, alpha);
                } else {
                    float light = rainLight(scene, x, low, z, above);
                    float length = (.155f + scale * .245f) * rainLength;
                    float clipped = Math.min(length, 2 * above);
                    scene.streak(px, py, pz, (.014f + .011f * unit(mix(visual))) * rainWidth, clipped,
                            leanX * clipped, leanZ * clipped, light, alpha);
                }
            }
        }
    }

    private float rainLight(Scene scene, int x, int low, int z, float above) {
        float centre = Math.max(0, above - .5f);
        int i = (int) centre;
        if (levels[i] < 0) levels[i] = scene.light(x, low + i, z, false);
        if (levels[i + 1] < 0) levels[i + 1] = scene.light(x, low + i + 1, z, false);
        return levels[i] + (levels[i + 1] - levels[i]) * (centre - i);
    }

    // Approach the edge of a cell smoothly without crossing into the next
    // column (which might be a roof, a dry biome, or an unloaded chunk).
    private static float drift(float u, float amount) {
        return .05f + .90f * u + edge(u) * amount;
    }

    private static float edge(float x) { return 3.6f * x * (1 - x); }
    private static float clamp(float x) { return Math.min(1, Math.max(0, x)); }
    private static float unit(int bits) { return (bits >>> 16) / 65536f; }

    private static float wave(double cycles) {
        return SINE[(int) ((cycles - Math.floor(cycles)) * SINE.length) & (SINE.length - 1)];
    }

    private static int mix(int value) {
        value ^= value >>> 16;
        value *= 0x7feb352d;
        value ^= value >>> 15;
        value *= 0x846ca68b;
        return value ^ (value >>> 16);
    }

    // Far cells first for translucent overlap. No per-frame sorting or boxing.
    private static int[] columns(int radius) {
        int side = 2 * radius + 1;
        int[] order = new int[side * side];
        for (int i = 0; i < order.length; i++) {
            int x = i / side - radius, z = i % side - radius;
            order[i] = i - ((x * x + z * z) << 16);
        }
        Arrays.sort(order);
        for (int i = 0; i < order.length; i++) order[i] &= 65535;
        return order;
    }
}
