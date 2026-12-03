package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.function.Predicate;
import net.minecraft.world.level.block.state.BlockState;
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
            if (idx >= 0 && axis >= 0 && (through == null || !through.test(s.states[idx]))) {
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
