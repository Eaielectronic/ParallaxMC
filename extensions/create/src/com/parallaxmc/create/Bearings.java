package com.parallaxmc.create;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.machines.Assembly;
import com.parallaxmc.engine.physics.Joints;
import com.parallaxmc.engine.physics.SimWorld;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Bearings {
    final Kinetics kinetics;

    Bearings(Kinetics kinetics) {
        this.kinetics = kinetics;
    }

    public void bearing(Block b, Player p) {
        Kinetics.Node n = kinetics.at(b);
        if (n != null && n.part == Kinetics.Part.BEARING) {
            assemble(n, p);
        }
    }

    void assemble(Kinetics.Node n, Player p) {
        World w = Bukkit.getWorld(n.world);
        BlockFace f = kinetics.faceOf(n.facing);
        Block start = w.getBlockAt(n.x, n.y, n.z).getRelative(f);
        if (start.getType().isAir() || kinetics.byPos.containsKey(Kinetics.key(w, start.getX(), start.getY(), start.getZ()))) {
            p.sendMessage(Lang.t("create.kinetics.rien_assembler_devant_roulement"));
            return;
        }
        List<Block> blocks = Assembly.flood(start, true, 4096, kinetics.plugin.glue);
        if (blocks == null || blocks.isEmpty()) {
            p.sendMessage(Lang.t("create.kinetics.trop_blocs_relies_plus"));
            return;
        }
        blocks.removeIf(b -> kinetics.byPos.containsKey(Kinetics.key(w, b.getX(), b.getY(), b.getZ())));
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE;
        for (Block b : blocks) {
            x0 = Math.min(x0, b.getX());
            y0 = Math.min(y0, b.getY());
            z0 = Math.min(z0, b.getZ());
        }
        List<short[]> vox = new ArrayList<>();
        List<BlockState> states = new ArrayList<>();
        int sails = 0;
        for (Block b : blocks) {
            vox.add(new short[] {(short) (b.getX() - x0), (short) (b.getY() - y0), (short) (b.getZ() - z0)});
            states.add(((CraftBlockData) b.getBlockData()).getState());
            if (b.getType().name().endsWith("_WOOL")) {
                sails++;
            }
        }
        for (Block b : blocks) {
            b.setType(Material.AIR, false);
            kinetics.e().markDirty(w, b.getX(), b.getY(), b.getZ());
        }
        SimWorld sw = kinetics.e().world(w);
        Structure s = new Structure(kinetics.e().newId(), sw, "rotor", Structure.DYNAMIC, 0, vox, states);
        s.angularDamping = 0.3f;
        kinetics.e().add(s, x0, y0, z0, new Quaternionf());
        Vector3f d = kinetics.dirOf(n.facing);
        double ax = n.x + 0.5 + d.x * 0.5, ay = n.y + 0.5 + d.y * 0.5, az = n.z + 0.5 + d.z * 0.5;
        double[] ga = {ax - x0, ay - y0, az - z0};
        double[] gb = {ax, ay, az};
        float[] axis = {kinetics.axisUnit(n.axis).x, kinetics.axisUnit(n.axis).y, kinetics.axisUnit(n.axis).z};
        Joints.Joint j = kinetics.e().joints.grid(s, null, Joints.HINGE, ga, gb, axis, axis.clone(), 0f, 0f, false);
        j.force = Math.max(20000f, s.n * 6000f);
        j.motor = 0f;
        kinetics.e().joints.send(j);
        n.bearingJoint = j.id;
        n.bearingBody = s.id;
        n.impact = n.part.impact + s.n * 0.05f;
        if (sw != null) {
            kinetics.kw(sw).cmd.u8(33).i32(n.id).f32(n.impact);
        }
        kinetics.store.save();
        p.sendMessage(Lang.t("create.kinetics.roulement_bloc_assembles_cle_molette", blocks.size(), (sails >= 8 ? Lang.t("create.kinetics.voile_moulin_vent", sails) : "")));
    }

    void release(Kinetics.Node n, Player p) {
        Joints.Joint j = kinetics.e().joints.all.get(n.bearingJoint);
        Structure s = j == null ? null : j.a;
        n.bearingJoint = -1;
        n.bearingBody = -1;
        n.impact = n.part.impact;
        SimWorld sw = kinetics.sim(n);
        if (sw != null) {
            kinetics.kw(sw).cmd.u8(33).i32(n.id).f32(n.impact);
        }
        if (s != null) {
            p.performCommand("re disassemble " + s.id + " force");
        }
        kinetics.store.save();
    }

    int sails(Kinetics.Node n) {
        if (n.bearingJoint < 0) {
            return 0;
        }
        Joints.Joint j = kinetics.e().joints.all.get(n.bearingJoint);
        if (j == null) {
            return 0;
        }
        int c = 0;
        for (int i = 0; i < j.a.n; i++) {
            if (j.a.states[i].getBukkitMaterial().name().endsWith("_WOOL")) {
                c++;
            }
        }
        return c;
    }

    public void adoptBearing(Kinetics.Node n) {
        Vector3f d = kinetics.dirOf(n.facing);
        double ax = n.x + 0.5 + d.x * 0.5, ay = n.y + 0.5 + d.y * 0.5, az = n.z + 0.5 + d.z * 0.5;
        for (Joints.Joint j : kinetics.e().joints.all.values()) {
            if (j.b == null && j.kind == Joints.HINGE && Math.abs(j.gb[0] - ax) < 0.01 && Math.abs(j.gb[1] - ay) < 0.01 && Math.abs(j.gb[2] - az) < 0.01) {
                n.bearingJoint = j.id;
                n.bearingBody = j.a.id;
                n.impact = n.part.impact + j.a.n * 0.05f;
                kinetics.send(n);
                return;
            }
        }
    }

}
