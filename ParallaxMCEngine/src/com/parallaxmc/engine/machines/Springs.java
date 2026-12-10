package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.craftbukkit.CraftWorld;

final class Springs {
    final Yard yard;

    Springs(Yard yard) {
        this.yard = yard;
    }

    void pour(Structure s, Block from, BlockFace face, int x, int y, int z) {
        ServerLevel level = yard.level(s);
        FluidState fs = level.getFluidState(new BlockPos(from.getX(), from.getY(), from.getZ()));
        if (fs.isEmpty() || !(fs.getType() instanceof FlowingFluid ff)) {
            return;
        }
        FluidState next;
        if (face == BlockFace.DOWN) {
            next = ff.getFlowing(8, true);
        } else {
            int drop = ff.isSame(Fluids.LAVA) && !yard.attribute(s, x + 0.5, y + 0.5, z + 0.5, EnvironmentAttributes.FAST_LAVA) ? 2 : 1;
            int amount = fs.getAmount() - drop;
            if (amount <= 0) {
                return;
            }
            next = ff.getFlowing(amount, false);
        }
        double[] c = new double[3];
        s.worldOfLocalGrid(x + 0.5f, y + 0.5f, z + 0.5f, c);
        BlockPos wp = BlockPos.containing(c[0], c[1], c[2]);
        ServerLevel wl = s.world.level;
        BlockState cur = wl.getBlockStateIfLoaded(wp);
        if (cur == null || !(cur.isAir() || cur.canBeReplaced(next.getType()) && cur.getFluidState().getAmount() < next.getAmount())) {
            return;
        }
        if (yard.plugin.engine.cells.phantom(s.world.world, wp.asLong())) {
            return;
        }
        BlockState source = ff.getSource().defaultFluidState().createLegacyBlock();
        if (cur == source) {
            return;
        }
        if (ff.isSame(Fluids.WATER) && wl.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, wp)) {
            return;
        }
        wl.setBlock(wp, source, 3);
        active.put(wp.asLong(), new Spring(s.world.world, s.plot, new BlockPos(from.getX(), from.getY(), from.getZ()), source));
    }

    record Spring(World w, int plot, BlockPos from, BlockState state) {
    }

    final Long2ObjectOpenHashMap<Spring> active = new Long2ObjectOpenHashMap<>();

    void tick() {
        for (long key : active.keySet().toLongArray()) {
            Spring sp = active.get(key);
            if (sp == null) {
                continue;
            }
            Structure s = yard.owners.get(sp.plot());
            FluidState fs = s == null ? Blocks.AIR.defaultBlockState().getFluidState() : yard.level(s).getFluidState(sp.from());
            boolean alive = s != null && s.hasInfo && (s.solid || Bridge.settled(s)) && !fs.isEmpty() && fs.getType().isSame(sp.state().getFluidState().getType());
            if (alive) {
                continue;
            }
            ServerLevel wl = ((CraftWorld) sp.w()).getHandle();
            BlockPos wp = BlockPos.of(key);
            if (wl.getBlockState(wp) == sp.state()) {
                wl.setBlock(wp, Blocks.AIR.defaultBlockState(), 3);
            }
            active.remove(key);
        }
    }

    void clear() {
        for (Long2ObjectMap.Entry<Spring> en : active.long2ObjectEntrySet()) {
            ServerLevel wl = ((CraftWorld) en.getValue().w()).getHandle();
            BlockPos wp = BlockPos.of(en.getLongKey());
            if (wl.getBlockState(wp) == en.getValue().state()) {
                wl.setBlock(wp, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        active.clear();
    }
}
