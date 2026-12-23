package io.github.jcklokbox.weather;

import io.github.prospector.modmenu.api.ModMenuApi;
import net.minecraft.class_32;
import java.util.function.Function;

/** Only loaded by ModMenu Beta's entrypoint or Mod Menu Babric's legacy bridge. */
public final class WeatherMenu implements ModMenuApi {
    @Override public String getModId() { return "babricweather"; }

    @Override public Function<class_32, ? extends class_32> getConfigScreenFactory() {
        return WeatherScreen::new;
    }
}
