package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.diag.DiagLog;
import com.parallaxmc.engine.nms.compat.BlockCompat;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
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

    static EnumProperty<RedstoneSide> side(Direction d) {
        return switch (d) {
            case NORTH -> BlockStateProperties.NORTH_REDSTONE;
            case SOUTH -> BlockStateProperties.SOUTH_REDSTONE;
            case EAST -> BlockStateProperties.EAST_REDSTONE;
            case WEST -> BlockStateProperties.WEST_REDSTONE;
            default -> throw new IllegalArgumentException(d.toString());
        };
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
                sides.put(d, real ? now.getValue(side(d)) : RedstoneSide.NONE);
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
                    want = want.setValue(side(d), sides.get(d));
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
        if (!DiagLog.on() || yard.tick % 40 != 0 || !s.anyOrient()) {
            return;
        }
        ServerLevel level = yard.level(s);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.n; i++) {
            if (wire(s, i)) {
                BlockState st = level.getBlockState(Plots.cell(s.plot, s.o(i), s.vx[i], s.vy[i], s.vz[i]));
                sb.append(' ').append(s.vx[i]).append(',').append(s.vy[i]).append(',').append(s.vz[i]).append('/').append(s.o(i)).append('=').append((int) (BlockCompat.wire(st) ? st.getValue(BlockStateProperties.POWER) : -1));
            }
        }
        Long2LongOpenHashMap map = byPlot.get(s.plot);
        DiagLog.line("FILS s=%d relais=%d%s", s.id, map == null ? 0 : map.size(), sb);
    }

    void forget(int plot) {
        byPlot.remove(plot);
    }
}
