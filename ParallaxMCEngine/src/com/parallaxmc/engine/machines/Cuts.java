package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.SimWorld;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.World;

public final class Cuts {
    private static final double SNUG = 0.25;
    private static final int GRACE = 200;
    private final Map<World, Long2IntOpenHashMap> pending = new HashMap<>();
    private int now;
    private final double[] lp = new double[3];
    private final double[] wp = new double[3];
    private final Grid<Structure> near = new Grid<>();

    public void add(World w, List<BlockPos> cells, boolean wasCovered) {
        Long2IntOpenHashMap map = pending.computeIfAbsent(w, k -> new Long2IntOpenHashMap());
        for (BlockPos bp : cells) {
            if (wasCovered) {
                map.put(bp.asLong(), -1);
            } else if (!map.containsKey(bp.asLong())) {
                map.put(bp.asLong(), now);
            }
        }
    }

    public void forget(World w) {
        pending.remove(w);
    }

    public void tick(Map<World, SimWorld> worlds) {
        now += 5;
        Iterator<Map.Entry<World, Long2IntOpenHashMap>> it = pending.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<World, Long2IntOpenHashMap> en = it.next();
            SimWorld sw = worlds.get(en.getKey());
            if (sw == null) {
                it.remove();
                continue;
            }
            near.clear();
            for (Structure s : sw.bodies.values()) {
                near.add(s, s.px, s.py, s.pz, s.radius + 1);
            }
            var cells = en.getValue().long2IntEntrySet().iterator();
            while (cells.hasNext()) {
                var c = cells.next();
                long k = c.getLongKey();
                if (covered(sw, k)) {
                    c.setValue(-1);
                } else if (c.getIntValue() < 0 || now - c.getIntValue() > GRACE) {
                    cut(sw.level, BlockPos.of(k));
                    cells.remove();
                }
            }
            if (en.getValue().isEmpty()) {
                it.remove();
            }
        }
    }

    private boolean covered(SimWorld sw, long k) {
        double cx = BlockPos.getX(k) + 0.5, cy = BlockPos.getY(k) + 0.5, cz = BlockPos.getZ(k) + 0.5;
        for (Structure s : near.at(cx, cy, cz)) {
            double dx = cx - s.px, dy = cy - s.py, dz = cz - s.pz;
            if (dx * dx + dy * dy + dz * dz > (s.radius + 1) * (s.radius + 1)) {
                continue;
            }
            s.localGridOfWorld(cx, cy, cz, lp);
            int x = (int) Math.floor(lp[0]), y = (int) Math.floor(lp[1]), z = (int) Math.floor(lp[2]);
            if (s.cells().get(Structure.key(x, y, z)) < 0) {
                continue;
            }
            s.worldOfLocalGrid(x + 0.5f, y + 0.5f, z + 0.5f, wp);
            if (Math.abs(wp[0] - cx) < SNUG && Math.abs(wp[1] - cy) < SNUG && Math.abs(wp[2] - cz) < SNUG) {
                return true;
            }
        }
        return false;
    }

    static void cut(ServerLevel level, BlockPos bp) {
        BlockState here = level.getBlockState(bp);
        if (!here.isAir()) {
            return;
        }
        here.updateNeighbourShapes(level, bp, Block.UPDATE_ALL);
        level.updateNeighborsAt(bp, Blocks.AIR);
    }
}
