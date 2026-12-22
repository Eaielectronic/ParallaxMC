package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.MobPaths;
import com.parallaxmc.engine.physics.SimWorld;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class Footprint implements MobPaths.Ground {
    private static final int EVERY = 10;
    private static final double MARGIN = 2.0;
    private static final int AROUND = 2;
    private static final float UPRIGHT = 0.9f;

    private record Index(int tick, Long2ObjectOpenHashMap<List<Structure>> columns) {
    }

    private final Map<ServerLevel, Index> index = new java.util.WeakHashMap<>();
    private final double[] lp = new double[3];
    private Map<World, SimWorld> worlds = Map.of();
    private Predicate<World> yard = w -> false;

    static long column(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xffffffffL);
    }

    void use(Map<World, SimWorld> worlds, Predicate<World> yard) {
        this.worlds = worlds;
        this.yard = yard;
    }

    private Long2ObjectOpenHashMap<List<Structure>> columns(ServerLevel level) {
        int now = Bukkit.getCurrentTick();
        Index i = index.get(level);
        if (i == null || now - i.tick >= EVERY) {
            i = new Index(now, build(level.getWorld()));
            index.put(level, i);
        }
        return i.columns;
    }

    private Long2ObjectOpenHashMap<List<Structure>> build(World w) {
        Long2ObjectOpenHashMap<List<Structure>> map = new Long2ObjectOpenHashMap<>();
        SimWorld sw = worlds.get(w);
        if (sw == null || yard.test(w)) {
            return map;
        }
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
        return map;
    }

    @Override
    public boolean near(ServerLevel level, int x, int z) {
        Long2ObjectOpenHashMap<List<Structure>> map = columns(level);
        if (map.isEmpty()) {
            return false;
        }
        for (int cx = (x >> 4) - AROUND; cx <= (x >> 4) + AROUND; cx++) {
            for (int cz = (z >> 4) - AROUND; cz <= (z >> 4) + AROUND; cz++) {
                if (map.containsKey(column(cx, cz))) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public BlockState at(ServerLevel level, int x, int y, int z) {
        List<Structure> list = columns(level).get(column(x >> 4, z >> 4));
        if (list == null) {
            return null;
        }
        BlockState soft = null;
        double cx = x + 0.5, cy = y + 0.5, cz = z + 0.5;
        for (Structure s : list) {
            double dx = cx - s.px, dy = cy - s.py, dz = cz - s.pz;
            double r = s.radius + 1;
            if (dx * dx + dy * dy + dz * dz > r * r) {
                continue;
            }
            s.localGridOfWorld(cx, cy, cz, lp);
            int i = s.cells().get(Structure.key((int) Math.floor(lp[0]), (int) Math.floor(lp[1]), (int) Math.floor(lp[2])));
            if (i < 0 || i >= s.n || s.states[i].isAir()) {
                continue;
            }
            if (BlockShapes.ghost(s.states[i])) {
                soft = s.states[i];
                continue;
            }
            return upright(s, i) ? s.states[i] : Blocks.STONE.defaultBlockState();
        }
        return soft;
    }

    private static boolean upright(Structure s, int i) {
        Vector3f up = s.rot(i, new Quaternionf()).transform(new Vector3f(0, 1, 0));
        return new Quaternionf(s.qx, s.qy, s.qz, s.qw).transform(up).y > UPRIGHT;
    }
}
