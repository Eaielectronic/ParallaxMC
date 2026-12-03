package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Orient;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class Collision {
    public static final int EMPTY = 0;
    public static final int FULL = 1;
    public static final int FIRST = 16;
    public static final int MAX_PARTS = 24;

    private static final Map<String, Integer> IDS = new ConcurrentHashMap<>();
    private static final List<byte[]> PARTS = new ArrayList<>();
    private static final Map<BlockState, VoxelShape[]> ROTATED = new ConcurrentHashMap<>();
    private static final Map<BlockState, int[]> CACHE = new ConcurrentHashMap<>();

    private Collision() {
    }

    public static boolean openPassage(BlockState st) {
        Block b = st.getBlock();
        return (b instanceof DoorBlock || b instanceof TrapDoorBlock) && st.hasProperty(BlockStateProperties.OPEN) && st.getValue(BlockStateProperties.OPEN);
    }

    public static VoxelShape shape(BlockState st) {
        if (openPassage(st) || st.is(BlockTags.CLIMBABLE)) {
            return Shapes.empty();
        }
        try {
            return st.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (RuntimeException e) {
            return Shapes.block();
        }
    }

    public static VoxelShape shape(BlockState st, int o) {
        if (o == 0) {
            return shape(st);
        }
        VoxelShape[] arr = ROTATED.computeIfAbsent(st, k -> new VoxelShape[Orient.COUNT]);
        if (arr[o] == null) {
            VoxelShape out = Shapes.empty();
            int[] m = Orient.M[o];
            for (AABB a : shape(st).toAabbs()) {
                double[] lo = {a.minX - 0.5, a.minY - 0.5, a.minZ - 0.5};
                double[] hi = {a.maxX - 0.5, a.maxY - 0.5, a.maxZ - 0.5};
                double[] mn = new double[3];
                double[] mx = new double[3];
                for (int r = 0; r < 3; r++) {
                    double u = 0;
                    double v = 0;
                    for (int c = 0; c < 3; c++) {
                        double k = m[r * 3 + c];
                        u += k * (k >= 0 ? lo[c] : hi[c]);
                        v += k * (k >= 0 ? hi[c] : lo[c]);
                    }
                    mn[r] = u + 0.5;
                    mx[r] = v + 0.5;
                }
                out = Shapes.or(out, Shapes.box(mn[0], mn[1], mn[2], mx[0], mx[1], mx[2]));
            }
            arr[o] = out.optimize();
        }
        return arr[o];
    }

    private static int q(double v, int max) {
        return Math.max(0, Math.min(max, (int) Math.round(v * 16.0)));
    }

    public static int id(BlockState st, int o) {
        if (o == 0) {
            int[] c = CACHE.get(st);
            if (c != null) {
                return c[0];
            }
        }
        List<AABB> boxes = shape(st, o).toAabbs();
        int id;
        if (boxes.isEmpty()) {
            id = EMPTY;
        } else {
            byte[] parts = new byte[Math.min(boxes.size(), MAX_PARTS) * 6];
            int n = 0;
            for (AABB a : boxes) {
                if (n >= MAX_PARTS) {
                    break;
                }
                int x0 = q(a.minX, 16);
                int y0 = q(a.minY, 32);
                int z0 = q(a.minZ, 16);
                int x1 = q(a.maxX, 16);
                int y1 = q(a.maxY, 32);
                int z1 = q(a.maxZ, 16);
                if (x1 <= x0 || y1 <= y0 || z1 <= z0) {
                    continue;
                }
                byte[] b = {(byte) x0, (byte) y0, (byte) z0, (byte) x1, (byte) y1, (byte) z1};
                System.arraycopy(b, 0, parts, n * 6, 6);
                n++;
            }
            if (n == 0) {
                id = EMPTY;
            } else if (n == 1 && parts[0] == 0 && parts[1] == 0 && parts[2] == 0 && parts[3] == 16 && parts[4] == 16 && parts[5] == 16) {
                id = FULL;
            } else {
                byte[] exact = Arrays.copyOf(parts, n * 6);
                String key = Base64.getEncoder().encodeToString(exact);
                id = IDS.computeIfAbsent(key, k -> {
                    synchronized (PARTS) {
                        PARTS.add(exact);
                        return FIRST + PARTS.size() - 1;
                    }
                });
            }
        }
        if (o == 0) {
            CACHE.put(st, new int[] {id});
        }
        return id;
    }

    public static void define(Cmd c, int id) {
        byte[] parts;
        synchronized (PARTS) {
            parts = PARTS.get(id - FIRST);
        }
        c.u8(Cmd.SHAPE_DEF).u16(id).u8(parts.length / 6);
        for (byte b : parts) {
            c.u8(b & 0xFF);
        }
    }
}
