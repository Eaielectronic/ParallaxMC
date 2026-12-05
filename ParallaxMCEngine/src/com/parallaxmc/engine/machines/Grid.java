package com.parallaxmc.engine.machines;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

final class Grid<T> {
    private static final int SHIFT = 4;
    private final Long2ObjectOpenHashMap<List<T>> cells = new Long2ObjectOpenHashMap<>();

    void clear() {
        cells.clear();
    }

    boolean isEmpty() {
        return cells.isEmpty();
    }

    void add(T t, double x, double y, double z, double r) {
        int x0 = cell(x - r), x1 = cell(x + r), y0 = cell(y - r), y1 = cell(y + r), z0 = cell(z - r), z1 = cell(z + r);
        for (int cx = x0; cx <= x1; cx++) {
            for (int cy = y0; cy <= y1; cy++) {
                for (int cz = z0; cz <= z1; cz++) {
                    cells.computeIfAbsent(key(cx, cy, cz), k -> new ArrayList<>(4)).add(t);
                }
            }
        }
    }

    List<T> at(double x, double y, double z) {
        List<T> l = cells.get(key(cell(x), cell(y), cell(z)));
        return l == null ? List.of() : l;
    }

    void near(double x, double y, double z, double r, Consumer<T> out) {
        int x0 = cell(x - r), x1 = cell(x + r), y0 = cell(y - r), y1 = cell(y + r), z0 = cell(z - r), z1 = cell(z + r);
        for (int cx = x0; cx <= x1; cx++) {
            for (int cy = y0; cy <= y1; cy++) {
                for (int cz = z0; cz <= z1; cz++) {
                    List<T> l = cells.get(key(cx, cy, cz));
                    if (l != null) {
                        l.forEach(out);
                    }
                }
            }
        }
    }

    private static int cell(double v) {
        return (int) Math.floor(v) >> SHIFT;
    }

    private static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFL) << 42 | ((long) y & 0xFFFFFL) << 22 | ((long) z & 0x3FFFFFL);
    }
}
