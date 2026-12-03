package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import java.util.BitSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Location;

public final class Handover {
    final Yard yard;

    Handover(Yard yard) {
        this.yard = yard;
    }

    public void rebuilt(Structure old, List<Structure> made, Structure main, BitSet gone) {
        for (Structure ns : made) {
            yard.decor.redecorateIfAny(ns);
        }
        ServerLevel level = yard.level(old);
        if (yard.mainWorld == null) {
            return;
        }
        if (old.plot <= 0) {
            for (Structure ns : made) {
                if (BlockRules.wants(ns)) {
                    yard.ensure(ns);
                }
            }
            return;
        }
        int plot = old.plot;
        yard.bridge.drop(plot, false);
        double[] c = new double[3];
        for (int i = gone.nextSetBit(0); i >= 0; i = gone.nextSetBit(i + 1)) {
            old.center(i, c);
            yard.dropContents(old, i, c);
            BlockPos gp = yard.pos(old, i);
            yard.clearCell(level, gp);
            level.updateNeighborsAt(gp, Blocks.AIR);
            for (Direction d : Yard.DIRS) {
                BlockPos np = gp.relative(d);
                BlockState ns = level.getBlockState(np);
                BlockState up = ns.updateShape(level, level, np, d.getOpposite(), gp, Blocks.AIR.defaultBlockState(), level.getRandom());
                if (up != ns) {
                    if (up.isAir()) {
                        level.destroyBlock(np, true);
                    } else {
                        level.setBlock(np, up, 3);
                    }
                }
            }
        }
        yard.owners.remove(plot);
        old.plot(-1);
        for (Structure ns : made) {
            if (ns == main) {
                ns.plot(plot);
                yard.owners.put(plot, ns);
                yard.markers.byPlot.remove(plot);
                yard.chunks.force(ns);
                sync(ns);
                yard.dirty.add(plot);
                yard.ticking.remove(plot);
                continue;
            }
            if (!BlockRules.wants(ns)) {
                for (int i = 0; i < ns.n; i++) {
                    yard.clearCell(level, Plots.cell(plot, ns.o(i), ns.vx[i], ns.vy[i], ns.vz[i]));
                }
                continue;
            }
            int np = yard.allocate();
            ns.plot(np);
            yard.owners.put(np, ns);
            yard.chunks.force(ns);
            yard.wipe(ns, false);
            for (int i = 0; i < ns.n; i++) {
                BlockPos from = Plots.cell(plot, ns.o(i), ns.vx[i], ns.vy[i], ns.vz[i]);
                BlockPos to = yard.pos(ns, i);
                org.bukkit.block.BlockState snap = yard.world(old).getBlockAt(from.getX(), from.getY(), from.getZ()).getState();
                org.bukkit.block.BlockState cp = snap.copy(new Location(yard.world(old), to.getX(), to.getY(), to.getZ()));
                cp.update(true, false);
                yard.clearCell(level, from);
            }
            sync(ns);
            yard.dirty.add(np);
        }
        if (main == null || main.plot != plot) {
            yard.chunks.release(plot, yard.world(old));
            yard.used.clear(plot);
        }
    }

    void sync(Structure s) {
        ServerLevel level = yard.level(s);
        for (int i = 0; i < s.n; i++) {
            BlockPos p = yard.pos(s, i);
            if (level.getBlockState(p) != s.states[i]) {
                level.setBlock(p, s.states[i], 2 | 16);
            }
        }
        yard.proxies.refresh(s);
    }

}
