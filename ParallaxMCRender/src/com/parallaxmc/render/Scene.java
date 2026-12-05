package com.parallaxmc.render;

import com.parallaxmc.engine.nms.Kinds;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Meta;
import com.parallaxmc.engine.nms.Net;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.world.entity.EntityType;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

public final class Scene {
    private static final Set<Scene> ALL = new HashSet<>();
    private static final Map<UUID, Frame> OUT = new HashMap<>();

    public final World world;
    public double x;
    public double y;
    public double z;
    public double range = 64;
    private int[] ids = new int[0];
    private EntityType<?>[] types = new EntityType<?>[0];
    private List<Meta> full = new ArrayList<>();
    private double[][] at;
    private int[] spawnData;
    private final Set<UUID> watchers = new HashSet<>();
    private final Map<UUID, Integer> suppressed = new HashMap<>();
    public Consumer<UUID> onShow;
    private static int clock;
    private final Frame pending = new Frame();
    private boolean closed;

    public Scene(World world, double x, double y, double z) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        ALL.add(this);
    }

    public int size() {
        return ids.length;
    }

    public boolean watched() {
        return !watchers.isEmpty();
    }

    public int[] ids() {
        return ids;
    }

    public void define(List<EntityType<?>> kinds, List<Meta> states, double[][] positions, int[] data) {
        define(kinds, states);
        at = positions;
        spawnData = data;
    }

    public void suppress(UUID u, int ticks) {
        suppressed.put(u, clock + ticks);
        if (watchers.remove(u) && ids.length > 0) {
            queue(u).add(Net.remove(ids));
        }
    }

    public void define(List<EntityType<?>> kinds, List<Meta> states) {
        hideAll();
        at = null;
        spawnData = null;
        int n = kinds.size();
        ids = new int[n];
        types = kinds.toArray(new EntityType<?>[0]);
        full = new ArrayList<>(states);
        for (int i = 0; i < n; i++) {
            ids[i] = Kinds.nextId(world);
        }
        pending.clear();
    }

    public void update(int i, Meta delta, Meta state) {
        full.set(i, state);
        if (!watchers.isEmpty()) {
            pending.add(Net.data(ids[i], delta));
        }
    }

    public void close() {
        hideAll();
        closed = true;
        ALL.remove(this);
    }

    private void hideAll() {
        if (ids.length > 0) {
            for (UUID u : watchers) {
                queue(u).add(Net.remove(ids));
            }
        }
        watchers.clear();
        pending.clear();
    }

    public static Frame queue(UUID u) {
        return OUT.computeIfAbsent(u, k -> new Frame());
    }

    private void show(UUID u) {
        if (onShow != null) {
            onShow.accept(u);
        }
        Frame q = queue(u);
        for (int i = 0; i < ids.length; i++) {
            if (at != null) {
                q.add(Net.spawnWith(ids[i], types[i], at[i][0], at[i][1], at[i][2], spawnData[i]));
            } else {
                q.add(Net.spawn(ids[i], types[i], x, y, z));
            }
            q.add(Net.data(ids[i], full.get(i)));
        }
    }

    private void step() {
        if (closed || ids.length == 0) {
            return;
        }
        double in = range * range;
        double out = (range + 8) * (range + 8);
        Set<UUID> now = new HashSet<>();
        for (Player p : world.getPlayers()) {
            if (p.getTicksLived() < 20) {
                continue;
            }
            Location l = p.getLocation();
            double dx = l.getX() - x, dy = l.getY() - y, dz = l.getZ() - z;
            double d = dx * dx + dy * dy + dz * dz;
            boolean was = watchers.contains(p.getUniqueId());
            Integer until = suppressed.get(p.getUniqueId());
            if (until != null) {
                if (until > clock) {
                    continue;
                }
                suppressed.remove(p.getUniqueId());
            }
            if (d < in || (was && d < out)) {
                now.add(p.getUniqueId());
            }
        }
        for (Iterator<UUID> it = watchers.iterator(); it.hasNext(); ) {
            UUID u = it.next();
            if (!now.contains(u)) {
                it.remove();
                if (Bukkit.getPlayer(u) != null) {
                    queue(u).add(Net.remove(ids));
                }
            }
        }
        for (UUID u : watchers) {
            queue(u).addAll(pending);
        }
        pending.clear();
        for (UUID u : now) {
            if (watchers.add(u)) {
                show(u);
            }
        }
    }

    public static void forget(UUID u) {
        for (Scene s : ALL) {
            s.watchers.remove(u);
        }
        OUT.remove(u);
    }

    public static void tick() {
        clock++;
        for (Scene s : new ArrayList<>(ALL)) {
            s.step();
        }
        flush();
    }

    public static void flush() {
        for (Map.Entry<UUID, Frame> e : OUT.entrySet()) {
            if (e.getValue().isEmpty()) {
                continue;
            }
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) {
                Net.send(Net.handle(p), new ArrayList<>(e.getValue()));
            }
            e.getValue().clear();
        }
    }

    public static void shutdown() {
        for (Scene s : new ArrayList<>(ALL)) {
            s.close();
        }
        flush();
    }
}
