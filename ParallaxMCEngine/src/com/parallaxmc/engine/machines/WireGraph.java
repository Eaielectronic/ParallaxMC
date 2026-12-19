package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Orient;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.compat.BlockCompat;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.RedstoneSide;

final class WireGraph {
    record Link(Direction side, RedstoneSide kind, int to, int[] carrier) {
    }

    private final Structure s;
    private final Long2IntOpenHashMap cells;

    WireGraph(Structure s) {
        this.s = s;
        this.cells = s.cells();
    }

    boolean wire(int i) {
        return i >= 0 && BlockCompat.wire(s.states[i]);
    }

    int at(int[] c) {
        return cells.get(Structure.key(c[0], c[1], c[2]));
    }

    boolean source(int i) {
        return i >= 0 && !wire(i) && s.states[i].isSignalSource();
    }

    boolean solid(int[] c) {
        int i = at(c);
        return i >= 0 && !wire(i) && !BlockShapes.ghost(s.states[i]);
    }

    boolean empty(int[] c) {
        return at(c) < 0;
    }

    boolean component(BlockPos p, int plot) {
        int[] l = Plots.local(plot, p.getX(), p.getY(), p.getZ());
        int i = cells.get(Structure.key(l[0], l[1], l[2]));
        return i >= 0 && !wire(i);
    }

    int[] up(int i) {
        return Orient.apply(s.o(i), 0, 1, 0);
    }

    static int[] add(int[] a, int[] b, int k) {
        return new int[] {a[0] + b[0] * k, a[1] + b[1] * k, a[2] + b[2] * k};
    }

    static boolean same(int[] a, int[] b, int k) {
        return a[0] == b[0] * k && a[1] == b[1] * k && a[2] == b[2] * k;
    }

    boolean linked(int i, int j) {
        for (Link l : links(i)) {
            if (l.to() == j) {
                return true;
            }
        }
        return false;
    }

    List<Link> links(int i) {
        List<Link> out = new ArrayList<>(4);
        int[] c = {s.vx[i], s.vy[i], s.vz[i]};
        int[] u = up(i);
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int[] w = Orient.apply(s.o(i), d.getStepX(), d.getStepY(), d.getStepZ());
            int[] beside = add(c, w, 1);
            int[] above = add(c, u, 1);
            int k = at(beside);
            if (wire(k) && (same(up(k), u, 1) || same(up(k), w, -1))) {
                out.add(new Link(d, RedstoneSide.SIDE, k, null));
                continue;
            }
            k = at(above);
            if ((wire(k) || source(k)) && same(up(k), w, -1) && solid(beside)) {
                out.add(new Link(d, RedstoneSide.UP, k, null));
                continue;
            }
            k = at(add(beside, u, 1));
            if (wire(k) && same(up(k), u, 1) && !solid(above) && solid(beside)) {
                out.add(new Link(d, RedstoneSide.UP, k, empty(above) ? above : null));
                continue;
            }
            k = at(add(beside, u, -1));
            if (wire(k) && (same(up(k), u, 1) && !solid(beside) || same(up(k), w, 1))) {
                out.add(new Link(d, RedstoneSide.SIDE, k, empty(beside) ? beside : null));
            }
        }
        return out;
    }
}
