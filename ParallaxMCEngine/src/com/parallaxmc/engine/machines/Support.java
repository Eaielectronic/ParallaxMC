package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.SimWorld;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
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
    public static boolean enabled = true;
    public int carried;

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
        for (SimWorld sw : worlds.values()) {
            if (yard.test(sw.world) || sw.world.getPlayers().isEmpty()) {
                continue;
            }
            for (Structure s : sw.bodies.values().toArray(new Structure[0])) {
                if (!s.hasInfo || s.solid || s.n == 0) {
                    continue;
                }
                boolean near = false;
                for (Player p : sw.world.getPlayers()) {
                    double dx = p.getLocation().getX() - s.px, dz = p.getLocation().getZ() - s.pz;
                    if (dx * dx + dz * dz < (s.radius + 64) * (s.radius + 64)) {
                        near = true;
                        break;
                    }
                }
                if (!near) {
                    continue;
                }
                Quaternionf q = new Quaternionf(s.qx, s.qy, s.qz, s.qw);
                Vector3f up = q.transform(new Vector3f(0, 1, 0));
                if (up.y < 0.7f) {
                    continue;
                }
                double r = s.radius + 1.5;
                List<Entity> list = (List<Entity>) sw.world.getNearbyEntities(new Location(sw.world, s.px, s.py, s.pz), r, r, r);
                if (list.isEmpty()) {
                    continue;
                }
                Long2IntOpenHashMap cells = s.cells();
                for (Entity e : list) {
                    if (!carriable(e) || !e.isValid()) {
                        continue;
                    }
                    carry(s, e, cells, q);
                }
            }
        }
    }

    private void carry(Structure s, Entity e, Long2IntOpenHashMap cells, Quaternionf q) {
        Location l = e.getLocation();
        s.localGridOfWorld(l.getX(), l.getY(), l.getZ(), lp);
        int cx = (int) Math.floor(lp[0]), cz = (int) Math.floor(lp[2]);
        int cy = (int) Math.floor(lp[1] - 0.001);
        int vi = cells.get(Structure.key(cx, cy, cz));
        double top;
        boolean blocked = false;
        if (vi >= 0 && (top = topOf(s.states[vi])) > 0 && walker(e) && lp[1] < top + cy - 0.95 && lp[1] - cy < 0.6) {
            int below = cells.get(Structure.key(cx, cy - 1, cz));
            if (below < 0 || (top = topOf(s.states[below])) <= 0) {
                return;
            }
            top += cy - 1;
            blocked = true;
            if (lp[1] > top + 0.6 || lp[1] < top - 0.95) {
                return;
            }
        } else if (vi >= 0 && (top = topOf(s.states[vi])) > 0) {
            top += cy;
            if (lp[1] > top + 0.05 || lp[1] < top - 0.95) {
                return;
            }
        } else {
            int below = cells.get(Structure.key(cx, cy - 1, cz));
            if (below < 0 || (top = topOf(s.states[below])) <= 0) {
                return;
            }
            top += cy - 1;
            if (lp[1] > top + 0.05 || lp[1] < top - 0.95) {
                return;
            }
        }
        net.minecraft.world.entity.Entity h = ((CraftEntity) e).getHandle();
        if (e instanceof FallingBlock fb && h.getDeltaMovement().y <= 0) {
            land(s, fb, cx, (int) Math.round(top), cz);
            return;
        }
        s.worldOfLocalGrid((float) lp[0], (float) top, (float) lp[2], wp);
        Vector3f arm = new Vector3f((float) (wp[0] - s.px), (float) (wp[1] - s.py), (float) (wp[2] - s.pz));
        Vector3f spin = new Vector3f(s.ax, s.ay, s.az).cross(arm);
        double vx = (s.lx + spin.x) / 20.0, vy = (s.ly + spin.y) / 20.0, vz = (s.lz + spin.z) / 20.0;
        Vec3 dv = h.getDeltaMovement();
        double rx = blocked ? 0 : (dv.x - vx) * 0.6, rz = blocked ? 0 : (dv.z - vz) * 0.6;
        h.setPos(wp[0], wp[1] + 0.001, wp[2]);
        h.setDeltaMovement(vx + rx, Math.max(vy, 0), vz + rz);
        h.setOnGround(true);
        h.needsSync = true;
        carried++;
    }

    private static double topOf(BlockState st) {
        if (BlockShapes.ghost(st)) {
            return -1;
        }
        VoxelShape sh;
        try {
            sh = st.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (RuntimeException ex) {
            return -1;
        }
        return sh.isEmpty() ? -1 : sh.max(Direction.Axis.Y);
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
