package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Lang;
import java.util.Random;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameRule;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.entity.SpawnCategory;
import org.bukkit.generator.ChunkGenerator;

public final class SiteWorlds {
    private SiteWorlds() {
    }

    public static final class Blank extends ChunkGenerator {
        @Override
        public Location getFixedSpawnLocation(World world, Random random) {
            return new Location(world, 0.5, Plots.BASE_Y, 0.5);
        }
    }

    public static ChunkGenerator generator(String world) {
        return Yard.siteName(world) ? new Blank() : null;
    }

    static World open(String name, World.Environment env, Logger log) {
        World w = Bukkit.getWorld(name);
        if (w == null) {
            w = new WorldCreator(name).environment(env).generateStructures(false).generator(new Blank()).createWorld();
        } else if (w.getGenerator() == null || !w.getGenerator().getClass().getName().equals(Blank.class.getName())) {
            log.warning(Lang.t("engine.yard.generateur_etranger", name));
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
        try {
            w.setSpawnFlags(false, false);
            for (SpawnCategory c : SpawnCategory.values()) {
                if (c != SpawnCategory.MISC) {
                    w.setSpawnLimit(c, 0);
                }
            }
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
