// Adapted from Resonate (c) 2026 Resonate contributors. See LICENSE-Resonate.txt.
package weather.build;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/** Remap the official dev input using Knot without initializing Minecraft or AWT. */
public final class Bootstrap implements PreLaunchEntrypoint {
    @Override public void onPreLaunch() {
        System.out.println("WEATHER_REMAP_READY");
        System.exit(0);
    }
}
