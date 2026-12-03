package com.parallaxmc.engine;

import com.parallaxmc.engine.physics.Joints;
import com.parallaxmc.engine.physics.SimWorld;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

public final class Cleanup {
    private static final int WARN = 30 * 20;
    private static final double NEAR = 4;

    private final Engine e;
    private boolean enabled = true;
    private int period = 10 * 60 * 20;
    private int lone = 1;
    private int debris = 3;
    private int next = -1;
    private boolean warned;

    public Cleanup(Engine e) {
        this.e = e;
    }

    public void load(ConfigurationSection c) {
        enabled = c.getBoolean("cleanup.enabled", true);
        period = Math.max(1, c.getInt("cleanup.minutes", 10)) * 60 * 20;
        lone = Math.max(0, c.getInt("cleanup.max-blocks", 1));
        debris = Math.max(0, c.getInt("cleanup.debris-max-blocks", 3));
        next = -1;
        warned = false;
    }

    public void tick(int t) {
        if (!enabled) {
            return;
        }
        if (next < 0) {
            next = t + period;
            return;
        }
        if (!warned && t >= next - WARN) {
            warned = true;
            if (!candidates().isEmpty()) {
                Bukkit.broadcastMessage(Lang.t("engine.cleanup.soon"));
            }
        }
        if (t >= next) {
            int n = run();
            if (n > 0) {
                Bukkit.broadcastMessage(Lang.t("engine.cleanup.done", n));
            }
            next = t + period;
            warned = false;
        }
    }

    public int run() {
        List<Structure> list = candidates();
        for (Structure s : list) {
            if (s.world.bodies.get(s.id) == s) {
                e.remove(s);
            }
        }
        return list.size();
    }

    private List<Structure> candidates() {
        List<Structure> out = new ArrayList<>();
        for (SimWorld sw : e.worlds.values()) {
            if (e.yard != null && e.yard.isYard(sw.world)) {
                continue;
            }
            for (Structure s : sw.bodies.values()) {
                if (removable(s)) {
                    out.add(s);
                }
            }
        }
        return out;
    }

    private boolean removable(Structure s) {
        if (!s.hasInfo) {
            return false;
        }
        boolean small = s.n <= lone || "debris".equals(s.name) && s.n <= debris;
        if (!small || s.behavior != null || s.vehicle != null || e.vertex.hasPilot(s)) {
            return false;
        }
        for (int i = 0; i < s.n; i++) {
            if (s.states[i].hasBlockEntity()) {
                return false;
            }
        }
        for (Joints.Joint j : e.joints.all.values()) {
            if (j.a == s || j.b == s) {
                return false;
            }
        }
        if (e.staff != null && e.staff.holds(s)) {
            return false;
        }
        double r = NEAR + s.radius;
        for (Player p : s.world.world.getPlayers()) {
            double dx = p.getLocation().getX() - s.px, dy = p.getLocation().getY() - s.py, dz = p.getLocation().getZ() - s.pz;
            if (dx * dx + dy * dy + dz * dz < r * r || e.vertex.carrier(p) == s.id) {
                return false;
            }
        }
        return true;
    }
}
