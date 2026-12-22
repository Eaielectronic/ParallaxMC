package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.Player;

final class PlotChunks {
    final Yard yard;

    PlotChunks(Yard yard) {
        this.yard = yard;
    }

    final IntOpenHashSet dormant = new IntOpenHashSet();

    boolean asleep(Structure s) {
        return dormant.contains(s.plot);
    }

    List<Structure> awake() {
        List<Structure> out = new ArrayList<>(yard.owners.size());
        for (Structure s : yard.owners.values()) {
            if (!dormant.contains(s.plot)) {
                out.add(s);
            }
        }
        return out;
    }

    void rest() {
        double reach = Math.max(yard.plugin.engine.viewDistance, Bukkit.getViewDistance() * 16) + 48;
        for (Structure s : new ArrayList<>(yard.owners.values())) {
            if (s.plot <= 0 || yard.owners.get(s.plot) != s) {
                continue;
            }
            boolean near = false;
            boolean asleep = dormant.contains(s.plot);
            double r = reach + s.radius + (asleep ? 0 : LEAVE);
            for (Player p : s.world.world.getPlayers()) {
                double dx = p.getLocation().getX() - s.px, dz = p.getLocation().getZ() - s.pz;
                if (dx * dx + dz * dz < r * r) {
                    near = true;
                    break;
                }
            }
            if (near || s.state != 2 || yard.dirty.contains(s.plot) || yard.scanner.pending.containsKey(s.plot)) {
                if (asleep) {
                    wake(s);
                }
                continue;
            }
            if (!asleep) {
                unforce(s.plot, yard.world(s));
                dormant.add(s.plot);
            }
        }
    }

    private static final double LEAVE = 32;
    private final IntOpenHashSet waking = new IntOpenHashSet();

    private void wake(Structure s) {
        int plot = s.plot;
        if (!waking.add(plot)) {
            return;
        }
        World w = yard.world(s);
        List<CompletableFuture<Chunk>> loads = new ArrayList<>();
        for (long k : wanted(s)) {
            loads.add(w.getChunkAtAsync((int) (k >> 32), (int) k));
        }
        CompletableFuture.allOf(loads.toArray(new CompletableFuture[0])).whenComplete((done, error) -> {
            waking.remove(plot);
            if (error == null && yard.owners.get(plot) == s && dormant.contains(plot)) {
                force(s);
            }
        });
    }

    final Map<Integer, LongOpenHashSet> forced = new HashMap<>();

    private LongOpenHashSet wanted(Structure s) {
        LongOpenHashSet want = new LongOpenHashSet();
        int[] b = s.bounds(1);
        for (int cx = (Plots.originX(s.plot) + b[0]) >> 4; cx <= (Plots.originX(s.plot) + b[3]) >> 4; cx++) {
            for (int cz = b[2] >> 4; cz <= b[5] >> 4; cz++) {
                want.add(((long) cx << 32) | (cz & 0xFFFFFFFFL));
            }
        }
        BitSet regs = new BitSet();
        for (int i = 0; i < s.n; i++) {
            if (s.o(i) != 0) {
                regs.set(s.o(i));
            }
        }
        BitSet pend = yard.scanner.pending.get(s.plot);
        if (pend != null) {
            regs.or(pend);
        }
        for (int o = regs.nextSetBit(1); o >= 0; o = regs.nextSetBit(o + 1)) {
            int[] box = Plots.box(s.plot, o, b);
            int ax = box[0], az = box[2], bx = box[3], bz = box[5];
            for (int cx = ax >> 4; cx <= bx >> 4; cx++) {
                for (int cz = az >> 4; cz <= bz >> 4; cz++) {
                    want.add(((long) cx << 32) | (cz & 0xFFFFFFFFL));
                }
            }
        }
        return want;
    }

    void force(Structure s) {
        dormant.remove(s.plot);
        LongOpenHashSet want = wanted(s);
        LongOpenHashSet had = forced.getOrDefault(s.plot, new LongOpenHashSet());
        for (long k : want) {
            if (!had.contains(k)) {
                yard.world(s).setChunkForceLoaded((int) (k >> 32), (int) k, true);
            }
        }
        for (long k : had) {
            if (!want.contains(k)) {
                yard.world(s).setChunkForceLoaded((int) (k >> 32), (int) k, false);
            }
        }
        forced.put(s.plot, want);
    }

    void release(int plot, World w) {
        unforce(plot, w);
        dormant.remove(plot);
    }

    private void unforce(int plot, World w) {
        LongOpenHashSet had = forced.remove(plot);
        if (had == null) {
            return;
        }
        for (long k : had) {
            w.setChunkForceLoaded((int) (k >> 32), (int) k, false);
        }
    }
}
