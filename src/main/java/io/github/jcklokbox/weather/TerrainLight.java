package io.github.jcklokbox.weather;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.class_18;
import net.minecraft.class_56;
import java.lang.reflect.Method;

/**
 * During chunk compilation Babric Seasons uses a visual darkness, then
 * restores the simulation value before precipitation. Query the same function
 * once per pass without writing to World, even temporarily.
 */
final class TerrainLight {
    private static Method seasonal = findSeasonalLight();

    private static Method findSeasonalLight() {
        if (!FabricLoader.getInstance().isModLoaded("babricseasons")) return null;
        try {
            Class<?> type = Class.forName("babricseasons.client.SeasonVisuals");
            return type.getMethod("ambientDarkness", class_18.class, float.class);
        } catch (ReflectiveOperationException | LinkageError | SecurityException e) {
            System.err.println("[Babric Weather] Seasonal light unavailable; using world light: " + e);
            return null;
        }
    }

    static int darkness(class_18 world) {
        if (seasonal != null) {
            try {
                // Match ChunkBuilderVisualMixin, which always samples at 1.0.
                int value = (int) seasonal.invoke(null, world, 1f);
                return Math.max(0, Math.min(15, value));
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                seasonal = null;
                System.err.println("[Babric Weather] Falling back to world light: " + e);
            }
        }
        return world.field_202;
    }

    static float seasonalSample(class_18 world, int darkness, int x, int y, int z) {
        int sky = world.method_164(class_56.field_2757, x, y, z);
        int block = world.method_164(class_56.field_2758, x, y, z);
        // Same maximum as Chunk.method_880. Darkness affects only skylight.
        return world.field_216.field_2178[Math.max(block, sky - darkness)];
    }
}
