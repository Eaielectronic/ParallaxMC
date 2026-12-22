package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.diag.DiagLog;
import com.parallaxmc.engine.nms.CartItems;
import com.parallaxmc.engine.physics.SimWorld;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecartContainer;
import net.minecraft.world.entity.vehicle.minecart.MinecartFurnace;
import net.minecraft.world.entity.vehicle.minecart.MinecartHopper;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Minecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.vehicle.VehicleCreateEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.joml.Vector3f;

public final class Carts implements Listener {
    static final String TAG = "rustengine_wagon";
    private static final int COOL = 20;
    private static final double REACH = 3;
    private static final double SHOVE = 4;
    private final Yard yard;
    private final Map<UUID, Cart> byReal = new HashMap<>();
    private final Map<UUID, Cart> byTwin = new HashMap<>();
    private final Map<UUID, Integer> cool = new HashMap<>();
    private int tick;

    Carts(Yard yard) {
        this.yard = yard;
    }

    void tick(int t) {
        tick = t;
        advance();
        adoptAll();
        if (t % 100 == 0) {
            cool.values().removeIf(v -> v < t);
            sweep();
        }
    }

    private void advance() {
        for (Cart c : new ArrayList<>(byReal.values())) {
            Structure now = c.s.current();
            if (now != c.s && owned(now)) {
                c.s = now;
            }
            if (c.real.isRemoved()) {
                drop(c);
            } else if (!c.s.hasInfo && owned(c.s) && !c.twin.isRemoved()) {
                c.real.setDeltaMovement(Vec3.ZERO);
            } else if (c.twin.isRemoved() || !alive(c.s)) {
                free(c, 0, c.twin.isRemoved() ? "jumeau-retire" : "structure-perdue");
            } else if (!c.upright() || !c.inside(yard) || c.leaving()) {
                free(c, COOL, !c.upright() ? "renverse" : c.leaving() ? "quitte-les-rails" : "hors-structure");
            } else {
                c.place(yard);
                c.mirror();
                c.bump(Bumps.terrain(c.real.level(), c.real.getBoundingBox()), Vec3.ZERO);
                c.step();
                weigh(c);
            }
        }
    }

    private void sweep() {
        for (World w : yard.sites()) {
            if (w == null) {
                continue;
            }
            for (Minecart m : w.getEntitiesByClass(Minecart.class)) {
                if (byTwin.containsKey(m.getUniqueId())) {
                    continue;
                }
                if (m.getScoreboardTags().contains(TAG)) {
                    vanish((AbstractMinecart) ((CraftEntity) m).getHandle());
                } else if (!born(m)) {
                    yard.twins.export(m);
                }
            }
        }
    }

    private boolean alive(Structure s) {
        return owned(s) && s.hasInfo;
    }

    private boolean owned(Structure s) {
        return yard.owners.get(s.plot) == s && s.world.bodies.containsKey(s.id);
    }

    private void adoptAll() {
        for (SimWorld sw : yard.plugin.engine.worlds.values()) {
            if (yard.isYard(sw.world) || sw.world.getPlayers().isEmpty()) {
                continue;
            }
            Collection<Minecart> carts = sw.world.getEntitiesByClass(Minecart.class);
            if (carts.isEmpty()) {
                continue;
            }
            double[] at = new double[carts.size() * 3];
            int n = 0;
            for (Minecart m : carts) {
                Vec3 p = ((CraftEntity) m).getHandle().position();
                at[n++] = p.x;
                at[n++] = p.y;
                at[n++] = p.z;
            }
            for (Structure s : sw.bodies.values().toArray(new Structure[0])) {
                if (s.hasInfo && s.n > 0 && reaches(s, at)) {
                    adoptNear(s, carts);
                }
            }
        }
    }

    private static boolean reaches(Structure s, double[] at) {
        double r = s.radius + REACH + SHOVE;
        for (int i = 0; i < at.length; i += 3) {
            if (Math.abs(at[i] - s.px) <= r && Math.abs(at[i + 1] - s.py) <= r && Math.abs(at[i + 2] - s.pz) <= r) {
                return true;
            }
        }
        return false;
    }

    private void adoptNear(Structure s, Collection<Minecart> carts) {
        double r = s.radius + REACH;
        for (Minecart e : carts) {
            if (!e.isValid()) {
                continue;
            }
            AbstractMinecart m = (AbstractMinecart) ((CraftEntity) e).getHandle();
            if (Math.abs(m.getX() - s.px) > r || Math.abs(m.getY() - s.py) > r || Math.abs(m.getZ() - s.pz) > r) {
                continue;
            }
            Cart c = byReal.get(e.getUniqueId());
            if (c != null) {
                if (c.s != s) {
                    c.bump(Bumps.out(s, m.getBoundingBox()), Cart.velocityAt(s, m.position()));
                }
                continue;
            }
            if (cool.getOrDefault(e.getUniqueId(), -1) < tick && !e.isInsideVehicle()) {
                adopt(s, m);
            }
            if (!byReal.containsKey(e.getUniqueId())) {
                hit(s, m);
            }
        }
    }

    private static void hit(Structure s, AbstractMinecart m) {
        Vec3 n = Bumps.out(s, m.getBoundingBox());
        if (n == null || n.lengthSqr() < 1.0E-6) {
            return;
        }
        Vec3 v = m.getDeltaMovement();
        Vec3 wall = Cart.velocityAt(s, m.position());
        Vec3 u = n.normalize();
        double into = v.subtract(wall).dot(u);
        if (into < 0 && Math.abs(u.y) < 0.7 && m instanceof MinecartTNT tnt && v.horizontalDistanceSqr() >= 0.01) {
            tnt.explode(null, v.horizontalDistanceSqr());
            return;
        }
        m.setPos(m.position().add(n));
        if (into < 0) {
            m.setDeltaMovement(v.subtract(u.scale(into)));
        }
        if (u.y > 0.7) {
            m.setOnGround(true);
        }
        m.needsSync = true;
    }

    private void adopt(Structure s, AbstractMinecart r) {
        double[] lp = new double[3];
        s.localGridOfWorld(r.getX(), r.getY() + 0.05, r.getZ(), lp);
        int i = Cart.footing(s, lp);
        if (i < 0 || !Cart.upright(s, s.o(i))) {
            return;
        }
        yard.ensure(s);
        if (s.plot <= 0 || !alive(s)) {
            return;
        }
        double[] yp = Plots.plotPoint(s.plot, s.o(i), lp[0], lp[1], lp[2]);
        World yw = yard.world(s);
        Entity made;
        try {
            made = yw.spawnEntity(new Location(yw, yp[0], yp[1], yp[2]), r.getBukkitEntity().getType(), CreatureSpawnEvent.SpawnReason.CUSTOM, e -> {
                e.addScoreboardTag(Twins.TWIN_TAG);
                e.addScoreboardTag(TAG);
            });
        } catch (RuntimeException ex) {
            return;
        }
        AbstractMinecart t = (AbstractMinecart) ((CraftEntity) made).getHandle();
        Cart c = new Cart(r, t, s);
        copy(c);
        proxy(r);
        byReal.put(r.getUUID(), c);
        byTwin.put(t.getUUID(), c);
    }

    boolean born(Minecart m) {
        AbstractMinecart t = (AbstractMinecart) ((CraftEntity) m).getHandle();
        Location l = m.getLocation();
        Structure s = yard.ownerAt(m.getWorld(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
        if (s == null || !s.hasInfo || !alive(s)) {
            return false;
        }
        double[] w = new double[3];
        yard.worldOf(s, t.getX(), t.getY(), t.getZ(), w);
        World world = s.world.world;
        Entity made;
        try {
            made = world.spawnEntity(new Location(world, w[0], w[1], w[2]), m.getType(), CreatureSpawnEvent.SpawnReason.DEFAULT, e -> e.addScoreboardTag(TAG));
        } catch (RuntimeException ex) {
            return false;
        }
        AbstractMinecart r = (AbstractMinecart) ((CraftEntity) made).getHandle();
        m.addScoreboardTag(Twins.TWIN_TAG);
        m.addScoreboardTag(TAG);
        r.setCustomName(t.getCustomName());
        CartItems.share(t, r);
        proxy(r);
        Cart c = new Cart(r, t, s);
        byReal.put(r.getUUID(), c);
        byTwin.put(t.getUUID(), c);
        c.place(yard);
        return true;
    }

    private static void proxy(AbstractMinecart r) {
        r.noPhysics = true;
        r.setNoGravity(true);
        r.maxSpeed = 0.0;
        r.getBukkitEntity().addScoreboardTag(TAG);
    }

    private void copy(Cart c) {
        AbstractMinecart r = c.real, t = c.twin;
        double a = Math.toRadians(r.getYRot());
        Vector3f f = c.toYard(Math.cos(a), 0, Math.sin(a));
        t.setYRot((float) Math.toDegrees(Math.atan2(f.z, f.x)));
        t.setFlipped(r.isFlipped());
        Vec3 p = c.point();
        Vec3 v = r.getDeltaMovement().subtract(p);
        Vector3f yv = c.toYard(v.x, v.y, v.z);
        t.setDeltaMovement(yv.x, 0, yv.z);
        t.setCustomName(r.getCustomName());
        CartItems.share(r, t);
        if (r instanceof MinecartFurnace rf && t instanceof MinecartFurnace tf) {
            tf.fuel = rf.fuel;
            Vector3f push = c.toYard(rf.push.x, 0, rf.push.z);
            tf.push = new Vec3(push.x, 0, push.z);
        }
        if (r instanceof MinecartHopper rh && t instanceof MinecartHopper th) {
            th.setEnabled(rh.isEnabled());
        }
    }

    private void free(Cart c, int wait, String why) {
        if (DiagLog.on()) {
            DiagLog.line("WAGON libre tick=%d s=%d raison=%s pos=%.2f,%.2f,%.2f", tick, c.s.id, why, c.real.getX(), c.real.getY(), c.real.getZ());
        }
        Vec3 v = c.worldVelocity();
        release(c.real);
        c.real.setDeltaMovement(v);
        c.real.needsSync = true;
        cool.put(c.real.getUUID(), tick + wait);
        drop(c);
    }

    private static void release(AbstractMinecart r) {
        r.noPhysics = false;
        r.setNoGravity(false);
        r.maxSpeed = r.storedMaxSpeed;
        r.getBukkitEntity().removeScoreboardTag(TAG);
    }

    private void drop(Cart c) {
        byReal.remove(c.real.getUUID());
        byTwin.remove(c.twin.getUUID());
        if (!c.twin.isRemoved()) {
            vanish(c.twin);
        }
        if (c.weight != null) {
            c.weight.remove();
            c.weight = null;
        }
    }

    private static void vanish(AbstractMinecart t) {
        if (t instanceof AbstractMinecartContainer box) {
            box.clearItemStacks();
        }
        t.discard();
    }

    private void weigh(Cart c) {
        boolean want = c.real.isVehicle();
        if (want && (c.weight == null || !c.weight.isValid())) {
            World yw = c.twin.level().getWorld();
            c.weight = yw.spawn(new Location(yw, c.twin.getX(), c.twin.getY(), c.twin.getZ()), ArmorStand.class, a -> {
                a.addScoreboardTag(Twins.TWIN_TAG);
                a.addScoreboardTag(TAG);
                a.setMarker(true);
                a.setInvisible(true);
                a.setGravity(false);
                a.setSilent(true);
                a.setInvulnerable(true);
                a.setPersistent(false);
            });
            c.twin.getBukkitEntity().addPassenger(c.weight);
        } else if (!want && c.weight != null) {
            c.weight.remove();
            c.weight = null;
        }
    }

    public void clearAll() {
        for (Cart c : new ArrayList<>(byReal.values())) {
            release(c.real);
            drop(c);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFuel(PlayerInteractEntityEvent ev) {
        Cart c = byReal.get(ev.getRightClicked().getUniqueId());
        if (c == null || !(c.twin instanceof MinecartFurnace tf)) {
            return;
        }
        ev.setCancelled(true);
        ServerPlayer sp = ((CraftPlayer) ev.getPlayer()).getHandle();
        InteractionHand hand = ev.getHand() == EquipmentSlot.OFF_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ItemStack stack = sp.getItemInHand(hand);
        Vec3 from = sp.position().subtract(c.real.position());
        Vector3f d = c.toYard(from.x, 0, from.z);
        if (tf.addFuel(tf.position().add(d.x, 0, d.z), stack)) {
            stack.consume(1, sp);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlast(ExplosionPrimeEvent ev) {
        Cart c = byTwin.get(ev.getEntity().getUniqueId());
        if (c == null || !(c.real instanceof MinecartTNT rt)) {
            return;
        }
        ev.setCancelled(true);
        double speed = c.twin.getDeltaMovement().horizontalDistanceSqr();
        Bukkit.getScheduler().runTask(yard.plugin, () -> {
            if (!rt.isRemoved()) {
                rt.explode(null, speed);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCreate(VehicleCreateEvent ev) {
        if (!(ev.getVehicle() instanceof Minecart m) || !yard.isYard(m.getWorld()) || m.getScoreboardTags().contains(TAG)) {
            return;
        }
        Bukkit.getScheduler().runTask(yard.plugin, () -> {
            if (m.isValid() && !m.getScoreboardTags().contains(TAG) && !born(m)) {
                yard.twins.export(m);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLoad(EntitiesLoadEvent ev) {
        for (Entity e : ev.getEntities()) {
            if (!e.getScoreboardTags().contains(TAG) || byReal.containsKey(e.getUniqueId()) || byTwin.containsKey(e.getUniqueId())) {
                continue;
            }
            if (yard.isYard(e.getWorld()) && e instanceof Minecart m) {
                vanish((AbstractMinecart) ((CraftEntity) m).getHandle());
            } else if (yard.isYard(e.getWorld())) {
                e.remove();
            } else if (e instanceof Minecart m) {
                release((AbstractMinecart) ((CraftEntity) m).getHandle());
            }
        }
    }
}
