package com.parallaxmc.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Prof {
    private static final Map<String, long[]> SECTIONS = new LinkedHashMap<>();

    private Prof() {
    }

    public static final int SAMPLE = 20;
    private static boolean on;

    public static void tick(int t) {
        on = t % SAMPLE == 0;
    }

    public static long t() {
        return on ? System.nanoTime() : 0L;
    }

    public static void add(String name, long since) {
        if (!on || since == 0L) {
            return;
        }
        long[] v = SECTIONS.computeIfAbsent(name, k -> new long[2]);
        v[0] += System.nanoTime() - since;
        v[1]++;
    }

    public static List<String> report(long ticks, int top) {
        List<Map.Entry<String, long[]>> all = new ArrayList<>(SECTIONS.entrySet());
        all.sort((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(top, all.size()); i++) {
            Map.Entry<String, long[]> en = all.get(i);
            out.add(String.format("%s %.3f ms/tick (%d calls)", en.getKey(), en.getValue()[0] / 1e6 / Math.max(1, ticks / SAMPLE), en.getValue()[1]));
        }
        return out;
    }

    public static void reset() {
        SECTIONS.clear();
    }
}
