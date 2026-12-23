package io.github.jcklokbox.weather;

import net.fabricmc.loader.api.FabricLoader;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

import static java.nio.file.StandardCopyOption.*;

/** Local client preferences. Nothing is written until the player clicks Done. */
record WeatherSettings(boolean enabled, WeatherFront snow, WeatherFront rain) {
    static final WeatherSettings DEFAULT = new WeatherSettings(true, WeatherFront.AUTO, WeatherFront.AUTO);
    private static volatile WeatherSettings current;

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("babricweather.properties");
    }

    static WeatherSettings get() {
        if (current == null) current = load(file(), System.getProperty("babricweather.profile", "auto"));
        return current;
    }

    static WeatherSettings load(Path path, String fallback) {
        Properties p = new Properties();
        if (Files.isRegularFile(path)) {
            try (var input = Files.newInputStream(path)) {
                p.load(input);
            } catch (IOException | IllegalArgumentException e) {
                System.err.println("[Babric Weather] Could not read settings: " + e.getMessage());
                p.clear();
            }
        }
        // Old launch profiles seed both choices. Explicit menu choices win.
        return new WeatherSettings(!"false".equalsIgnoreCase(p.getProperty("enabled")),
                WeatherFront.read(p.getProperty("snow", fallback)), WeatherFront.read(p.getProperty("rain", fallback)));
    }

    void apply() throws IOException {
        write(file());
        current = this;
    }

    void write(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Path temp = Files.createTempFile(path.getParent(), "babricweather-", ".tmp");
        try {
            Files.writeString(temp, "enabled=" + enabled + "\nsnow=" + snow.name().toLowerCase(Locale.ROOT)
                    + "\nrain=" + rain.name().toLowerCase(Locale.ROOT) + "\n");
            try {
                Files.move(temp, path, ATOMIC_MOVE, REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, path, REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
