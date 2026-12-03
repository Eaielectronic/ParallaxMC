package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.WorldBlocks;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Orient;
import com.parallaxmc.engine.Structure;
import io.papermc.paper.adventure.PaperAdventure;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

final class Beds {
    final Yard yard;

    Beds(Yard yard) {
        this.yard = yard;
    }

    record Anchor(int plot, int x, int y, int z) {
    }

    final Map<UUID, Anchor> anchors = new HashMap<>();

    final Map<UUID, List<long[]>> slept = new HashMap<>();

    final Map<UUID, Structure> sleptOn = new HashMap<>();

    boolean bed(Player p, Structure s, int idx, BlockPos at) {
        ServerLevel level = yard.level(s);
        World w = s.world.world;
        BlockState st = level.getBlockState(at);
        double[] c = new double[3];
        s.center(idx, c);
        ServerLevel real = s.world.level;
        BedRule rule = ((AbstractBedBlock) st.getBlock()).getBedRule(real, BlockPos.containing(c[0], c[1], c[2]));
        if (rule.destroyOnUse()) {
            breakBed(s, idx, st, st.getBlock() instanceof BedBlock);
            return true;
        }
        if (Yard.debug) {
            yard.plugin.getLogger().info(Lang.t("engine.yard.lit_nuit_solide_heure", s.id, Yard.night(w), s.solid, w.getTime()));
        }
        if (rule.canSetSpawn(real)) {
            Location spawn = new Location(w, c[0], c[1] + 0.6, c[2], p.getLocation().getYaw(), 0);
            anchors.put(p.getUniqueId(), new Anchor(s.plot, s.vx[idx], s.vy[idx], s.vz[idx]));
            p.setRespawnLocation(spawn, true);
        }
        if (!rule.canSleep(real)) {
            Component msg = rule.errorMessage().map(PaperAdventure::asAdventure).orElse(Component.translatable("block.minecraft.bed.no_sleep"));
            p.sendActionBar(msg);
            return true;
        }
        Direction other = Orient.apply(s.o(idx), AbstractBedBlock.getConnectedDirection(st));
        int j = s.cells().get(Structure.key(s.vx[idx] + other.getStepX(), s.vy[idx] + other.getStepY(), s.vz[idx] + other.getStepZ()));
        if (j >= 0 && !(s.states[j].getBlock() instanceof AbstractBedBlock)) {
            j = -1;
        }
        if (!s.solid) {
            int headIdx = st.getValue(AbstractBedBlock.PART) == BedPart.HEAD || j < 0 ? idx : j;
            if (!yard.plugin.engine.vertex.sleepAboard(p, s, headIdx)) {
                p.sendActionBar(Component.text(Lang.t("engine.yard.impossible_dormir_bouge")));
            }
            return true;
        }
        if (rule.destroyOnLeave()) {
            leaving.put(p.getUniqueId(), new int[] {s.id, idx});
        }
        List<long[]> placed = new ArrayList<>();
        ServerLevel wl = s.world.level;
        long headKey = 0;
        for (int v : new int[] {idx, j}) {
            if (v < 0) {
                continue;
            }
            for (int k = 0; k < s.solidVoxel.length; k++) {
                if (s.solidVoxel[k] != v || k >= s.solidStates.length) {
                    continue;
                }
                BlockPos wp = BlockPos.of(s.solidPos[k]);
                if (!yard.plugin.engine.blocks.evict(wl, s.solidPos[k], WorldBlocks.Owner.BED) || !wl.getBlockState(wp).isAir()) {
                    continue;
                }
                BlockState bs = s.solidStates[k];
                yard.plugin.engine.blocks.put(wl, s.solidPos[k], WorldBlocks.Owner.BED, bs, net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE | net.minecraft.world.level.block.Block.UPDATE_SKIP_ON_PLACE);
                placed.add(new long[] {s.solidPos[k]});
                if (bs.getValue(AbstractBedBlock.PART) == BedPart.HEAD) {
                    headKey = s.solidPos[k];
                }
            }
        }
        if (placed.isEmpty()) {
            if (Yard.debug) {
                yard.plugin.getLogger().info(Lang.t("engine.yard.lit_aucune_moitie_posee_autre", j));
            }
            return true;
        }
        BlockPos head = BlockPos.of(headKey != 0 ? headKey : placed.get(0)[0]);
        slept.put(p.getUniqueId(), placed);
        sleptOn.put(p.getUniqueId(), s);
        s.holdSolid = Math.max(s.holdSolid, 30);
        boolean ok = p.sleep(new Location(w, head.getX(), head.getY(), head.getZ()), false);
        if (Yard.debug) {
            yard.plugin.getLogger().info(Lang.t("engine.yard.sommeil_poses_tete_joueur", ok, placed.size(), head, wl.getBlockState(head), p.getLocation()));
        }
        if (!ok) {
            unsleep(p.getUniqueId());
            p.sendActionBar(Component.translatable("block.minecraft.bed.not_safe"));
        }
        return true;
    }

    final Map<UUID, int[]> leaving = new HashMap<>();

    void breakBed(Structure s, int idx, BlockState st, boolean blast) {
        double[] c = new double[3];
        s.center(idx, c);
        BitSet gone = new BitSet(s.n);
        gone.set(idx);
        Direction other = Orient.apply(s.o(idx), AbstractBedBlock.getConnectedDirection(st));
        int j = s.cells().get(Structure.key(s.vx[idx] + other.getStepX(), s.vy[idx] + other.getStepY(), s.vz[idx] + other.getStepZ()));
        if (j >= 0 && s.states[j].getBlock() instanceof AbstractBedBlock) {
            gone.set(j);
        }
        yard.plugin.engine.rebuilder.rebuild(s, gone, null);
        World w = s.world.world;
        if (blast) {
            w.createExplosion(c[0], c[1], c[2], 5f, true, true);
        } else {
            w.playSound(new Location(w, c[0], c[1], c[2]), SoundEvents.STRAW_BED_BREAK_LEAVE.location().toString(), 1f, 1f);
        }
    }

    void unsleep(UUID id) {
        int[] leave = leaving.remove(id);
        if (leave != null) {
            Structure ls = sleptOn.get(id);
            if (ls != null && ls.id == leave[0] && leave[1] < ls.n && ls.states[leave[1]].getBlock() instanceof AbstractBedBlock) {
                Structure target = ls;
                BlockState bs = ls.states[leave[1]];
                Bukkit.getScheduler().runTask(yard.plugin, () -> breakBed(target, leave[1], bs, false));
            }
        }
        List<long[]> placed = slept.remove(id);
        Structure s = sleptOn.remove(id);
        if (placed == null || s == null) {
            return;
        }
        ServerLevel wl = s.world.level;
        for (long[] k : placed) {
            yard.plugin.engine.blocks.take(wl, k[0], WorldBlocks.Owner.BED, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE | net.minecraft.world.level.block.Block.UPDATE_SKIP_ON_PLACE | net.minecraft.world.level.block.Block.UPDATE_SUPPRESS_DROPS, true);
        }
        if (yard.plugin.engine.shadows != null) {
            yard.plugin.engine.shadows.invalidate(s.id);
        }
    }

    void checkSleepers() {
        for (UUID id : new ArrayList<>(sleptOn.keySet())) {
            Structure s = sleptOn.get(id);
            Player p = Bukkit.getPlayer(id);
            float sp = Math.abs(s.lx) + Math.abs(s.ly) + Math.abs(s.lz) + Math.abs(s.ax) + Math.abs(s.ay) + Math.abs(s.az);
            if (p != null && p.isSleeping() && sp < 0.05f) {
                s.holdSolid = Math.max(s.holdSolid, 30);
            }
            if (p == null || !p.isSleeping() || sp >= 0.05f || !s.world.bodies.containsKey(s.id)) {
                if (p != null && p.isSleeping()) {
                    p.wakeup(false);
                }
                unsleep(id);
            }
        }
    }

}
