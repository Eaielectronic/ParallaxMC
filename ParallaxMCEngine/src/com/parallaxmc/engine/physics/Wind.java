package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Lang;
import org.joml.Vector3f;

public final class Wind {
    public static float speed = 4f;
    public static float direction = 45f;
    public static float gust = 0.35f;
    public static float thermal = 6f;

    private Wind() {
    }

    public static Vector3f at(double x, double y, double z, int tick) {
        if (speed <= 0f) {
            return new Vector3f();
        }
        float t = tick / 20f;
        float th = (float) Math.toRadians(direction) + 0.5f * (float) Math.sin(t * Math.PI * 2 / 600.0);
        float g = 1f + gust * (float) (Math.sin(x * 0.031 + t * 0.21) * Math.sin(z * 0.027 - t * 0.17) + 0.5 * Math.sin((x + z) * 0.013 + t * 0.37));
        float alt = Math.max(0.4f, Math.min(3f, 1f + Math.max(-0.6f, (float) (y - 64) / 80f)));
        float s = speed * alt * Math.max(0f, g);
        return new Vector3f((float) Math.cos(th) * s, 0f, (float) Math.sin(th) * s);
    }

    public static String compass(float deg) {
        String[] n = {"east", "southeast", "south", "southwest", "west", "northwest", "north", "northeast"};
        int i = Math.floorMod(Math.round(deg / 45f), 8);
        return Lang.raw("engine.wind." + n[i]);
    }
}
