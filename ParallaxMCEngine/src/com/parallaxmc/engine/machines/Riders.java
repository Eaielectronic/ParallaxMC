package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.MobPaths;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.Collision;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class Riders {
    private static final double STEP = 0.6;
    private static final double JUMP = 0.42;
    private static final double RESOLVE = 0.5;
    private static final double PLAYER_VOLUME = 0.6 * 0.6 * 1.8;
    private static final double TELEPORT = 4.0;
    private static final int AIRBORNE = 3;
    private static final double EDGE = 0.01;
    private static final double STILL = 1e-4;

    private static final class Ride {
        final Mob mob;
        Structure on;
        double x, y, z;
        Vec3 at;
        boolean standing;
        int seen;

        Ride(Mob mob) {
            this.mob = mob;
        }
    }

    private final Host plugin;
    private final Map<Integer, Ride> rides = new HashMap<>();
    private final double[] lp = new double[3];
    private final double[] wp = new double[3];
    private int turn;

    Riders(Host plugin) {
        this.plugin = plugin;
    }

    static Vec3 velocity(Structure s, double x, double y, double z) {
        double rx = x - s.px, ry = y - s.py, rz = z - s.pz;
        return new Vec3((s.lx + s.ay * rz - s.az * ry) / 20.0, (s.ly + s.az * rx - s.ax * rz) / 20.0, (s.lz + s.ax * ry - s.ay * rx) / 20.0);
    }

    void begin() {
        for (Iterator<Ride> it = rides.values().iterator(); it.hasNext();) {
            Ride r = it.next();
            if (r.seen != turn) {
                it.remove();
                release(r);
            }
        }
        turn++;
    }

    private static void release(Ride r) {
        Mob m = r.mob;
        if (m.isRemoved() || !r.on.hasInfo) {
            return;
        }
        m.setDeltaMovement(m.getDeltaMovement().add(velocity(r.on, m.getX(), m.getY(), m.getZ())));
        m.needsSync = true;
    }

    boolean carry(Structure s, Mob m, Long2IntOpenHashMap cells) {
        Ride ride = rides.get(m.getId());
        if (ride != null && ride.on != s) {
            if (ride.seen == turn) {
                return false;
            }
            if (ride.on.hasInfo && ride.on.world == s.world && supported(ride.on, m)) {
                return false;
            }
            release(ride);
            rides.remove(m.getId());
            ride = null;
        }
        boolean aboard = ride != null;
        if (aboard) {
            Vec3 own = m.position().subtract(ride.at);
            if (own.lengthSqr() < TELEPORT * TELEPORT) {
                s.worldOfLocalGrid((float) ride.x, (float) ride.y, (float) ride.z, wp);
                m.setPos(wp[0] + own.x, wp[1] + own.y, wp[2] + own.z);
            }
        }
        s.localGridOfWorld(m.getX(), m.getY(), m.getZ(), lp);
        Vec3 dv = m.getDeltaMovement();
        if (!aboard) {
            dv = dv.subtract(velocity(s, m.getX(), m.getY(), m.getZ()));
        }
        double half = m.getBbWidth() / 2 - EDGE;
        double floor = floor(s, cells, half);
        boolean standing = dv.y <= 0.1 && !Double.isNaN(floor) && lp[1] <= floor + 0.05 && lp[1] >= floor - 0.95;
        Vec3 hit = resolve(s, cells, m, dv, standing);
        boolean riding = aboard || standing;
        if (hit != null) {
            dv = hit;
            standing = standing && dv.y <= 0.1;
            s.localGridOfWorld(m.getX(), m.getY(), m.getZ(), lp);
        }
        if (standing) {
            s.worldOfLocalGrid((float) lp[0], (float) floor, (float) lp[2], wp);
            m.setPos(wp[0], wp[1] + 0.001, wp[2]);
            lp[1] = floor + 0.001;
            if (m.fallDistance > 0 && (ride == null || !ride.standing)) {
                m.causeFallDamage(m.fallDistance, 1.0F, m.damageSources().fall());
            }
            m.resetFallDistance();
            m.setDeltaMovement(dv.x, 0, dv.z);
            m.setOnGround(true);
            load(s, m, ride == null || !ride.standing);
            MobPaths.follow(m, s);
        } else if (!riding || !above(s, cells, half)) {
            if (hit != null) {
                m.setDeltaMovement(aboard ? dv : dv.add(velocity(s, m.getX(), m.getY(), m.getZ())));
            }
            return hit != null;
        } else {
            m.setDeltaMovement(dv);
        }
        if (hit != null || !still(s)) {
            m.needsSync = true;
        }
        if (ride == null) {
            ride = new Ride(m);
            rides.put(m.getId(), ride);
        }
        ride.on = s;
        ride.x = lp[0];
        ride.y = lp[1];
        ride.z = lp[2];
        ride.at = m.position();
        ride.standing = standing;
        ride.seen = turn;
        return true;
    }

    private static boolean still(Structure s) {
        return s.lx * s.lx + s.ly * s.ly + s.lz * s.lz + s.ax * s.ax + s.ay * s.ay + s.az * s.az < STILL;
    }

    private boolean supported(Structure s, Mob m) {
        s.localGridOfWorld(m.getX(), m.getY(), m.getZ(), lp);
        double floor = floor(s, s.cells(), m.getBbWidth() / 2 - EDGE);
        return !Double.isNaN(floor) && lp[1] <= floor + 0.5 && lp[1] >= floor - 0.95;
    }

    private double floor(Structure s, Long2IntOpenHashMap cells, double half) {
        int cy = (int) Math.floor(lp[1] + 0.001);
        double best = Double.NaN;
        for (int cx = (int) Math.floor(lp[0] - half); cx <= (int) Math.floor(lp[0] + half); cx++) {
            for (int cz = (int) Math.floor(lp[2] - half); cz <= (int) Math.floor(lp[2] + half); cz++) {
                double fx = lp[0] - cx, fz = lp[2] - cz;
                double top = Support.top(s, cells, cx, cy, cz, fx, fz, half);
                if (Double.isNaN(top) || top - lp[1] > STEP) {
                    top = Support.top(s, cells, cx, cy - 1, cz, fx, fz, half);
                }
                if (!(top <= best) && !Double.isNaN(top)) {
                    best = top;
                }
            }
        }
        return best;
    }

    private boolean above(Structure s, Long2IntOpenHashMap cells, double half) {
        double y = lp[1];
        for (int k = 0; k <= AIRBORNE; k++) {
            boolean over = !Double.isNaN(floor(s, cells, half));
            lp[1]--;
            if (over) {
                lp[1] = y;
                return true;
            }
        }
        lp[1] = y;
        return false;
    }

    private void load(Structure s, Entity h, boolean landed) {
        if (s.kind != Structure.DYNAMIC || !plugin.engine.weight) {
            return;
        }
        double volume = h.getBbWidth() * h.getBbWidth() * h.getBbHeight();
        float mass = (float) (plugin.engine.playerMass * volume / PLAYER_VOLUME);
        s.world.cmd().body(Cmd.BODY_LOAD, s.id).f32(0).f32(mass * plugin.engine.gravity).f32(0).f64(wp[0]).f64(wp[1]).f64(wp[2]).u8(landed ? 1 : 0);
    }

    private Vec3 resolve(Structure s, Long2IntOpenHashMap cells, Mob m, Vec3 dv, boolean standing) {
        double half = m.getBbWidth() / 2, y0 = lp[1] + STEP, y1 = lp[1] + m.getBbHeight() - 0.01;
        double x = lp[0], y = lp[1], z = lp[2];
        double pushX = 0, pushZ = 0, high = Double.NEGATIVE_INFINITY;
        int stepX = 0, stepZ = 0;
        for (int cx = (int) Math.floor(x - half); cx <= (int) Math.floor(x + half); cx++) {
            for (int cy = (int) Math.floor(y); cy <= (int) Math.floor(y1); cy++) {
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
                        if (by > high) {
                            high = by;
                            stepX = cx;
                            stepZ = cz;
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
            return null;
        }
        double[] from = new double[3];
        double[] to = new double[3];
        s.worldOfLocalGrid((float) x, (float) y, (float) z, from);
        s.worldOfLocalGrid((float) (x + Math.max(-RESOLVE, Math.min(RESOLVE, pushX))), (float) y, (float) (z + Math.max(-RESOLVE, Math.min(RESOLVE, pushZ))), to);
        double nx = to[0] - from[0], nz = to[2] - from[2];
        double len = Math.sqrt(nx * nx + nz * nz);
        m.setPos(m.getX() + nx, m.getY(), m.getZ() + nz);
        double into = len > 1e-6 ? (dv.x * nx + dv.z * nz) / len : 0;
        if (into >= 0) {
            return dv;
        }
        if (standing && into < -0.003 && high - y <= 1.0 + 1e-3 && clear(s, cells, stepX, high, stepZ, m.getBbHeight())) {
            return new Vec3(dv.x, JUMP, dv.z);
        }
        return new Vec3(dv.x - into * nx / len, dv.y, dv.z - into * nz / len);
    }

    private static boolean clear(Structure s, Long2IntOpenHashMap cells, int x, double from, int z, double height) {
        for (int y = (int) Math.floor(from + 1e-6); y <= (int) Math.floor(from + height); y++) {
            if (!Double.isNaN(Support.top(s, cells, x, y, z, 0.5, 0.5, 0.5))) {
                return false;
            }
        }
        return true;
    }
}
