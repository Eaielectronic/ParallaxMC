package com.parallaxmc.engine.player;

import com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Perms;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.Behavior;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.Pick;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.ui.Tools;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Staff implements Listener {
    private static final double REACH = 24;
    private static final double MIN_HOLD = 1.5;
    private static final float STEP = (float) Math.toRadians(15);
    private static final double PULL = 8;
    private static final double MAX_SPEED = 25;
    private static final double TURN = 8;
    private static final double MAX_SPIN = 8;

    private static final class Grip {
        Structure s;
        final float[] r = new float[3];
        double dist;
        final Quaternionf goal = new Quaternionf();
        int kind;
        float gravity;
        Behavior behavior;
        int clicked;
    }

    private final Host plugin;
    private final Map<UUID, Grip> grips = new HashMap<>();
    private final Map<UUID, Integer> lastClick = new HashMap<>();
    private int now;

    public Staff(Host plugin) {
        this.plugin = plugin;
    }

    private static boolean holding(Player p) {
        return Tools.is(p.getInventory().getItemInMainHand(), Tools.STAFF);
    }

    private boolean once(Player p) {
        Integer t = lastClick.get(p.getUniqueId());
        if (t != null && now - t < 4) {
            return false;
        }
        lastClick.put(p.getUniqueId(), now);
        return true;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUnknown(PlayerUseUnknownEntityEvent ev) {
        Player p = ev.getPlayer();
        if (ev.getHand() != EquipmentSlot.HAND || !holding(p)) {
            return;
        }
        boolean attack = ev.isAttack();
        Bukkit.getScheduler().runTask(plugin, () -> click(p, attack));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent ev) {
        if (ev.getHand() != EquipmentSlot.HAND || !holding(ev.getPlayer())) {
            return;
        }
        Action a = ev.getAction();
        if (a == Action.PHYSICAL) {
            return;
        }
        ev.setCancelled(true);
        click(ev.getPlayer(), a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK);
    }

    @EventHandler(ignoreCancelled = true)
    public void onScroll(PlayerItemHeldEvent ev) {
        Player p = ev.getPlayer();
        Grip g = grips.get(p.getUniqueId());
        if (g == null) {
            return;
        }
        int d = ev.getNewSlot() - ev.getPreviousSlot();
        if (d == 8) {
            d = -1;
        } else if (d == -8) {
            d = 1;
        }
        if (d == 0) {
            return;
        }
        if (Math.abs(d) != 1) {
            release(p, true);
            return;
        }
        ev.setCancelled(true);
        float angle = -d * STEP;
        if (p.isSneaking()) {
            double yaw = Math.toRadians(p.getLocation().getYaw());
            Vector3f right = new Vector3f((float) -Math.cos(yaw), 0, (float) -Math.sin(yaw));
            g.goal.premul(new Quaternionf().rotateAxis(angle, right));
        } else {
            g.goal.premul(new Quaternionf().rotateY(angle));
        }
        g.goal.normalize();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent ev) {
        release(ev.getPlayer(), false);
        lastClick.remove(ev.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent ev) {
        release(ev.getPlayer(), false);
    }

    private void click(Player p, boolean left) {
        if (!p.isOnline() || !holding(p) || !Perms.tools(p) || !once(p)) {
            return;
        }
        Grip g = grips.get(p.getUniqueId());
        if (g != null) {
            if (left) {
                Vector3f up = g.goal.transform(new Vector3f(0, 1, 0));
                Vector3f to = new Vector3f(0, 1, 0);
                if (up.dot(to) < 0.999f) {
                    g.goal.premul(new Quaternionf().rotationTo(up, to)).normalize();
                }
                return;
            }
            release(p, true);
            p.sendActionBar(Component.text(Lang.raw("engine.staff.released"), NamedTextColor.GRAY));
            return;
        }
        if (left) {
            return;
        }
        Pick.Hit h = pick(p);
        if (h == null) {
            p.sendActionBar(Component.text(Lang.raw("engine.staff.none"), NamedTextColor.GRAY));
            return;
        }
        grab(p, h);
    }

    private Pick.Hit pick(Player p) {
        SimWorld sw = plugin.engine.worlds.get(p.getWorld());
        if (sw == null) {
            return null;
        }
        Location eye = p.getEyeLocation();
        Vector d = eye.getDirection().normalize();
        Pick.Hit h = Pick.structures(sw, eye.getX(), eye.getY(), eye.getZ(), d.getX(), d.getY(), d.getZ(), REACH);
        if (h == null) {
            return null;
        }
        RayTraceResult rt = p.getWorld().rayTraceBlocks(eye, d, h.dist, FluidCollisionMode.NEVER, true);
        if (rt != null && rt.getHitBlock() != null && rt.getHitPosition().distance(eye.toVector()) < h.dist - 0.01) {
            long k = BlockPos.asLong(rt.getHitBlock().getX(), rt.getHitBlock().getY(), rt.getHitBlock().getZ());
            if (!plugin.engine.cells.phantom(p.getWorld(), k) && plugin.engine.cells.solid(p.getWorld(), k) == null) {
                return null;
            }
        }
        return h;
    }

    private void grab(Player p, Pick.Hit h) {
        Structure s = h.s;
        for (Grip o : grips.values()) {
            if (live(o) == s) {
                p.sendActionBar(Component.text(Lang.raw("engine.staff.taken"), NamedTextColor.RED));
                return;
            }
        }
        if (plugin.engine.remote.body(p) != null) {
            plugin.engine.remote.release(p);
        }
        Grip g = new Grip();
        g.s = s;
        double[] lp = new double[3];
        s.localGridOfWorld(h.world[0], h.world[1], h.world[2], lp);
        g.r[0] = (float) (lp[0] - s.comX);
        g.r[1] = (float) (lp[1] - s.comY);
        g.r[2] = (float) (lp[2] - s.comZ);
        g.dist = Math.max(MIN_HOLD, h.dist);
        g.goal.set(s.quat());
        g.kind = s.kind;
        g.gravity = s.gravityScale;
        g.behavior = s.behavior;
        g.clicked = now;
        s.behavior = null;
        if (s.kind == Structure.DYNAMIC) {
            s.world.cmd().body(Cmd.BODY_GRAVITY, s.id).f32(0f);
        } else {
            s.world.cmd().body(Cmd.BODY_KIND, s.id).u8(Structure.KINEMATIC);
        }
        s.world.cmd().body(Cmd.BODY_WAKE, s.id);
        grips.put(p.getUniqueId(), g);
        p.sendMessage(Lang.t("engine.staff.grabbed", s.id));
    }

    private static Structure live(Grip g) {
        Structure s = g.s;
        while (s != null && !s.world.bodies.containsKey(s.id)) {
            s = s.successor;
        }
        g.s = s;
        return s;
    }

    public boolean holds(Structure s) {
        for (Grip g : grips.values()) {
            if (live(g) == s) {
                return true;
            }
        }
        return false;
    }

    public boolean release(Player p, boolean keepMomentum) {
        Grip g = grips.remove(p.getUniqueId());
        if (g == null) {
            return false;
        }
        Structure s = live(g);
        if (s == null) {
            return true;
        }
        if (s.behavior == null) {
            s.behavior = g.behavior;
        }
        if (g.kind == Structure.DYNAMIC) {
            s.world.cmd().body(Cmd.BODY_GRAVITY, s.id).f32(g.gravity);
            if (!keepMomentum) {
                s.world.cmd().body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
            }
        } else {
            s.world.cmd().body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
            s.world.cmd().body(Cmd.BODY_KIND, s.id).u8(g.kind);
        }
        s.world.cmd().body(Cmd.BODY_WAKE, s.id);
        return true;
    }

    public void tick(int tick) {
        now = tick;
        List<Player> drop = new ArrayList<>();
        Iterator<Map.Entry<UUID, Grip>> it = grips.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Grip> en = it.next();
            Grip g = en.getValue();
            Player p = Bukkit.getPlayer(en.getKey());
            Structure s = live(g);
            if (p == null || s == null) {
                it.remove();
                continue;
            }
            if (!holding(p) || s.world.world != p.getWorld()) {
                drop.add(p);
                continue;
            }
            steer(p, g, s);
            if ((tick - g.clicked) % 40 == 0) {
                p.sendActionBar(Component.text(Lang.raw("engine.staff.hint"), NamedTextColor.LIGHT_PURPLE));
            }
        }
        for (Player p : drop) {
            release(p, true);
        }
    }

    private void steer(Player p, Grip g, Structure s) {
        Location eye = p.getEyeLocation();
        Vector d = eye.getDirection().normalize();
        Vector3f r = g.goal.transform(new Vector3f(g.r[0], g.r[1], g.r[2]));
        double tx = eye.getX() + d.getX() * g.dist - r.x;
        double ty = eye.getY() + d.getY() * g.dist - r.y;
        double tz = eye.getZ() + d.getZ() * g.dist - r.z;
        double vx = (tx - s.px) * PULL, vy = (ty - s.py) * PULL, vz = (tz - s.pz) * PULL;
        double v = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (v > MAX_SPEED) {
            vx *= MAX_SPEED / v;
            vy *= MAX_SPEED / v;
            vz *= MAX_SPEED / v;
        }
        Quaternionf dq = new Quaternionf(g.goal).mul(s.quat().conjugate()).normalize();
        if (dq.w < 0) {
            dq.set(-dq.x, -dq.y, -dq.z, -dq.w);
        }
        double half = Math.acos(Math.min(1.0, dq.w));
        double sin = Math.sin(half);
        double wx = 0, wy = 0, wz = 0;
        if (sin > 1e-5) {
            double k = 2 * half * TURN / sin;
            wx = dq.x * k;
            wy = dq.y * k;
            wz = dq.z * k;
            double w = Math.sqrt(wx * wx + wy * wy + wz * wz);
            if (w > MAX_SPIN) {
                wx *= MAX_SPIN / w;
                wy *= MAX_SPIN / w;
                wz *= MAX_SPIN / w;
            }
        }
        s.world.cmd().body(Cmd.BODY_VEL, s.id).f32((float) vx).f32((float) vy).f32((float) vz).f32((float) wx).f32((float) wy).f32((float) wz);
    }

    public void clearAll() {
        for (UUID id : new ArrayList<>(grips.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                release(p, false);
            } else {
                grips.remove(id);
            }
        }
    }
}
