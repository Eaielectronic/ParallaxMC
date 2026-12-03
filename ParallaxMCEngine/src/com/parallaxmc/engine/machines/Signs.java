package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.WorldBlocks;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.Net;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.CraftWorld;

final class Signs {
    final Yard yard;

    Signs(Yard yard) {
        this.yard = yard;
    }

    record SignEdit(int plot, BlockPos plotPos, int voxel, BlockState state, long at, int tick) {
    }

    final Map<Long, SignEdit> signEdits = new HashMap<>();

    boolean openSign(ServerPlayer sp, Structure s, BlockPos signPos, Object slot, ServerGamePacketListenerImpl real) {
        if (s == null || !s.solid || s.plot <= 0) {
            return false;
        }
        ServerLevel level = yard.level(s);
        BlockPos pp = signPos;
        int vi = Yard.cellIndex(s, pp.getX(), pp.getY(), pp.getZ());
        if (vi < 0) {
            return false;
        }
        for (int j = 0; j < s.solidVoxel.length && j < s.solidStates.length; j++) {
            if (s.solidVoxel[j] != vi) {
                continue;
            }
            long k = s.solidPos[j];
            BlockPos wp = BlockPos.of(k);
            ServerLevel wl = s.world.level;
            if (!yard.plugin.engine.blocks.evict(wl, k, WorldBlocks.Owner.SIGN) || !wl.getBlockState(wp).isAir()) {
                return false;
            }
            BlockEntity be = level.getBlockEntity(pp);
            if (be == null) {
                return false;
            }
            yard.plugin.engine.blocks.put(wl, k, WorldBlocks.Owner.SIGN, s.solidStates[j], net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE | net.minecraft.world.level.block.Block.UPDATE_SKIP_ON_PLACE);
            BlockEntity copy = BlockEntity.loadStatic(wp, s.solidStates[j], be.saveWithFullMetadata(level.registryAccess()), level.registryAccess());
            if (copy instanceof SignBlockEntity sbe) {
                wl.setBlockEntity(sbe);
                sbe.setAllowedPlayerEditor(sp.getUUID());
            }
            signEdits.put(k, new SignEdit(s.plot, pp.immutable(), vi, s.solidStates[j], k, yard.tick));
            real.send(Net.openSign(wp, slot));
            return true;
        }
        return false;
    }

    void closeSign(World w, long k) {
        SignEdit e = signEdits.remove(k);
        if (e == null) {
            return;
        }
        ServerLevel wl = ((CraftWorld) w).getHandle();
        yard.plugin.engine.blocks.take(wl, k, WorldBlocks.Owner.SIGN, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE | net.minecraft.world.level.block.Block.UPDATE_SKIP_ON_PLACE | net.minecraft.world.level.block.Block.UPDATE_SUPPRESS_DROPS);
        Structure s = yard.owners.get(e.plot());
        if (s != null && yard.plugin.engine.shadows != null) {
            yard.plugin.engine.shadows.invalidate(s.id);
        }
    }

    void expireSigns() {
        for (Map.Entry<Long, SignEdit> en : new ArrayList<>(signEdits.entrySet())) {
            if (yard.tick - en.getValue().tick() > 1200) {
                Structure s = yard.owners.get(en.getValue().plot());
                if (s != null) {
                    closeSign(s.world.world, en.getKey());
                } else {
                    signEdits.remove(en.getKey());
                }
            }
        }
    }

}
