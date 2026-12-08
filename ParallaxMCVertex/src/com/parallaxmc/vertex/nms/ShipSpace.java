package com.parallaxmc.vertex.nms;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.Collision;
import com.parallaxmc.vertex.deck.Space;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class ShipSpace implements Space {
    private static final Direction.Axis[] AXES = {Direction.Axis.X, Direction.Axis.Y, Direction.Axis.Z};
    private final Engine engine;
    private Structure s;
    private Long2IntOpenHashMap cells;
    private final List<VoxelShape> found = new ArrayList<>();

    public ShipSpace(Engine engine) {
        this.engine = engine;
    }

    public ShipSpace bind(Structure s) {
        this.s = s;
        this.cells = s.cells();
        return this;
    }

    public static VoxelShape shape(BlockState st) {
        return Collision.shape(st);
    }

    public static VoxelShape shape(BlockState st, int o) {
        return Collision.shape(st, o);
    }

    private List<VoxelShape> gather(double x0, double y0, double z0, double x1, double y1, double z1) {
        found.clear();
        int ax = (int) Math.floor(x0), ay = (int) Math.floor(y0) - 1, az = (int) Math.floor(z0);
        int bx = (int) Math.floor(x1), by = (int) Math.floor(y1), bz = (int) Math.floor(z1);
        for (int gx = ax; gx <= bx; gx++) {
            for (int gy = ay; gy <= by; gy++) {
                for (int gz = az; gz <= bz; gz++) {
                    int i = cells.get(Structure.key(gx, gy, gz));
                    if (i < 0 || i >= s.n) {
                        continue;
                    }
                    VoxelShape sh = shape(s.states[i], s.o(i));
                    if (!sh.isEmpty()) {
                        found.add(sh.move(gx, gy, gz));
                    }
                }
            }
        }
        if (world) {
            terrain(x0, y0, z0, x1, y1, z1);
        }
        return found;
    }

    public boolean world = true;
    private final double[] w = new double[3];
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

    private void terrain(double x0, double y0, double z0, double x1, double y1, double z1) {
        double wx0 = Double.MAX_VALUE, wy0 = Double.MAX_VALUE, wz0 = Double.MAX_VALUE, wx1 = -Double.MAX_VALUE, wy1 = -Double.MAX_VALUE, wz1 = -Double.MAX_VALUE;
        for (int k = 0; k < 8; k++) {
            s.worldOfLocalGrid((float) ((k & 1) == 0 ? x0 : x1), (float) ((k & 2) == 0 ? y0 : y1), (float) ((k & 4) == 0 ? z0 : z1), w);
            wx0 = Math.min(wx0, w[0]);
            wy0 = Math.min(wy0, w[1]);
            wz0 = Math.min(wz0, w[2]);
            wx1 = Math.max(wx1, w[0]);
            wy1 = Math.max(wy1, w[1]);
            wz1 = Math.max(wz1, w[2]);
        }
        ServerLevel lv = s.world.level;
        for (int x = (int) Math.floor(wx0); x <= (int) Math.floor(wx1); x++) {
            for (int y = (int) Math.floor(wy0) - 1; y <= (int) Math.floor(wy1); y++) {
                for (int z = (int) Math.floor(wz0); z <= (int) Math.floor(wz1); z++) {
                    at.set(x, y, z);
                    BlockState st = lv.getBlockStateIfLoaded(at);
                    if (st == null || st.isAir() || engine.shadows != null && engine.shadows.casts(s.id, at.asLong())) {
                        continue;
                    }
                    VoxelShape sh = st.getCollisionShape(lv, at);
                    if (sh.isEmpty()) {
                        continue;
                    }
                    for (AABB a : sh.toAabbs()) {
                        double lx0 = Double.MAX_VALUE, ly0 = Double.MAX_VALUE, lz0 = Double.MAX_VALUE, lx1 = -Double.MAX_VALUE, ly1 = -Double.MAX_VALUE, lz1 = -Double.MAX_VALUE;
                        for (int k = 0; k < 8; k++) {
                            s.localGridOfWorld(x + ((k & 1) == 0 ? a.minX : a.maxX), y + ((k & 2) == 0 ? a.minY : a.maxY), z + ((k & 4) == 0 ? a.minZ : a.maxZ), w);
                            lx0 = Math.min(lx0, w[0]);
                            ly0 = Math.min(ly0, w[1]);
                            lz0 = Math.min(lz0, w[2]);
                            lx1 = Math.max(lx1, w[0]);
                            ly1 = Math.max(ly1, w[1]);
                            lz1 = Math.max(lz1, w[2]);
                        }
                        found.add(Shapes.create(lx0, ly0, lz0, lx1, ly1, lz1));
                    }
                }
            }
        }
    }

    @Override
    public double collide(int axis, double[] b, double dist) {
        if (dist == 0) {
            return 0;
        }
        double dx = axis == 0 ? dist : 0, dy = axis == 1 ? dist : 0, dz = axis == 2 ? dist : 0;
        List<VoxelShape> list = gather(Math.min(b[0], b[0] + dx), Math.min(b[1], b[1] + dy), Math.min(b[2], b[2] + dz), Math.max(b[3], b[3] + dx), Math.max(b[4], b[4] + dy), Math.max(b[5], b[5] + dz));
        if (list.isEmpty()) {
            return dist;
        }
        return Shapes.collide(AXES[axis], new AABB(b[0], b[1], b[2], b[3], b[4], b[5]), list, dist);
    }

    @Override
    public boolean climbable(double x, double y, double z) {
        int i = cells.get(Structure.key((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)));
        return i >= 0 && i < s.n && s.states[i].is(BlockTags.CLIMBABLE);
    }

    public boolean free(double[] b) {
        double e = 1e-7;
        for (VoxelShape sh : gather(b[0], b[1], b[2], b[3], b[4], b[5])) {
            for (AABB a : sh.toAabbs()) {
                if (a.maxX > b[0] + e && a.minX < b[3] - e && a.maxY > b[1] + e && a.minY < b[4] - e && a.maxZ > b[2] + e && a.minZ < b[5] - e) {
                    return false;
                }
            }
        }
        return true;
    }
}
