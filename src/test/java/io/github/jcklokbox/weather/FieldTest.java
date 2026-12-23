package io.github.jcklokbox.weather;

/** Runs without launching Minecraft or creating an OpenGL context. */
public final class FieldTest {
    private static void check(boolean assertion, String why) {
        if (!assertion) throw new AssertionError(why);
    }

    private static class Recorder implements WeatherField.Scene {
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
            field.draw(this, ex, ey, ez, ticks, radius, strength, 0, 0);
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

        @Override public float light(int x, int y, int z, boolean snow) {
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
            check(size > 0 && size < .081f && 0 <= shape && shape < 4, "bad flake");
            snow++;
            record(x, y, z, size, light, alpha, true);
        }

        @Override public void streak(float x, float y, float z, float width, float height, float dx, float dz, float light, float alpha) {
            check(height > 0 && height <= .537f && width > 0 && width <= .028f, "bad streak");
            rain++;
            record(x, y, z, height, light, alpha, false);
        }
    }

    public static void main(String[] args) throws Exception {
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
                check(a.columns == a.side * a.side && a.samples <= ((a.side + 2) * (a.side + 2) + (mode == 3 ? a.columns : 0)) * (2 * radius + 2), "sample budget");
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
        SnowLight lighting = new SnowLight();
        Recorder flat = new Recorder(2, 67, 1, 5, 1, 64) {
            @Override public boolean loaded(int x, int z) { return x >= 0; }
            @Override public float light(int x, int y, int z, boolean snow) {
                check(x >= 0, "sample outside loaded region");
                return x == 2 && y == 64 && z == 1 ? .8f : .12f;
            }
        };
        lighting.begin(2, 67, 1);
        float centre = lighting.sample(flat, 2, 64, 1, .5f, .5f, .5f, 0);
        float high = lighting.sample(flat, 2, 64, 1, .5f, 2.5f, .5f, 0);
        float left = lighting.sample(flat, 1, 64, 1, .99999f, .5f, .5f, 0);
        float right = lighting.sample(flat, 2, 64, 1, .00001f, .5f, .5f, 0);
        check(Math.abs(left - right) < .0001f && left > high && left < centre, "horizontal torch interpolation");
        check(Math.abs(high - .12f) < .00001f && centre > .4f, "vertical torch interpolation");
        float contact = lighting.sample(flat, 2, 64, 1, .5f, 0, .5f, 0);
        check(Math.abs(contact - (.8f + 3 * .12f) / 4) < .00001f, "open top-face corner interpolation");
        float border = lighting.sample(flat, 0, 64, 1, .1f, 1.6f, .2f, 0);
        check(Math.abs(border - .12f) < .00001f, "unloaded columns should not cast a shadow");
        Recorder dark = new Recorder(2, 67, 1, 5, 1, 64) {
            @Override public float light(int x, int y, int z, boolean snow) { return .05f; }
        };
        lighting.begin(2, 67, 1);
        check(Math.abs(lighting.sample(dark, 2, 64, 1, .5f, .5f, .5f, 0) - .05f) < .00001f, "torch persisted across frames");

        var tile = new java.awt.image.BufferedImage(32, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        tile.setRGB(4, 8, 0xff20ffff);
        tile.setRGB(4, 9, 0xff60ffff);
        SnowMaterial material = new SnowMaterial();
        material.sample(tile, 66);
        check(Math.abs(material.red - 64f / 255) < .000001f && material.blue == 1, "wrong tile or transparent texel");
        var path = java.nio.file.Path.of("config", "test.properties");
        var seeded = WeatherSettings.load(path, "heavy");
        check(seeded.snow() == WeatherFront.HEAVY && seeded.rain() == WeatherFront.HEAVY, "JVM migration");
        var choices = new WeatherSettings(false, WeatherFront.LIGHT, WeatherFront.NORMAL);
        choices.write(path);
        check(choices.equals(WeatherSettings.load(path, "heavy")), "independent settings not restored");
        seeded.write(path);
        check(seeded.equals(WeatherSettings.load(path, "normal")), "atomic replacement");

        WeatherFront auto = WeatherFront.read("auto");
        check(WeatherFront.read("typo") == auto, "unknown profile");
        check(auto.strength(600, 0) == -1 && auto.strength(1800, 0) == 1, "missing front");
        check(auto.strength(600, 1) == 1, "missing thunder response");
        float previous = 0;
        for (double t = 0; t < 9600; t += .25) {
            float value = auto.strength(t, 0);
            check(Math.abs(value - previous) < .0014f && Math.abs(value) <= 1, "profile discontinuity");
            previous = value;
        }
        for (int mode : new int[]{1, 2}) {
            int last = 0;
            for (String preset : new String[]{"light", "normal", "heavy"}) {
                float value = WeatherFront.read(preset).strength(321, 1);
                Recorder r = new Recorder(1.37, 73.2, 14.1, 5, mode, 68);
                field.draw(r, r.ex, r.ey, r.ez, 4294967295.9, 5, 1, value, value);
                int count = r.snow + r.rain;
                check(count > last * 1.3, "indistinct preset");
                System.out.printf("mode=%d preset=%s count=%d%n", mode, preset, count);
                last = count;
            }
        }
        System.out.println("FIELD_OK");
    }
}
