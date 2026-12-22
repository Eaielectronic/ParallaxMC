package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.MobPaths;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.Collision;
import com.parallaxmc.engine.physics.SimWorld;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Allay;
import org.bukkit.entity.Bat;
import org.bukkit.entity.Bee;
import org.bukkit.entity.Blaze;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Flying;
import org.bukkit.entity.HappyGhast;
import org.bukkit.entity.Item;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Parrot;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Vex;
import org.bukkit.entity.WaterMob;
import org.bukkit.entity.Wither;

public final class Support {
    private final Host plugin;
    private final double[] lp = new double[3];
    private final double[] wp = new double[3];
    private static final double ADOPT = 12.0;
    private static final double SLIDE = 0.6;
    public static boolean enabled = true;
    public final Footprint footprint = new Footprint();
    public int carried;
    private final Riders riders;
    private final Grid<Entity> entities = new Grid<>();
    private final List<Entity> close = new ArrayList<>();
    private final List<Entity> found = new ArrayList<>();

    public Support(Host plugin) {
        this.plugin = plugin;
        this.riders = new Riders(plugin);
    }

    private static boolean carriable(Entity e) {
        return e instanceof Item || e instanceof TNTPrimed || e instanceof FallingBlock || e instanceof ExperienceOrb || walker(e) || e instanceof Minecart m && !m.getScoreboardTags().contains(Carts.TAG);
    }

    static boolean walker(Entity e) {
        if (!(e instanceof Mob m) || !m.hasGravity() || m.isInsideVehicle() || m.isLeashed() && m.getLeashHolder() instanceof Player) {
            return false;
        }
        return !(e instanceof Flying || e instanceof Shulker || e instanceof Bee || e instanceof Bat
            || e instanceof Allay || e instanceof Vex || e instanceof Parrot || e instanceof Blaze
            || e instanceof HappyGhast || e instanceof EnderDragon || e instanceof Wither || e instanceof WaterMob);
    }

    public void tick(Map<World, SimWorld> worlds, Predicate<World> yard) {
        if (!enabled) {
            return;
        }
        footprint.use(worlds, yard);
        riders.begin();
        for (SimWorld sw : worlds.values()) {
            if (yard.test(sw.world) || sw.world.getPlayers().isEmpty()) {
                continue;
            }
            List<Player> players = sw.world.getPlayers();
            double[] px = new double[players.size()], pz = new double[players.size()];
            for (int i = 0; i < px.length; i++) {
                Location pl = players.get(i).getLocation();
                px[i] = pl.getX();
                pz[i] = pl.getZ();
            }
            boolean indexed = false;
            for (Structure s : sw.bodies.values().toArray(new Structure[0])) {
                if (!s.hasInfo || s.solid || s.n == 0) {
                    continue;
                }
                boolean near = false;
                for (int i = 0; i < px.length; i++) {
                    double dx = px[i] - s.px, dz = pz[i] - s.pz;
                    if (dx * dx + dz * dz < (s.radius + 64) * (s.radius + 64)) {
                        near = true;
                        break;
                    }
                }
                if (!near) {
                    continue;
                }
                if (!indexed) {
                    indexed = true;
                    entities.clear();
                    for (Entity e : sw.world.getEntities()) {
                        if (carriable(e)) {
                            Location el = e.getLocation();
                            entities.add(e, el.getX(), el.getY(), el.getZ(), 0);
                        }
                    }
                }
                if (entities.isEmpty()) {
                    continue;
                }
                close.clear();
                entities.near(s.px, s.py, s.pz, s.radius + ADOPT, close::add);
                if (close.isEmpty()) {
                    continue;
                }
                for (Entity e : close) {
                    if (walker(e)) {
                        MobPaths.adopt((net.minecraft.world.entity.Mob) ((CraftEntity) e).getHandle());
                    }
                }
                if (1 - 2 * (s.qx * s.qx + s.qz * s.qz) < 0.7f) {
                    continue;
                }
                double r = s.radius + 2.5;
                found.clear();
                for (Entity e : close) {
                    Vec3 el = ((CraftEntity) e).getHandle().position();
                    if (Math.abs(el.x - s.px) <= r && Math.abs(el.y - s.py) <= r && Math.abs(el.z - s.pz) <= r) {
                        found.add(e);
                    }
                }
                if (found.isEmpty()) {
                    continue;
                }
                Long2IntOpenHashMap cells = s.cells();
                for (Entity e : found) {
                    if (e.isValid()) {
                        carry(s, e, cells);
                    }
                }
            }
        }
    }

    private void carry(Structure s, Entity e, Long2IntOpenHashMap cells) {
        net.minecraft.world.entity.Entity h = ((CraftEntity) e).getHandle();
        if (walker(e)) {
            if (riders.carry(s, (net.minecraft.world.entity.Mob) h, cells)) {
                carried++;
            }
            return;
        }
        s.localGridOfWorld(h.getX(), h.getY(), h.getZ(), lp);
        int cx = (int) Math.floor(lp[0]), cy = (int) Math.floor(lp[1] - 0.001), cz = (int) Math.floor(lp[2]);
        double fx = lp[0] - cx, fz = lp[2] - cz;
        double top = top(s, cells, cx, cy, cz, fx, fz, 0);
        if (Double.isNaN(top)) {
            top = top(s, cells, cx, cy - 1, cz, fx, fz, 0);
        }
        if (Double.isNaN(top) || lp[1] > top + 0.05 || lp[1] < top - 0.95) {
            return;
        }
        Vec3 dv = h.getDeltaMovement();
        if (e instanceof FallingBlock fb && dv.y <= 0) {
            land(s, fb, cx, (int) Math.round(top), cz);
            return;
        }
        s.worldOfLocalGrid((float) lp[0], (float) top, (float) lp[2], wp);
        Vec3 v = Riders.velocity(s, wp[0], wp[1], wp[2]);
        h.setPos(wp[0], wp[1] + 0.001, wp[2]);
        h.setDeltaMovement(v.x + (dv.x - v.x) * SLIDE, Math.max(v.y, 0), v.z + (dv.z - v.z) * SLIDE);
        h.setOnGround(true);
        h.needsSync = true;
        carried++;
    }

    static double top(Structure s, Long2IntOpenHashMap cells, int x, int y, int z, double fx, double fz, double half) {
        int i = cells.get(Structure.key(x, y, z));
        if (i < 0 || i >= s.n || BlockShapes.ghost(s.states[i])) {
            return Double.NaN;
        }
        double best = Double.NaN;
        for (AABB a : Collision.shape(s.states[i], s.o(i)).toAabbs()) {
            if (a.maxX > fx - half && a.minX < fx + half && a.maxZ > fz - half && a.minZ < fz + half && !(a.maxY <= best)) {
                best = a.maxY;
            }
        }
        return Double.isNaN(best) ? best : y + best;
    }

    private void land(Structure s, FallingBlock fb, int x, int y, int z) {
        BlockState st = ((CraftBlockData) fb.getBlockData()).getState();
        if (s.cells().get(Structure.key(x, y, z)) >= 0) {
            fb.remove();
            return;
        }
        Map<Long, BlockState> put = new HashMap<>();
        put.put(Structure.key(x, y, z), st);
        fb.remove();
        plugin.engine.rebuilder.rebuild(s, new BitSet(s.n), put);
    }
}
