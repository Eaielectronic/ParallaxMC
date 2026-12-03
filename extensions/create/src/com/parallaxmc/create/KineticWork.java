package com.parallaxmc.create;

import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.machines.Plots;
import com.parallaxmc.engine.machines.Yard;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.Joints;
import com.parallaxmc.engine.physics.Pick;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.physics.Wind;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class KineticWork {
    final Kinetics kinetics;

    KineticWork(Kinetics kinetics) {
        this.kinetics = kinetics;
    }

    void sources(Kinetics.Node n, World w, int tick) {
        switch (n.part) {
            case MOTOR -> {
                n.source = n.motorRpm;
                n.cap = 16384f;
            }
            case CRANK -> {
                if (n.crank > 0) {
                    n.crank--;
                    n.source = n.motorRpm;
                    n.cap = 256f;
                } else {
                    n.source = 0f;
                    n.cap = 0f;
                }
            }
            case WATER_WHEEL -> {
                if (tick % 10 == 0) {
                    float[] r = water(n, w);
                    if (r[0] == 0f && kinetics.e().yard != null && kinetics.e().yard.isYard(w)) {
                        r = waterAboard(n);
                    }
                    n.source = r[0];
                    n.cap = r[1];
                }
            }
            case ENGINE -> {
                if (tick % 20 == 0) {
                    int level = boiler(n, w);
                    n.source = level * 16f;
                    n.cap = level * 1024f;
                }
            }
            case BEARING -> {
                if (tick % 20 == 0) {
                    int s = kinetics.bearings.sails(n);
                    if (s >= 8) {
                        float wind = Math.max(0.5f, Wind.speed);
                        n.source = Math.min(16f, (1f + s / 16f) * wind * 0.5f);
                        n.cap = s * 64f;
                    } else {
                        n.source = 0f;
                        n.cap = 0f;
                    }
                }
            }
            default -> {
            }
        }
    }

    float[] water(Kinetics.Node n, World w) {
        Vector3f ax = Kinetics.axisUnit(n.axis);
        int[][] around = new int[8][3];
        int k = 0;
        for (int a = -1; a <= 1; a++) {
            for (int b = -1; b <= 1; b++) {
                if (a == 0 && b == 0) {
                    continue;
                }
                int dx, dy, dz;
                if (n.axis == 0) {
                    dx = 0;
                    dy = a;
                    dz = b;
                } else if (n.axis == 1) {
                    dx = a;
                    dy = 0;
                    dz = b;
                } else {
                    dx = a;
                    dy = b;
                    dz = 0;
                }
                around[k][0] = dx;
                around[k][1] = dy;
                around[k][2] = dz;
                k++;
            }
        }
        ServerLevel level = ((CraftWorld) w).getHandle();
        double torque = 0;
        int wet = 0;
        for (int[] o : around) {
            BlockPos pos = new BlockPos(n.x + o[0], n.y + o[1], n.z + o[2]);
            FluidState fs = level.getFluidState(pos);
            if (fs.isEmpty()) {
                continue;
            }
            wet++;
            Vec3 flow = fs.getFlow(level, pos);
            Vector3f r = new Vector3f(o[0], o[1], o[2]);
            Vector3f fl = new Vector3f((float) flow.x, (float) (flow.y - (fs.isSource() ? 0 : 0.3)), (float) flow.z);
            torque += new Vector3f(r).cross(fl).dot(ax);
        }
        if (wet == 0 || Math.abs(torque) < 0.05) {
            return new float[] {0f, 0f};
        }
        float rpm = (float) Math.signum(torque) * Math.min(16f, 4f + (float) Math.abs(torque) * 4f);
        return new float[] {rpm, 128f * wet};
    }

    float[] waterAboard(Kinetics.Node n) {
        Structure s = kinetics.e().yard.ownerAt(n.x, n.y, n.z);
        if (s == null || !s.hasInfo) {
            return new float[] {0f, 0f};
        }
        double[] c = new double[3];
        s.worldOfLocalGrid(n.x - Plots.originX(s.plot) + 0.5f, n.y - Plots.BASE_Y + 0.5f, n.z + 0.5f, c);
        Quaternionf q = s.quat();
        Vector3f localAxis = Kinetics.axisUnit(n.axis);
        Vector3f wa = q.transform(new Vector3f(localAxis));
        Kinetics.Node shadow = new Kinetics.Node();
        shadow.x = (int) Math.floor(c[0]);
        shadow.y = (int) Math.floor(c[1]);
        shadow.z = (int) Math.floor(c[2]);
        float ax = Math.abs(wa.x), ay = Math.abs(wa.y), az = Math.abs(wa.z);
        shadow.axis = ax >= ay && ax >= az ? 0 : ay >= az ? 1 : 2;
        float sign = Math.signum(wa.dot(Kinetics.axisUnit(shadow.axis)));
        World w = s.world.world;
        float[] r = water(shadow, w);
        float rpm = r[0];
        float cap = r[1];
        Vector3f v = new Vector3f(s.lx, s.ly, s.lz);
        if (v.lengthSquared() > 0.09f) {
            ServerLevel level = ((CraftWorld) w).getHandle();
            Vector3f wAxis = Kinetics.axisUnit(shadow.axis);
            double torque = 0;
            int wet = 0;
            for (int a = -1; a <= 1; a++) {
                for (int b = -1; b <= 1; b++) {
                    if (a == 0 && b == 0) {
                        continue;
                    }
                    int dx = shadow.axis == 0 ? 0 : a, dy = shadow.axis == 0 ? a : shadow.axis == 1 ? 0 : b, dz = shadow.axis == 2 ? 0 : b;
                    if (!level.getFluidState(new BlockPos(shadow.x + dx, shadow.y + dy, shadow.z + dz)).isEmpty()) {
                        wet++;
                        torque += new Vector3f(dx, dy, dz).cross(new Vector3f(v).mul(-0.25f)).dot(wAxis);
                    }
                }
            }
            if (wet > 0 && Math.abs(torque) > 0.05) {
                rpm += (float) Math.signum(torque) * Math.min(16f, (float) Math.abs(torque) * 4f);
                cap = Math.max(cap, 128f * wet);
            }
        }
        return new float[] {Math.max(-16f, Math.min(16f, rpm * sign)), cap};
    }

    int boiler(Kinetics.Node n, World w) {
        Block base = w.getBlockAt(n.x, n.y, n.z);
        Kinetics.Node b = null;
        for (int f = 0; f < 6; f++) {
            if (f == n.facing) {
                continue;
            }
            Kinetics.Node o = kinetics.at(base.getRelative(Kinetics.faceOf(f)));
            if (o != null && o.part == Kinetics.Part.BOILER) {
                b = o;
                break;
            }
        }
        if (b == null) {
            return 0;
        }
        Block bottom = w.getBlockAt(b.x, b.y, b.z);
        while (true) {
            Kinetics.Node below = kinetics.at(bottom.getRelative(BlockFace.DOWN));
            if (below == null || below.part != Kinetics.Part.BOILER) {
                break;
            }
            bottom = bottom.getRelative(BlockFace.DOWN);
        }
        int stack = 0;
        boolean water = false;
        Block c = bottom;
        while (stack < 4) {
            Kinetics.Node o = kinetics.at(c);
            if (o == null || o.part != Kinetics.Part.BOILER) {
                break;
            }
            stack++;
            for (BlockFace f : new BlockFace[] {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                Material m = c.getRelative(f).getType();
                if (m == Material.WATER || m == Material.WATER_CAULDRON) {
                    water = true;
                }
            }
            c = c.getRelative(BlockFace.UP);
        }
        if (!water) {
            return 0;
        }
        Block heat = bottom.getRelative(BlockFace.DOWN);
        Material m = heat.getType();
        BlockData d = heat.getBlockData();
        boolean lit = !(d instanceof Lightable l) || l.isLit();
        int h = switch (m) {
            case FURNACE, BLAST_FURNACE, SMOKER -> lit ? 4 : 0;
            case LAVA -> 3;
            case CAMPFIRE, SOUL_CAMPFIRE -> lit ? (m == Material.SOUL_CAMPFIRE ? 2 : 1) : 0;
            case MAGMA_BLOCK, FIRE -> 1;
            default -> 0;
        };
        if (h > 0 && Math.random() < 0.3) {
            w.spawnParticle(Particle.CLOUD, c.getX() + 0.5, c.getY() + 0.2, c.getZ() + 0.5, 2, 0.2, 0.1, 0.2, 0.01);
        }
        return Math.min(stack, h);
    }

    void act(Kinetics.Node n, World w, int tick) {
        float rpm = Math.abs(n.speed);
        if (rpm < 0.5f) {
            return;
        }
        Vector3f d = Kinetics.dirOf(n.facing);
        Block front = w.getBlockAt(n.x, n.y, n.z).getRelative(Kinetics.faceOf(n.facing));
        switch (n.part) {
            case FAN -> fan(n, w, d, tick);
            case DEPLOYER -> {
                int period = Math.max(8, (int) (480f / rpm));
                if (tick % period == 0 && n.held != null && n.heldCount > 0 && front.getType().isAir() && !kinetics.byPos.containsKey(Kinetics.key(w, front.getX(), front.getY(), front.getZ()))) {
                    front.setType(n.held);
                    kinetics.e().markDirty(w, front.getX(), front.getY(), front.getZ());
                    n.heldCount--;
                    if (n.heldCount <= 0) {
                        n.held = null;
                    }
                    n.armTicks = 8;
                    w.playSound(front.getLocation(), Sound.BLOCK_STONE_PLACE, 0.7f, 1.1f);
                }
            }
            case DRILL -> {
                Material m = front.getType();
                if (m.isAir() || front.isLiquid()) {
                    drillBody(n, w, d, rpm, tick);
                    break;
                }
                n.drillBody = -1;
                if (m.getHardness() < 0 || m == Material.BARRIER || m == Material.STRUCTURE_VOID || kinetics.byPos.containsKey(Kinetics.key(w, front.getX(), front.getY(), front.getZ()))) {
                    n.progress = 0;
                    break;
                }
                float hard = Math.max(0.2f, m.getHardness());
                n.progress += rpm / 256f;
                if (tick % 4 == 0) {
                    w.spawnParticle(Particle.BLOCK, front.getX() + 0.5 - d.x * 0.45, front.getY() + 0.5 - d.y * 0.45, front.getZ() + 0.5 - d.z * 0.45, 3, 0.2, 0.2, 0.2, front.getBlockData());
                }
                if (n.progress >= hard * 2.5f) {
                    n.progress = 0;
                    front.breakNaturally(new ItemStack(Material.IRON_PICKAXE));
                    kinetics.e().markDirty(w, front.getX(), front.getY(), front.getZ());
                }
            }
            case BEARING -> {
                if (n.bearingJoint >= 0) {
                    Joints.Joint j = kinetics.e().joints.all.get(n.bearingJoint);
                    if (j == null) {
                        n.bearingJoint = -1;
                        break;
                    }
                    float omega = (float) (n.speed * Math.PI * 2 / 60.0);
                    if (Math.abs(j.motor - omega) > 1e-3) {
                        j.motor = omega;
                        kinetics.e().joints.send(j);
                    }
                }
            }
            default -> {
            }
        }
    }

    void actAboard(Kinetics.Node n, int tick) {
        float rpm = Math.abs(n.speed);
        Yard y = kinetics.e().yard;
        if (rpm < 0.5f || y == null) {
            return;
        }
        Structure s = y.ownerAt(n.x, n.y, n.z);
        if (s == null || !s.hasInfo || !s.world.bodies.containsKey(s.id)) {
            return;
        }
        World w = s.world.world;
        Quaternionf q = s.quat();
        Vector3f dl = Kinetics.dirOf(n.facing);
        Vector3f d = q.transform(new Vector3f(dl));
        double[] c = new double[3];
        s.worldOfLocalGrid(n.x - Plots.originX(s.plot) + 0.5f, n.y - Plots.BASE_Y + 0.5f, n.z + 0.5f, c);
        if (n.part == Kinetics.Part.FAN) {
            Kinetics.Node shadow = new Kinetics.Node();
            shadow.x = (int) Math.floor(c[0]);
            shadow.y = (int) Math.floor(c[1]);
            shadow.z = (int) Math.floor(c[2]);
            float ax = Math.abs(d.x), ay = Math.abs(d.y), az = Math.abs(d.z);
            shadow.axis = ax >= ay && ax >= az ? 0 : ay >= az ? 1 : 2;
            float comp = shadow.axis == 0 ? d.x : shadow.axis == 1 ? d.y : d.z;
            float local = Math.signum(n.speed) * Math.signum(dl.dot(Kinetics.axisUnit(n.axis)));
            shadow.speed = rpm * local * Math.signum(comp);
            fan(shadow, w, d, tick);
            return;
        }
        double fx = c[0] + d.x * 1.0, fy = c[1] + d.y * 1.0, fz = c[2] + d.z * 1.0;
        Block front = w.getBlockAt((int) Math.floor(fx), (int) Math.floor(fy), (int) Math.floor(fz));
        if (n.part == Kinetics.Part.DEPLOYER) {
            int period = Math.max(8, (int) (480f / rpm));
            if (tick % period == 0 && n.held != null && n.heldCount > 0 && front.getType().isAir() && !kinetics.e().cells.phantom(w, BlockPos.asLong(front.getX(), front.getY(), front.getZ())) && !kinetics.byPos.containsKey(Kinetics.key(w, front.getX(), front.getY(), front.getZ()))) {
                front.setType(n.held);
                w.playSound(front.getLocation().add(0.5, 0.5, 0.5), front.getBlockData().getSoundGroup().getPlaceSound(), 1f, 1f);
                kinetics.e().markDirty(w, front.getX(), front.getY(), front.getZ());
                n.heldCount--;
                if (n.heldCount <= 0) {
                    n.held = null;
                }
            }
            return;
        }
        Material m = front.getType();
        if (m.isAir() || front.isLiquid() || m.getHardness() < 0 || m == Material.BARRIER || m == Material.STRUCTURE_VOID || kinetics.byPos.containsKey(Kinetics.key(w, front.getX(), front.getY(), front.getZ()))) {
            n.progress = 0;
            return;
        }
        long target = front.getBlockKey();
        if (target != n.drillBody) {
            n.drillBody = target;
            n.progress = 0;
        }
        float hard = Math.max(0.2f, m.getHardness());
        n.progress += rpm / 256f;
        if (tick % 4 == 0) {
            w.spawnParticle(Particle.BLOCK, fx - d.x * 0.45, fy - d.y * 0.45, fz - d.z * 0.45, 3, 0.2, 0.2, 0.2, front.getBlockData());
        }
        if (n.progress >= hard * 2.5f) {
            n.progress = 0;
            front.breakNaturally(new ItemStack(Material.IRON_PICKAXE));
            kinetics.e().markDirty(w, front.getX(), front.getY(), front.getZ());
        }
    }

    void drillBody(Kinetics.Node n, World w, Vector3f d, float rpm, int tick) {
        SimWorld sw = kinetics.e().worlds.get(w);
        if (sw == null) {
            n.progress = 0;
            return;
        }
        double ox = n.x + 0.5 + d.x * 0.45, oy = n.y + 0.5 + d.y * 0.45, oz = n.z + 0.5 + d.z * 0.45;
        Pick.Hit h = Pick.structures(sw, ox, oy, oz, d.x, d.y, d.z, 1.1);
        if (h == null || h.voxel < 0 || h.voxel >= h.s.n || !h.s.hasInfo) {
            n.progress = 0;
            n.drillBody = -1;
            return;
        }
        long target = ((long) h.s.id << 20) | h.voxel;
        if (target != n.drillBody) {
            n.drillBody = target;
            n.progress = 0;
        }
        Material m = h.s.states[h.voxel].getBukkitMaterial();
        float hard = m.getHardness();
        if (hard < 0) {
            return;
        }
        n.progress += rpm / 256f;
        if (tick % 4 == 0) {
            w.spawnParticle(Particle.BLOCK, h.world[0], h.world[1], h.world[2], 3, 0.15, 0.15, 0.15, CraftBlockData.createData(h.s.states[h.voxel]));
        }
        if (n.progress >= Math.max(0.2f, hard) * 2.5f) {
            n.progress = 0;
            n.drillBody = -1;
            double[] c = new double[3];
            h.s.center(h.voxel, c);
            if (m.isItem() && !m.isAir()) {
                w.dropItemNaturally(new Location(w, c[0], c[1], c[2]), new ItemStack(m));
            }
            kinetics.e().destroyVoxel(h.s, h.voxel, null);
        }
    }

    void fan(Kinetics.Node n, World w, Vector3f d, int tick) {
        float rpm = n.speed;
        float range = Math.min(20f, 4f + Math.abs(rpm) / 12f);
        float sign = Math.signum(rpm) * Math.signum(d.dot(Kinetics.axisUnit(n.axis)));
        double cx = n.x + 0.5, cy = n.y + 0.5, cz = n.z + 0.5;
        Vector dir = new Vector(d.x, d.y, d.z);
        double push = (0.015 + Math.abs(rpm) / 256.0 * 0.1) * sign;
        for (Entity en : w.getNearbyEntities(new Location(w, cx + d.x * range / 2, cy + d.y * range / 2, cz + d.z * range / 2), range / 2 + 1, range / 2 + 1, range / 2 + 1)) {
            if (en instanceof BlockDisplay) {
                continue;
            }
            Vector rel = en.getLocation().toVector().subtract(new Vector(cx, cy, cz));
            double along = rel.dot(dir);
            if (along < 0.3 || along > range) {
                continue;
            }
            Vector side = rel.clone().subtract(dir.clone().multiply(along));
            if (side.length() > 1.3) {
                continue;
            }
            double fall = 1 - along / range;
            Vector v = en.getVelocity().add(dir.clone().multiply(push * (0.4 + fall)));
            if (v.length() > 1.6) {
                v.normalize().multiply(1.6);
            }
            en.setVelocity(v);
            if (en instanceof LivingEntity le) {
                le.setFallDistance(0);
            }
        }
        SimWorld sw = kinetics.e().worlds.get(w);
        if (sw != null && tick % 2 == 0) {
            Cmd c = sw.cmd();
            for (Structure s : sw.bodies.values()) {
                if (!s.hasInfo || s.kind != Structure.DYNAMIC) {
                    continue;
                }
                double rx = s.px - cx, ry = s.py - cy, rz = s.pz - cz;
                double along = rx * d.x + ry * d.y + rz * d.z;
                if (along < 0.3 || along > range + s.radius) {
                    continue;
                }
                double sx = rx - d.x * along, sy = ry - d.y * along, sz = rz - d.z * along;
                if (Math.sqrt(sx * sx + sy * sy + sz * sz) > 1.5 + s.radius * 0.5) {
                    continue;
                }
                float imp = (float) (Math.abs(rpm) / 256.0 * 400.0 * (1 - along / (range + s.radius))) * sign * 2f;
                c.body(Cmd.BODY_IMPULSE, s.id).f32(d.x * imp).f32(d.y * imp).f32(d.z * imp).f64(s.px).f64(s.py).f64(s.pz);
            }
        }
        if (tick % 4 == 0) {
            double a = 0.6 + Math.random() * range * 0.8;
            w.spawnParticle(Particle.CLOUD, cx + d.x * a + (Math.random() - 0.5) * 0.8, cy + d.y * a + (Math.random() - 0.5) * 0.8, cz + d.z * a + (Math.random() - 0.5) * 0.8, 0, d.x * sign, d.y * sign, d.z * sign, 0.15 + Math.abs(rpm) / 512.0);
        }
    }

}
