package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Vehicle {
    public static final float LIFT_SPEED = 11f;

    public final int[] props;
    public final Vector3f[] propDir;
    public final int[] rudders;
    public final int[] wings;

    private Vehicle(int[] props, Vector3f[] propDir, int[] rudders, int[] wings) {
        this.props = props;
        this.propDir = propDir;
        this.rudders = rudders;
        this.wings = wings;
    }

    public static Vehicle scan(BlockState[] states) {
        IntArrayList p = new IntArrayList();
        List<Vector3f> d = new ArrayList<>();
        IntArrayList r = new IntArrayList();
        IntArrayList w = new IntArrayList();
        boolean seat = false;
        for (BlockState s : states) {
            if (s.getBlock() instanceof StairBlock && s.hasProperty(BlockStateProperties.HALF) && s.getValue(BlockStateProperties.HALF) == Half.BOTTOM) {
                seat = true;
                break;
            }
        }
        if (!seat) {
            return null;
        }
        for (int i = 0; i < states.length; i++) {
            BlockState s = states[i];
            if ((s.is(Blocks.OBSERVER) || s.is(Blocks.BLAST_FURNACE) || s.is(Blocks.DISPENSER)) && (s.hasProperty(BlockStateProperties.FACING) || s.hasProperty(BlockStateProperties.HORIZONTAL_FACING))) {
                Direction f = s.hasProperty(BlockStateProperties.FACING) ? s.getValue(BlockStateProperties.FACING) : s.getValue(BlockStateProperties.HORIZONTAL_FACING);
                p.add(i);
                d.add(new Vector3f(f.getStepX(), f.getStepY(), f.getStepZ()));
            } else if (s.getBlock() instanceof TrapDoorBlock) {
                r.add(i);
            } else if (s.getBlock() instanceof SlabBlock) {
                w.add(i);
            }
        }
        if (p.isEmpty()) {
            return null;
        }
        return new Vehicle(p.toIntArray(), d.toArray(new Vector3f[0]), r.toIntArray(), w.toIntArray());
    }

    private static Vector3f local(Structure s, int i) {
        return new Vector3f(s.vx[i] + 0.5f - s.comX, s.vy[i] + 0.5f - s.comY, s.vz[i] + 0.5f - s.comZ);
    }

    private Vector3f axis() {
        Vector3f f = new Vector3f();
        for (Vector3f dir : propDir) {
            f.add(dir);
        }
        return f.lengthSquared() < 1e-6f ? f.set(0, 0, 1) : f.normalize();
    }

    public Vector3f heading(Structure s) {
        return s.quat().transform(axis());
    }

    public float[] control(Structure s, float forward, float turn, int pitch, float thrust, float g) {
        Quaternionf q = s.quat();
        float m = Math.max(s.mass, 1f);
        Vector3f force = new Vector3f();
        Vector3f torque = new Vector3f();
        Vector3f fwdLocal = axis();
        Vector3f fwd = q.transform(new Vector3f(fwdLocal));
        Vector3f up = q.transform(new Vector3f(0, 1, 0));
        Vector3f right = new Vector3f(fwd).cross(up).normalize();
        Vector3f v = new Vector3f(s.lx, s.ly, s.lz);
        Vector3f w = new Vector3f(s.ax, s.ay, s.az);
        float r2 = Math.max(s.radius * s.radius * 0.3f, 1f);
        float inertia = m * r2;
        float power = forward > 0 ? forward : forward * 0.5f;
        if (power != 0f) {
            float accel = wings.length > 0 ? Math.max(thrust * 2.5f, g * 1.4f) : Math.abs(fwdLocal.y) > 0.7f ? g * 1.7f : thrust * 2.5f;
            float airflow = Math.max(0.2f, 1f - Math.max(0f, v.dot(fwd) * Math.signum(power)) / 45f);
            float air = Math.max(0.25f, Math.min(1.2f, Aero.pressure(s.py)));
            float each = accel * m / props.length * power * airflow * air;
            for (int k = 0; k < props.length; k++) {
                Vector3f f = q.transform(new Vector3f(propDir[k])).mul(each);
                Vector3f at = q.transform(local(s, props[k]));
                at.sub(new Vector3f(up).mul(at.dot(up)));
                force.add(f);
                torque.add(new Vector3f(at).cross(f));
            }
        }
        float vf = v.dot(fwd);
        Vector3f side = new Vector3f(v).sub(new Vector3f(fwd).mul(vf)).sub(new Vector3f(up).mul(v.dot(up)));
        float keel = rudders.length > 0 ? 2.0f : 0.8f;
        force.add(side.mul(-keel * m));
        float lever = 1f;
        if (rudders.length > 0) {
            float sum = 0f;
            for (int i : rudders) {
                sum += local(s, i).length();
            }
            lever = Math.max(1f, sum / rudders.length);
        }
        float steer = (rudders.length > 0 ? 1.0f : 0.35f) * (0.35f + Math.min(1f, Math.abs(vf) / 6f));
        float yawRate = w.dot(up);
        float maxTurn = wings.length > 0 ? 0.8f : 1.6f;
        torque.add(new Vector3f(up).mul((turn * maxTurn * steer * Math.min(lever, 4f) / 4f - yawRate) * inertia * 2.5f));
        if (wings.length > 0) {
            float rollErr = right.y;
            float rollRate = w.dot(fwd);
            torque.add(new Vector3f(fwd).mul((rollErr * 4f - rollRate * 1.5f) * inertia));
            float pitchRate = w.dot(right);
            float level = pitch == 0 ? -fwd.y * 1.5f : 0f;
            torque.add(new Vector3f(right).mul((pitch * 1.2f + level - pitchRate) * inertia * 2f));
            force.add(new Vector3f(fwd).mul(-0.07f * vf * Math.abs(vf) * m));
        } else {
            Vector3f err = new Vector3f(up).cross(0f, 1f, 0f);
            Vector3f wh = new Vector3f(w.x, 0f, w.z);
            torque.add(err.mul(9f * inertia)).sub(wh.mul(4f * inertia));
            if (s.gravityScale == 0f || s.aero != null && s.aero.levitite > 0) {
                force.y += pitch * thrust * m;
                force.y -= v.y * 1.5f * m;
            }
        }
        return new float[] {force.x, force.y, force.z, torque.x, torque.y, torque.z};
    }
}
