package io.github.jcklokbox.weather;

import java.util.Arrays;

/**
 * An analytic field, not a particle system. Every coordinate is reconstructed from
 * a world-space seed and the renderer clock. No live particles, world RNG, or
 * events to replay on a pause, teleport, fast/fancy toggle, or skipped frame.
 */
final class WeatherField {
    static final int SNOW = 1, RAIN = 2;
    private static final int SNOW_LANES = 8, RAIN_LANES = 6;
    private static final int[] FANCY = columns(10), FAST = columns(5);
    private static final float[] SINE = new float[4096];
    static {
        for (int i = 0; i < SINE.length; i++) SINE[i] = (float) Math.sin(i * Math.PI * 2 / SINE.length);
    }

    interface Scene {
        int climate(int column);
        int roof(int x, int z);
        float light(int x, int y, int z);
        boolean visible(float x, float y, float z, float margin);
        default float lensDistanceSquared(float x, float y, float z) { return x * x + y * y + z * z; }
        void flake(float x, float y, float z, float size, int shape, float light, float alpha);
        void streak(float x, float y, float z, float width, float height, float dx, float dz, float light, float alpha);
    }

    // One column's block-centre luminances, including support for a fractional camera Y.
    private final float[] levels = new float[22];
    private final int[] slot = new int[SNOW_LANES];
    private final float[] offset = new float[SNOW_LANES];
    private final float[] slope = new float[RAIN_LANES];
    private final int[] seed = new int[SNOW_LANES];

    void draw(Scene scene, double eyeX, double eyeY, double eyeZ, double time, int radius, float intensity) {
        if (intensity <= 0) return;
        int cx = (int) Math.floor(eyeX), cy = (int) Math.floor(eyeY), cz = (int) Math.floor(eyeZ);
        int side = 2 * radius + 1;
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
            Arrays.fill(levels, -1);
            // Test both independently just as the two vanilla passes do.
            if ((weather & SNOW) != 0 && top > Math.max(0, low)) {
                column(scene, true, x, z, rx, rz, eyeY, time, Math.max(0, low), top, radius, salt,
                        intensity * rim * (.94f + .06f * patch), east, south);
            }
            if ((weather & RAIN) != 0) {
                if (low < 0 && (weather & SNOW) != 0) Arrays.fill(levels, -1);
                column(scene, false, x, z, rx, rz, eyeY, time, low, top, radius, salt ^ 0x5ca1ab1e,
                        intensity * rim * (.96f + .04f * patch), east, south);
            }
        }
    }

    private void column(Scene scene, boolean snow, int x, int z, float rx, float rz, double eyeY, double time, int low, int top, int radius, int salt, float baseAlpha, float east, float south) {
        int lanes = snow ? SNOW_LANES : RAIN_LANES;
        for (int i = 0; i < lanes; i++) {
            int key = seed[i] = mix(salt + i * 0x1b873593);
            double speed = snow ? .012 + .023 * unit(key) : .36 + .17 * unit(key);
            if (!snow) slope[i] = (float) (2 * Math.PI * (.046 + .0038 / speed));
            double fall = time * speed;
            slot[i] = (int) Math.floor(fall);
            offset[i] = (float) (fall - slot[i]);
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
                    px = rx + drift(u, east + .10f * wave(phase));
                    pz = rz + drift(v, south + .12f * wave(phase * .81 + .31));
                } else {
                    // The drop follows a shallow S-curve. Its short streak
                    // points along that same curve's tangent (dx, dz per Y).
                    double phase = time * .0038 - (y + yOff) * .046 + x * .006 + z * .011 + u * .143;
                    px = rx + drift(u, .215f * wave(phase));
                    pz = rz + drift(v, .125f * wave(phase + .19));
                    leanX = slope[i] * .215f * edge(u) * wave(phase + .25);
                    leanZ = slope[i] * .125f * edge(v) * wave(phase + .44);
                }
                if (!scene.visible(px, py, pz, snow ? .07f : .23f)) continue;
                float d2 = px * px + pz * pz;
                float distance = d2 / (radius * radius);
                float fade = snow ? .84f - .31f * distance : 1 - .50f * distance;
                // Don't let a texel crossing the near plane fill the screen.
                fade *= clamp((scene.lensDistanceSquared(px, py, pz) - .19f) * 1.5f);
                fade *= clamp((radius - Math.abs(py)) * 1.4f);
                float alpha = baseAlpha * fade;
                if (alpha <= .01f) continue;
                float light = luminance(scene, x, low, z, above);
                int visual = mix(k + 0x299f31d0);
                float scale = unit(visual);
                if (snow) {
                    int shape = visual & 3;
                    float size = shape == 0 ? .018f + .016f * scale : .043f + .027f * scale;
                    if (above < size * .5f) continue;
                    scene.flake(px, py, pz, size, shape, light, alpha * (.88f + .12f * scale));
                } else {
                    float length = .155f + scale * .245f;
                    float clipped = Math.min(length, 2 * above);
                    scene.streak(px, py, pz, .014f + .011f * unit(mix(visual)), clipped,
                            leanX * clipped, leanZ * clipped, light, alpha);
                }
            }
        }
    }

    private float luminance(Scene scene, int x, int low, int z, float above) {
        float centre = Math.max(0, above - .5f);
        int i = (int) centre;
        if (levels[i] < 0) levels[i] = scene.light(x, low + i, z);
        if (levels[i + 1] < 0) levels[i + 1] = scene.light(x, low + i + 1, z);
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
