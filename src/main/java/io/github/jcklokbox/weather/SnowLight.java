package io.github.jcklokbox.weather;

import java.util.Arrays;

/**
 * Sample the snow block's actual light function, not a reconstruction from
 * raw sky and block channels. A one-column border supports interpolation.
 * The cache only survives one pass, so a moved torch is visible immediately.
 */
final class SnowLight {
    private static final int SIDE = 23, HEIGHT = 22;
    private final float[] cells = new float[SIDE * SIDE * HEIGHT];
    private final byte[] loaded = new byte[SIDE * SIDE];
    private int x0, y0, z0;

    void begin(int cx, int cy, int cz) {
        x0 = cx - 11;
        y0 = cy - 10;
        z0 = cz - 11;
        Arrays.fill(cells, -1);
        Arrays.fill(loaded, (byte) 0);
    }

    private float cell(WeatherField.Scene scene, int x, int y, int z, float fallback) {
        int col = (x - x0) * SIDE + z - z0;
        int index = col * HEIGHT + y - y0;
        float value = cells[index];
        if (value >= 0) return value;
        if (loaded[col] == 0) loaded[col] = scene.loaded(x, z) ? (byte) 1 : (byte) -1;
        if (loaded[col] < 0) return fallback;
        return cells[index] = scene.light(x, y, z, true);
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    private float plane(WeatherField.Scene scene, int x, int y, int z, float u, float v) {
        float c = cell(scene, x, y, z, 0);
        int nx = x + (u < .5f ? -1 : 1), nz = z + (v < .5f ? -1 : 1);
        float dx = Math.abs(u - .5f), dz = Math.abs(v - .5f);
        float a = lerp(c, cell(scene, nx, y, z, c), dx);
        float b = lerp(cell(scene, x, y, nz, c), cell(scene, nx, y, nz, c), dx);
        return lerp(a, b, dz);
    }

    // One row of the average around a top-face corner. Bilinear interpolation
    // of those four averages is separable in X/Z. This models an open top face,
    // not every corner-occlusion rule at stairs, walls or custom block models.
    private float row(WeatherField.Scene scene, int x, int y, int z, float u, float fallback) {
        float centre = cell(scene, x, y, z, fallback);
        return .5f * (centre + lerp(cell(scene, x - 1, y, z, centre), cell(scene, x + 1, y, z, centre), u));
    }

    float sample(WeatherField.Scene scene, int x, int low, int z, float u, float above, float v, float layer) {
        float h = Math.max(0, above - .5f);
        int y = low + (int) h;
        float a = plane(scene, x, y, z, u, v);
        float t = h - (int) h;
        float air = t == 0 ? a : lerp(a, plane(scene, x, y + 1, z, u, v), t);
        float altitude = above - layer;
        if (altitude >= 1) return air;

        int surfaceY = low + (scene.smoothSnow() && layer > 0 ? 1 : 0);
        float surface = cell(scene, x, surfaceY, z, a);
        if (scene.smoothSnow()) {
            float mid = row(scene, x, surfaceY, z, u, surface);
            float back = row(scene, x, surfaceY, z - 1, u, surface);
            float front = row(scene, x, surfaceY, z + 1, u, surface);
            surface = .5f * (mid + lerp(back, front, v));
        }
        // Approach the illuminated face continuously over the final block.
        float blend = altitude * altitude * (3 - 2 * altitude);
        return lerp(surface, air, blend);
    }
}
