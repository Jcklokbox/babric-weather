package io.github.jcklokbox.weather;

/** Runs without launching Minecraft or creating an OpenGL context. */
public final class FieldTest {
    private static void check(boolean assertion, String why) {
        if (!assertion) throw new AssertionError(why);
    }

    private static final class Recorder implements WeatherField.Scene {
        final double ex, ey, ez;
        final int radius, mode, side;
        int roof, snow, rain, columns, roofChecks, samples;
        boolean mixed;
        float darkest = 1, brightest, peak;
        long digest = 17;

        Recorder(double ex, double ey, double ez, int radius, int mode, int roof) {
            this.ex = ex;
            this.ey = ey;
            this.ez = ez;
            this.radius = radius;
            this.mode = mode;
            this.roof = roof;
            side = radius * 2 + 1;
        }

        void run(WeatherField field, double ticks, float strength) {
            field.draw(this, ex, ey, ez, ticks, radius, strength);
        }

        @Override public int climate(int column) {
            columns++;
            check(0 <= column && column < side * side, "outside biome query");
            if (!mixed) return mode;
            int localX = column / side - radius;
            if (localX == 0) return 0;
            return localX < 0 ? WeatherField.SNOW : WeatherField.RAIN;
        }

        @Override public int roof(int x, int z) {
            roofChecks++;
            return mixed && z < Math.floor(ez) ? Integer.MAX_VALUE : roof;
        }

        @Override public float light(int x, int y, int z) {
            samples++;
            check(y >= roof, "sample below roof");
            return Math.max(.075f, .875f - Math.abs(y - (int) ey) * .15f);
        }

        @Override public boolean visible(float x, float y, float z, float margin) {
            return true;
        }

        private void record(float x, float y, float z, float height, float light, float alpha, boolean flake) {
            check(y + ey - height / 2 >= roof - .00001, "leak below surface");
            check(x * x + y * y + z * z >= .19f - .00001f, "sprite on the lens");
            check(Math.abs(y) <= radius && Math.abs(x) < radius + 1 && Math.abs(z) < radius + 1, "bounds");
            if (mixed) {
                check(flake ? Math.floor(x + ex) < Math.floor(ex) : Math.floor(x + ex) > Math.floor(ex), "biome transposed");
                check(Math.floor(z + ez) >= Math.floor(ez), "unloaded column rendered");
            }
            check(alpha > 0 && alpha <= 1 && light >= 0 && light <= 1, "invalid colour");
            darkest = Math.min(darkest, light);
            brightest = Math.max(brightest, light);
            peak = Math.max(peak, alpha);
            digest = 31 * digest + Float.floatToIntBits(x);
            digest = 31 * digest + Float.floatToIntBits(y);
            digest = 31 * digest + Float.floatToIntBits(z);
            digest = 31 * digest + Float.floatToIntBits(light);
            digest = 31 * digest + Float.floatToIntBits(alpha);
        }

        @Override public void flake(float x, float y, float z, float size, int shape, float light, float alpha) {
            check(size > 0 && size < .08f && 0 <= shape && shape < 4, "bad flake");
            snow++;
            record(x, y, z, size, light, alpha, true);
        }

        @Override public void streak(float x, float y, float z, float width, float height, float dx, float dz, float light, float alpha) {
            check(height > 0 && height <= .41f && width > 0 && width <= .026f, "bad streak");
            rain++;
            record(x, y, z, height, light, alpha, false);
        }
    }

    public static void main(String[] args) {
        WeatherField field = new WeatherField();
        Recorder dry = new Recorder(0, 98, 0, 10, 0, 90);
        dry.run(field, 200, 1);
        check(dry.columns == 441 && dry.roofChecks == 0 && dry.samples == 0, "dry biome");
        Recorder clear = new Recorder(0, 98, 0, 10, 3, 90);
        clear.run(field, 200, 0);
        check(clear.columns == 0, "clear frame did work");
        Recorder roof = new Recorder(0, 98, 0, 10, 3, 110);
        roof.run(field, 200, 1);
        check(roof.samples == 0 && roof.rain + roof.snow == 0, "covered frame");

        for (int radius : new int[]{5, 10}) {
            for (int mode : new int[]{1, 2, 3}) {
                Recorder a = new Recorder(-271.68, 64.87, 332.45, radius, mode, 62);
                a.mixed = mode == 3;
                a.run(field, 5432.125, .35f);
                check((a.snow > 0) == ((mode & 1) != 0), "snow selection");
                check((a.rain > 0) == ((mode & 2) != 0), "rain selection");
                check(a.columns == a.side * a.side && a.samples <= a.columns * (2 * radius + 2), "sample budget");
                check(a.peak <= .35f && a.peak > .10f, "rain gradient ignored");
                check(a.brightest - a.darkest > .45f, "flat light");
                Recorder b = new Recorder(a.ex, a.ey, a.ez, radius, mode, 62);
                b.mixed = a.mixed;
                b.run(field, 5432.125, .35f);
                check(a.digest == b.digest, "same clock produced a different frame");
                Recorder c = new Recorder(a.ex, a.ey, a.ez, radius, mode, 62);
                c.mixed = a.mixed;
                c.run(field, 5432.5, .35f);
                check(a.digest != c.digest, "partial tick ignored");
                System.out.printf("r=%d mode=%d snow=%d rain=%d sampled=%d%n", radius, mode, a.snow, a.rain, a.samples);
            }
        }

        // Wide-open stress case, signed renderer tick rollover and far-from-origin precision.
        for (double ticks : new double[]{0, .9375, 1, 2147483647.9, 2147483648.1, 4294967295.9}) {
            Recorder edge = new Recorder(29999901.15, 127.9999, -27520906.7, 10, 3, -1);
            edge.run(field, ticks, 1);
            check(edge.snow > 40000 && edge.rain > 30000, "missing high-altitude coverage");
        }
        System.out.println("FIELD_OK");
    }
}
