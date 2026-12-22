package com.parallaxmc.engine;

import com.parallaxmc.engine.physics.Behavior;
import com.parallaxmc.engine.physics.Cruise;
import com.parallaxmc.engine.physics.SimWorld;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.joml.Quaternionf;

public final class Store {
    private Store() {
    }

    private static final Object WRITE = new Object();
    private static final AtomicLong ORDER = new AtomicLong();
    private static volatile boolean writing;
    private static long written;

    public static int save(Host plugin) {
        YamlConfiguration y = new YamlConfiguration();
        int n = fill(plugin, y);
        write(plugin, y, ORDER.incrementAndGet());
        return n;
    }

    public static void autosave(Host plugin) {
        if (writing) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        fill(plugin, y);
        long order = ORDER.incrementAndGet();
        writing = true;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                write(plugin, y, order);
            } finally {
                writing = false;
            }
        });
    }

    private static int fill(Host plugin, YamlConfiguration y) {
        int n = 0;
        for (SimWorld sw : plugin.engine.worlds.values()) {
            for (Structure s : sw.bodies.values()) {
                if (savable(s)) {
                    put(plugin, sw, s, y.createSection("s" + s.id));
                    n++;
                }
            }
        }
        plugin.engine.joints.save(y);
        Parked.write(y);
        return n;
    }

    private static boolean savable(Structure s) {
        return s.hasInfo || s.spawnPose != null;
    }

    public static int park(Host plugin, SimWorld sw) {
        List<Map<String, Object>> list = new ArrayList<>();
        Set<Integer> ids = new HashSet<>();
        YamlConfiguration tmp = new YamlConfiguration();
        for (Structure s : sw.bodies.values()) {
            if (savable(s)) {
                ConfigurationSection c = tmp.createSection("s" + s.id);
                put(plugin, sw, s, c);
                list.add(Parked.copy(c));
                ids.add(s.id);
            }
        }
        plugin.engine.joints.save(tmp);
        List<Map<String, Object>> joints = new ArrayList<>();
        for (Map<?, ?> j : tmp.getMapList("joints")) {
            if (j.get("a") instanceof Number a && ids.contains(a.intValue())) {
                Map<String, Object> m = new LinkedHashMap<>();
                for (Map.Entry<?, ?> en : j.entrySet()) {
                    m.put(String.valueOf(en.getKey()), en.getValue());
                }
                joints.add(m);
            }
        }
        Parked.put(sw.world, list, joints);
        for (Structure s : new ArrayList<>(sw.bodies.values())) {
            plugin.engine.park(s);
        }
        return list.size();
    }

    public static int unpark(Host plugin, World w) {
        int had = Parked.count(w.getName());
        YamlConfiguration y = Parked.take(w);
        if (y == null) {
            return 0;
        }
        int n = restore(plugin, y);
        if (n < had) {
            plugin.getLogger().warning(Lang.t("engine.store.monde_regenere", had - n));
        }
        return n;
    }

    private static void put(Host plugin, SimWorld sw, Structure s, ConfigurationSection c) {
        c.set("world", sw.world.getName());
        c.set("world-uid", sw.world.getUID().toString());
        c.set("name", s.name);
        c.set("kind", s.kind);
        c.set("flags", s.flags);
        c.set("gravity", s.gravityScale);
        c.set("linear-damping", s.linearDamping);
        c.set("angular-damping", s.angularDamping);
        if (s.hasInfo) {
            double[] o = new double[3];
            Structure.localToWorld(-s.comX, -s.comY, -s.comZ, s.px, s.py, s.pz, s.qx, s.qy, s.qz, s.qw, o);
            c.set("origin", List.of(o[0], o[1], o[2]));
            c.set("rotation", List.of((double) s.qx, (double) s.qy, (double) s.qz, (double) s.qw));
        } else {
            double[] p = s.spawnPose;
            c.set("origin", List.of(p[0], p[1], p[2]));
            c.set("rotation", List.of(p[3], p[4], p[5], p[6]));
        }
        if (s.behavior instanceof Behavior.Shuttle sh) {
            c.set("behavior", "shuttle");
            c.set("shuttle", List.of(sh.ox, sh.oy, sh.oz, sh.speed, (double) sh.pause));
        } else if (s.behavior instanceof Behavior.Spin sp) {
            c.set("behavior", "spin");
            c.set("omega", (double) sp.omega);
        } else if (s.behavior instanceof Cruise k) {
            c.set("behavior", "cruise");
            c.set("cruise", k.save());
        }
        if (s.aero != null && s.aero.hasHotAir()) {
            c.set("hot-air", List.of((double) s.aero.burner, (double) s.aero.amount()));
        }
        Map<BlockState, Integer> palette = new HashMap<>();
        List<String> pal = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.n; i++) {
            Integer idx = palette.get(s.states[i]);
            if (idx == null) {
                idx = pal.size();
                palette.put(s.states[i], idx);
                pal.add(CraftBlockData.createData(s.states[i]).getAsString());
            }
            sb.append(s.vx[i]).append(',').append(s.vy[i]).append(',').append(s.vz[i]).append(',').append(idx);
            if (s.orient[i] != 0) {
                sb.append(',').append(s.orient[i]);
            }
            sb.append(';');
        }
        List<String> at = new ArrayList<>();
        for (Structure.Attach a : s.attach) {
            at.add(a.voxel() + ":" + a.model() + ":" + a.dir());
        }
        if (!at.isEmpty()) {
            c.set("models", at);
        }
        c.set("id", s.id);
        if (!s.data.isEmpty()) {
            c.set("data", new LinkedHashMap<>(s.data));
        }
        if (s.plot > 0) {
            c.set("plot", s.plot);
            String yu = plugin.engine.yard == null ? null : plugin.engine.yard.siteUid(sw.world);
            if (yu != null) {
                c.set("yard-uid", yu);
            }
        }
        c.set("palette", pal);
        c.set("voxels", sb.toString());
    }

    private static void write(Host plugin, YamlConfiguration y, long order) {
        String text = y.saveToString();
        synchronized (WRITE) {
            if (order < written) {
                return;
            }
            written = order;
            try {
                File f = new File(plugin.getDataFolder(), "structures.yml");
                if (f.exists() && f.length() > 0) {
                    Files.copy(f.toPath(), new File(plugin.getDataFolder(), "structures.yml.bak").toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                File tmp = new File(plugin.getDataFolder(), "structures.yml.tmp");
                Files.writeString(tmp.toPath(), text, StandardCharsets.UTF_8);
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception ex) {
                plugin.getLogger().warning(Lang.t("engine.store.sauvegarde_impossible", ex));
            }
        }
    }

    public static int load(Host plugin) {
        File f = new File(plugin.getDataFolder(), "structures.yml");
        if (!f.exists()) {
            return 0;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        if (plugin.engine.yard != null) {
            for (String key : y.getKeys(false)) {
                ConfigurationSection c = y.getConfigurationSection(key);
                if (c != null) {
                    plugin.engine.yard.reserve(c.getInt("plot", -1));
                }
            }
        }
        return restore(plugin, y);
    }

    private static int restore(Host plugin, YamlConfiguration y) {
        int n = 0;
        int stale = 0;
        Map<Integer, Structure> byOld = new HashMap<>();
        List<ConfigurationSection> away = new ArrayList<>();
        for (String key : y.getKeys(false)) {
            ConfigurationSection c = y.getConfigurationSection(key);
            if (c == null) {
                continue;
            }
            World w = Bukkit.getWorld(c.getString("world", ""));
            if (w == null) {
                away.add(c);
                continue;
            }
            String wu = c.getString("world-uid", null);
            if (wu != null && !wu.equals(w.getUID().toString())) {
                stale++;
                continue;
            }
            try {
                List<String> pal = c.getStringList("palette");
                List<BlockState> states = new ArrayList<>();
                for (String p : pal) {
                    states.add(((CraftBlockData) Bukkit.createBlockData(p)).getState());
                }
                List<short[]> vox = new ArrayList<>();
                List<BlockState> vs = new ArrayList<>();
                for (String part : c.getString("voxels", "").split(";")) {
                    if (part.isEmpty()) {
                        continue;
                    }
                    String[] t = part.split(",");
                    vox.add(t.length > 4 ? new short[] {Short.parseShort(t[0]), Short.parseShort(t[1]), Short.parseShort(t[2]), Short.parseShort(t[4])} : new short[] {Short.parseShort(t[0]), Short.parseShort(t[1]), Short.parseShort(t[2])});
                    vs.add(states.get(Integer.parseInt(t[3])));
                }
                Engine e = plugin.engine;
                List<Structure.Attach> at = new ArrayList<>();
                for (String a : c.getStringList("models")) {
                    String[] t = a.split(":");
                    at.add(new Structure.Attach(Integer.parseInt(t[0]), t[1], t.length > 2 ? Integer.parseInt(t[2]) : -1));
                }
                Structure s = new Structure(e.newId(), e.world(w), legacyName(c.getString("name", "structure")), c.getInt("kind"), c.getInt("flags"), vox, vs, at);
                byOld.put(c.getInt("id", -1), s);
                s.gravityScale = (float) c.getDouble("gravity", 1);
                if (c.isConfigurationSection("data")) {
                    for (String k : c.getConfigurationSection("data").getKeys(false)) {
                        s.data.put(k, c.getConfigurationSection("data").getString(k));
                    }
                }
                s.linearDamping = (float) c.getDouble("linear-damping", 0);
                s.angularDamping = (float) c.getDouble("angular-damping", 0);
                String b = c.getString("behavior", "");
                if (b.equals("shuttle")) {
                    List<Double> v = c.getDoubleList("shuttle");
                    s.behavior = new Behavior.Shuttle(v.get(0), v.get(1), v.get(2), v.get(3), v.get(4).intValue());
                } else if (b.equals("spin")) {
                    s.behavior = new Behavior.Spin((float) c.getDouble("omega"));
                } else if (b.equals("cruise")) {
                    s.behavior = Cruise.load(c.getDoubleList("cruise"));
                }
                List<Double> air = c.getDoubleList("hot-air");
                if (s.aero != null && air.size() == 2) {
                    s.aero.restore(air.get(0).floatValue(), air.get(1).floatValue());
                }
                List<Double> o = c.getDoubleList("origin");
                List<Double> r = c.getDoubleList("rotation");
                e.add(s, o.get(0), o.get(1), o.get(2), new Quaternionf(r.get(0), r.get(1), r.get(2), r.get(3)));
                String yu = c.getString("yard-uid", null);
                if (c.getInt("plot", -1) > 0 && e.yard != null && (yu == null || yu.equals(e.yard.siteUid(w)))) {
                    e.yard.reclaim(s, c.getInt("plot"));
                }
                n++;
            } catch (RuntimeException ex) {
                plugin.getLogger().warning(Lang.t("engine.store.structure_illisible", key, ex));
            }
        }
        if (stale > 0) {
            plugin.getLogger().warning(Lang.t("engine.store.monde_regenere", stale));
        }
        if (!away.isEmpty()) {
            Parked.keep(plugin.engine, away, y.getMapList("joints"));
        }
        int j = plugin.engine.joints.load(y, byOld);
        if (j > 0) {
            plugin.getLogger().info(Lang.t("engine.store.liaison_rechargee", j));
        }
        return n;
    }

    static String legacyName(String n) {
        return switch (n) {
            case "assemblée", "assemblee" -> "assembled";
            case "débris" -> "debris";
            case "roue" -> "wheel";
            case "portique" -> "gantry";
            case "bascule" -> "seesaw";
            case "moulin" -> "windmill";
            case "nacelle" -> "gondola";
            case "pilier" -> "pillar";
            case "planche" -> "plank";
            case "porte" -> "door";
            case "cadre" -> "frame";
            case "goupille" -> "pin";
            case "grande roue" -> "ferris wheel";
            case "piste" -> "lane";
            case "camion" -> "truck";
            case "voiture" -> "car";
            case "fusee" -> "rocket";
            case "fusée" -> "rocket";
            case "sous-marin" -> "sub";
            case "radeau" -> "raft";
            case "bateau" -> "boat";
            case "navire" -> "ship";
            case "dirigeable" -> "airship";
            case "plateforme" -> "platform";
            case "ascenseur" -> "elevator";
            case "manege" -> "carousel";
            case "manège" -> "carousel";
            case "tour" -> "tower";
            case "boule" -> "ball";
            case "rampe" -> "ramp";
            case "mur" -> "wall";
            case "marches" -> "steps";
            case "avion" -> "plane";
            case "maison" -> "house";
            case "escalier" -> "stairs";
            case "peniche" -> "barge";
            case "péniche" -> "barge";
            case "pendule" -> "pendulum";
            case "montgolfiere" -> "balloon";
            case "montgolfière" -> "balloon";
            case "planeur" -> "glider";
            case "char" -> "tank";
            case "hors-bord" -> "speedboat";
            case "esquif" -> "skiff";
            default -> n;
        };
    }
}
