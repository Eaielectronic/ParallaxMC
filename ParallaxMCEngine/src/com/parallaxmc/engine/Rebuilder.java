package com.parallaxmc.engine;

import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.Joints;
import com.parallaxmc.engine.physics.Shapes;
import com.parallaxmc.engine.physics.SimWorld;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;

public final class Rebuilder {
    private static final double STILL = 1e-6;

    final Engine engine;

    Rebuilder(Engine engine) {
        this.engine = engine;
    }

    void rebuild(Structure s, int idx, short[] addAt, BlockState addState) {
        BitSet gone = new BitSet(s.n);
        if (idx >= 0) {
            gone.set(idx);
        }
        rebuild(s, gone, addAt, addState);
    }

    static boolean softChange(Structure s, BitSet gone, short[] addAt, BlockState addState, Map<Long, BlockState> put) {
        for (int i = gone.nextSetBit(0); i >= 0; i = gone.nextSetBit(i + 1)) {
            if (!BlockShapes.ghost(s.states[i])) {
                return false;
            }
        }
        if (addAt != null && (addState == null || !BlockShapes.ghost(addState))) {
            return false;
        }
        if (put != null) {
            Long2IntOpenHashMap cells = s.cells();
            for (Map.Entry<Long, BlockState> en : put.entrySet()) {
                if (!BlockShapes.ghost(en.getValue())) {
                    return false;
                }
                int i = cells.get(en.getKey().longValue());
                if (i >= 0 && !BlockShapes.ghost(s.states[i])) {
                    return false;
                }
            }
        }
        return true;
    }

    public void restate(Structure s, int idx, BlockState st) {
        if (idx < 0 || idx >= s.n) {
            return;
        }
        s.states[idx] = st;
        engine.render.voxelChanged(s, idx);
    }

    public void rebuild(Structure s, BitSet gone, Map<Long, BlockState> put) {
        rebuild(s, gone, null, null, put);
    }

    public void rebuildOriented(Structure s, BitSet gone, Map<Long, BlockState> put, Map<Long, Byte> orients) {
        engine.putOrient = orients;
        try {
            rebuild(s, gone, null, null, put);
        } finally {
            engine.putOrient = null;
        }
    }

    public void rebuild(Structure s, BitSet gone, short[] addAt, BlockState addState) {
        rebuild(s, gone, addAt, addState, null);
    }

    void rebuild(Structure s, BitSet gone, short[] addAt, BlockState addState, Map<Long, BlockState> put) {
        SimWorld sw = s.world;
        if (!s.hasInfo || !sw.bodies.containsKey(s.id)) {
            return;
        }
        boolean wholeModel = false;
        for (Structure.Attach a : s.attach) {
            if (a.voxel() < 0) {
                wholeModel = true;
            }
        }
        if (wholeModel || (gone.cardinality() >= s.n && addAt == null && (put == null || put.isEmpty()))) {
            if (engine.yard != null && s.plot > 0) {
                double[] c = new double[3];
                for (int i = gone.nextSetBit(0); i >= 0; i = gone.nextSetBit(i + 1)) {
                    s.center(i, c);
                    engine.yard.dropContents(s, i, c);
                }
            }
            engine.remove(s);
            return;
        }
        Shapes.Built b = new Shapes.Built();
        b.kind = s.kind;
        b.flags = s.flags;
        b.gravity = s.gravityScale;
        b.linearDamping = s.linearDamping;
        b.angularDamping = s.angularDamping;
        b.behavior = s.behavior;
        b.name = s.name;
        for (int i = 0; i < s.n; i++) {
            if (!gone.get(i)) {
                long k = Structure.key(s.vx[i], s.vy[i], s.vz[i]);
                b.cells.put(k, s.states[i]);
                if (s.orient[i] != 0) {
                    b.orients.put(k, s.orient[i]);
                }
            }
        }
        if (addAt != null) {
            long k = Structure.key(addAt[0], addAt[1], addAt[2]);
            b.cells.put(k, addState);
            if (addAt.length > 3 && addAt[3] != 0) {
                b.orients.put(k, (byte) addAt[3]);
            } else {
                b.orients.remove(k);
            }
        }
        if (put != null) {
            b.cells.putAll(put);
            if (engine.putOrient != null) {
                for (Map.Entry<Long, Byte> en : engine.putOrient.entrySet()) {
                    if (put.containsKey(en.getKey())) {
                        Byte had = b.orients.get(en.getKey());
                        int v = en.getValue() | (had == null ? 0 : had & Structure.ANCHOR);
                        if (v == 0) {
                            b.orients.remove(en.getKey());
                        } else {
                            b.orients.put(en.getKey(), (byte) v);
                        }
                    }
                }
            }
        }
        boolean anySolid = false;
        for (BlockState st : b.cells.values()) {
            if (!BlockShapes.ghost(st)) {
                anySolid = true;
                break;
            }
        }
        if (!anySolid) {
            engine.remove(s);
            return;
        }
        for (Structure.Attach a : s.attach) {
            if (a.voxel() >= 0 && !gone.get(a.voxel())) {
                long k = Structure.key(s.vx[a.voxel()], s.vy[a.voxel()], s.vz[a.voxel()]);
                b.models.put(k, a.model());
                b.modelDirs.put(k, a.dir());
            }
        }
        double[] o = new double[3];
        Structure.localToWorld(-s.comX, -s.comY, -s.comZ, s.px, s.py, s.pz, s.qx, s.qy, s.qz, s.qw, o);
        Quaternionf rot = s.quat();
        List<Shapes.Built> split = Shapes.split(b);
        Shapes.Built big = split.get(0);
        for (Shapes.Built part : split) {
            if (part.cells.size() > big.cells.size()) {
                big = part;
            }
        }
        Long2IntOpenHashMap reuse = new Long2IntOpenHashMap();
        for (int k = 0; k < s.visible.length; k++) {
            int i = s.visible[k];
            long key = Structure.key(s.vx[i], s.vy[i], s.vz[i]);
            if (!gone.get(i) && big.cells.containsKey(key)) {
                reuse.put(key, s.displayIds[k]);
            }
        }
        List<Joints.Joint> linked = new ArrayList<>();
        for (Joints.Joint j : engine.joints.all.values()) {
            if (j.a == s || j.b == s) {
                linked.add(j);
            }
        }
        boolean light = linked.isEmpty() && split.size() == 1 && s.aero == null && s.vehicle == null && softChange(s, gone, addAt, addState, put);
        if (light) {
            Structure ns = successor(sw, s, big, s.id, s.rootId, reuse);
            sw.bodies.put(ns.id, ns);
            replaced(s, new ArrayList<>(List.of(ns)), ns, gone, addAt, addState, o);
            return;
        }
        boolean same = split.size() == 1;
        sw.bodies.remove(s.id);
        if (!same) {
            sw.cmd().body(Cmd.BODY_REMOVE, s.id);
        }
        for (Joints.Joint j : linked) {
            engine.joints.detach(j);
        }
        List<Structure> made = new ArrayList<>();
        Structure main = null;
        for (Shapes.Built part : split) {
            boolean isMain = part == big;
            Structure ns = successor(sw, s, part, same ? s.id : engine.newId(), isMain ? s.rootId : -1, isMain ? reuse : null);
            engine.add(ns, o[0], o[1], o[2], rot);
            if (ns.kind == Structure.DYNAMIC && s.lx * s.lx + s.ly * s.ly + s.lz * s.lz + s.ax * s.ax + s.ay * s.ay + s.az * s.az > STILL) {
                sw.cmd().body(Cmd.BODY_VEL, ns.id).f32(s.lx).f32(s.ly).f32(s.lz).f32(s.ax).f32(s.ay).f32(s.az);
            }
            made.add(ns);
            if (isMain) {
                main = ns;
                if (ns.aero != null) {
                    ns.aero.inherit(s.aero);
                }
            }
        }
        replaced(s, made, main, gone, addAt, addState, o);
        for (Joints.Joint j : linked) {
            boolean lostA = j.a == s && holderGone(s, gone, j.ga);
            boolean lostB = j.b == s && holderGone(s, gone, j.gb);
            if (lostA || lostB) {
                double[] wp = new double[3];
                double[] g = lostA ? j.ga : j.gb;
                s.worldOfLocalGrid((float) g[0], (float) g[1], (float) g[2], wp);
                engine.joints.snapDetached(j, wp[0], wp[1], wp[2]);
                continue;
            }
            Structure na = j.a == s ? nearestPart(made, j.ga) : j.a;
            Structure nb = j.b == s ? nearestPart(made, j.gb) : j.b;
            if (na != null && (j.b == null || nb != null) && na != nb) {
                engine.joints.copy(j, na, j.b == null ? null : nb);
            }
        }
    }

    private Structure successor(SimWorld sw, Structure old, Shapes.Built part, int id, int rootId, Long2IntOpenHashMap reuse) {
        Structure ns = new Structure(id, sw, part.name, part.kind, part.flags, part.voxels(), part.states(), part.attachments(), rootId, reuse);
        ns.gravityScale = part.gravity;
        ns.linearDamping = part.linearDamping;
        ns.angularDamping = part.angularDamping;
        ns.behavior = part.behavior;
        if (id == old.id) {
            ns.inherit(old);
        }
        return ns;
    }

    private void replaced(Structure old, List<Structure> made, Structure main, BitSet gone, short[] addAt, BlockState addState, double[] o) {
        main.data.putAll(old.data);
        main.handle = old.handle;
        old.successor = main;
        if (engine.yard != null) {
            engine.yard.handover.rebuilt(old, made, main, gone);
        }
        engine.render.rebuilt(old, main, gone, addAt, addState, o);
        engine.vertex.rebuilt(old, main, gone, addAt, addState, o);
        for (Map.Entry<UUID, Integer> en : engine.pilots.entrySet()) {
            if (en.getValue() == old.id) {
                en.setValue(main.id);
            }
        }
    }

    static boolean holderGone(Structure s, BitSet gone, double[] g) {
        if (gone.isEmpty()) {
            return false;
        }
        int best = -1;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < s.n; i++) {
            double d = Math.pow(s.vx[i] + 0.5 - g[0], 2) + Math.pow(s.vy[i] + 0.5 - g[1], 2) + Math.pow(s.vz[i] + 0.5 - g[2], 2);
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        return best >= 0 && bd < 0.8 && gone.get(best);
    }

    static Structure nearestPart(List<Structure> parts, double[] g) {
        Structure best = null;
        double bd = Double.MAX_VALUE;
        for (Structure s : parts) {
            for (int i = 0; i < s.n; i++) {
                double d = Math.pow(s.vx[i] + 0.5 - g[0], 2) + Math.pow(s.vy[i] + 0.5 - g[1], 2) + Math.pow(s.vz[i] + 0.5 - g[2], 2);
                if (d < bd) {
                    bd = d;
                    best = s;
                }
            }
        }
        return best;
    }

}
