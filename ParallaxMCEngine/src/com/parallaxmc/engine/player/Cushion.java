package com.parallaxmc.engine.player;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Structure;
import org.bukkit.configuration.file.FileConfiguration;

public final class Cushion {
    public static final int VANILLA = 3;
    public static int aboard = VANILLA;

    private Cushion() {
    }

    public static void load(FileConfiguration c) {
        aboard = Math.max(0, Math.min(10, c.getInt("render.aboard-interpolation", VANILLA)));
    }

    public static int ticks(Engine e, Session v, Structure s) {
        int base = s.interp < 0 ? e.interp : s.interp;
        return s.batch == 1 && !s.wheelMode && e.vertex.aboard(v.uuid) == s ? Math.max(base, aboard) : base;
    }
}
