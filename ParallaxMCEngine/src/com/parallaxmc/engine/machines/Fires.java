package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.SimWorld;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.BlockIgniteEvent;

final class Fires {
    final Yard yard;

    Fires(Yard yard) {
        this.yard = yard;
    }

    public int caught;

    public int spread;

    boolean shadowOrShip(Structure s, Block b, double[] lp) {
        if (yard.plugin.engine.cells.phantom(b)) {
            return true;
        }
        s.localGridOfWorld(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5, lp);
        return s.cells().get(Structure.key((int) Math.floor(lp[0]), (int) Math.floor(lp[1]), (int) Math.floor(lp[2]))) >= 0;
    }

    static final double CATCH = 1.8;

    void tick() {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double[] c = new double[3], lp = new double[3];
        List<Structure> all = new ArrayList<>();
        for (SimWorld sw : yard.plugin.engine.worlds.values()) {
            if (!yard.isYard(sw.world) && !sw.world.getPlayers().isEmpty()) {
                all.addAll(sw.bodies.values());
            }
        }
        List<double[]> flames = new ArrayList<>();
        List<Structure> flameOwners = new ArrayList<>();
        for (Structure s : all) {
            if (!s.hasInfo || s.n == 0 || s.world == null) {
                continue;
            }
            for (int i : yard.markers.of(s).fires()) {
                if (i < s.n) {
                    double[] f = new double[3];
                    s.center(i, f);
                    flames.add(f);
                    flameOwners.add(s);
                }
            }
        }
        for (Structure s : all) {
            if (!s.hasInfo || s.n == 0 || s.world == null) {
                continue;
            }
            if (!Yard.debug && yard.markers.of(s).inert()) {
                continue;
            }
            World w = s.world.world;
            Boolean tick = w.getGameRuleValue(GameRule.DO_FIRE_TICK);
            if (tick != null && !tick) {
                if (Yard.debug) {
                    yard.plugin.getLogger().info(Lang.t("engine.yard.feu_regle_fire_tick_desactivee", s.id));
                }
                continue;
            }
            Markers.Marks m = yard.markers.of(s);
            if (Yard.debug && m.fires().length + m.tinder().length > 0) {
                yard.plugin.getLogger().info(Lang.t("engine.yard.feu_flammes_combustible_proche_parcelle", s.id, m.fires().length, m.tinder().length, yard.nearPlayer(s, 48), s.plot));
            }
            if (m.fires().length + m.tinder().length == 0 || !yard.nearPlayer(s, 48)) {
                continue;
            }
            int placed = 0;
            for (int i : m.fires()) {
                if (i >= s.n || placed >= 3 || rnd.nextFloat() > 0.35f) {
                    continue;
                }
                s.center(i, c);
                int fx = (int) Math.floor(c[0]), fy = (int) Math.floor(c[1]), fz = (int) Math.floor(c[2]);
                Block target = null;
                for (int k = 0; k < 8 && target == null; k++) {
                    Block fuel = w.getBlockAt(fx + rnd.nextInt(3) - 1, fy + rnd.nextInt(4) - 1, fz + rnd.nextInt(3) - 1);
                    if (!fuel.getType().isFlammable() || shadowOrShip(s, fuel, lp)) {
                        continue;
                    }
                    for (BlockFace f : new BlockFace[] {BlockFace.UP, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.DOWN}) {
                        Block air = fuel.getRelative(f);
                        if (air.getType().isAir() && !shadowOrShip(s, air, lp)) {
                            target = air;
                            break;
                        }
                    }
                }
                if (target == null) {
                    continue;
                }
                BlockIgniteEvent ig = new BlockIgniteEvent(target, BlockIgniteEvent.IgniteCause.SPREAD, (Block) null);
                Bukkit.getPluginManager().callEvent(ig);
                if (ig.isCancelled()) {
                    continue;
                }
                target.setType(Material.FIRE);
                placed++;
                spread++;
            }
            Long2IntOpenHashMap cells = s.cells();
            for (int i : m.tinder()) {
                if (i >= s.n || placed >= 6) {
                    break;
                }
                s.center(i, c);
                int bx = (int) Math.floor(c[0]), by = (int) Math.floor(c[1]), bz = (int) Math.floor(c[2]);
                Block burning = null;
                for (int dx = -1; dx <= 1 && burning == null; dx++) {
                    for (int dy = -1; dy <= 1 && burning == null; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            if (dx == 0 && dy == 0 && dz == 0) {
                                continue;
                            }
                            Block b = w.getBlockAt(bx + dx, by + dy, bz + dz);
                            if ((b.getType() == Material.FIRE || b.getType() == Material.SOUL_FIRE || b.getType() == Material.LAVA) && !(yard.plugin.engine.cells.shadow(w, BlockPos.asLong(b.getX(), b.getY(), b.getZ())))) {
                                burning = b;
                                break;
                            }
                        }
                    }
                }
                double[] src = burning == null ? null : new double[] {burning.getX() + 0.5, burning.getY() + 0.5, burning.getZ() + 0.5};
                for (int f = 0; src == null && f < flames.size(); f++) {
                    double[] q = flames.get(f);
                    Structure o = flameOwners.get(f);
                    double ex = q[0] - c[0], ey = q[1] - c[1], ez = q[2] - c[2];
                    if (o != s && o.world == s.world && ex * ex + ey * ey + ez * ez < CATCH * CATCH) {
                        src = q;
                    }
                }
                if (Yard.debug && src != null) {
                    yard.plugin.getLogger().info(Lang.t("engine.yard.feu_voxel_source", s.id, i, src[0], src[1], src[2]));
                }
                if (src == null || rnd.nextFloat() > 0.3f) {
                    continue;
                }
                s.localGridOfWorld(src[0], src[1], src[2], lp);
                int best = -1;
                double bd = Double.MAX_VALUE;
                for (Direction d : Direction.values()) {
                    int nx = s.vx[i] + d.getStepX(), ny = s.vy[i] + d.getStepY(), nz = s.vz[i] + d.getStepZ();
                    if (cells.get(Structure.key(nx, ny, nz)) >= 0) {
                        continue;
                    }
                    double ex = nx + 0.5 - lp[0], ey = ny + 0.5 - lp[1], ez = nz + 0.5 - lp[2];
                    double dd = ex * ex + ey * ey + ez * ez;
                    if (dd < bd) {
                        bd = dd;
                        best = d.ordinal();
                    }
                }
                if (best < 0) {
                    continue;
                }
                Direction d = Direction.values()[best];
                if (s.plot <= 0) {
                    yard.ensure(s);
                    if (s.plot <= 0) {
                        break;
                    }
                    cells = s.cells();
                }
                ServerLevel level = yard.level(s);
                BlockPos at = yard.pos(s, s.vx[i] + d.getStepX(), s.vy[i] + d.getStepY(), s.vz[i] + d.getStepZ());
                if (!level.getBlockState(at).isAir()) {
                    continue;
                }
                BlockState fire = BaseFireBlock.getState(level, at);
                if (!fire.canSurvive(level, at)) {
                    if (Yard.debug) {
                        yard.plugin.getLogger().info(Lang.t("engine.yard.feu_tient_pas", s.id, at));
                    }
                    continue;
                }
                if (Yard.debug) {
                    yard.plugin.getLogger().info(Lang.t("engine.yard.feu_allume", s.id, at));
                }
                level.setBlock(at, fire, 3);
                yard.dirty.add(s.plot);
                placed++;
                caught++;
            }
        }
    }

}
