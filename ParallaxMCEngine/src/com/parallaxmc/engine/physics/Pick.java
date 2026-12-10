package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Orient;
import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Pick {
    public static final class Hit {
        public Structure s;
        public int voxel;
        public float[] local;
        public float[] normal;
        public double dist;
        public double[] world;
    }

    private Pick() {
    }

    private static final Map<BlockState, VoxelShape> OUTLINES = new IdentityHashMap<>();

    private static VoxelShape outline(BlockState st) {
        VoxelShape v = OUTLINES.get(st);
        if (v == null) {
            try {
                v = st.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            } catch (RuntimeException ex) {
                v = Shapes.block();
            }
            if (v.isEmpty() || v == Shapes.block()) {
                v = Shapes.block();
            }
            OUTLINES.put(st, v);
        }
        return v;
    }

    private static float[] clip(Structure s, int idx, int x, int y, int z, Vector3f o, Vector3f d, float reach) {
        VoxelShape shape = outline(s.states[idx]);
        if (shape == Shapes.block()) {
            return null;
        }
        int[] m = Orient.M[Orient.inv(s.o(idx))];
        float ox = o.x - x - 0.5f, oy = o.y - y - 0.5f, oz = o.z - z - 0.5f;
        Vec3 from = new Vec3(m[0] * ox + m[1] * oy + m[2] * oz + 0.5, m[3] * ox + m[4] * oy + m[5] * oz + 0.5, m[6] * ox + m[7] * oy + m[8] * oz + 0.5);
        Vec3 dir = new Vec3(m[0] * d.x + m[1] * d.y + m[2] * d.z, m[3] * d.x + m[4] * d.y + m[5] * d.z, m[6] * d.x + m[7] * d.y + m[8] * d.z);
        BlockHitResult r = shape.clip(from, from.add(dir.scale(reach)), BlockPos.ZERO);
        if (r == null) {
            return new float[0];
        }
        Direction n = Orient.apply(s.o(idx), r.getDirection());
        float t = (float) r.getLocation().subtract(from).dot(dir);
        return new float[] {t, n.getStepX(), n.getStepY(), n.getStepZ()};
    }

    public static Hit structures(SimWorld sw, double ex, double ey, double ez, double dx, double dy, double dz, double max) {
        return structures(sw, ex, ey, ez, dx, dy, dz, max, null);
    }

    public static Hit structures(SimWorld sw, double ex, double ey, double ez, double dx, double dy, double dz, double max, Predicate<BlockState> through) {
        Hit best = null;
        for (Structure s : sw.bodies.values()) {
            if (!s.hasInfo) {
                continue;
            }
            double cx = s.px - ex;
            double cy = s.py - ey;
            double cz = s.pz - ez;
            double along = cx * dx + cy * dy + cz * dz;
            double perp2 = cx * cx + cy * cy + cz * cz - along * along;
            if (perp2 > (s.radius + 1) * (s.radius + 1) || along < -s.radius - 1 || along > max + s.radius + 1) {
                continue;
            }
            Hit h = ray(s, ex, ey, ez, dx, dy, dz, best == null ? max : best.dist, through);
            if (h != null) {
                best = h;
            }
        }
        return best;
    }

    public static Hit ray(Structure s, double ex, double ey, double ez, double dx, double dy, double dz, double max) {
        return ray(s, ex, ey, ez, dx, dy, dz, max, null);
    }

    public static Hit ray(Structure s, double ex, double ey, double ez, double dx, double dy, double dz, double max, Predicate<BlockState> through) {
        Quaternionf inv = s.quat().conjugate();
        Vector3f o = inv.transform(new Vector3f((float) (ex - s.px), (float) (ey - s.py), (float) (ez - s.pz))).add(s.comX, s.comY, s.comZ);
        Vector3f d = inv.transform(new Vector3f((float) dx, (float) dy, (float) dz)).normalize();
        int x = (int) Math.floor(o.x);
        int y = (int) Math.floor(o.y);
        int z = (int) Math.floor(o.z);
        int sx = d.x > 0 ? 1 : -1;
        int sy = d.y > 0 ? 1 : -1;
        int sz = d.z > 0 ? 1 : -1;
        float tdx = Math.abs(1f / (Math.abs(d.x) < 1e-9f ? 1e-9f : d.x));
        float tdy = Math.abs(1f / (Math.abs(d.y) < 1e-9f ? 1e-9f : d.y));
        float tdz = Math.abs(1f / (Math.abs(d.z) < 1e-9f ? 1e-9f : d.z));
        float tx = (d.x > 0 ? (x + 1 - o.x) : (o.x - x)) * tdx;
        float ty = (d.y > 0 ? (y + 1 - o.y) : (o.y - y)) * tdy;
        float tz = (d.z > 0 ? (z + 1 - o.z) : (o.z - z)) * tdz;
        float t = 0f;
        int axis = -1;
        Long2IntOpenHashMap cells = s.cells();
        for (int step = 0; step < 512 && t <= max; step++) {
            int idx = cells.get(Structure.key(x, y, z));
            float[] exact = idx >= 0 && (through == null || !through.test(s.states[idx])) ? clip(s, idx, x, y, z, o, d, (float) max + 2f) : null;
            if (exact != null && exact.length > 0 && exact[0] <= max) {
                Hit h = new Hit();
                h.s = s;
                h.voxel = idx;
                h.dist = exact[0];
                h.local = new float[] {o.x + d.x * exact[0], o.y + d.y * exact[0], o.z + d.z * exact[0]};
                h.normal = new float[] {exact[1], exact[2], exact[3]};
                h.world = new double[3];
                s.worldOfLocalGrid(h.local[0], h.local[1], h.local[2], h.world);
                return h;
            }
            if (idx >= 0 && axis >= 0 && exact == null && (through == null || !through.test(s.states[idx]))) {
                Hit h = new Hit();
                h.s = s;
                h.voxel = idx;
                h.dist = t;
                h.local = new float[] {o.x + d.x * t, o.y + d.y * t, o.z + d.z * t};
                h.normal = new float[3];
                h.normal[axis] = axis == 0 ? -sx : axis == 1 ? -sy : -sz;
                h.world = new double[3];
                s.worldOfLocalGrid(h.local[0], h.local[1], h.local[2], h.world);
                return h;
            }
            if (tx < ty && tx < tz) {
                t = tx;
                tx += tdx;
                x += sx;
                axis = 0;
            } else if (ty < tz) {
                t = ty;
                ty += tdy;
                y += sy;
                axis = 1;
            } else {
                t = tz;
                tz += tdz;
                z += sz;
                axis = 2;
            }
        }
        return null;
    }
}
