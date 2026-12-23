package io.github.jcklokbox.weather;

import net.minecraft.class_17;
import net.minecraft.class_285;
import java.awt.image.BufferedImage;
import java.io.IOException;
import javax.imageio.ImageIO;

/** Mean colour only, from the running client's selected pack. No copied pixels. */
final class SnowMaterial {
    private class_285 pack;
    float red = 1, green = 1, blue = 1;

    void update(class_285 selected) {
        if (pack == selected) return;
        pack = selected;
        red = green = blue = 1;
        if (selected == null) return;
        int index = class_17.field_1869.method_1607(1);
        if (index < 0 || index >= 256) return; // a stitched, non-Beta atlas
        try (var stream = selected.method_976("/terrain.png")) {
            if (stream == null) return;
            BufferedImage image = ImageIO.read(stream);
            if (image != null) sample(image, index);
        } catch (IOException | RuntimeException ignored) {
            // A pack with no readable Beta terrain sheet uses neutral snow.
        }
    }

    void sample(BufferedImage image, int index) {
        int size = image.getWidth() / 16;
        if (size == 0 || image.getHeight() != size * 16 || image.getWidth() != size * 16) return;
        int x0 = (index & 15) * size, z0 = (index >> 4) * size;
        long r = 0, g = 0, b = 0, samples = 0;
        for (int x = x0; x < x0 + size; x++) {
            for (int z = z0; z < z0 + size; z++) {
                int colour = image.getRGB(x, z);
                if ((colour >>> 24) < 128) continue;
                r += colour >> 16 & 255;
                g += colour >> 8 & 255;
                b += colour & 255;
                samples++;
            }
        }
        if (samples > 0) {
            red = r / (255f * samples);
            green = g / (255f * samples);
            blue = b / (255f * samples);
        }
    }
}
