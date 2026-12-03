package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PotentSulfurBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.PotentSulfurState;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

final class Geyser {
    private static final double HEIGHT = 9.0;
    private static final double WIDTH = 0.7;
    private static final double LAUNCH = 0.2;
    private static final double CAP = 0.3;

    private final Yard yard;
    private final Map<Structure, int[]> vents = new WeakHashMap<>();

    Geyser(Yard yard) {
        this.yard = yard;
    }

    private int[] vents(Structure s) {
        int[] v = vents.get(s);
        if (v == null || v[0] != s.n) {
            IntArrayList l = new IntArrayList();
            l.add(s.n);
            for (int i = 0; i < s.n; i++) {
                if (s.states[i].is(Blocks.POTENT_SULFUR)) {
                    l.add(i);
                }
            }
            v = l.toIntArray();
            vents.put(s, v);
        }
        return v;
    }

    private static boolean erupting(BlockState st) {
        PotentSulfurState p = st.getValue(PotentSulfurBlock.STATE);
        return p == PotentSulfurState.ERUPTING || p == PotentSulfurState.CONTINUOUS;
    }

    void tick(int t) {
        double[] c = new double[3];
        for (Structure s : yard.owners.values()) {
            if (yard.chunks.asleep(s)) {
                continue;
            }
            if (!s.hasInfo || s.plot <= 0) {
                continue;
            }
            int[] v = vents(s);
            for (int k = 1; k < v.length; k++) {
                int i = v[k];
                if (i >= s.n || !s.states[i].is(Blocks.POTENT_SULFUR) || !erupting(s.states[i])) {
                    continue;
                }
                s.center(i, c);
                Vector3f up = s.quat().transform(new Vector3f(0, 1, 0));
                blow(s.world.world, c, up, t);
            }
        }
    }

    private static void blow(World w, double[] c, Vector3f up, int t) {
        Location base = new Location(w, c[0] + up.x * 0.5, c[1] + up.y * 0.5, c[2] + up.z * 0.5);
        if ((t & 1) == 0) {
            w.spawnParticle(Particle.GEYSER, base, 1, 0.1, 0.1, 0.1, 0);
        }
        Location mid = base.clone().add(up.x * HEIGHT / 2, up.y * HEIGHT / 2, up.z * HEIGHT / 2);
        for (Entity en : w.getNearbyEntities(mid, HEIGHT / 2 + 1, HEIGHT / 2 + 1, HEIGHT / 2 + 1)) {
            if (en instanceof Player p && (p.getGameMode() == GameMode.SPECTATOR || p.isFlying()) || en.isInsideVehicle()) {
                continue;
            }
            Location l = en.getLocation();
            double dx = l.getX() - base.getX(), dy = l.getY() - base.getY(), dz = l.getZ() - base.getZ();
            double along = dx * up.x + dy * up.y + dz * up.z;
            double side2 = dx * dx + dy * dy + dz * dz - along * along;
            if (along < -0.2 || along > HEIGHT || side2 > WIDTH * WIDTH) {
                continue;
            }
            Vector vel = en.getVelocity();
            double rise = vel.getX() * up.x + vel.getY() * up.y + vel.getZ() * up.z;
            if (rise < CAP) {
                en.setVelocity(vel.add(new Vector(up.x, up.y, up.z).multiply(LAUNCH)));
                en.setFallDistance(0f);
            }
        }
    }
}
