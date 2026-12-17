package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.SimWorld;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;

public final class Footprint {
    private static final int EVERY = 10;
    private static final double MARGIN = 2.0;

    private Map<ServerLevel, Long2ObjectOpenHashMap<List<Structure>>> index = new HashMap<>();
    private final double[] lp = new double[3];
    private int age;

    static long column(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xffffffffL);
    }

    void rebuild(Map<World, SimWorld> worlds, Predicate<World> yard) {
        if (age++ % EVERY != 0) {
            return;
        }
        Map<ServerLevel, Long2ObjectOpenHashMap<List<Structure>>> next = new HashMap<>();
        for (SimWorld sw : worlds.values()) {
            if (yard.test(sw.world)) {
                continue;
            }
            Long2ObjectOpenHashMap<List<Structure>> map = new Long2ObjectOpenHashMap<>();
            for (Structure s : sw.bodies.values()) {
                if (!s.hasInfo || s.solid || s.n == 0) {
                    continue;
                }
                double r = s.radius + MARGIN;
                for (int cx = (int) Math.floor((s.px - r) / 16); cx <= (int) Math.floor((s.px + r) / 16); cx++) {
                    for (int cz = (int) Math.floor((s.pz - r) / 16); cz <= (int) Math.floor((s.pz + r) / 16); cz++) {
                        map.computeIfAbsent(column(cx, cz), k -> new ArrayList<>(2)).add(s);
                    }
                }
            }
            if (!map.isEmpty()) {
                next.put(((CraftWorld) sw.world).getHandle(), map);
            }
        }
        index = next;
    }

    public boolean occupied(ServerLevel level, int x, int y, int z) {
        Long2ObjectOpenHashMap<List<Structure>> map = index.get(level);
        if (map == null) {
            return false;
        }
        List<Structure> list = map.get(column(x >> 4, z >> 4));
        if (list == null) {
            return false;
        }
        double cx = x + 0.5, cy = y + 0.5, cz = z + 0.5;
        for (Structure s : list) {
            double dx = cx - s.px, dy = cy - s.py, dz = cz - s.pz;
            double r = s.radius + 1;
            if (dx * dx + dy * dy + dz * dz > r * r) {
                continue;
            }
            s.localGridOfWorld(cx, cy, cz, lp);
            int i = s.cells().get(Structure.key((int) Math.floor(lp[0]), (int) Math.floor(lp[1]), (int) Math.floor(lp[2])));
            if (i >= 0 && i < s.n && !BlockShapes.ghost(s.states[i])) {
                return true;
            }
        }
        return false;
    }
}
