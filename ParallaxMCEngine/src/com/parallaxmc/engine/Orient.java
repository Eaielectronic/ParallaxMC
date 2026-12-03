package com.parallaxmc.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.Direction;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Orient {
    public static final int COUNT = 24;
    public static final int[][] M = new int[COUNT][];
    public static final Quaternionf[] Q = new Quaternionf[COUNT];
    private static final int[][] MUL = new int[COUNT][COUNT];
    private static final int[] INV = new int[COUNT];
    private static final int[] UP = new int[6];

    static {
        List<int[]> all = new ArrayList<>();
        all.add(new int[] {1, 0, 0, 0, 1, 0, 0, 0, 1});
        int[][] gen = {{1, 0, 0, 0, 0, -1, 0, 1, 0}, {0, 0, 1, 0, 1, 0, -1, 0, 0}};
        for (int k = 0; k < all.size(); k++) {
            for (int[] g : gen) {
                int[] m = mul(g, all.get(k));
                boolean seen = false;
                for (int[] a : all) {
                    if (Arrays.equals(a, m)) {
                        seen = true;
                        break;
                    }
                }
                if (!seen) {
                    all.add(m);
                }
            }
        }
        for (int i = 0; i < COUNT; i++) {
            M[i] = all.get(i);
            Q[i] = quat(M[i]);
        }
        for (int a = 0; a < COUNT; a++) {
            for (int b = 0; b < COUNT; b++) {
                MUL[a][b] = find(mul(M[a], M[b]));
            }
            INV[a] = find(transpose(M[a]));
        }
        Direction[] dirs = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
        for (int d = 0; d < 6; d++) {
            int best = -1;
            for (int o = 0; o < COUNT; o++) {
                int[] up = apply(o, 0, 1, 0);
                if (up[0] == dirs[d].getStepX() && up[1] == dirs[d].getStepY() && up[2] == dirs[d].getStepZ()) {
                    if (best < 0 || angle(o) < angle(best)) {
                        best = o;
                    }
                }
            }
            UP[d] = best;
        }
    }

    private Orient() {
    }

    private static int[] mul(int[] a, int[] b) {
        int[] r = new int[9];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                int s = 0;
                for (int k = 0; k < 3; k++) {
                    s += a[i * 3 + k] * b[k * 3 + j];
                }
                r[i * 3 + j] = s;
            }
        }
        return r;
    }

    private static int[] transpose(int[] a) {
        return new int[] {a[0], a[3], a[6], a[1], a[4], a[7], a[2], a[5], a[8]};
    }

    private static int find(int[] m) {
        for (int i = 0; i < COUNT; i++) {
            if (M[i] != null && Arrays.equals(M[i], m)) {
                return i;
            }
        }
        throw new IllegalStateException("rotation hors table");
    }

    private static Quaternionf quat(int[] m) {
        Matrix3f mf = new Matrix3f(m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]);
        return new Quaternionf().setFromNormalized(mf).normalize();
    }

    private static float angle(int o) {
        return 2f * (float) Math.acos(Math.min(1f, Math.abs(Q[o].w)));
    }

    private static final int[] TURN = new int[6];

    static {
        int[][] q = {{1, 0, 0, 0, 0, -1, 0, 1, 0}, {0, 0, 1, 0, 1, 0, -1, 0, 0}, {0, -1, 0, 1, 0, 0, 0, 0, 1}};
        for (int ax = 0; ax < 3; ax++) {
            int plus = find(q[ax]);
            TURN[ax * 2] = plus;
            TURN[ax * 2 + 1] = INV[plus];
        }
    }

    public static int turn(Direction.Axis axis, boolean positive) {
        return TURN[axis.ordinal() * 2 + (positive ? 0 : 1)];
    }

    public static int mul(int a, int b) {
        return MUL[a][b];
    }

    public static int inv(int a) {
        return INV[a];
    }

    public static int[] apply(int o, int x, int y, int z) {
        int[] m = M[o];
        return new int[] {m[0] * x + m[1] * y + m[2] * z, m[3] * x + m[4] * y + m[5] * z, m[6] * x + m[7] * y + m[8] * z};
    }

    public static Direction apply(int o, Direction d) {
        int[] v = apply(o, d.getStepX(), d.getStepY(), d.getStepZ());
        return Direction.getApproximateNearest(v[0], v[1], v[2]);
    }

    public static int up(Direction localUp) {
        return UP[localUp.get3DDataValue()];
    }

    public static int upright(Quaternionf q) {
        Vector3f up = new Quaternionf(q).conjugate().transform(new Vector3f(0, 1, 0));
        return up(Direction.getApproximateNearest(up.x, up.y, up.z));
    }

    public static Quaternionf rot(Quaternionf q, int o) {
        return o == 0 ? q : new Quaternionf(q).mul(Q[o]);
    }

    public static Vector3f translation(int o, int x, int y, int z, float comX, float comY, float comZ, Quaternionf q) {
        if (o == 0) {
            return q.transform(new Vector3f(x - comX, y - comY, z - comZ));
        }
        Vector3f c = Q[o].transform(new Vector3f(-0.5f, -0.5f, -0.5f)).add(x + 0.5f - comX, y + 0.5f - comY, z + 0.5f - comZ);
        return q.transform(c);
    }
}
