package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.nms.compat.BlockCompat;
import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Orient;
import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

final class Proxies {
    final Yard yard;

    Proxies(Yard yard) {
        this.yard = yard;
    }

    final Map<Integer, LongOpenHashSet> byPlot = new HashMap<>();

    boolean at(Structure s, BlockPos p) {
        LongOpenHashSet set = byPlot.get(s.plot);
        return set != null && set.contains(p.asLong());
    }

    final Map<Integer, BitSet> swept = new HashMap<>();

    void sweep(Structure s, int o) {
        if (o == 0) {
            return;
        }
        BitSet done = swept.computeIfAbsent(s.plot, k -> new BitSet());
        if (done.get(o)) {
            return;
        }
        done.set(o);
        for (int i = 0; i < s.n; i++) {
            if (s.o(i) == o) {
                return;
            }
        }
        ServerLevel level = yard.level(s);
        int[] box = Plots.box(s.plot, o, s.bounds(2));
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = box[0]; x <= box[3]; x++) {
            for (int y = box[1]; y <= box[4]; y++) {
                for (int z = box[2]; z <= box[5]; z++) {
                    yard.clearCell(level, m.set(x, y, z));
                }
            }
        }
        LongOpenHashSet set = byPlot.get(s.plot);
        if (set != null) {
            set.removeIf(k -> Plots.region(BlockPos.getZ(k)) == o);
        }
    }

    void around(Structure s, int o, int cx, int cy, int cz, int r) {
        around(s, o, cx, cy, cz, r, true);
    }

    void restore(Structure s) {
        if (!s.anyOrient()) {
            return;
        }
        for (int i = 0; i < s.n; i++) {
            around(s, s.o(i), s.vx[i], s.vy[i], s.vz[i], 1, false);
        }
    }

    private void around(Structure s, int o, int cx, int cy, int cz, int r, boolean notify) {
        ServerLevel level = yard.level(s);
        Long2IntOpenHashMap cells = s.cells();
        LongOpenHashSet set = byPlot.computeIfAbsent(s.plot, k -> new LongOpenHashSet());
        for (int x = cx - r; x <= cx + r; x++) {
            for (int y = cy - r; y <= cy + r; y++) {
                for (int z = cz - r; z <= cz + r; z++) {
                    int i = cells.get(Structure.key(x, y, z));
                    if (i < 0 || s.o(i) == o || BlockShapes.ghost(s.states[i]) && !s.states[i].isSignalSource()) {
                        continue;
                    }
                    BlockPos p = Plots.cell(s.plot, o, x, y, z);
                    if (level.getBlockState(p).isAir()) {
                        level.setBlock(p, s.states[i].isSignalSource() ? Blocks.TARGET.defaultBlockState() : s.states[i].is(Blocks.OBSIDIAN) ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.BARRIER.defaultBlockState(), notify && s.states[i].isSignalSource() ? 3 : 2 | 16);
                        set.add(p.asLong());
                    }
                }
            }
        }
    }

    static boolean isProxy(BlockState st) {
        return st.is(Blocks.BARRIER) || st.is(Blocks.TARGET) || st.is(Blocks.OBSIDIAN);
    }

    static final int FRAME_REACH = 23;

    void frame(Structure s, int o, int cx, int cy, int cz) {
        ServerLevel level = yard.level(s);
        LongOpenHashSet set = byPlot.computeIfAbsent(s.plot, k -> new LongOpenHashSet());
        for (int i = 0; i < s.n; i++) {
            if (s.o(i) == o || !s.states[i].is(Blocks.OBSIDIAN) || Math.abs(s.vx[i] - cx) > FRAME_REACH || Math.abs(s.vy[i] - cy) > FRAME_REACH || Math.abs(s.vz[i] - cz) > FRAME_REACH) {
                continue;
            }
            BlockPos p = Plots.cell(s.plot, o, s.vx[i], s.vy[i], s.vz[i]);
            BlockState now = level.getBlockState(p);
            if (now.isAir() || now.is(Blocks.BARRIER) && set.contains(p.asLong())) {
                level.setBlock(p, Blocks.OBSIDIAN.defaultBlockState(), 2 | 16);
                set.add(p.asLong());
            }
        }
    }

    void refresh(Structure s) {
        ServerLevel level = yard.level(s);
        yard.relays.wireRelays(s);
        Long2LongOpenHashMap relay = yard.relays.byPlot.get(s.plot);
        LongOpenHashSet set = byPlot.get(s.plot);
        if (set != null) {
            Long2IntOpenHashMap cells = s.cells();
            for (LongIterator it = set.iterator(); it.hasNext(); ) {
                long pk = it.nextLong();
                if (relay != null && relay.containsKey(pk)) {
                    continue;
                }
                BlockPos p = BlockPos.of(pk);
                int[] l = Plots.local(s.plot, p.getX(), p.getY(), p.getZ());
                int i = cells.get(Structure.key(l[0], l[1], l[2]));
                if (i < 0 || s.o(i) == l[3] || BlockShapes.ghost(s.states[i]) && !s.states[i].isSignalSource()) {
                    BlockState was = level.getBlockState(p);
                    if (isProxy(was)) {
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                    }
                    it.remove();
                }
            }
        }
        if (!s.anyOrient()) {
            return;
        }
        for (int i = 0; i < s.n; i++) {
            around(s, s.o(i), s.vx[i], s.vy[i], s.vz[i], 1);
        }
        yard.relays.shapes(s);
    }

    LongOpenHashSet of(int plot) {
        return byPlot.get(plot);
    }

    LongOpenHashSet ensure(int plot) {
        return byPlot.computeIfAbsent(plot, k -> new LongOpenHashSet());
    }

    LongOpenHashSet forget(int plot) {
        swept.remove(plot);
        return byPlot.remove(plot);
    }

    void layers(Structure s) {
        ServerLevel level = yard.level(s);
        yard.relays.debugWires(s);
        yard.relays.relayLayers(s);
        LongOpenHashSet set = of(s.plot);
        if (set == null || set.isEmpty()) {
            return;
        }
        Long2IntOpenHashMap cells = s.cells();
        List<long[]> changes = null;
        WireGraph graph = null;
        for (long k : set) {
            BlockPos p = BlockPos.of(k);
            int[] l = Plots.local(s.plot, p.getX(), p.getY(), p.getZ());
            int i = cells.get(Structure.key(l[0], l[1], l[2]));
            if (i < 0) {
                continue;
            }
            int ob = s.o(i);
            int inv = Orient.inv(ob);
            BlockPos src = Plots.cell(s.plot, ob, l[0], l[1], l[2]);
            int best = 0;
            for (Direction d : Yard.DIRS) {
                int j = cells.get(Structure.key(l[0] + d.getStepX(), l[1] + d.getStepY(), l[2] + d.getStepZ()));
                if (j < 0 || s.o(j) != l[3]) {
                    continue;
                }
                int sig;
                if (BlockCompat.wire(s.states[i]) && BlockCompat.wire(s.states[j])) {
                    if (graph == null) {
                        graph = new WireGraph(s);
                    }
                    BlockState w = level.getBlockState(src);
                    sig = graph.linked(i, j) && BlockCompat.wire(w) ? w.getValue(BlockStateProperties.POWER) - 1 : 0;
                } else {
                    sig = level.getSignal(src, Orient.apply(inv, d.getOpposite()));
                }
                best = Math.max(best, sig);
                if (best >= 15) {
                    break;
                }
            }
            BlockState now = level.getBlockState(p);
            if (now.is(Blocks.OBSIDIAN)) {
                continue;
            }
            int had = now.is(Blocks.TARGET) ? now.getValue(BlockStateProperties.POWER) : 0;
            if (had != best) {
                if (changes == null) {
                    changes = new ArrayList<>();
                }
                changes.add(new long[] {k, best});
            }
        }
        if (changes == null) {
            return;
        }
        for (long[] c : changes) {
            BlockPos p = BlockPos.of(c[0]);
            int[] lc = Plots.local(s.plot, p.getX(), p.getY(), p.getZ());
            int vi = s.cells().get(Structure.key(lc[0], lc[1], lc[2]));
            boolean source = vi >= 0 && s.states[vi].isSignalSource();
            BlockState st = c[1] > 0 || source ? Blocks.TARGET.defaultBlockState().setValue(BlockStateProperties.POWER, (int) c[1]) : Blocks.BARRIER.defaultBlockState();
            level.setBlock(p, st, 3);
            yard.relays.relayed++;
        }
        yard.dirty.add(s.plot);
    }
}
