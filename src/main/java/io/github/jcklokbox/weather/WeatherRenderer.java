package io.github.jcklokbox.weather;

import net.minecraft.class_18;
import net.minecraft.class_17;
import net.minecraft.class_67;
import net.minecraft.class_76;
import net.minecraft.class_127;
import net.minecraft.class_153;
import net.minecraft.client.Minecraft;
import org.lwjgl.BufferUtils;

import java.awt.image.BufferedImage;
import java.nio.FloatBuffer;
import java.util.function.IntBinaryOperator;
import java.util.function.IntToDoubleFunction;

import static org.lwjgl.opengl.GL11.*;

/** The only adapter between the analytical field, Beta, and LWJGL 2. */
public final class WeatherRenderer implements WeatherField.Scene {
    public static boolean enabled() { return WeatherSettings.get().enabled(); }
    private final SnowMaterial material = new SnowMaterial();
    private boolean smooth;
    private int terrainDarkness;
    private final WeatherField field = new WeatherField();
    private final FloatBuffer matrix = BufferUtils.createFloatBuffer(16);
    private final float[] view = new float[16];
    private float scaleX, scaleY, lensX, lensY, lensZ;
    private class_76 textures;
    private int atlas;
    private class_18 world;
    private class_153[] biomes;
    private class_67 mesh;

    public void draw(Minecraft client, class_18 renderWorld, int ticks, float delta, float intensity) {
        class_127 camera = client.field_2807;
        if (camera == null) return;
        int radius = client.field_2824.field_1465 ? 10 : 5;
        int side = 2 * radius + 1;
        double x = lerp(camera.field_1637, camera.field_1600, delta);
        double y = lerp(camera.field_1638, camera.field_1601, delta);
        double z = lerp(camera.field_1639, camera.field_1602, delta);
        int x0 = (int) Math.floor(x) - radius, z0 = (int) Math.floor(z) - radius;

        world = renderWorld;
        try {
            double time = Integer.toUnsignedLong(ticks) + (double) delta;
            float thunder = world.method_213(delta);
            smooth = client.field_2824.field_1466;
            terrainDarkness = TerrainLight.darkness(world);
            biomes = world.method_1781().method_1788(x0, z0, side, side);
            WeatherSettings settings = WeatherSettings.get();
            drawField(client,x,y,z,time,radius,intensity,settings.snow().strength(time, thunder),settings.rain().strength(time, thunder));
        } finally { biomes=null; world=null; }
    }

    // Historical rendering uses the very same field, shared geometry, atlas, GL state
    // and material as live precipitation. Its terrain provider has no live World.
    private IntBinaryOperator historicClimate, historicRoof;
    private IntToDoubleFunction historicLight, historicLayer;
    private int hx,hy,hz,hRadius;
    void history(Minecraft client,double x,double y,double z,double time,int radius,boolean smooth,
                 float intensity,float snow,float rain,IntBinaryOperator climate,IntBinaryOperator roof,
                 IntToDoubleFunction light,IntToDoubleFunction layer) {
        this.smooth=smooth; hx=(int)Math.floor(x); hy=(int)Math.floor(y); hz=(int)Math.floor(z); hRadius=radius;
        historicClimate=climate;historicRoof=roof;historicLight=light;historicLayer=layer;
        try { drawField(client,x,y,z,time,radius,intensity,snow,rain); }
        finally { historicClimate=null;historicRoof=null;historicLight=null;historicLayer=null; }
    }
    private int histKey(int x,int y,int z){return ((x-hx)&255)<<16 | ((y-hy)&255)<<8 | ((z-hz)&255);}
    private void drawField(Minecraft client,double x,double y,double z,double time,int radius,float intensity,float snowFront,float rainFront) {
        glPushAttrib(GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_TEXTURE_BIT | GL_DEPTH_BUFFER_BIT | GL_CURRENT_BIT);
        glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT);
        try {
            material.update(client.field_2768.field_1175);
            readView();
            if (textures != client.field_2814) {
                atlas = client.field_2814.method_1088(makeAtlas());
                textures = client.field_2814;
            }

            // The snow is already lit in the vertex colour. Inherited fixed-
            // function lighting or GL_REPLACE must not overwrite that colour.
            glDisable(GL_LIGHTING);
            glEnable(GL_TEXTURE_2D);
            glTexEnvi(GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, GL_MODULATE);
            glEnable(GL_ALPHA_TEST);
            glEnable(GL_DEPTH_TEST);
            glDepthMask(true);
            glDisable(GL_CULL_FACE);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glAlphaFunc(GL_GREATER, .01f);
            glNormal3f(0, 1, 0);
            glBindTexture(GL_TEXTURE_2D, atlas);

            mesh = class_67.field_2054;
            mesh.method_1695();
            try {
                field.draw(this,x,y,z,time,radius,intensity,snowFront,rainFront);
            } finally {
                mesh.method_1685();
            }
        } finally {
            mesh = null;

            glPopClientAttrib();
            glPopAttrib();
        }
    }

    @Override public int climate(int column) {
        if(historicClimate!=null){int side=2*hRadius+1;return Math.max(0,historicClimate.applyAsInt(hx+column/side-hRadius,hz+column%side-hRadius));}
        class_153 biome = biomes[column];
        return (biome.method_793() ? WeatherField.SNOW : 0) | (biome.method_794() ? WeatherField.RAIN : 0);
    }

    @Override public int roof(int x, int z) {
        if(historicRoof!=null)return historicRoof.applyAsInt(x,z);
        // Vanilla's actual motion-blocking/fluid surface, not the opaque-block heightmap.
        return world.method_239(x, 64, z) ? world.method_228(x, z) : Integer.MAX_VALUE;
    }

    @Override public boolean loaded(int x, int z) { return historicClimate!=null ? historicClimate.applyAsInt(x,z)>=0 : world.method_239(x, 64, z); }

    @Override public boolean smoothSnow() { return smooth; }

    @Override public float layer(int x, int y, int z) {
        if(historicLayer!=null)return (float)historicLayer.applyAsDouble(histKey(x,y,z));
        return y >= 0 && y < 128 && world.method_1776(x, y, z) == class_17.field_1867.field_1915 ? .125f : 0;
    }

    @Override public float light(int x, int y, int z, boolean snow) {
        if(historicLight!=null)return (float)historicLight.applyAsDouble(histKey(x,y,z));
        if (terrainDarkness != world.field_202) {
            return TerrainLight.seasonalSample(world, terrainDarkness, x, y, z);
        }
        // Both Beta's block renderer and StationAPI's Arsenic use this block
        // method. It sees brightness overrides on the actual rendering path.
        return snow ? class_17.field_1869.method_1604(world, x, y, z) : world.method_1782(x, y, z);
    }

    private void readView() {
        matrix.clear();
        glGetFloat(GL_MODELVIEW_MATRIX, matrix);
        matrix.get(view);
        // Fade at the actual lens, not at the player in third-person view.
        lensX = -(view[0] * view[12] + view[1] * view[13] + view[2] * view[14]);
        lensY = -(view[4] * view[12] + view[5] * view[13] + view[6] * view[14]);
        lensZ = -(view[8] * view[12] + view[9] * view[13] + view[10] * view[14]);
        matrix.clear();
        glGetFloat(GL_PROJECTION_MATRIX, matrix);
        scaleX = Math.abs(matrix.get(0));
        scaleY = Math.abs(matrix.get(5));
    }

    @Override public float lensDistanceSquared(float x, float y, float z) {
        float a = x - lensX, b = y - lensY, c = z - lensZ;
        return a * a + b * b + c * c;
    }

    @Override public boolean visible(float x, float y, float z, float margin) {
        // Conservative rejection only. The driver still clips the actual quads.
        float depth = -(view[2] * x + view[6] * y + view[10] * z + view[14]);
        if (depth < -margin) return false;
        float sx = view[0] * x + view[4] * y + view[8] * z + view[12];
        float sy = view[1] * x + view[5] * y + view[9] * z + view[13];
        return Math.abs(sx) * scaleX <= depth * 1.04f + (1 + scaleX) * margin
            && Math.abs(sy) * scaleY <= depth * 1.04f + (1 + scaleY) * margin;
    }

    @Override public void flake(float x, float y, float z, float size, int shape, float light, float alpha) {
        mesh.method_1690(light * material.red, light * material.green, light * material.blue, alpha);
        float r = size * .5f;
        // The three-pixel stars and one-pixel flecks only face the camera;
        // their centres, speeds, local illumination and sizes are all world-space.
        float u = shape * .25f, span = (shape == 0 ? 1 : 3) / 16f;
        quad(x, y, z, r, view[1] * r, view[5] * r, view[9] * r, u, 0, u + span, span);
    }

    @Override public void streak(float x, float y, float z, float width, float height, float dx, float dz, float light, float alpha) {
        float brightness = .148f + .73f * light + .122f * (float) Math.sqrt(light);
        mesh.method_1690(.295f * brightness, .422f * brightness, .759f * brightness, alpha * .90f);
        quad(x, y, z, width * .5f, -dx * .5f, height * .5f, -dz * .5f, 0, .25f, 1/16f, 1);
    }

    private void quad(float x, float y, float z, float r, float tx, float ty, float tz, float u, float v, float u1, float v1) {
        float xx = view[0] * r, xy = view[4] * r, xz = view[8] * r;
        mesh.method_1688(x - xx - tx, y - xy - ty, z - xz - tz, u, v1);
        mesh.method_1688(x + xx - tx, y + xy - ty, z + xz - tz, u1, v1);
        mesh.method_1688(x + xx + tx, y + xy + ty, z + xz + tz, u1, v);
        mesh.method_1688(x - xx + tx, y - xy + ty, z - xz + tz, u, v);
    }

    private static double lerp(double previous, double now, float delta) {
        return previous + (now - previous) * delta;
    }

    // Original micro-atlas. Beta's texture manager retains the image on reload.
    // No Minecraft art, texture reads, external resources or custom shader.
    private static BufferedImage makeAtlas() {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, -1);
        for (int i = 0; i < 3; i++) {
            image.setRGB(4 + i, 1, -1);
            image.setRGB(5, i, -1);
            image.setRGB(8 + i, i, -1);
            image.setRGB(10 - i, i, -1);
        }
        image.setRGB(13, 0, -1);
        image.setRGB(12, 1, -1);
        image.setRGB(14, 1, -1);
        image.setRGB(13, 2, -1);
        int[] trail = {24, 45, 70, 89, 107, 124, 149, 172, 210, 243, 220, 166};
        for (int i = 0; i < trail.length; i++) image.setRGB(0, i + 4, (trail[i] << 24) | 0xffffff);
        return image;
    }
}
