package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChainBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Material;
import org.bukkit.World;
import org.joml.Quaternionf;

public final class Flex {
    public static final int RIGID = 0;
    public static final int CHAIN = 1;
    public static final int SPRING = 2;
    public static final int DAMPER = 3;
    public static final int SLICE = 4;
    public static final int[][] FACES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    public record Result(List<Structure> parts, int chains, int springs, int dampers, int slices, int joints, int anchors) {
    }

    private Flex() {
    }

    public static int cls(BlockState st) {
        if (st.getBlock() instanceof ChainBlock) {
            return CHAIN;
        }
        if (st.is(Blocks.SLIME_BLOCK)) {
            return SPRING;
        }
        if (st.is(Blocks.HONEY_BLOCK)) {
            return DAMPER;
        }
        return RIGID;
    }

    public static boolean needed(Shapes.Built b, boolean souple) {
        if (b.kind != Structure.DYNAMIC) {
            return false;
        }
        if (souple) {
            return true;
        }
        for (BlockState st : b.cells.values()) {
            if (cls(st) != RIGID) {
                return true;
            }
        }
        return false;
    }

    private static final class Piece {
        public final Shapes.Built built = new Shapes.Built();
        public final int cls;
        public Structure s;
        public double ax;
        public double ay;
        public double az;
        public int an;

        public Piece(int cls) {
            this.cls = cls;
        }
    }

    private static final class Link {
        public int kind;
        public double x;
        public double y;
        public double z;
        public int n;
    }

    private static int rank(int cls) {
        return switch (cls) {
            case CHAIN -> 4;
            case SPRING -> 3;
            case DAMPER -> 2;
            default -> 1;
        };
    }

    public static Result build(Engine e, World w, Shapes.Built built, int x0, int y0, int z0, boolean souple) {
        Map<Long, Integer> pieceOf = new HashMap<>();
        List<Piece> pieces = new ArrayList<>();
        Shapes.Built rigid = new Shapes.Built();
        for (Map.Entry<Long, BlockState> en : built.cells.entrySet()) {
            int c = cls(en.getValue());
            if (c == RIGID) {
                rigid.cells.put(en.getKey(), en.getValue());
                continue;
            }
            Piece pc = new Piece(c);
            pc.built.cells.put(en.getKey(), en.getValue());
            pieceOf.put(en.getKey(), pieces.size());
            pieces.add(pc);
        }
        for (Shapes.Built comp : Shapes.split(rigid)) {
            if (!souple || comp.cells.size() < 3) {
                Piece pc = new Piece(RIGID);
                pc.built.cells.putAll(comp.cells);
                for (long k : comp.cells.keySet()) {
                    pieceOf.put(k, pieces.size());
                }
                pieces.add(pc);
                continue;
            }
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
            for (long k : comp.cells.keySet()) {
                minX = Math.min(minX, Shapes.unX(k));
                maxX = Math.max(maxX, Shapes.unX(k));
                minZ = Math.min(minZ, Shapes.unZ(k));
                maxZ = Math.max(maxZ, Shapes.unZ(k));
            }
            boolean alongX = maxX - minX >= maxZ - minZ;
            Map<Integer, Piece> slices = new LinkedHashMap<>();
            for (Map.Entry<Long, BlockState> en : comp.cells.entrySet()) {
                int c = alongX ? Shapes.unX(en.getKey()) : Shapes.unZ(en.getKey());
                Piece pc = slices.get(c);
                if (pc == null) {
                    pc = new Piece(SLICE);
                    slices.put(c, pc);
                    pieces.add(pc);
                }
                pc.built.cells.put(en.getKey(), en.getValue());
                pieceOf.put(en.getKey(), pieces.indexOf(pc));
            }
        }
        SimWorld sw = e.world(w);
        Quaternionf id = new Quaternionf();
        int chains = 0, springs = 0, dampers = 0, slices = 0;
        for (Piece pc : pieces) {
            String name = switch (pc.cls) {
                case CHAIN -> "maillon";
                case SPRING -> "ressort";
                case DAMPER -> "amortisseur";
                case SLICE -> Lang.raw("engine.flex.troncon");
                default -> built.name;
            };
            switch (pc.cls) {
                case CHAIN -> chains++;
                case SPRING -> springs++;
                case DAMPER -> dampers++;
                case SLICE -> slices++;
                default -> {
                }
            }
            Structure s = new Structure(e.newId(), sw, name, built.kind, pc.cls != RIGID && pc.cls != SLICE ? built.flags | Structure.F_THIN : built.flags, pc.built.voxels(), pc.built.states());
            s.gravityScale = built.gravity;
            s.linearDamping = built.linearDamping;
            s.angularDamping = pc.cls == CHAIN ? Math.max(built.angularDamping, 0.15f) : built.angularDamping;
            e.add(s, x0, y0, z0, id);
            pc.s = s;
        }
        Map<Long, Link> links = new LinkedHashMap<>();
        for (Map.Entry<Long, Integer> en : pieceOf.entrySet()) {
            long k = en.getKey();
            int a = en.getValue();
            Piece pa = pieces.get(a);
            int x = Shapes.unX(k), y = Shapes.unY(k), z = Shapes.unZ(k);
            for (int[] f : FACES) {
                long nk = Structure.key(x + f[0], y + f[1], z + f[2]);
                double fx = x + 0.5 + f[0] * 0.5, fy = y + 0.5 + f[1] * 0.5, fz = z + 0.5 + f[2] * 0.5;
                Integer b = pieceOf.get(nk);
                if (b != null) {
                    if (b <= a) {
                        continue;
                    }
                    Piece pb = pieces.get(b);
                    long pair = ((long) a << 32) | b;
                    Link l = links.computeIfAbsent(pair, q -> new Link());
                    int top = rank(pa.cls) >= rank(pb.cls) ? pa.cls : pb.cls;
                    l.kind = top;
                    l.x += fx;
                    l.y += fy;
                    l.z += fz;
                    l.n++;
                    continue;
                }
                if (pa.cls == RIGID || built.cells.containsKey(nk)) {
                    continue;
                }
                Material m = w.getBlockAt(x0 + x + f[0], y0 + y + f[1], z0 + z + f[2]).getType();
                if (!m.isSolid() || m == Material.BARRIER) {
                    continue;
                }
                pa.ax += fx;
                pa.ay += fy;
                pa.az += fz;
                pa.an++;
            }
        }
        Joints jt = e.joints;
        int joints = 0, anchors = 0;
        for (Map.Entry<Long, Link> en : links.entrySet()) {
            Piece pa = pieces.get((int) (en.getKey() >> 32));
            Piece pb = pieces.get((int) (en.getKey() & 0xFFFFFFFFL));
            Link l = en.getValue();
            double[] g = {l.x / l.n, l.y / l.n, l.z / l.n};
            connect(jt, pa.s, pb.s, l.kind, g, g.clone());
            joints++;
        }
        for (Piece pc : pieces) {
            if (pc.an == 0) {
                continue;
            }
            double[] g = {pc.ax / pc.an, pc.ay / pc.an, pc.az / pc.an};
            double[] world = {x0 + g[0], y0 + g[1], z0 + g[2]};
            connect(jt, pc.s, null, pc.cls == SLICE ? CHAIN : pc.cls, g, world);
            anchors++;
        }
        List<Structure> out = new ArrayList<>();
        for (Piece pc : pieces) {
            out.add(pc.s);
        }
        return new Result(out, chains, springs, dampers, slices, joints, anchors);
    }

    private static void connect(Joints jt, Structure a, Structure b, int cls, double[] ga, double[] gb) {
        switch (cls) {
            case CHAIN -> jt.grid(a, b, Joints.BALL, ga, gb, new float[] {0, 1, 0}, new float[] {0, 1, 0}, 0f, 0f, false);
            case SPRING -> jt.soft(a, b, Joints.ELASTIC, ga, gb, Joints.SPRING_HZ, Joints.SPRING_ZETA);
            case DAMPER -> jt.soft(a, b, Joints.ELASTIC, ga, gb, Joints.DAMPER_HZ, Joints.DAMPER_ZETA);
            default -> jt.soft(a, b, Joints.FLEX, ga, gb, Joints.SOFT_HZ, Joints.SOFT_ZETA);
        }
    }
}
