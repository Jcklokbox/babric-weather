package io.github.jcklokbox.weather.mixin;

import io.github.jcklokbox.weather.WeatherRenderer;
import net.minecraft.class_18;
import net.minecraft.class_555;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = class_555.class, remap = false)
abstract class PrecipitationMixin {
    @Shadow private Minecraft field_2349; // client
    @Shadow private int field_2351; // GameRenderer ticks
    @Unique private WeatherRenderer babricWeather$renderer;

    // Beta's first instruction here reads the gradient of the *render* world.
    // Use that very world, inside the original HEAD/RETURN scope (e.g. Seasons).
    // Only the old drawing routine sees zero, taking its ordinary dry return.
    @Redirect(method = "method_1847(F)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/class_18;method_221(F)F"), require = 1, allow = 1)
    private float babricWeather$draw(class_18 world, float delta) {
        float strength = world.method_221(delta);
        if (strength <= 0 || Boolean.getBoolean("babricweather.vanilla") || !WeatherRenderer.enabled()) return strength;
        if (babricWeather$renderer == null) babricWeather$renderer = new WeatherRenderer();
        babricWeather$renderer.draw(field_2349, world, field_2351, delta, strength);
        return 0;
    }
}
