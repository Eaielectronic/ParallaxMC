package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

final class Conduits {
    private static final int ACTIVE = 16;
    private static final int DURATION = 260;

    private final Yard yard;
    private final Map<Structure, int[]> found = new WeakHashMap<>();

    Conduits(Yard yard) {
        this.yard = yard;
    }

    private int[] found(Structure s) {
        int[] v = found.get(s);
        if (v == null || v[0] != s.n) {
            IntArrayList l = new IntArrayList();
            l.add(s.n);
            for (int i = 0; i < s.n; i++) {
                if (s.states[i].is(Blocks.CONDUIT)) {
                    l.add(i);
                }
            }
            v = l.toIntArray();
            found.put(s, v);
        }
        return v;
    }

    void tick(int t) {
        if (t % 40 != 7) {
            return;
        }
        double[] c = new double[3];
        for (Structure s : yard.owners.values()) {
            if (yard.chunks.asleep(s)) {
                continue;
            }
            if (!s.hasInfo || s.plot <= 0) {
                continue;
            }
            int[] v = found(s);
            for (int k = 1; k < v.length; k++) {
                int i = v[k];
                if (i >= s.n || !(yard.level(s).getBlockEntity(yard.pos(s, i)) instanceof ConduitBlockEntity be) || be.effectBlocks.size() < ACTIVE) {
                    continue;
                }
                int range = be.effectBlocks.size() / 7 * 16;
                s.center(i, c);
                Location at = new Location(s.world.world, c[0], c[1], c[2]);
                for (Player p : s.world.world.getPlayers()) {
                    if (p.getLocation().distanceSquared(at) > range * range || !wet(s, p)) {
                        continue;
                    }
                    p.addPotionEffect(new PotionEffect(PotionEffectType.CONDUIT_POWER, DURATION, 0, true, true));
                }
            }
        }
    }

    private static boolean wet(Structure s, Player p) {
        if (p.isInWaterOrRainOrBubbleColumn()) {
            return true;
        }
        double[] lp = new double[3];
        Location e = p.getEyeLocation();
        s.localGridOfWorld(e.getX(), e.getY(), e.getZ(), lp);
        int j = s.cells().get(Structure.key((int) Math.floor(lp[0]), (int) Math.floor(lp[1]), (int) Math.floor(lp[2])));
        return j >= 0 && s.states[j].getFluidState().is(FluidTags.WATER);
    }
}
