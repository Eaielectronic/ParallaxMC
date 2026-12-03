package com.parallaxmc.engine.machines;

import java.util.Random;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameRule;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.generator.ChunkGenerator;

final class SiteWorlds {
    private SiteWorlds() {
    }

    static World open(String name, World.Environment env) {
        World w = Bukkit.getWorld(name);
        if (w == null) {
            w = new WorldCreator(name).environment(env).generateStructures(false).generator(new ChunkGenerator() {
                @Override
                public Location getFixedSpawnLocation(World world, Random random) {
                    return new Location(world, 0.5, Plots.BASE_Y, 0.5);
                }
            }).createWorld();
        }
        for (Chunk c : w.getForceLoadedChunks()) {
            c.setForceLoaded(false);
        }
        rule(w, GameRule.DO_MOB_SPAWNING, false);
        rule(w, GameRule.DO_WEATHER_CYCLE, false);
        rule(w, GameRule.DO_DAYLIGHT_CYCLE, false);
        rule(w, GameRule.RANDOM_TICK_SPEED, 0);
        rule(w, GameRule.DO_FIRE_TICK, true);
        try {
            rule(w, GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, -1);
        } catch (Throwable ignored) {
        }
        try {
            rule(w, GameRule.ALLOW_FIRE_TICKS_AWAY_FROM_PLAYER, true);
        } catch (Throwable ignored) {
        }
        w.setAutoSave(true);
        return w;
    }

    private static <T> void rule(World w, GameRule<T> r, T v) {
        try {
            w.setGameRule(r, v);
        } catch (Throwable ignored) {
        }
    }
}
