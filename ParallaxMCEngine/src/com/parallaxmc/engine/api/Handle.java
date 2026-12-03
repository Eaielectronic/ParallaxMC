package com.parallaxmc.engine.api;

import com.parallaxmc.api.BodyState;
import com.parallaxmc.api.BodyType;
import com.parallaxmc.api.PhysicsStructure;
import com.parallaxmc.api.StructureBehavior;
import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.Behavior;
import com.parallaxmc.engine.physics.Cmd;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;

public final class Handle implements PhysicsStructure {
    private Structure at;

    private Handle(Structure s) {
        this.at = s;
    }

    private Structure live() {
        at = at.current();
        return at;
    }

    public static Handle of(Structure s) {
        if (s.handle instanceof Handle h) {
            return h;
        }
        Handle h = new Handle(s);
        s.handle = h;
        return h;
    }

    public Structure structure() {
        return live();
    }

    @Override
    public int id() {
        Structure s = live();
        return s.id;
    }

    @Override
    public String name() {
        Structure s = live();
        return s.name;
    }

    @Override
    public World world() {
        Structure s = live();
        return s.world.world;
    }

    @Override
    public BodyType type() {
        Structure s = live();
        return s.kind == Structure.KINEMATIC ? BodyType.KINEMATIC : s.kind == Structure.FIXED ? BodyType.FIXED : BodyType.DYNAMIC;
    }

    @Override
    public BodyState state() {
        Structure s = live();
        return switch (s.state) {
            case 1 -> BodyState.SLEEPING;
            case 2 -> BodyState.FROZEN;
            case 3 -> BodyState.SLOW;
            case 4 -> BodyState.WAITING;
            default -> BodyState.ACTIVE;
        };
    }

    @Override
    public boolean exists() {
        Structure s = live();
        return s.world.bodies.get(s.id) == s;
    }

    @Override
    public boolean ready() {
        Structure s = live();
        return s.hasInfo && s.world.bodies.get(s.id) == s;
    }

    @Override
    public Vector position() {
        Structure s = live();
        return new Vector(s.px, s.py, s.pz);
    }

    @Override
    public Quaternionf rotation() {
        Structure s = live();
        return new Quaternionf(s.qx, s.qy, s.qz, s.qw);
    }

    @Override
    public Vector velocity() {
        Structure s = live();
        return new Vector(s.lx, s.ly, s.lz);
    }

    @Override
    public Vector angularVelocity() {
        Structure s = live();
        return new Vector(s.ax, s.ay, s.az);
    }

    @Override
    public double mass() {
        Structure s = live();
        return s.mass;
    }

    @Override
    public double radius() {
        Structure s = live();
        return s.radius;
    }

    @Override
    public int blockCount() {
        Structure s = live();
        return s.n;
    }

    @Override
    public BlockData block(int index) {
        Structure s = live();
        return CraftBlockData.createData(s.states[index]);
    }

    @Override
    public Vector localPosition(int index) {
        Structure s = live();
        return new Vector(s.vx[index], s.vy[index], s.vz[index]);
    }

    @Override
    public Location toWorld(Vector local) {
        Structure s = live();
        double[] o = new double[3];
        Structure.localToWorld((float) local.getX() - s.comX, (float) local.getY() - s.comY, (float) local.getZ() - s.comZ, s.px, s.py, s.pz, s.qx, s.qy, s.qz, s.qw, o);
        return new Location(s.world.world, o[0], o[1], o[2]);
    }

    @Override
    public void setVelocity(Vector linear, Vector angular) {
        Structure s = live();
        s.world.cmd().body(Cmd.BODY_VEL, s.id).f32((float) linear.getX()).f32((float) linear.getY()).f32((float) linear.getZ())
            .f32((float) angular.getX()).f32((float) angular.getY()).f32((float) angular.getZ());
    }

    @Override
    public void applyImpulse(Vector impulse, Location at) {
        Structure s = live();
        s.world.cmd().body(Cmd.BODY_IMPULSE, s.id).f32((float) impulse.getX()).f32((float) impulse.getY()).f32((float) impulse.getZ())
            .f64(at.getX()).f64(at.getY()).f64(at.getZ());
    }

    @Override
    public void applyForce(Vector force, Vector torque) {
        Structure s = live();
        s.world.cmd().body(Cmd.BODY_FORCE, s.id).f32((float) force.getX()).f32((float) force.getY()).f32((float) force.getZ())
            .f32((float) torque.getX()).f32((float) torque.getY()).f32((float) torque.getZ());
    }

    @Override
    public void teleport(Location centre, Quaternionf rotation) {
        Structure s = live();
        Quaternionf q = new Quaternionf(rotation).normalize();
        s.world.cmd().body(Cmd.BODY_TELEPORT, s.id).f64(centre.getX()).f64(centre.getY()).f64(centre.getZ()).f32(q.x).f32(q.y).f32(q.z).f32(q.w);
    }

    @Override
    public void setBehavior(StructureBehavior behavior) {
        Structure s = live();
        s.behavior = behavior == null ? null : new Behavior() {
            @Override
            public void tick(Structure st, Cmd c, int tick) {
                behavior.tick(Handle.this, tick);
            }

            @Override
            public String describe() {
                return behavior.describe();
            }
        };
    }

    @Override
    public String behavior() {
        Structure s = live();
        return s.behavior == null ? null : s.behavior.describe();
    }

    @Override
    public Map<String, String> data() {
        Structure s = live();
        return s.data;
    }

    @Override
    public boolean isSeat(int index) {
        Structure s = live();
        return index >= 0 && index < s.n && BlockShapes.isSeat(s.states[index]);
    }

    @Override
    public int seatCount() {
        Structure s = live();
        return s.seatCount();
    }

    @Override
    public boolean seat(Player player, boolean pilot) {
        Structure s = live();
        return exists() && Api.engine.vertex.sit(player, s, pilot);
    }

    @Override
    public List<PhysicsStructure> breakBlock(int index, boolean drops) {
        Structure s = live();
        if (!exists() || index < 0 || index >= s.n) {
            return List.of();
        }
        Set<Integer> before = new HashSet<>(s.world.bodies.keySet());
        Api.engine.breakVoxel(null, s, index, drops);
        List<PhysicsStructure> out = new ArrayList<>();
        if (exists()) {
            out.add(this);
        }
        for (Structure o : s.world.bodies.values()) {
            if (!before.contains(o.id) && o.handle != this) {
                out.add(of(o));
            }
        }
        return out;
    }

    @Override
    public int disassemble(boolean force) {
        Structure s = live();
        return exists() ? Api.engine.plugin.commands.assembling.disassemble(null, s, force) : -1;
    }

    @Override
    public void remove() {
        Structure s = live();
        if (exists()) {
            Api.engine.remove(s);
        }
    }

    @Override
    public boolean equals(Object o) {
        return o == this;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }
}
