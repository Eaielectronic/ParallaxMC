package com.parallaxmc.render;

import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Keys;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Meta;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.Pick;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.player.Session;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Goggles implements Listener {
    public static final int FORCES = 0;
    public static final int CONTACTS = 1;
    public static final int LIGHT = 2;
    public static final String[] MODES = {"forces", "contacts", "light"};
    public static final int MAX_BODIES = 4;
    public static final int MAX_CONTACTS = 24;
    public static final int MAX_KNODES = 64;
    public static final double RANGE = 24;
    public static final int EVERY = 2;

    public record Shape(boolean text, double x, double y, double z, BlockState state, int glow, Vector3f t, Quaternionf q, Vector3f scale, String label) {
    }

    public static final class Group {
        public final List<Integer> blocks = new ArrayList<>();
        public final List<Integer> texts = new ArrayList<>();
        public final List<Shape> lastBlocks = new ArrayList<>();
        public final List<Shape> lastTexts = new ArrayList<>();
        public int shownBlocks;
        public int shownTexts;
        public int[] mounted = new int[0];
        public boolean riding;
    }

    public static final class Pool {
        public World world;
        public final Group free = new Group();
        public final Map<Integer, Group> bound = new HashMap<>();
    }

    public static final class Held {
        public final Vector3f ema = new Vector3f();
        public final Vector3f shown = new Vector3f();
        public boolean init;
        public int seen;
    }

    public static final class Touch {
        public final Vector3f at = new Vector3f();
        public final Vector3f normal = new Vector3f();
        public float force;
        public boolean body;
        public int missing;
    }

    private final Host plugin;
    private final NamespacedKey modeKey;
    private final NamespacedKey itemKey;
    private final Map<UUID, Pool> pools = new HashMap<>();
    private final Map<Long, Held> held = new HashMap<>();
    private final Map<Integer, List<Touch>> touches = new HashMap<>();
    public final BlockState cyan;
    private final BlockState red;
    public final BlockState green;
    private final BlockState orange;
    private final BlockState yellow;
    private final BlockState white;
    private final BlockState gold;
    public final BlockState glass;
    private int clock;
    private int now;

    public Goggles(Host plugin) {
        this.plugin = plugin;
        this.modeKey = Keys.of("goggles_mode");
        this.itemKey = Keys.of("goggles");
        cyan = state(Material.LIGHT_BLUE_CONCRETE);
        red = state(Material.RED_CONCRETE);
        green = state(Material.LIME_CONCRETE);
        orange = state(Material.ORANGE_CONCRETE);
        yellow = state(Material.YELLOW_CONCRETE);
        white = state(Material.WHITE_CONCRETE);
        gold = state(Material.GOLD_BLOCK);
        glass = state(Material.GLASS);
    }

    private static BlockState state(Material m) {
        return ((CraftBlockData) m.createBlockData()).getState();
    }

    public ItemStack item() {
        ItemStack it = new ItemStack(Material.GOLDEN_HELMET);
        ItemMeta m = it.getItemMeta();
        m.setDisplayName(ChatColor.RESET + "" + ChatColor.GOLD + Lang.raw("render.goggles.name"));
        m.setLore(List.of(ChatColor.GRAY + Lang.raw("render.goggles.porter_sur_tete"), ChatColor.GRAY + Lang.raw("render.goggles.shift_molette_changer_mode"), ChatColor.GRAY + Lang.raw("render.goggles.forces_contacts_leger")));
        m.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        m.setUnbreakable(true);
        it.setItemMeta(m);
        return it;
    }

    public static boolean worn(Player p) {
        ItemStack h = p.getInventory().getHelmet();
        return h != null && h.hasItemMeta() && h.getItemMeta().getPersistentDataContainer().has(Keys.of("goggles"), PersistentDataType.BYTE);
    }

    public boolean wearing(Player p) {
        ItemStack h = p.getInventory().getHelmet();
        return h != null && h.hasItemMeta() && h.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    public int mode(Player p) {
        Integer m = p.getPersistentDataContainer().get(modeKey, PersistentDataType.INTEGER);
        return m == null ? FORCES : Math.floorMod(m, MODES.length);
    }

    public void setMode(Player p, int m) {
        p.getPersistentDataContainer().set(modeKey, PersistentDataType.INTEGER, Math.floorMod(m, MODES.length));
        p.sendActionBar(Component.text(Lang.t("render.goggles.lunettes_mode", MODES[mode(p)]), NamedTextColor.GOLD));
    }

    @EventHandler(ignoreCancelled = true)
    public void onScroll(PlayerItemHeldEvent ev) {
        Player p = ev.getPlayer();
        if (!p.isSneaking() || !wearing(p)) {
            return;
        }
        int d = ev.getNewSlot() - ev.getPreviousSlot();
        if (d == 8) {
            d = -1;
        } else if (d == -8) {
            d = 1;
        }
        ev.setCancelled(true);
        setMode(p, mode(p) + (d > 0 ? 1 : -1));
    }

    private static final int WORN_EVERY = 10;
    private final Map<UUID, Boolean> worn = new HashMap<>();

    public void tick(SimWorld sw) {
        clock++;
        now = sw.tick;
        List<Integer> watch = new ArrayList<>();
        for (Player p : sw.world.getPlayers()) {
            Lang.set(p);
            Pool pool = pools.computeIfAbsent(p.getUniqueId(), k -> new Pool());
            Session v = plugin.engine.sessions.get(p);
            if (pool.world != p.getWorld()) {
                pools.put(p.getUniqueId(), pool = new Pool());
                pool.world = p.getWorld();
                if (v != null) {
                    v.extraRiders.clear();
                }
            }
            Frame out = new Frame();
            Boolean wore = worn.get(p.getUniqueId());
            boolean on;
            if (wore == null || sw.tick % WORN_EVERY == 0) {
                on = wearing(p);
                worn.put(p.getUniqueId(), on);
            } else {
                on = wore;
            }
            if (!on && pool.bound.isEmpty() && wore != null && !wore) {
                continue;
            }
            int mode = mode(p);
            if (!on || mode == LIGHT) {
                clearAll(sw, p, pool, v, out);
            }
            if (on) {
                Block tb = layers.isEmpty() ? null : p.getTargetBlockExact(8);
                List<Structure> near = nearby(sw, p);
                if (mode == CONTACTS) {
                    for (Structure s : near) {
                        if (!watch.contains(s.id)) {
                            watch.add(s.id);
                        }
                    }
                }
                if (mode == LIGHT) {
                    if (sw.tick % 5 == 0) {
                        String told = null;
                        for (Layer layer : layers) {
                            told = told == null ? layer.describe(p, tb) : told;
                        }
                        if (told != null) {
                            p.sendActionBar(Component.text(told, NamedTextColor.GOLD));
                        } else if (!near.isEmpty()) {
                            p.sendActionBar(Component.text(summary(sw, near.get(0), false).replace('\n', ' '), NamedTextColor.AQUA));
                        }
                    }
                } else if (sw.tick % EVERY == 0) {
                    Map<Integer, List<Shape>> groups = new HashMap<>();
                    boolean first = true;
                    for (Structure s : near) {
                        List<Shape> shapes = new ArrayList<>();
                        if (mode == FORCES) {
                            forces(s, shapes, first);
                        } else {
                            contacts(sw, s, shapes);
                        }
                        shapes.add(new Shape(true, 0, top(s), 0, null, 0, new Vector3f(), null, null, summary(sw, s, mode == CONTACTS)));
                        groups.put(s.id, shapes);
                        first = false;
                    }
                    for (Integer id : new ArrayList<>(pool.bound.keySet())) {
                        if (!groups.containsKey(id)) {
                            dropGroup(sw, p, pool, v, id, out);
                        }
                    }
                    for (Map.Entry<Integer, List<Shape>> en : groups.entrySet()) {
                        Structure s = sw.bodies.get(en.getKey());
                        boolean ride = plugin.engine.passengers && v != null && v.spawned.contains(s) && !s.solid;
                        Group was = pool.bound.get(s.id);
                        if (was != null && was.riding != ride) {
                            dropGroup(sw, p, pool, v, s.id, out);
                        }
                        pool.bound.computeIfAbsent(s.id, k -> new Group()).riding = ride;
                        if (!ride) {
                            List<Shape> abs = new ArrayList<>();
                            for (Shape sh : en.getValue()) {
                                abs.add(new Shape(sh.text(), s.px + sh.x(), s.py + sh.y(), s.pz + sh.z(), sh.state(), sh.glow(), sh.t(), sh.q(), sh.scale(), sh.label()));
                            }
                            Group g = pool.bound.computeIfAbsent(s.id, k -> new Group());
                            flush(p, g, abs, null, out);
                            continue;
                        }
                        Group g = pool.bound.computeIfAbsent(s.id, k -> new Group());
                        flush(p, g, en.getValue(), s, out);
                        mount(s, v, g, out);
                    }
                    List<Shape> free = new ArrayList<>();
                    for (Layer layer : layers) {
                        layer.shapes(p, tb, free);
                    }
                    flush(p, pool.free, free, null, out);
                }
            }
            if (!out.isEmpty()) {
                Net.send(Net.handle(p), out);
            }
        }
        if (!watch.isEmpty()) {
            Cmd c = sw.cmd();
            c.u8(27).u16(watch.size());
            for (int id : watch) {
                c.i32(id);
            }
        }
        if (sw.tick % 200 == 0) {
            pools.keySet().removeIf(u -> Bukkit.getPlayer(u) == null);
            held.values().removeIf(h -> clock - h.seen > 200);
            touches.keySet().removeIf(id -> !sw.bodies.containsKey(id));
        }
    }

    private void clearAll(SimWorld sw, Player p, Pool pool, Session v, Frame out) {
        for (Integer id : new ArrayList<>(pool.bound.keySet())) {
            dropGroup(sw, p, pool, v, id, out);
        }
        flush(p, pool.free, List.of(), null, out);
    }

    private void dropGroup(SimWorld sw, Player p, Pool pool, Session v, int id, Frame out) {
        Group g = pool.bound.remove(id);
        if (g == null) {
            return;
        }
        flush(p, g, List.of(), null, out);
        if (v != null && v.extraRiders.remove(id) != null) {
            Structure s = sw.bodies.get(id);
            if (s != null && v.spawned.contains(s)) {
                out.add(Net.passengers(s.rootId, s.riderIds));
            }
        }
    }

    private void mount(Structure s, Session v, Group g, Frame out) {
        int[] ids = new int[g.shownBlocks + g.shownTexts];
        for (int i = 0; i < g.shownBlocks; i++) {
            ids[i] = g.blocks.get(i);
        }
        for (int i = 0; i < g.shownTexts; i++) {
            ids[g.shownBlocks + i] = g.texts.get(i);
        }
        if (Arrays.equals(ids, g.mounted) && now % 40 != 0) {
            return;
        }
        g.mounted = ids;
        v.extraRiders.put(s.id, ids);
        out.add(Net.passengers(s.rootId, v.riders(s)));
    }

    private static List<Structure> nearby(SimWorld sw, Player p) {
        List<Structure> out = new ArrayList<>();
        double px = p.getLocation().getX(), py = p.getLocation().getY(), pz = p.getLocation().getZ();
        List<double[]> d = new ArrayList<>();
        for (Structure s : sw.bodies.values()) {
            if (!s.hasInfo || s.kind != Structure.DYNAMIC) {
                continue;
            }
            double dx = s.px - px, dy = s.py - py, dz = s.pz - pz;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz) - s.radius + ((s.flags & Structure.F_ROUND) != 0 ? 12 : 0);
            if (dist < RANGE) {
                d.add(new double[] {dist, s.id});
            }
        }
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection();
        Pick.Hit h = Pick.structures(sw, eye.getX(), eye.getY(), eye.getZ(), dir.getX(), dir.getY(), dir.getZ(), 32);
        if (h != null) {
            for (double[] e : d) {
                if ((int) e[1] == h.s.id) {
                    e[0] = -1;
                }
            }
        }
        d.sort((a, b) -> Double.compare(a[0], b[0]));
        for (int i = 0; i < Math.min(MAX_BODIES, d.size()); i++) {
            out.add(sw.bodies.get((int) d.get(i)[1]));
        }
        return out;
    }

    private static float top(Structure s) {
        int max = 0;
        for (int i = 0; i < s.n; i++) {
            max = Math.max(max, s.vy[i]);
        }
        return max + 1 - s.comY + 1.1f;
    }

    private Vector3f steady(long key, Vector3f target, float alpha, float rel, float abs) {
        Held h = held.computeIfAbsent(key, k -> new Held());
        h.seen = clock;
        if (!h.init) {
            h.ema.set(target);
            h.shown.set(target);
            h.init = true;
            return new Vector3f(h.shown);
        }
        h.ema.lerp(target, alpha);
        float tol = Math.max(abs, rel * h.shown.length());
        if (h.ema.distance(h.shown) > tol) {
            h.shown.set(h.ema);
        }
        return new Vector3f(h.shown);
    }

    private static long key(Structure s, int kind) {
        return ((long) s.id << 8) | kind;
    }

    private static Shape cube(double x, double y, double z, float size, BlockState st, int glow) {
        float q = Math.round(size * 40f) / 40f;
        return new Shape(false, Math.round(x * 64) / 64.0, Math.round(y * 64) / 64.0, Math.round(z * 64) / 64.0, st, glow, new Vector3f(-q / 2), new Quaternionf(), new Vector3f(q), null);
    }

    public interface Layer {
        default String describe(Player p, Block target) {
            return null;
        }

        default void shapes(Player p, Block target, List<Shape> out) {
        }
    }

    public final List<Layer> layers = new ArrayList<>();

    public void arrow(List<Shape> out, double x, double y, double z, Vector3f dir, float len, float w, BlockState st, int glow) {
        if (len < 0.08f || dir.lengthSquared() < 1e-8f) {
            return;
        }
        Vector3f d = new Vector3f(dir).normalize();
        int count = len < 0.8f ? 3 : len < 1.6f ? 5 : 8;
        float size = Math.max(0.07f, w * 1.3f);
        for (int k = 0; k < count; k++) {
            float f = len * (k + 0.5f) / (count + 0.6f);
            out.add(cube(x + d.x * f, y + d.y * f, z + d.z * f, size * (0.75f + 0.25f * k / Math.max(1, count - 1)), st, glow));
        }
        float tip = Math.min(0.34f, size * 2.6f);
        out.add(cube(x + d.x * len, y + d.y * len, z + d.z * len, tip, st, glow));
    }

    private void arc(List<Shape> out, double x, double y, double z, Vector3f axis, float radius, float w, BlockState st, int glow) {
        Vector3f a = new Vector3f(axis).normalize();
        Vector3f u = Math.abs(a.y) < 0.9f ? new Vector3f(0, 1, 0).cross(a).normalize() : new Vector3f(1, 0, 0).cross(a).normalize();
        Vector3f v = new Vector3f(a).cross(u).normalize();
        int segs = 14;
        for (int k = 0; k < segs; k++) {
            double t = Math.PI * 2 * k / segs;
            Vector3f p = new Vector3f(u).mul((float) Math.cos(t) * radius).add(new Vector3f(v).mul((float) Math.sin(t) * radius));
            float grow = (float) k / (segs - 1);
            out.add(cube(x + p.x, y + p.y, z + p.z, w * (0.8f + grow * 2.4f), st, glow));
        }
    }

    private static Shape tag(double x, double y, double z, String text) {
        return new Shape(true, x, y, z, null, 0, new Vector3f(), null, new Vector3f(0.5f), text);
    }

    private void forces(Structure s, List<Shape> out, boolean labels) {
        float m = Math.max(s.mass, 1f);
        out.add(cube(0, 0, 0, 0.24f, gold, Editor.YELLOW));
        Vector3f vel = steady(key(s, 1), new Vector3f(s.lx, s.ly, s.lz), 0.35f, 0.06f, 0.08f);
        float speed = vel.length();
        if (speed > 0.2f) {
            float len = Math.min(5f, 0.6f + speed * 0.3f);
            Vector3f dir = new Vector3f(vel).normalize();
            arrow(out, dir.x * 0.3, dir.y * 0.3, dir.z * 0.3, dir, len, 0.1f, cyan, Editor.CYAN);
            if (labels) {
                Vector3f tip = new Vector3f(dir).mul(len + 0.75f);
                out.add(tag(tip.x, tip.y + 0.2, tip.z, String.format("§b%.0f km/h", Math.round(speed * 3.6f / 2f) * 2f)));
            }
        }
        arrow(out, 0, -0.3, 0, new Vector3f(0, -1, 0), 1.5f, 0.1f, red, Editor.RED);
        if (labels) {
            out.add(tag(0, -2.25, 0, "§c" + Lang.raw("render.goggles.weight") + " " + force(m * 9.81)));
        }
        if (s.aero != null) {
            float lift = steady(key(s, 2), new Vector3f(s.aero.liftTonnes(s) * 1000f, 0, 0), 0.25f, 0.03f, 5f).x;
            if (lift > 0) {
                boolean flies = lift >= m;
                float len = Math.max(0.3f, Math.min(4f, 1.5f * lift / m));
                arrow(out, 0, 0.25, 0, new Vector3f(0, 1, 0), len, 0.1f, flies ? green : orange, flies ? Editor.GREEN : Editor.ORANGE);
                if (labels) {
                    out.add(tag(0, 0.75 + len, 0, (flies ? "§a" : "§6") + "Portance " + force(lift * 9.81)));
                }
            }
        }
        if (s.vehicle != null && Math.abs(s.throttle) > 0.01f) {
            Quaternionf q = s.quat();
            for (int k = 0; k < s.vehicle.props.length; k++) {
                int i = s.vehicle.props[k];
                Vector3f dir = q.transform(new Vector3f(s.vehicle.propDir[k])).mul(Math.signum(s.throttle));
                Vector3f at = q.transform(new Vector3f(s.vx[i] + 0.5f - s.comX, s.vy[i] + 0.5f - s.comY, s.vz[i] + 0.5f - s.comZ));
                arrow(out, at.x, at.y, at.z, dir, 0.7f + 1.1f * Math.abs(s.throttle), 0.08f, yellow, Editor.YELLOW);
            }
        }
        Vector3f w = steady(key(s, 3), new Vector3f(s.ax, s.ay, s.az), 0.3f, 0.08f, 0.1f);
        if (w.length() > 0.25f) {
            float radius = Math.max(0.9f, Math.min(2.6f, s.radius * 0.55f));
            arc(out, 0, 0, 0, w, radius, 0.06f, white, Editor.WHITE);
        }
    }

    private void contacts(SimWorld sw, Structure s, List<Shape> out) {
        List<Touch> list = touches.computeIfAbsent(s.id, k -> new ArrayList<>());
        double[] c = sw.contacts.get(s.id);
        int n = c == null ? 0 : c.length / 8;
        boolean[] used = new boolean[list.size()];
        List<Touch> fresh = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            Vector3f at = new Vector3f((float) (c[k * 8] - s.px), (float) (c[k * 8 + 1] - s.py), (float) (c[k * 8 + 2] - s.pz));
            Vector3f nrm = new Vector3f((float) c[k * 8 + 3], (float) c[k * 8 + 4], (float) c[k * 8 + 5]);
            float f = (float) c[k * 8 + 6];
            int best = -1;
            float bd = 0.45f;
            for (int j = 0; j < list.size(); j++) {
                float dd = list.get(j).at.distance(at);
                if (!used[j] && dd < bd) {
                    bd = dd;
                    best = j;
                }
            }
            if (best >= 0) {
                Touch t = list.get(best);
                used[best] = true;
                t.at.lerp(at, 0.35f);
                t.normal.lerp(nrm, 0.35f).normalize();
                t.force += (f - t.force) * 0.3f;
                t.body = c[k * 8 + 7] > 0;
                t.missing = 0;
            } else {
                Touch t = new Touch();
                t.at.set(at);
                t.normal.set(nrm);
                t.force = f;
                t.body = c[k * 8 + 7] > 0;
                fresh.add(t);
            }
        }
        for (int j = list.size() - 1; j >= 0; j--) {
            if (!used[j]) {
                Touch t = list.get(j);
                t.missing++;
                t.force *= 0.6f;
                if (t.missing > 5) {
                    list.remove(j);
                }
            }
        }
        list.addAll(fresh);
        list.sort((a, b) -> Float.compare(b.force, a.force));
        float weight = Math.max(s.mass, 1f) * 19.62f;
        for (int k = 0; k < Math.min(MAX_CONTACTS, list.size()); k++) {
            Touch t = list.get(k);
            float share = t.force / weight;
            BlockState st = share > 0.5f ? red : share > 0.15f ? orange : t.body ? cyan : green;
            int glow = share > 0.5f ? Editor.RED : share > 0.15f ? Editor.ORANGE : t.body ? Editor.CYAN : Editor.GREEN;
            float size = Math.round((0.16f + Math.min(0.3f, share * 0.5f)) * 20f) / 20f;
            Vector3f nn = new Vector3f(t.normal).normalize();
            Vector3f at = new Vector3f(Math.round(t.at.x * 16f) / 16f, Math.round(t.at.y * 16f) / 16f, Math.round(t.at.z * 16f) / 16f);
            out.add(cube(at.x, at.y, at.z, size, st, glow));
            if (share > 0.05f) {
                float len = Math.round(Math.min(1.8f, 0.4f + share * 1.8f) * 5f) / 5f;
                arrow(out, at.x + nn.x * size, at.y + nn.y * size, at.z + nn.z * size, nn, len, 0.05f, st, glow);
            }
        }
    }

    private String summary(SimWorld sw, Structure s, boolean contacts) {
        Vector3f vel = steady(key(s, 1), new Vector3f(s.lx, s.ly, s.lz), 0.35f, 0.06f, 0.08f);
        Vector3f w = steady(key(s, 3), new Vector3f(s.ax, s.ay, s.az), 0.3f, 0.08f, 0.1f);
        float speed = vel.length();
        double ek = 0.5 * s.mass * speed * speed;
        StringBuilder sb = new StringBuilder();
        sb.append("§e§l").append(s.name).append(" §7#").append(s.id).append('\n');
        float shownSpeed = Math.round(speed * 2f) / 2f;
        sb.append(String.format("§b%.1f m/s §7(%.0f km/h) §f%.1f t\n", shownSpeed, Math.round(speed * 3.6f / 2f) * 2f, s.mass / 1000f));
        sb.append(String.format(Lang.raw("render.goggles.energie_rotation_rad"), energy(Math.round(ek / Math.pow(10, Math.max(0, Math.floor(Math.log10(Math.max(1, ek))) - 1))) * Math.pow(10, Math.max(0, Math.floor(Math.log10(Math.max(1, ek))) - 1))), Math.round(w.length() * 2f) / 2f));
        if (s.aero != null) {
            sb.append("\n§a" + Lang.f("render.goggles.max_lift", s.aero.liftTonnes(s)));
        }
        if (contacts) {
            List<Touch> list = touches.get(s.id);
            int n = 0;
            double total = 0;
            if (list != null) {
                for (Touch t : list) {
                    if (t.missing == 0) {
                        n++;
                        total += t.force;
                    }
                }
            }
            sb.append("\n§6" + Lang.f("render.goggles.supports", n, force(total)));
        }
        sb.append("\n§8").append(s.stateName());
        return sb.toString();
    }

    private static String force(double n) {
        if (n > 1e6) {
            return String.format("%.2f MN", n / 1e6);
        }
        if (n > 1e3) {
            return String.format("%.1f kN", n / 1e3);
        }
        return String.format("%.0f N", n);
    }

    private static String energy(double j) {
        if (j > 1e6) {
            return String.format("%.2f MJ", j / 1e6);
        }
        if (j > 1e3) {
            return String.format("%.1f kJ", j / 1e3);
        }
        return String.format("%.0f J", j);
    }

    private static boolean sameLook(Shape a, Shape b) {
        if (a == null || b == null || a.text() != b.text()) {
            return false;
        }
        if (a.text()) {
            return a.label().equals(b.label());
        }
        return a.state() == b.state() && a.glow() == b.glow() && a.t().equals(b.t(), 1e-3f) && a.q().equals(b.q(), 1e-3f) && a.scale().equals(b.scale(), 1e-3f);
    }

    private static boolean samePlace(Shape a, Shape b) {
        return a != null && Math.abs(a.x() - b.x()) < 1e-3 && Math.abs(a.y() - b.y()) < 1e-3 && Math.abs(a.z() - b.z()) < 1e-3;
    }

    private void flush(Player p, Group g, List<Shape> shapes, Structure ride, Frame out) {
        int nb = 0, nt = 0;
        List<Integer> gone = new ArrayList<>();
        for (Shape sh : shapes) {
            if (sh.text()) {
                while (g.texts.size() <= nt) {
                    g.texts.add(Bukkit.getUnsafe().nextEntityId(p.getWorld()));
                    g.lastTexts.add(null);
                }
                int id = g.texts.get(nt);
                Shape last = nt < g.shownTexts ? g.lastTexts.get(nt) : null;
                Meta v = new Meta();
                Vector3f at = new Vector3f((float) sh.x(), (float) sh.y(), (float) sh.z());
                if (last == null) {
                    if (ride != null) {
                        out.add(Net.spawn(id, EntityTypes.TEXT_DISPLAY, ride.px, ride.py, ride.pz));
                    } else {
                        out.add(Net.spawn(id, EntityTypes.TEXT_DISPLAY, sh.x(), sh.y(), sh.z()));
                    }
                    v.put(Net.BILLBOARD, (byte) 3);
                    v.put(Net.TEXT_BG, 0xA0000000);
                    v.put(Net.LINE_WIDTH, 240);
                    v.put(Net.BRIGHTNESS, Editor.FULL_LIGHT);
                    v.put(Net.SCALE, sh.scale() != null ? sh.scale() : new Vector3f(0.8f));
                    v.put(Net.POS_INTERP, 2);
                    if (ride != null) {
                        v.put(Net.TRANSLATION, at);
                    }
                } else {
                    if (ride == null && !samePlace(last, sh)) {
                        out.add(Net.teleport(id, sh.x(), sh.y(), sh.z()));
                    }
                    if (ride != null && !samePlace(last, sh)) {
                        v.put(Net.INTERP_START, 0);
                        v.put(Net.INTERP_DURATION, EVERY + 1);
                        v.put(Net.TRANSLATION, at);
                    }
                    if (!Objects.equals(last.scale(), sh.scale())) {
                        v.put(Net.SCALE, sh.scale() != null ? sh.scale() : new Vector3f(0.8f));
                    }
                }
                Shape keep = sh;
                if (!sameLook(last, sh)) {
                    if (last == null || now % 10 == 0) {
                        v.put(Net.TEXT, Net.text(sh.label()));
                    } else {
                        keep = new Shape(true, sh.x(), sh.y(), sh.z(), null, 0, sh.t(), null, sh.scale(), last.label());
                    }
                }
                if (!v.isEmpty()) {
                    out.add(Net.data(id, v));
                }
                g.lastTexts.set(nt, keep);
                nt++;
                continue;
            }
            while (g.blocks.size() <= nb) {
                g.blocks.add(Bukkit.getUnsafe().nextEntityId(p.getWorld()));
                g.lastBlocks.add(null);
            }
            int id = g.blocks.get(nb);
            Shape last = nb < g.shownBlocks ? g.lastBlocks.get(nb) : null;
            Vector3f t = ride != null ? new Vector3f((float) sh.x(), (float) sh.y(), (float) sh.z()).add(sh.t()) : sh.t();
            boolean moved = ride != null && last != null && !samePlace(last, sh);
            if (last == null) {
                if (ride != null) {
                    out.add(Net.spawn(id, EntityTypes.BLOCK_DISPLAY, ride.px, ride.py, ride.pz));
                } else {
                    out.add(Net.spawn(id, EntityTypes.BLOCK_DISPLAY, sh.x(), sh.y(), sh.z()));
                }
            } else if (ride == null && !samePlace(last, sh)) {
                out.add(Net.teleport(id, sh.x(), sh.y(), sh.z()));
            }
            if (!sameLook(last, sh) || moved) {
                Meta v = new Meta();
                if (last == null || last.state() != sh.state()) {
                    v.put(Net.BLOCK, sh.state());
                }
                if (last == null) {
                    v.put(Net.FLAGS, (byte) 0x40);
                    v.put(Net.BRIGHTNESS, Editor.FULL_LIGHT);
                    v.put(Net.VIEW_RANGE, 2f);
                    v.put(Net.POS_INTERP, 2);
                }
                if (last == null || last.glow() != sh.glow()) {
                    v.put(Net.GLOW, sh.glow());
                }
                v.put(Net.TRANSLATION, t);
                v.put(Net.LEFT_ROT, sh.q());
                v.put(Net.SCALE, sh.scale());
                v.put(Net.INTERP_DURATION, last == null ? 0 : EVERY + 1);
                v.put(Net.INTERP_START, 0);
                out.add(Net.data(id, v));
            }
            g.lastBlocks.set(nb, sh);
            nb++;
        }
        for (int i = nb; i < g.shownBlocks; i++) {
            gone.add(g.blocks.get(i));
        }
        for (int i = nt; i < g.shownTexts; i++) {
            gone.add(g.texts.get(i));
        }
        if (!gone.isEmpty()) {
            out.add(Net.remove(gone.stream().mapToInt(Integer::intValue).toArray()));
        }
        g.shownBlocks = nb;
        g.shownTexts = nt;
    }
}
