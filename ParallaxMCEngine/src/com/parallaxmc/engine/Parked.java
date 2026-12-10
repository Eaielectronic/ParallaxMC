package com.parallaxmc.engine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

final class Parked {
    private record Bundle(String uid, List<Map<String, Object>> structures, List<Map<String, Object>> joints) {
    }

    private static final Map<String, Bundle> BY_WORLD = new HashMap<>();

    private Parked() {
    }

    static boolean isEmpty() {
        return BY_WORLD.isEmpty();
    }

    static int count(String world) {
        Bundle b = BY_WORLD.get(world);
        return b == null ? 0 : b.structures.size();
    }

    static void keep(Engine e, List<ConfigurationSection> sections, List<Map<?, ?>> joints) {
        Map<Integer, Integer> renum = new HashMap<>();
        Map<Integer, Bundle> owner = new HashMap<>();
        for (ConfigurationSection c : sections) {
            Bundle b = bundle(c.getString("world", ""), c.getString("world-uid", null));
            int id = e.newId();
            Map<String, Object> m = copy(c);
            m.put("id", id);
            b.structures.add(m);
            renum.put(c.getInt("id", -1), id);
            owner.put(id, b);
        }
        for (Map<?, ?> j : joints) {
            Integer a = j.get("a") instanceof Number n ? renum.get(n.intValue()) : null;
            int bo = j.get("b") instanceof Number n ? n.intValue() : -1;
            Integer b = bo < 0 ? Integer.valueOf(-1) : renum.get(bo);
            if (a == null || b == null) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            for (Map.Entry<?, ?> en : j.entrySet()) {
                m.put(String.valueOf(en.getKey()), en.getValue());
            }
            m.put("a", a);
            m.put("b", b);
            owner.get(a).joints.add(m);
        }
    }

    static void put(World w, List<Map<String, Object>> structures, List<Map<String, Object>> joints) {
        Bundle b = bundle(w.getName(), w.getUID().toString());
        b.structures.addAll(structures);
        b.joints.addAll(joints);
    }

    static YamlConfiguration take(World w) {
        Bundle b = BY_WORLD.remove(w.getName());
        if (b == null) {
            return null;
        }
        YamlConfiguration y = new YamlConfiguration();
        if (b.uid != null && !b.uid.equals(w.getUID().toString())) {
            return y;
        }
        fill(y, b);
        return y;
    }

    static void write(YamlConfiguration y) {
        if (BY_WORLD.isEmpty()) {
            return;
        }
        List<Map<?, ?>> all = new ArrayList<>(y.getMapList("joints"));
        for (Bundle b : BY_WORLD.values()) {
            for (Map<String, Object> m : b.structures) {
                y.createSection("s" + m.get("id"), m);
            }
            all.addAll(b.joints);
        }
        y.set("joints", all);
    }

    private static void fill(YamlConfiguration y, Bundle b) {
        for (Map<String, Object> m : b.structures) {
            y.createSection("s" + m.get("id"), m);
        }
        y.set("joints", new ArrayList<>(b.joints));
    }

    private static Bundle bundle(String world, String uid) {
        return BY_WORLD.computeIfAbsent(world, k -> new Bundle(uid, new ArrayList<>(), new ArrayList<>()));
    }

    static Map<String, Object> copy(ConfigurationSection c) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String k : c.getKeys(false)) {
            Object v = c.get(k);
            m.put(k, v instanceof ConfigurationSection sub ? copy(sub) : v);
        }
        return m;
    }
}
