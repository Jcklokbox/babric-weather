package io.github.jcklokbox.weather;

/** A client-only envelope. No world time, random generator or saved state. */
enum WeatherFront {
    AUTO, LIGHT, NORMAL, HEAVY;

    static WeatherFront read(String value) {
        return switch (value) {
            case "light" -> LIGHT;
            case "normal" -> NORMAL;
            case "heavy" -> HEAVY;
            default -> AUTO;
        };
    }

    /** -1 = scattered flakes / drizzle, 0 = steady, +1 = flurry / downpour. */
    float strength(double ticks, float thunder) {
        if (this == LIGHT) return -1;
        if (this == NORMAL) return 0;
        if (this == HEAVY) return 1;

        // A calm and a rough front, in varying order, separated by ordinary
        // weather. Hold each for 16 seconds, crossfade for the following 14.
        int slot = (int) Math.floor(ticks / 600);
        float t = Math.max(0, Math.min(1, (float) ((ticks - slot * 600d - 320) / 280)));
        float blend = t * t * (3 - 2 * t);
        float a = target(slot), b = target(slot + 1);
        float wind = a + (b - a) * blend;
        // A true thunderstorm can build up a squall, but never start weather.
        return wind + (1 - wind) * Math.max(0, Math.min(1, thunder));
    }

    private static float target(int slot) {
        if ((slot & 1) == 0) return 0;
        int pair = (slot >>> 2) * 0x9e3779b9;
        boolean reverse = ((pair ^ (pair >>> 16)) & 1) != 0;
        return ((slot & 2) == 0) ^ reverse ? -1 : 1;
    }
}
