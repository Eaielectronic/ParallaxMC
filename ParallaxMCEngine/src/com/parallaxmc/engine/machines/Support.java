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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Support {
    private final Host plugin;
    private final double[] lp = new double[3];
    private final double[] wp = new double[3];
    private static final double STEP = 0.6;
    private static final double JUMP = 0.42;
    private static final double PLAYER_VOLUME = 0.6 * 0.6 * 1.8;
    private static final double ADOPT = 12.0;
    private static final double RESOLVE = 0.5;
    public static boolean enabled = true;
    public final Footprint footprint = new Footprint();
    public int carried;
    private Set<UUID> loaded = new HashSet<>();
    private final Grid<Entity> entities = new Grid<>();
    private final List<Entity> close = new ArrayList<>();
    private final List<Entity> found = new ArrayList<>();
    private Set<UUID> loading = new HashSet<>();

    public Support(Host plugin) {
        this.plugin = plugin;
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
        footprint.rebuild(worlds, yard);
        Set<UUID> was = loaded;
        loaded = loading;
        loading = was;
        loading.clear();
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
                        MobPaths.adopt(e);
                    }
                }
                Quaternionf q = new Quaternionf(s.qx, s.qy, s.qz, s.qw);
                Vector3f up = q.transform(new Vector3f(0, 1, 0));
                if (up.y < 0.7f) {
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
                        carry(s, e, cells, q);
                    }
                }
            }
        }
    }

    private void carry(Structure s, Entity e, Long2IntOpenHashMap cells, Quaternionf q) {
        Location l = e.getLocation();
        s.localGridOfWorld(l.getX(), l.getY(), l.getZ(), lp);
        int cx = (int) Math.floor(lp[0]), cz = (int) Math.floor(lp[2]);
        int cy = (int) Math.floor(lp[1] - 0.001);
        net.minecraft.world.entity.Entity h = ((CraftEntity) e).getHandle();
        Vec3 dv = h.getDeltaMovement();
        boolean mob = walker(e);
        if (mob && resolve(s, cells, h, dv)) {
            return;
        }
        if (mob && dv.y > 0.1) {
            return;
        }
        double half = mob ? Math.min(0.49, h.getBbWidth() / 2) : 0;
        double fx = lp[0] - cx, fz = lp[2] - cz;
        int fy = mob ? (int) Math.floor(lp[1] + 0.001) : cy;
        double here = top(s, cells, cx, fy, cz, fx, fz, half);
        double under = top(s, cells, cx, fy - 1, cz, fx, fz, half);
        double top;
        boolean blocked = false;
        boolean jump = false;
        if (!Double.isNaN(here) && (!mob || here - lp[1] <= STEP || dv.y < 0 && here - lp[1] <= 0.95)) {
            top = here;
            if (lp[1] > top + 0.05 || lp[1] < top - 0.95) {
                return;
            }
        } else if (!Double.isNaN(here)) {
            if (Double.isNaN(under) || lp[1] > under + 0.6 || lp[1] < under - 0.95) {
                return;
            }
            top = under;
            blocked = true;
            jump = here - under <= 1.0 + 1e-6 && clear(s, cells, cx, here, cz, h.getBbHeight());
            s.localGridOfWorld(h.xo, h.yo, h.zo, wp);
            int px = (int) Math.floor(wp[0]), pz = (int) Math.floor(wp[2]);
            if (px != cx) {
                lp[0] = px < cx ? cx - half - 0.001 : cx + 1 + half + 0.001;
            }
            if (pz != cz) {
                lp[2] = pz < cz ? cz - half - 0.001 : cz + 1 + half + 0.001;
            }
        } else {
            if (Double.isNaN(under) || lp[1] > under + 0.05 || lp[1] < under - 0.95) {
                return;
            }
            top = under;
        }
        if (e instanceof FallingBlock fb && dv.y <= 0) {
            land(s, fb, cx, (int) Math.round(top), cz);
            return;
        }
        s.worldOfLocalGrid((float) lp[0], (float) top, (float) lp[2], wp);
        Vector3f arm = new Vector3f((float) (wp[0] - s.px), (float) (wp[1] - s.py), (float) (wp[2] - s.pz));
        Vector3f spin = new Vector3f(s.ax, s.ay, s.az).cross(arm);
        double vx = (s.lx + spin.x) / 20.0, vy = (s.ly + spin.y) / 20.0, vz = (s.lz + spin.z) / 20.0;
        double rx = (dv.x - vx) * 0.6, rz = (dv.z - vz) * 0.6;
        h.setPos(wp[0], wp[1] + 0.001, wp[2]);
        if (jump && rx * rx + rz * rz > 1e-5) {
            h.setDeltaMovement(vx + rx, Math.max(vy, 0) + JUMP, vz + rz);
            h.setOnGround(false);
        } else {
            h.setDeltaMovement(blocked ? vx : vx + rx, Math.max(vy, 0), blocked ? vz : vz + rz);
            h.setOnGround(true);
            if (mob) {
                load(s, h, e.getUniqueId());
            }
        }
        h.needsSync = true;
        carried++;
    }

    private void load(Structure s, net.minecraft.world.entity.Entity h, UUID id) {
        if (s.kind != Structure.DYNAMIC || !plugin.engine.weight) {
            return;
        }
        double volume = h.getBbWidth() * h.getBbWidth() * h.getBbHeight();
        float mass = (float) (plugin.engine.playerMass * volume / PLAYER_VOLUME);
        boolean landed = !loaded.contains(id);
        loading.add(id);
        s.world.cmd().body(Cmd.BODY_LOAD, s.id).f32(0).f32(mass * plugin.engine.gravity).f32(0).f64(wp[0]).f64(wp[1]).f64(wp[2]).u8(landed ? 1 : 0);
    }

    private static double top(Structure s, Long2IntOpenHashMap cells, int x, int y, int z, double fx, double fz, double half) {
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

    private boolean resolve(Structure s, Long2IntOpenHashMap cells, net.minecraft.world.entity.Entity h, Vec3 dv) {
        double half = h.getBbWidth() / 2, y0 = lp[1] + STEP, y1 = lp[1] + h.getBbHeight() - 0.01;
        double x = lp[0], z = lp[2];
        double pushX = 0, pushZ = 0;
        for (int cx = (int) Math.floor(x - half); cx <= (int) Math.floor(x + half); cx++) {
            for (int cy = (int) Math.floor(lp[1]); cy <= (int) Math.floor(y1); cy++) {
                for (int cz = (int) Math.floor(z - half); cz <= (int) Math.floor(z + half); cz++) {
                    int i = cells.get(Structure.key(cx, cy, cz));
                    if (i < 0 || i >= s.n || BlockShapes.ghost(s.states[i])) {
                        continue;
                    }
                    for (AABB a : Collision.shape(s.states[i], s.o(i)).toAabbs()) {
                        double ax = cx + a.minX, bx = cx + a.maxX, ay = cy + a.minY, by = cy + a.maxY, az = cz + a.minZ, bz = cz + a.maxZ;
                        if (by <= y0 || ay >= y1 || bx <= x - half || ax >= x + half || bz <= z - half || az >= z + half) {
                            continue;
                        }
                        double ox = x < (ax + bx) / 2 ? ax - (x + half) : bx - (x - half);
                        double oz = z < (az + bz) / 2 ? az - (z + half) : bz - (z - half);
                        if (Math.abs(ox) < Math.abs(oz)) {
                            pushX = Math.abs(ox) > Math.abs(pushX) ? ox : pushX;
                        } else {
                            pushZ = Math.abs(oz) > Math.abs(pushZ) ? oz : pushZ;
                        }
                    }
                }
            }
        }
        if (pushX == 0 && pushZ == 0) {
            return false;
        }
        double[] from = new double[3];
        double[] to = new double[3];
        s.worldOfLocalGrid((float) x, (float) lp[1], (float) z, from);
        s.worldOfLocalGrid((float) (x + Math.max(-RESOLVE, Math.min(RESOLVE, pushX))), (float) lp[1], (float) (z + Math.max(-RESOLVE, Math.min(RESOLVE, pushZ))), to);
        double nx = to[0] - from[0], nz = to[2] - from[2];
        double len = Math.sqrt(nx * nx + nz * nz);
        h.setPos(h.getX() + nx, h.getY(), h.getZ() + nz);
        if (len > 1e-6) {
            double into = (dv.x * nx + dv.z * nz) / len;
            if (into < 0) {
                h.setDeltaMovement(dv.x - into * nx / len, dv.y, dv.z - into * nz / len);
            }
        }
        h.needsSync = true;
        return true;
    }

    private static boolean clear(Structure s, Long2IntOpenHashMap cells, int x, double from, int z, double height) {
        for (int y = (int) Math.floor(from + 1e-6); y <= (int) Math.floor(from + height); y++) {
            if (!Double.isNaN(top(s, cells, x, y, z, 0.5, 0.5, 0.5))) {
                return false;
            }
        }
        return true;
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
