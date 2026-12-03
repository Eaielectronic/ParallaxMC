package com.parallaxmc.render;

import com.parallaxmc.engine.Structure;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SpeleothemThickness;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

final class Flora {
    private Flora() {
    }

    static boolean handles(BlockState st) {
        return st.is(Blocks.SPORE_BLOSSOM) || st.is(Blocks.FIREFLY_BUSH) || st.is(Blocks.POINTED_DRIPSTONE);
    }

    static boolean emit(Ambience a, Structure s, int i, BlockState st, List<Player> near, ThreadLocalRandom r) {
        if (st.is(Blocks.SPORE_BLOSSOM)) {
            a.at(s, i, r.nextDouble(), 0.7, r.nextDouble());
            Ambience.show(near, Particle.FALLING_SPORE_BLOSSOM, a.c, 1, 0, 0, 0, 0);
            for (int k = 0; k < 3; k++) {
                a.at(s, i, 0.5 + r.nextDouble(-10, 10), 0.5 - r.nextDouble(0, 10), 0.5 + r.nextDouble(-10, 10));
                Ambience.show(near, Particle.SPORE_BLOSSOM_AIR, a.c, 1, 0, 0, 0, 0);
            }
            return true;
        }
        if (st.is(Blocks.FIREFLY_BUSH)) {
            long time = s.world.world.getTime() % 24000;
            if (time < 12600 || time > 23400 || r.nextInt(5) != 0) {
                return false;
            }
            a.at(s, i, 0.5 + r.nextDouble(-2, 2), r.nextDouble(0.2, 2.5), 0.5 + r.nextDouble(-2, 2));
            Ambience.show(near, Particle.FIREFLY, a.c, 1, 0, 0, 0, 0);
            if (r.nextInt(60) == 0) {
                a.at(s, i, 0.5, 0.5, 0.5);
                for (Player pl : near) {
                    pl.playSound(new Location(pl.getWorld(), a.c[0], a.c[1], a.c[2]), Sound.BLOCK_FIREFLY_BUSH_IDLE, SoundCategory.AMBIENT, 1f, 1f);
                }
            }
            return true;
        }
        if (st.is(Blocks.POINTED_DRIPSTONE)) {
            if (st.getValue(BlockStateProperties.VERTICAL_DIRECTION) != Direction.DOWN || st.getValue(BlockStateProperties.SPELEOTHEM_THICKNESS) != SpeleothemThickness.TIP || r.nextFloat() >= 0.02f * 8) {
                return false;
            }
            BlockState above = feed(s, i);
            if (above == null) {
                return false;
            }
            a.at(s, i, 0.5 + r.nextDouble(-0.06, 0.06), 0.06, 0.5 + r.nextDouble(-0.06, 0.06));
            Ambience.show(near, above.is(Blocks.LAVA) ? Particle.DRIPPING_DRIPSTONE_LAVA : Particle.DRIPPING_DRIPSTONE_WATER, a.c, 1, 0, 0, 0, 0);
            return true;
        }
        return false;
    }

    private static BlockState feed(Structure s, int i) {
        var cells = s.cells();
        int x = s.vx[i], y = s.vy[i], z = s.vz[i];
        for (int k = 0; k < 12; k++) {
            int j = cells.get(Structure.key(x, ++y, z));
            if (j < 0) {
                return null;
            }
            BlockState st = s.states[j];
            if (st.is(Blocks.POINTED_DRIPSTONE)) {
                continue;
            }
            int f = cells.get(Structure.key(x, y + 1, z));
            if (f < 0) {
                return null;
            }
            BlockState fl = s.states[f];
            return fl.is(Blocks.WATER) || fl.is(Blocks.LAVA) || fl.getFluidState().is(FluidTags.WATER) ? fl : null;
        }
        return null;
    }
}
