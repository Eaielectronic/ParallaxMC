package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Orient;
import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

final class Relays {
    final Yard yard;

    Relays(Yard yard) {
        this.yard = yard;
    }

    final Map<Integer, Long2LongOpenHashMap> byPlot = new HashMap<>();

    boolean wire(Structure s, int i) {
        return s.states[i].getBlock() instanceof RedstoneWireBlock;
    }

    int relayPower(ServerLevel level, BlockPos src) {
        BlockState st = level.getBlockState(src);
        return st.is(Blocks.REDSTONE_WIRE) ? Math.max(0, st.getValue(BlockStateProperties.POWER) - 1) : 0;
    }

    void wireRelays(Structure s) {
        ServerLevel level = yard.level(s);
        Long2LongOpenHashMap old = byPlot.get(s.plot);
        Long2LongOpenHashMap want = new Long2LongOpenHashMap();
        if (s.anyOrient()) {
            Long2IntOpenHashMap cells = s.cells();
            for (int i = 0; i < s.n; i++) {
                if (!wire(s, i)) {
                    continue;
                }
                int a = s.o(i);
                int[] up = Orient.apply(a, 0, 1, 0);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int u = dx * up[0] + dy * up[1] + dz * up[2];
                            int hx = dx - u * up[0], hy = dy - u * up[1], hz = dz - u * up[2];
                            if (Math.abs(u) != 1 || Math.abs(hx) + Math.abs(hy) + Math.abs(hz) != 1) {
                                continue;
                            }
                            int j = cells.get(Structure.key(s.vx[i] + dx, s.vy[i] + dy, s.vz[i] + dz));
                            if (j < 0 || s.o(j) == a || !wire(s, j)) {
                                continue;
                            }
                            int gx = s.vx[i] + hx, gy = s.vy[i] + hy, gz = s.vz[i] + hz;
                            if (cells.get(Structure.key(gx, gy, gz)) >= 0) {
                                continue;
                            }
                            want.put(Plots.cell(s.plot, a, gx, gy, gz).asLong(), Plots.cell(s.plot, s.o(j), s.vx[j], s.vy[j], s.vz[j]).asLong());
                        }
                    }
                }
            }
        }
        LongOpenHashSet set = yard.proxies.of(s.plot);
        if (old != null) {
            for (long k : old.keySet()) {
                if (!want.containsKey(k)) {
                    BlockPos rp = BlockPos.of(k);
                    if (level.getBlockState(rp).is(Blocks.TARGET)) {
                        level.setBlock(rp, Blocks.AIR.defaultBlockState(), 3);
                    }
                    if (set != null) {
                        set.remove(k);
                    }
                }
            }
        }
        if (want.isEmpty()) {
            byPlot.remove(s.plot);
            return;
        }
        byPlot.put(s.plot, want);
        if (set == null) {
            set = yard.proxies.ensure(s.plot);
        }
        for (Long2LongMap.Entry en : want.long2LongEntrySet()) {
            BlockPos rp = BlockPos.of(en.getLongKey());
            BlockState now = level.getBlockState(rp);
            if (now.isAir() || now.is(Blocks.TARGET)) {
                BlockState st = Blocks.TARGET.defaultBlockState().setValue(BlockStateProperties.POWER, relayPower(level, BlockPos.of(en.getLongValue())));
                if (now != st) {
                    level.setBlock(rp, st, 3);
                }
                set.add(en.getLongKey());
            }
        }
    }

    void relayLayers(Structure s) {
        ServerLevel level = yard.level(s);
        Long2LongOpenHashMap map = byPlot.get(s.plot);
        if (map == null) {
            return;
        }
        boolean any = false;
        for (Long2LongMap.Entry en : map.long2LongEntrySet()) {
            BlockPos rp = BlockPos.of(en.getLongKey());
            BlockState now = level.getBlockState(rp);
            if (!now.is(Blocks.TARGET)) {
                continue;
            }
            int p = relayPower(level, BlockPos.of(en.getLongValue()));
            if (now.getValue(BlockStateProperties.POWER) != p) {
                level.setBlock(rp, now.setValue(BlockStateProperties.POWER, p), 3);
                relayed++;
                any = true;
            }
        }
        if (any) {
            yard.dirty.add(s.plot);
        }
    }

    public int relayed;

    void debugWires(Structure s) {
        ServerLevel level = yard.level(s);
        if (!Yard.debug || yard.tick % 40 != 0 || !s.anyOrient()) {
            return;
        }
        for (int i = 0; i < s.n; i++) {
            if (wire(s, i) || s.states[i].is(Blocks.REDSTONE_BLOCK) || s.states[i].is(Blocks.REDSTONE_LAMP)) {
                BlockPos at = Plots.cell(s.plot, s.o(i), s.vx[i], s.vy[i], s.vz[i]);
                StringBuilder around = new StringBuilder();
                if (s.o(i) != 0 && wire(s, i)) {
                    for (Direction d : Yard.DIRS) {
                        around.append(' ').append(d.getName()).append('=').append(level.getBlockState(at.relative(d)).getBlock().getDescriptionId().replace("block.minecraft.", "")).append(level.getBlockState(at.relative(d)).is(Blocks.TARGET) ? "" + level.getBlockState(at.relative(d)).getValue(BlockStateProperties.POWER) : "");
                    }
                }
                yard.plugin.getLogger().info(Lang.t("engine.yard.fil_case", s.id, s.vx[i], s.vy[i], s.vz[i], s.o(i), level.getBlockState(at), around));
            }
        }
        Long2LongOpenHashMap map = byPlot.get(s.plot);
        yard.plugin.getLogger().info(Lang.t("engine.yard.fil_relais_coin", s.id, (map == null ? 0 : map.size())));
    }

    void forget(int plot) {
        byPlot.remove(plot);
    }
}
