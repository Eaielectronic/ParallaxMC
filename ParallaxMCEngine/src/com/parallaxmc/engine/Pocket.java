package com.parallaxmc.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Set;

final class Pocket {
    private Pocket() {
    }

    static long[] compute(Set<Long> occupied, int n, short[] vx, short[] vy, short[] vz, int[] b) {
        int x0 = b[0], y0 = b[1], z0 = b[2], x1 = b[3], y1 = b[4], z1 = b[5];
        int w = x1 - x0 + 1;
        int d = z1 - z0 + 1;
        ArrayList<Long> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(Structure.key(vx[i], vy[i], vz[i]));
        }
        if ((long) w * d > 200_000) {
            return out.stream().mapToLong(Long::longValue).toArray();
        }
        boolean[] seen = new boolean[w * d];
        int[] queue = new int[w * d];
        for (int y = y0; y <= y1; y++) {
            Arrays.fill(seen, false);
            int head = 0;
            int tail = 0;
            for (int x = 0; x < w; x++) {
                for (int z = 0; z < d; z++) {
                    boolean border = x == 0 || z == 0 || x == w - 1 || z == d - 1;
                    if (border && !occupied.contains(Structure.key(x + x0, y, z + z0))) {
                        seen[x * d + z] = true;
                        queue[tail++] = x * d + z;
                    }
                }
            }
            while (head < tail) {
                int c = queue[head++];
                int cx = c / d;
                int cz = c % d;
                int[][] nb = {{cx + 1, cz}, {cx - 1, cz}, {cx, cz + 1}, {cx, cz - 1}};
                for (int[] q : nb) {
                    if (q[0] < 0 || q[1] < 0 || q[0] >= w || q[1] >= d) {
                        continue;
                    }
                    int qi = q[0] * d + q[1];
                    if (seen[qi] || occupied.contains(Structure.key(q[0] + x0, y, q[1] + z0))) {
                        continue;
                    }
                    seen[qi] = true;
                    queue[tail++] = qi;
                }
            }
            for (int x = 0; x < w; x++) {
                for (int z = 0; z < d; z++) {
                    if (!seen[x * d + z] && !occupied.contains(Structure.key(x + x0, y, z + z0))) {
                        out.add(Structure.key(x + x0, y, z + z0));
                    }
                }
            }
        }
        return out.stream().mapToLong(Long::longValue).toArray();
    }
}
