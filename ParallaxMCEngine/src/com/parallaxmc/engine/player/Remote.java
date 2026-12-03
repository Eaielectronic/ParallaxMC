package com.parallaxmc.engine.player;

import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.Behavior;
import com.parallaxmc.engine.physics.Cmd;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntFunction;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public final class Remote {
    public static final String CHANNEL = "rustengine:remote";
    public static final int FORWARD = 1;
    public static final int BACK = 2;
    public static final int LEFT = 4;
    public static final int RIGHT = 8;
    public static final int UP = 16;
    public static final int DOWN = 32;
    public static final int TURN_LEFT = 64;
    public static final int TURN_RIGHT = 128;
    private static final int STALE = 10;
    private static final double CLIMB = 0.5;
    private static final double TURN = 0.25;
    private static final double SWING_PERIOD = 120;

    private static final class Link {
        int body;
        int mask;
        int seen;
        double speed;
        boolean swing;
        double swingYaw;
        int swingTick;
        boolean moving;
    }

    private final Map<UUID, Link> links = new HashMap<>();
    private final IntFunction<Structure> lookup;
    private int now;

    public Remote(IntFunction<Structure> lookup) {
        this.lookup = lookup;
    }

    public Integer body(Player p) {
        Link l = links.get(p.getUniqueId());
        return l == null ? null : l.body;
    }

    public void take(Player p, Structure s, double speed, boolean swing) {
        release(p);
        Link l = new Link();
        l.body = s.id;
        l.speed = speed;
        l.swing = swing;
        l.swingYaw = Math.toRadians(p.getLocation().getYaw());
        l.swingTick = now;
        l.seen = now;
        links.put(p.getUniqueId(), l);
        if (!(s.behavior instanceof Behavior.Turn t && !t.done)) {
            s.behavior = null;
        }
        s.world.cmd().body(Cmd.BODY_KIND, s.id).u8(Structure.KINEMATIC);
        s.world.cmd().body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
    }

    public boolean release(Player p) {
        Link l = links.remove(p.getUniqueId());
        if (l == null) {
            return false;
        }
        Structure s = lookup.apply(l.body);
        if (s != null) {
            s.world.cmd().body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
            s.world.cmd().body(Cmd.BODY_KIND, s.id).u8(s.kind);
            s.world.cmd().body(Cmd.BODY_WAKE, s.id);
        }
        return true;
    }

    public void speed(Player p, double v) {
        Link l = links.get(p.getUniqueId());
        if (l != null) {
            l.speed = v;
        }
    }

    public void input(Player p, byte[] msg) {
        Link l = links.get(p.getUniqueId());
        if (l == null || msg.length < 1) {
            return;
        }
        l.mask = msg[0] & 0xff;
        l.seen = now;
    }

    public void tick(int tick) {
        now = tick;
        Iterator<Map.Entry<UUID, Link>> it = links.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Link> en = it.next();
            Link l = en.getValue();
            Structure s = lookup.apply(l.body);
            Player p = Bukkit.getPlayer(en.getKey());
            if (s == null || p == null) {
                it.remove();
                continue;
            }
            double vx = 0, vy = 0, vz = 0, wy = 0;
            if (l.swing) {
                double phase = 2 * Math.PI * (tick - l.swingTick) / SWING_PERIOD;
                double v = l.speed * Math.sin(phase);
                vx = -Math.sin(l.swingYaw) * v;
                vz = Math.cos(l.swingYaw) * v;
            } else {
                int m = tick - l.seen > STALE ? 0 : l.mask;
                double yaw = Math.toRadians(p.getLocation().getYaw());
                double fx = -Math.sin(yaw), fz = Math.cos(yaw);
                double f = ((m & FORWARD) != 0 ? 1 : 0) - ((m & BACK) != 0 ? 1 : 0);
                double r = ((m & RIGHT) != 0 ? 1 : 0) - ((m & LEFT) != 0 ? 1 : 0);
                double len = Math.hypot(f, r);
                if (len > 0) {
                    f /= len;
                    r /= len;
                }
                vx = (fx * f - fz * r) * l.speed;
                vz = (fz * f + fx * r) * l.speed;
                vy = (((m & UP) != 0 ? 1 : 0) - ((m & DOWN) != 0 ? 1 : 0)) * l.speed * CLIMB;
                wy = (((m & TURN_LEFT) != 0 ? 1 : 0) - ((m & TURN_RIGHT) != 0 ? 1 : 0)) * l.speed * TURN;
            }
            double wx = 0, wz = 0;
            if (s.behavior instanceof Behavior.Turn t && !t.done) {
                double w = t.endless() ? t.omega : t.now;
                if (t.axis == 0) wx += w;
                if (t.axis == 1) wy += w;
                if (t.axis == 2) wz += w;
            }
            boolean moving = vx != 0 || vy != 0 || vz != 0 || wx != 0 || wy != 0 || wz != 0;
            if (moving || l.moving) {
                s.world.cmd().body(Cmd.BODY_VEL, s.id).f32((float) vx).f32((float) vy).f32((float) vz).f32((float) wx).f32((float) wy).f32((float) wz);
            }
            l.moving = moving;
        }
    }
}
