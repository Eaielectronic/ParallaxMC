package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.Collision;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class Bumps {
    private static final double SKIN = 0.04;

    private Bumps() {
    }

    static Vec3 out(Structure s, AABB box) {
        Quaternionf q = s.quat();
        double[] lc = new double[3];
        Vec3 c = box.getCenter();
        s.localGridOfWorld(c.x, c.y, c.z, lc);
        Matrix3f m = new Matrix3f().rotation(q).transpose();
        double hx = box.getXsize() / 2 - SKIN, hy = box.getYsize() / 2 - SKIN, hz = box.getZsize() / 2 - SKIN;
        double ex = Math.abs(m.m00) * hx + Math.abs(m.m10) * hy + Math.abs(m.m20) * hz;
        double ey = Math.abs(m.m01) * hx + Math.abs(m.m11) * hy + Math.abs(m.m21) * hz;
        double ez = Math.abs(m.m02) * hx + Math.abs(m.m12) * hy + Math.abs(m.m22) * hz;
        AABB local = new AABB(lc[0] - ex, lc[1] - ey, lc[2] - ez, lc[0] + ex, lc[1] + ey, lc[2] + ez);
        Vec3 push = cells(s, local);
        if (push == null) {
            return null;
        }
        Vector3f w = q.transform(new Vector3f((float) push.x, (float) push.y, (float) push.z));
        return new Vec3(w.x, w.y, w.z);
    }

    private static Vec3 cells(Structure s, AABB local) {
        Long2IntOpenHashMap cells = s.cells();
        Acc acc = new Acc();
        for (int x = (int) Math.floor(local.minX); x <= (int) Math.floor(local.maxX); x++) {
            for (int y = (int) Math.floor(local.minY); y <= (int) Math.floor(local.maxY); y++) {
                for (int z = (int) Math.floor(local.minZ); z <= (int) Math.floor(local.maxZ); z++) {
                    int i = cells.get(Structure.key(x, y, z));
                    if (i >= 0) {
                        for (AABB a : Collision.shape(s.states[i], s.o(i)).toAabbs()) {
                            acc.add(a.move(x, y, z), local);
                        }
                    }
                }
            }
        }
        return acc.result();
    }

    static Vec3 terrain(Level level, AABB box) {
        AABB b = box.deflate(SKIN);
        Acc acc = new Acc();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = (int) Math.floor(b.minX); x <= (int) Math.floor(b.maxX); x++) {
            for (int y = (int) Math.floor(b.minY); y <= (int) Math.floor(b.maxY); y++) {
                for (int z = (int) Math.floor(b.minZ); z <= (int) Math.floor(b.maxZ); z++) {
                    BlockState st = level.getBlockStateIfLoaded(p.set(x, y, z));
                    if (st == null || st.isAir()) {
                        continue;
                    }
                    for (AABB a : st.getCollisionShape(level, p).toAabbs()) {
                        acc.add(a.move(x, y, z), b);
                    }
                }
            }
        }
        return acc.result();
    }

    private static final class Acc {
        private double px, nx, py, ny, pz, nz;
        private boolean any;

        void add(AABB a, AABB box) {
            if (!a.intersects(box)) {
                return;
            }
            double[] d = {a.maxX - box.minX, -(box.maxX - a.minX), a.maxY - box.minY, -(box.maxY - a.minY), a.maxZ - box.minZ, -(box.maxZ - a.minZ)};
            int best = 0;
            for (int k = 1; k < 6; k++) {
                if (Math.abs(d[k]) < Math.abs(d[best])) {
                    best = k;
                }
            }
            double v = d[best];
            switch (best) {
                case 0 -> px = Math.max(px, v);
                case 1 -> nx = Math.min(nx, v);
                case 2 -> py = Math.max(py, v);
                case 3 -> ny = Math.min(ny, v);
                case 4 -> pz = Math.max(pz, v);
                default -> nz = Math.min(nz, v);
            }
            any = true;
        }

        Vec3 result() {
            return any ? new Vec3(px + nx, py + ny, pz + nz) : null;
        }
    }
}
