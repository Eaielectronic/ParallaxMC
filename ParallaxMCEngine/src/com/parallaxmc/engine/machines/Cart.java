package com.parallaxmc.engine.machines;

import com.mojang.datafixers.util.Pair;
import com.parallaxmc.engine.Orient;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.Collision;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.MinecartFurnace;
import net.minecraft.world.entity.vehicle.minecart.MinecartHopper;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.bukkit.entity.ArmorStand;
import org.joml.Vector3f;

final class Cart {
    static final double TIP = Math.cos(Math.toRadians(55));
    private static final double SLIDE = 0.0078125 / Math.sqrt(0.5);
    private static final double DROP = 0.05 / Math.sqrt(0.5);
    private static final double KICK = 0.3;

    final AbstractMinecart real;
    final AbstractMinecart twin;
    final Structure s;
    ArmorStand weight;
    private Vec3 lastPoint;

    Cart(AbstractMinecart real, AbstractMinecart twin, Structure s) {
        this.real = real;
        this.twin = twin;
        this.s = s;
    }

    int region() {
        int o = Plots.region((int) Math.floor(twin.getZ()));
        return o < 0 || o >= Orient.COUNT ? 0 : o;
    }

    Vector3f toWorld(double x, double y, double z) {
        int[] m = Orient.M[region()];
        Vector3f l = new Vector3f((float) (m[0] * x + m[1] * y + m[2] * z), (float) (m[3] * x + m[4] * y + m[5] * z), (float) (m[6] * x + m[7] * y + m[8] * z));
        return s.quat().transform(l);
    }

    Vector3f toYard(double x, double y, double z) {
        Vector3f l = s.quat().conjugate().transform(new Vector3f((float) x, (float) y, (float) z));
        int[] m = Orient.M[Orient.inv(region())];
        return new Vector3f(m[0] * l.x + m[1] * l.y + m[2] * l.z, m[3] * l.x + m[4] * l.y + m[5] * l.z, m[6] * l.x + m[7] * l.y + m[8] * l.z);
    }

    Vec3 point() {
        return velocityAt(s, real.position());
    }

    static Vec3 velocityAt(Structure s, Vec3 p) {
        Vector3f arm = new Vector3f((float) (p.x - s.px), (float) (p.y - s.py), (float) (p.z - s.pz));
        Vector3f spin = new Vector3f(s.ax, s.ay, s.az).cross(arm);
        return new Vec3((s.lx + spin.x) / 20.0, (s.ly + spin.y) / 20.0, (s.lz + spin.z) / 20.0);
    }

    void bump(Vec3 n, Vec3 wall) {
        if (n == null || n.horizontalDistanceSqr() < 1.0E-6) {
            return;
        }
        Vec3 u = new Vec3(n.x, 0, n.z).normalize();
        Vec3 v = worldVelocity();
        double into = v.subtract(wall).dot(u);
        if (into < 0 && twin instanceof MinecartTNT && real instanceof MinecartTNT r && v.horizontalDistanceSqr() >= 0.01) {
            r.explode(null, v.horizontalDistanceSqr());
            return;
        }
        Vector3f d = toYard(n.x, 0, n.z);
        twin.setPos(twin.getX() + d.x, twin.getY(), twin.getZ() + d.z);
        if (into < 0) {
            Vector3f dv = toYard(-u.x * into, 0, -u.z * into);
            twin.setDeltaMovement(twin.getDeltaMovement().add(dv.x, 0, dv.z));
        }
        twin.needsSync = true;
    }

    boolean upright() {
        return toYard(0, -1, 0).y <= -TIP;
    }

    static boolean upright(Structure s, int o) {
        Vector3f l = s.quat().conjugate().transform(new Vector3f(0, -1, 0));
        int[] m = Orient.M[Orient.inv(o)];
        return m[3] * l.x + m[4] * l.y + m[5] * l.z <= -TIP;
    }

    BlockState rail() {
        BlockState st = twin.level().getBlockState(twin.getCurrentBlockPosOrRailBelow());
        return BaseRailBlock.isRail(st) ? st : null;
    }

    static Vec3 track(BlockState rail) {
        RailShape shape = rail.getValue(((BaseRailBlock) rail.getBlock()).getShapeProperty());
        Pair<Vec3i, Vec3i> ex = AbstractMinecart.exits(shape);
        Vec3 d = new Vec3(ex.getSecond().getX() - ex.getFirst().getX(), 0, ex.getSecond().getZ() - ex.getFirst().getZ());
        return d.normalize();
    }

    static Vec3 climb(BlockState rail) {
        RailShape shape = rail.getValue(((BaseRailBlock) rail.getBlock()).getShapeProperty());
        if (!shape.isSlope()) {
            return null;
        }
        Pair<Vec3i, Vec3i> ex = AbstractMinecart.exits(shape);
        Vec3i up = ex.getFirst().getY() > 0 ? ex.getFirst() : ex.getSecond();
        return new Vec3(up.getX(), 0, up.getZ());
    }

    void step() {
        BlockState rail = rail();
        Vec3 d = rail == null ? null : track(rail);
        Vec3 add = slide(d).add(inertia(d)).add(pushes()).add(intent());
        twin.setDeltaMovement(twin.getDeltaMovement().add(add.x, 0, add.z));
        twin.needsSync = true;
    }

    private Vec3 slide(Vec3 d) {
        Vector3f g = toYard(0, -1, 0);
        Vec3 h = new Vec3(g.x, 0, g.z);
        if (d == null) {
            return h.scale(SLIDE);
        }
        double along = h.dot(d);
        double speed = twin.getDeltaMovement().horizontalDistance();
        return d.scale(along * (SLIDE + DROP * speed));
    }

    private Vec3 inertia(Vec3 d) {
        Vec3 p = point();
        Vec3 prev = lastPoint;
        lastPoint = p;
        if (prev == null) {
            return Vec3.ZERO;
        }
        Vec3 dv = prev.subtract(p);
        if (dv.lengthSqr() > KICK * KICK) {
            return Vec3.ZERO;
        }
        Vector3f y = toYard(dv.x, dv.y, dv.z);
        Vec3 h = new Vec3(y.x, 0, y.z);
        return d == null ? h : d.scale(h.dot(d));
    }

    private Vec3 pushes() {
        Vec3 out = Vec3.ZERO;
        AABB box = real.getBoundingBox();
        for (Entity e : real.level().getEntities(real, box, e -> e instanceof LivingEntity && !e.isSpectator() && !real.hasPassenger(e) && !e.noPhysics)) {
            double xa = e.getX() - real.getX(), za = e.getZ() - real.getZ();
            double dd = xa * xa + za * za;
            if (dd < 1.0E-4) {
                continue;
            }
            dd = Math.sqrt(dd);
            double pow = Math.min(1.0, 1.0 / dd) * 0.05 / dd;
            Vector3f y = toYard(-xa * pow, 0, -za * pow);
            out = out.add(y.x, 0, y.z);
            e.push(xa * pow / 4.0, 0, za * pow / 4.0);
        }
        return out;
    }

    private Vec3 intent() {
        if (!(real.getFirstPassenger() instanceof ServerPlayer p)) {
            return Vec3.ZERO;
        }
        Vec3 mi = p.getLastClientMoveIntent();
        if (mi.lengthSqr() <= 0 || twin.getDeltaMovement().horizontalDistanceSqr() >= 0.01) {
            return Vec3.ZERO;
        }
        Vector3f y = toYard(mi.x * 0.001, 0, mi.z * 0.001);
        return new Vec3(y.x, 0, y.z);
    }

    void mirror() {
        if (twin instanceof MinecartFurnace t && real instanceof MinecartFurnace r) {
            r.fuel = t.fuel;
            r.push = Vec3.ZERO;
        }
        if (twin instanceof MinecartHopper t && real instanceof MinecartHopper r && r.isEnabled() != t.isEnabled()) {
            r.setEnabled(t.isEnabled());
        }
        if (twin instanceof MinecartTNT t && real instanceof MinecartTNT r && t.isPrimed()) {
            if (!r.isPrimed()) {
                r.primeFuse(null);
                r.fuse = t.getFuse();
            }
            t.fuse = -1;
        }
    }

    void place(Yard yard) {
        double[] w = new double[3];
        yard.worldOf(s, twin.getX(), twin.getY(), twin.getZ(), w);
        Vector3f b = facing();
        float yaw = (float) Math.toDegrees(Math.atan2(b.z, b.x));
        float pitch = (float) Math.toDegrees(Math.asin(Math.max(-1f, Math.min(1f, b.y))));
        real.setPos(w[0], w[1], w[2]);
        real.setYRot(yaw);
        real.setXRot(pitch);
        real.setDeltaMovement(Vec3.ZERO);
        real.resetFallDistance();
        real.needsSync = true;
    }

    private Vector3f facing() {
        double a = Math.toRadians(twin.getYRot());
        Vec3 b = new Vec3(Math.cos(a), 0, Math.sin(a));
        BlockState rail = rail();
        Vec3 up = rail == null ? null : climb(rail);
        if (up != null) {
            b = new Vec3(b.x, b.dot(up), b.z).normalize();
        }
        return toWorld(b.x, b.y, b.z).normalize();
    }

    Vec3 worldVelocity() {
        Vec3 v = twin.getDeltaMovement();
        Vector3f w = toWorld(v.x, v.y, v.z);
        Vec3 p = lastPoint == null ? point() : lastPoint;
        return new Vec3(w.x + p.x, w.y + p.y, w.z + p.z);
    }

    boolean leaving() {
        if (rail() != null) {
            return false;
        }
        int x = (int) Math.floor(twin.getX()), y = (int) Math.floor(twin.getY()), z = (int) Math.floor(twin.getZ());
        return Yard.cellIndex(s, x, y, z) < 0 && Yard.cellIndex(s, x, y - 1, z) < 0;
    }

    boolean inside(Yard yard) {
        double[] lp = Plots.localPoint(s.plot, twin.getX(), twin.getY(), twin.getZ());
        int[] b = s.bounds();
        return lp[0] >= b[0] - 1 && lp[0] <= b[3] + 2 && lp[1] >= b[1] - 1 && lp[1] <= b[4] + 2 && lp[2] >= b[2] - 1 && lp[2] <= b[5] + 2;
    }

    static int railAt(Structure s, int x, int y, int z) {
        int i = s.cells().get(Structure.key(x, y, z));
        return i >= 0 && s.states[i].is(BlockTags.RAILS) ? i : -1;
    }

    static int railIndex(Structure s, double[] lp) {
        int x = (int) Math.floor(lp[0]), y = (int) Math.floor(lp[1]), z = (int) Math.floor(lp[2]);
        int i = railAt(s, x, y, z);
        return i >= 0 ? i : railAt(s, x, y - 1, z);
    }

    static int footing(Structure s, double[] lp) {
        int i = railIndex(s, lp);
        if (i >= 0) {
            return i;
        }
        double feet = lp[1] - 0.05;
        int x = (int) Math.floor(lp[0]), y = (int) Math.floor(feet - 0.1), z = (int) Math.floor(lp[2]);
        i = s.cells().get(Structure.key(x, y, z));
        if (i < 0) {
            return -1;
        }
        VoxelShape sh = Collision.shape(s.states[i], s.o(i));
        return !sh.isEmpty() && Math.abs(y + sh.max(Direction.Axis.Y) - feet) < 0.35 ? i : -1;
    }
}
