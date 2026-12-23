package io.github.jcklokbox.weather;

import net.minecraft.class_32;
import net.minecraft.class_33;
import java.io.IOException;

/** Stock Beta widgets and ASCII labels, including on an unmodified font atlas. */
final class WeatherScreen extends class_32 {
    private static final String[] SNOW = {"Auto", "Light flakes", "Steady snow", "Blizzard"};
    private static final String[] RAIN = {"Auto", "Drizzle", "Steady rain", "Downpour"};
    private final class_32 parent;
    private WeatherSettings draft = WeatherSettings.get();
    private class_33 renderer, snow, rain;
    private boolean failed;

    WeatherScreen(class_32 parent) { this.parent = parent; }

    @SuppressWarnings("unchecked")
    private class_33 button(int id, int x, int y, int width, String label) {
        class_33 b = new class_33(id, x, y, width, 20, label);
        field_154.add(b);
        return b;
    }

    @Override public void method_119() {
        int x = field_152 / 2 - 100, y = field_153 / 2 - 57;
        renderer = button(0, x, y, 200, "");
        snow = button(1, x, y + 24, 200, "");
        rain = button(2, x, y + 48, 200, "");
        button(3, x, y + 72, 200, "Reset to defaults");
        button(4, x, y + 111, 98, "Cancel");
        button(5, x + 102, y + 111, 98, "Done");
        refresh();
    }

    private void refresh() {
        renderer.field_1372 = "Renderer: " + (draft.enabled() ? "Babric Weather" : "Minecraft");
        snow.field_1372 = "Snow: " + SNOW[draft.snow().ordinal()];
        rain.field_1372 = "Rain: " + RAIN[draft.rain().ordinal()];
        snow.field_1374 = rain.field_1374 = draft.enabled();
    }

    private static WeatherFront next(WeatherFront value) {
        WeatherFront[] options = WeatherFront.values();
        return options[(value.ordinal() + 1) % options.length];
    }

    @Override protected void method_120(class_33 button) {
        failed = false;
        switch (button.field_1373) {
            case 0 -> draft = new WeatherSettings(!draft.enabled(), draft.snow(), draft.rain());
            case 1 -> draft = new WeatherSettings(draft.enabled(), next(draft.snow()), draft.rain());
            case 2 -> draft = new WeatherSettings(draft.enabled(), draft.snow(), next(draft.rain()));
            case 3 -> draft = WeatherSettings.DEFAULT;
            case 4 -> { field_151.method_2112(parent); return; }
            case 5 -> {
                try {
                    draft.apply();
                    field_151.method_2112(parent);
                    return;
                } catch (IOException | SecurityException e) {
                    failed = true;
                    System.err.println("[Babric Weather] Could not save settings: " + e.getMessage());
                }
            }
        }
        refresh();
    }

    @Override protected void method_117(char character, int key) {
        if (key == 1) field_151.method_2112(parent);
        else super.method_117(character, key);
    }

    @Override public void method_118(int mouseX, int mouseY, float delta) {
        method_134();
        int x = field_152 / 2, y = field_153 / 2 - 57;
        method_1934(field_156, "Babric Weather", x, y - 33, 0xffffff);
        method_1934(field_156, "Auto follows changing conditions.", x, y - 19, 0xb9c7d2);
        String status = failed ? "Save failed. Check config folder."
                : Boolean.getBoolean("babricweather.vanilla") ? "Vanilla forced by JVM flag."
                : "Visuals only. No restart needed.";
        method_1934(field_156, status, x, y + 98, failed ? 0xff7777 : 0xb9c7d2);
        super.method_118(mouseX, mouseY, delta);
    }
}
