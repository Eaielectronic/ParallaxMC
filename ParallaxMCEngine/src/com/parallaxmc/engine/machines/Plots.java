package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Orient;
import net.minecraft.core.BlockPos;

public final class Plots {
    private Plots() {
    }

    public static final int SPACING = 1024;

    public static final int BASE_Y = 96;

    public static int originX(int plot) {
        return plot * SPACING;
    }

    public static final int REGION = 4096;

    public static int region(int z) {
        return Math.floorDiv(z + REGION / 2, REGION);
    }

    public static BlockPos cell(int plot, int o, int x, int y, int z) {
        if (o == 0) {
            return new BlockPos(originX(plot) + x, BASE_Y + y, z);
        }
        int[] m = Orient.M[Orient.inv(o)];
        double cx = x + 0.5, cy = y + 0.5, cz = z + 0.5;
        int px = (int) Math.floor(m[0] * cx + m[1] * cy + m[2] * cz);
        int py = (int) Math.floor(m[3] * cx + m[4] * cy + m[5] * cz);
        int pz = (int) Math.floor(m[6] * cx + m[7] * cy + m[8] * cz);
        return new BlockPos(originX(plot) + px, BASE_Y + py, pz + o * REGION);
    }

    public static int[] local(int plot, int x, int y, int z) {
        int o = region(z);
        if (o < 0 || o >= Orient.COUNT) {
            o = 0;
        }
        double px = x - originX(plot) + 0.5, py = y - BASE_Y + 0.5, pz = z - o * REGION + 0.5;
        if (o == 0) {
            return new int[] {x - originX(plot), y - BASE_Y, z, 0};
        }
        int[] m = Orient.M[o];
        return new int[] {(int) Math.floor(m[0] * px + m[1] * py + m[2] * pz), (int) Math.floor(m[3] * px + m[4] * py + m[5] * pz), (int) Math.floor(m[6] * px + m[7] * py + m[8] * pz), o};
    }

    public static double[] localPoint(int plot, double x, double y, double z) {
        int o = region((int) Math.floor(z));
        if (o < 0 || o >= Orient.COUNT) {
            o = 0;
        }
        double px = x - originX(plot), py = y - BASE_Y, pz = z - o * REGION;
        if (o == 0) {
            return new double[] {px, py, pz};
        }
        int[] m = Orient.M[o];
        return new double[] {m[0] * px + m[1] * py + m[2] * pz, m[3] * px + m[4] * py + m[5] * pz, m[6] * px + m[7] * py + m[8] * pz};
    }

    public static double[] plotPoint(int plot, int o, double x, double y, double z) {
        if (o == 0) {
            return new double[] {originX(plot) + x, BASE_Y + y, z};
        }
        int[] m = Orient.M[Orient.inv(o)];
        return new double[] {originX(plot) + m[0] * x + m[1] * y + m[2] * z, BASE_Y + m[3] * x + m[4] * y + m[5] * z, m[6] * x + m[7] * y + m[8] * z + o * REGION};
    }

    public static int[] box(int plot, int o, int[] b) {
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (int k = 0; k < 8; k++) {
            BlockPos c = cell(plot, o, (k & 1) == 0 ? b[0] : b[3], (k & 2) == 0 ? b[1] : b[4], (k & 4) == 0 ? b[2] : b[5]);
            x0 = Math.min(x0, c.getX());
            y0 = Math.min(y0, c.getY());
            z0 = Math.min(z0, c.getZ());
            x1 = Math.max(x1, c.getX());
            y1 = Math.max(y1, c.getY());
            z1 = Math.max(z1, c.getZ());
        }
        return new int[] {x0, y0, z0, x1, y1, z1};
    }
}
