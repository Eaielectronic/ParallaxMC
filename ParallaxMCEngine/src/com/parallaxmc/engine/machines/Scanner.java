package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class Scanner {
    final Yard yard;

    Scanner(Yard yard) {
        this.yard = yard;
    }

    final Map<Integer, Integer> lastScan = new HashMap<>();

    static int period(Structure s) {
        int[] b = s.bounds();
        long vol = (long) (b[3] - b[0] + 1) * (b[4] - b[1] + 1) * (b[5] - b[2] + 1);
        return (int) Math.max(Yard.SCAN_EVERY, Math.min(100, vol / 1500));
    }

    void randomTicks(Structure s, int rts) {
        ServerLevel level = yard.level(s);
        if (rts <= 0) {
            return;
        }
        int[] idx = yard.ticking.get(s.plot);
        if (idx == null) {
            List<Integer> l = new ArrayList<>();
            for (int i = 0; i < s.n; i++) {
                if (s.states[i].isRandomlyTicking() || s.states[i].getFluidState().isRandomlyTicking()) {
                    l.add(i);
                }
            }
            idx = l.stream().mapToInt(Integer::intValue).toArray();
            yard.ticking.put(s.plot, idx);
        }
        if (idx.length == 0) {
            return;
        }
        RandomSource r = level.getRandom();
        for (int i : idx) {
            if (i >= s.n || r.nextInt(4096) >= rts) {
                continue;
            }
            BlockPos p = yard.pos(s, i);
            BlockState st = level.getBlockState(p);
            if (st.isRandomlyTicking()) {
                st.randomTick(level, p, r);
            }
            FluidState fs = st.getFluidState();
            if (fs.isRandomlyTicking()) {
                fs.randomTick(level, p, r);
            }
            yard.dirty.add(s.plot);
        }
    }

    void scan(Structure s) {
        ServerLevel level = yard.level(s);
        yard.scans++;
        Long2IntOpenHashMap cells = s.cells();
        int[] b = s.bounds();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BitSet gone = new BitSet(s.n);
        Map<Long, BlockState> put = new HashMap<>();
        List<int[]> soft = new ArrayList<>();
        List<BlockState> softStates = new ArrayList<>();
        Map<Long, Byte> putOrient = new HashMap<>();
        int ox = Plots.originX(s.plot);
        for (int x = b[0]; x <= b[3]; x++) {
            for (int y = b[1]; y <= b[4]; y++) {
                for (int z = b[2]; z <= b[5]; z++) {
                    m.set(ox + x, Plots.BASE_Y + y, z);
                    BlockState st = level.getBlockState(m);
                    if (st.is(Blocks.MOVING_PISTON)) {
                        yard.dirty.add(s.plot);
                        return;
                    }
                    long key = Structure.key(x, y, z);
                    int i = cells.get(key);
                    if (i < 0 && yard.bridge.isProxy(s.plot, key)) {
                        continue;
                    }
                    if (i >= 0 && s.o(i) != 0) {
                        continue;
                    }
                    if (i < 0 && Proxies.isProxy(st) && yard.proxies.at(s, m)) {
                        continue;
                    }
                    if (i >= 0) {
                        if (st == s.states[i]) {
                            continue;
                        }
                        if (st.isAir()) {
                            gone.set(i);
                        } else if (st.getBlock() == s.states[i].getBlock() && BlockRules.sameShape(st, s.states[i])) {
                            soft.add(new int[] {i});
                            softStates.add(st);
                        } else {
                            put.put(key, st);
                        }
                    } else if (!st.isAir()) {
                        put.put(key, st);
                        if (anchoring(s.plot) && st.getBlock() instanceof Fallable) {
                            putOrient.put(key, (byte) Structure.ANCHOR);
                        }
                    }
                }
            }
        }
        BitSet regions = new BitSet();
        for (int i = 0; i < s.n; i++) {
            if (s.o(i) != 0) {
                regions.set(s.o(i));
            }
        }
        BitSet extra = pending.get(s.plot);
        if (extra != null) {
            regions.or(extra);
        }
        for (int o = regions.nextSetBit(1); o >= 0; o = regions.nextSetBit(o + 1)) {
            if (!scanRegion(s, o, cells, gone, put, putOrient, soft, softStates)) {
                yard.dirty.add(s.plot);
                return;
            }
        }
        for (int k = 0; k < soft.size(); k++) {
            yard.plugin.engine.rebuilder.restate(s, soft.get(k)[0], softStates.get(k));
            yard.applied++;
        }
        if (!gone.isEmpty() || !put.isEmpty()) {
            yard.applied++;
            double[] back = yard.pusher.shove(s, cells, put, putOrient);
            if (back != null && back.length == 0) {
                yard.dirty.add(s.plot);
                return;
            }
            yard.plugin.engine.rebuilder.rebuildOriented(s, gone, put, putOrient);
            if (back != null) {
                yard.pusher.recoil(s, back);
            }
        } else {
            yard.proxies.refresh(s);
        }
    }

    final Map<Integer, BitSet> pending = new HashMap<>();

    final Map<Integer, Integer> anchorUntil = new HashMap<>();

    boolean anchoring(int plot) {
        Integer t = anchorUntil.get(plot);
        if (t == null) {
            return false;
        }
        if (t < yard.tick) {
            anchorUntil.remove(plot);
            return false;
        }
        return true;
    }

    boolean scanRegion(Structure s, int o, Long2IntOpenHashMap cells, BitSet gone, Map<Long, BlockState> put, Map<Long, Byte> putOrient, List<int[]> soft, List<BlockState> softStates) {
        ServerLevel level = yard.level(s);
        int[] b = s.bounds(1);
        int[] box = Plots.box(s.plot, o, b);
        int x0 = box[0], y0 = box[1], z0 = box[2], x1 = box[3], y1 = box[4], z1 = box[5];
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        boolean any = false;
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    m.set(x, y, z);
                    BlockState st = level.getBlockState(m);
                    if (st.is(Blocks.MOVING_PISTON)) {
                        return false;
                    }
                    if (Proxies.isProxy(st) && yard.proxies.at(s, m)) {
                        continue;
                    }
                    int[] l = Plots.local(s.plot, x, y, z);
                    long key = Structure.key(l[0], l[1], l[2]);
                    int i = cells.get(key);
                    if (i >= 0 && s.o(i) != o) {
                        if (!st.isAir()) {
                            yard.clearCell(level, m.immutable());
                        }
                        continue;
                    }
                    if (!st.isAir()) {
                        any = true;
                    }
                    if (i >= 0) {
                        if (st == s.states[i]) {
                            continue;
                        }
                        if (st.isAir()) {
                            gone.set(i);
                        } else if (st.getBlock() == s.states[i].getBlock() && BlockRules.sameShape(st, s.states[i])) {
                            soft.add(new int[] {i});
                            softStates.add(st);
                        } else {
                            put.put(key, st);
                            putOrient.put(key, (byte) o);
                        }
                    } else if (!st.isAir() && !put.containsKey(key)) {
                        put.put(key, st);
                        putOrient.put(key, (byte) (o | (anchoring(s.plot) && st.getBlock() instanceof Fallable ? Structure.ANCHOR : 0)));
                    }
                }
            }
        }
        BitSet pend = pending.get(s.plot);
        if (pend != null && any) {
            pend.clear(o);
            if (pend.isEmpty()) {
                pending.remove(s.plot);
            }
        }
        return true;
    }

    public void touchRegion(Structure s, int o) {
        if (o != 0 && s.plot > 0) {
            pending.computeIfAbsent(s.plot, k -> new BitSet()).set(o);
            yard.chunks.force(s);
        }
    }

    void tilt(Structure s) {
        ServerLevel level = yard.level(s);
        if (!s.hasInfo || yard.tick % 4 != 0) {
            return;
        }
        Vector3f d = new Quaternionf(s.qx, s.qy, s.qz, s.qw).conjugate().transform(new Vector3f(0, -1, 0));
        int[] dir;
        float ax = Math.abs(d.x), ay = Math.abs(d.y), az = Math.abs(d.z);
        if (ay >= ax && ay >= az) {
            dir = d.y < 0 ? null : new int[] {0, 1, 0};
        } else if (ax >= az) {
            dir = new int[] {d.x > 0 ? 1 : -1, 0, 0};
        } else {
            dir = new int[] {0, 0, d.z > 0 ? 1 : -1};
        }
        if (dir == null) {
            yard.tipped.remove(s.plot);
            return;
        }
        yard.tipped.put(s.plot, dir);
        int[] b = s.bounds(0);
        boolean changed = false;
        List<Integer> fluids = new ArrayList<>();
        for (int i = 0; i < s.n; i++) {
            if (s.states[i].getBlock() instanceof LiquidBlock) {
                fluids.add(i);
            }
        }
        fluids.sort((p, q) -> Integer.compare(-(s.vx[p] * dir[0] + s.vy[p] * dir[1] + s.vz[p] * dir[2]), -(s.vx[q] * dir[0] + s.vy[q] * dir[1] + s.vz[q] * dir[2])));
        for (int i : fluids) {
            BlockPos from = yard.pos(s, i);
            BlockState st = level.getBlockState(from);
            if (!(st.getBlock() instanceof LiquidBlock)) {
                continue;
            }
            int tx = s.vx[i] + dir[0], ty = s.vy[i] + dir[1], tz = s.vz[i] + dir[2];
            boolean out = tx < b[0] || tx > b[3] || ty < b[1] || ty > b[4] || tz < b[2] || tz > b[5];
            if (out) {
                level.setBlock(from, Blocks.AIR.defaultBlockState(), 2 | 16);
                yard.placement.spill(s, tx, ty, tz, st);
                changed = true;
                continue;
            }
            BlockPos to = yard.pos(s, tx, ty, tz);
            if (level.getBlockState(to).isAir()) {
                level.setBlock(to, st.getFluidState().isSource() ? st : st.getFluidState().getType().defaultFluidState().createLegacyBlock(), 2 | 16);
                level.setBlock(from, Blocks.AIR.defaultBlockState(), 2 | 16);
                changed = true;
            }
        }
        if (changed) {
            yard.dirty.add(s.plot);
        }
    }

}
