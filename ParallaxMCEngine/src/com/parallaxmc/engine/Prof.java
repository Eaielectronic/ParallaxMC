package com.parallaxmc.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Prof {
    private static final class Section {
        long total;
        long calls;
        long now;
        long worst;
    }

    private static final Map<String, Section> SECTIONS = new LinkedHashMap<>();

    private Prof() {
    }

    public static void tick() {
        for (Section v : SECTIONS.values()) {
            v.now = 0;
        }
    }

    public static long t() {
        return System.nanoTime();
    }

    public static void add(String name, long since) {
        long d = System.nanoTime() - since;
        Section v = SECTIONS.get(name);
        if (v == null) {
            v = new Section();
            SECTIONS.put(name, v);
        }
        v.total += d;
        v.calls++;
        v.now += d;
        v.worst = Math.max(v.worst, v.now);
    }

    public static List<String> report(long ticks, int top) {
        List<Map.Entry<String, Section>> all = new ArrayList<>(SECTIONS.entrySet());
        all.sort((a, b) -> Long.compare(b.getValue().total, a.getValue().total));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(top, all.size()); i++) {
            Section v = all.get(i).getValue();
            out.add(String.format("%s %.3f ms/tick, max %.1f ms (%d calls)", all.get(i).getKey(), v.total / 1e6 / Math.max(1, ticks), v.worst / 1e6, v.calls));
        }
        return out;
    }

    public static String slowest(int top) {
        List<Map.Entry<String, Section>> all = new ArrayList<>(SECTIONS.entrySet());
        all.sort((a, b) -> Long.compare(b.getValue().now, a.getValue().now));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(top, all.size()); i++) {
            sb.append(i == 0 ? "" : ", ").append(String.format("%s %.1f", all.get(i).getKey(), all.get(i).getValue().now / 1e6));
        }
        return sb.toString();
    }

    public static void reset() {
        SECTIONS.clear();
    }
}
