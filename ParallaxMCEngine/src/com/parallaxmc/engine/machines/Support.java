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
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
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
    private final List<Load> loads = new ArrayList<>();
    private final List<Load> found = new ArrayList<>();
    private double[] xs = new double[0];
    private double[] ys = new double[0];
    private double[] zs = new double[0];

    private static final class Load {
        final Entity entity;
        final net.minecraft.world.entity.Entity handle;
        final net.minecraft.world.entity.Mob walker;
        final Vec3 at;
        boolean adopted;

        Load(Entity entity) {
            this.entity = entity;
            handle = ((CraftEntity) entity).getHandle();
            walker = walker(entity) ? (net.minecraft.world.entity.Mob) handle : null;
            at = handle.position();
        }

        boolean carriable() {
            return walker != null || entity instanceof Item || entity instanceof TNTPrimed || entity instanceof FallingBlock || entity instanceof ExperienceOrb
                || entity instanceof Minecart && !entity.getScoreboardTags().contains(Carts.TAG);
        }
    }

    public Support(Host plugin) {
        this.plugin = plugin;
        this.riders = new Riders(plugin);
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
                    survey(sw.world);
                }
                if (loads.isEmpty()) {
                    break;
                }
                board(s);
            }
            loads.clear();
        }
    }

    private void survey(World world) {
        loads.clear();
        for (Entity e : world.getEntities()) {
            Load l = new Load(e);
            if (l.carriable()) {
                loads.add(l);
            }
        }
        loads.sort(Comparator.comparingDouble(l -> l.at.x));
        int n = loads.size();
        if (xs.length < n) {
            xs = new double[n * 2];
            ys = new double[n * 2];
            zs = new double[n * 2];
        }
        for (int i = 0; i < n; i++) {
            Vec3 at = loads.get(i).at;
            xs[i] = at.x;
            ys[i] = at.y;
            zs[i] = at.z;
        }
    }

    private void board(Structure s) {
        double wide = s.radius + ADOPT, r = s.radius + 2.5;
        boolean upright = 1 - 2 * (s.qx * s.qx + s.qz * s.qz) >= 0.7f;
        int n = loads.size(), first = Arrays.binarySearch(xs, 0, n, s.px - wide);
        found.clear();
        for (int i = first < 0 ? -first - 1 : first; i < n && xs[i] <= s.px + wide; i++) {
            if (Math.abs(ys[i] - s.py) > wide || Math.abs(zs[i] - s.pz) > wide) {
                continue;
            }
            Load l = loads.get(i);
            if (l.walker != null && !l.adopted) {
                l.adopted = true;
                MobPaths.adopt(l.walker);
            }
            Vec3 el = l.handle.position();
            if (upright && Math.abs(el.x - s.px) <= r && Math.abs(el.y - s.py) <= r && Math.abs(el.z - s.pz) <= r) {
                found.add(l);
            }
        }
        if (found.isEmpty()) {
            return;
        }
        Long2IntOpenHashMap cells = s.cells();
        for (Load l : found) {
            if (l.entity.isValid()) {
                carry(s, l, cells);
            }
        }
    }

    private void carry(Structure s, Load l, Long2IntOpenHashMap cells) {
        net.minecraft.world.entity.Entity h = l.handle;
        if (l.walker != null) {
            if (riders.carry(s, l.walker, cells)) {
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
        if (l.entity instanceof FallingBlock fb && dv.y <= 0) {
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
