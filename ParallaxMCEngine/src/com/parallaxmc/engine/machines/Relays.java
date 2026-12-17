package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.nms.compat.BlockCompat;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.RedstoneSide;

final class Relays {
    final Yard yard;

    Relays(Yard yard) {
        this.yard = yard;
    }

    final Map<Integer, Long2LongOpenHashMap> byPlot = new HashMap<>();

    boolean wire(Structure s, int i) {
        return BlockCompat.wire(s.states[i]);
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
            WireGraph g = new WireGraph(s);
            for (int i = 0; i < s.n; i++) {
                if (!g.wire(i)) {
                    continue;
                }
                for (WireGraph.Link l : g.links(i)) {
                    if (l.carrier() != null && s.o(l.to()) != s.o(i)) {
                        want.put(Plots.cell(s.plot, s.o(i), l.carrier()[0], l.carrier()[1], l.carrier()[2]).asLong(), Plots.cell(s.plot, s.o(l.to()), s.vx[l.to()], s.vy[l.to()], s.vz[l.to()]).asLong());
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

    void shapes(Structure s) {
        if (!s.anyOrient()) {
            return;
        }
        ServerLevel level = yard.level(s);
        WireGraph g = new WireGraph(s);
        for (int i = 0; i < s.n; i++) {
            if (!g.wire(i)) {
                continue;
            }
            BlockPos at = Plots.cell(s.plot, s.o(i), s.vx[i], s.vy[i], s.vz[i]);
            BlockState now = level.getBlockState(at);
            if (!BlockCompat.wire(now)) {
                continue;
            }
            Map<Direction, RedstoneSide> sides = new EnumMap<>(Direction.class);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos n = at.relative(d);
                BlockState ns = level.getBlockState(n);
                boolean real = !BlockCompat.wire(ns) && !(Proxies.isProxy(ns) && yard.proxies.at(s, n) && !g.component(n, s.plot));
                sides.put(d, real ? now.getValue(RedstoneWireBlock.PROPERTY_BY_DIRECTION.get(d)) : RedstoneSide.NONE);
            }
            for (WireGraph.Link l : g.links(i)) {
                sides.put(l.side(), l.kind());
            }
            int linked = 0;
            Direction only = null;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if (sides.get(d) != RedstoneSide.NONE) {
                    linked++;
                    only = d;
                }
            }
            if (linked == 1) {
                sides.put(only.getOpposite(), RedstoneSide.SIDE);
            }
            BlockState want = now;
            if (linked > 0) {
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    want = want.setValue(RedstoneWireBlock.PROPERTY_BY_DIRECTION.get(d), sides.get(d));
                }
            }
            if (want != now) {
                level.setBlock(at, want, 2 | 16);
                yard.dirty.add(s.plot);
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
