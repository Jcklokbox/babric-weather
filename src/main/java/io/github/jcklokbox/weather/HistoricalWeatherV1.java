package io.github.jcklokbox.weather;

import java.util.function.IntBinaryOperator;
import java.util.function.IntToDoubleFunction;
import net.minecraft.client.Minecraft;

/** Optional historical presentation API. Coordinates are absolute; modelview expects vertices relative to the camera.
 * climate: -1 unknown, 0 dry, 1 snow, 2 rain, 3 both. roof: absolute first precipitable Y.
 * light/layer: packed, signed byte displacements from floored eye, high-to-low X,Y,Z.
 * No live dimension, clock, camera, weather setting, or block/light lookup is consulted at draw time. */
public final class HistoricalWeatherV1 {
    private static final WeatherRenderer HISTORY=new WeatherRenderer();
    private HistoricalWeatherV1(){}
    public static boolean active(){return !Boolean.getBoolean("babricweather.vanilla")&&WeatherRenderer.enabled();}
    public static float[] fronts(double animationTick,float thunder) {
        WeatherSettings s=WeatherSettings.get();return new float[]{s.snow().strength(animationTick,thunder),s.rain().strength(animationTick,thunder)};
    }
    public static void draw(Object mc,double x,double y,double z,double clock,int radius,boolean smooth,
                            float intensity,float snow,float rain,IntBinaryOperator climate,IntBinaryOperator roof,
                            IntToDoubleFunction light,IntToDoubleFunction layer) {
        if(radius!=5&&radius!=10)throw new IllegalArgumentException("weather radius");
        HISTORY.history((Minecraft)mc,x,y,z,clock,radius,smooth,intensity,snow,rain,climate,roof,light,layer);
    }
}
