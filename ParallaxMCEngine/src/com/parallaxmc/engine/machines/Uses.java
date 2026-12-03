package com.parallaxmc.engine.machines;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PlaceOnWaterBlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.block.entity.vault.VaultState;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.pattern.BlockPattern;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.bukkit.craftbukkit.event.CraftEventFactory;

final class Uses {
    private Uses() {
    }

    static InteractionResult use(ServerPlayer sp, ServerLevel level, BlockPos at, Vec3 hit) {
        ItemStack held = sp.getMainHandItem();
        BlockState st = level.getBlockState(at);
        if (held.is(Items.ENDER_EYE)) {
            return eye(sp, level, at, st);
        }
        if (held.getItem() instanceof PlaceOnWaterBlockItem && st.getFluidState().getType() == Fluids.WATER) {
            return onWater(sp, at, hit);
        }
        if (st.getBlock() instanceof VaultBlock && st.getValue(VaultBlock.STATE) == VaultState.INACTIVE) {
            level.setBlock(at, st.setValue(VaultBlock.STATE, VaultState.ACTIVE), Block.UPDATE_CLIENTS);
        }
        return null;
    }

    private static InteractionResult onWater(ServerPlayer sp, BlockPos at, Vec3 hit) {
        BlockPos up = at.above();
        Vec3 top = new Vec3(hit.x, at.getY() + 1.0, hit.z);
        PlaceOnWaterBlockItem item = (PlaceOnWaterBlockItem) sp.getMainHandItem().getItem();
        return item.place(new BlockPlaceContext(new UseOnContext(sp, InteractionHand.MAIN_HAND, new BlockHitResult(top, Direction.UP, up, false))));
    }

    private static InteractionResult eye(ServerPlayer sp, ServerLevel level, BlockPos at, BlockState st) {
        if (!st.is(Blocks.END_PORTAL_FRAME) || st.getValue(EndPortalFrameBlock.HAS_EYE) || sp.isSpectator()) {
            return null;
        }
        BlockState next = st.setValue(EndPortalFrameBlock.HAS_EYE, true);
        if (!CraftEventFactory.callEntityChangeBlockEvent(sp, at, next)) {
            return InteractionResult.PASS;
        }
        Block.pushEntitiesUp(st, next, level, at);
        level.setBlock(at, next, 2);
        level.updateNeighbourForOutputSignal(at, Blocks.END_PORTAL_FRAME);
        if (!sp.hasInfiniteMaterials()) {
            sp.getMainHandItem().shrink(1);
        }
        sp.awardStat(Stats.ITEM_USED.get(Items.ENDER_EYE));
        level.levelEvent(1503, at, 0);
        BlockPattern.BlockPatternMatch m = EndPortalFrameBlock.getOrCreatePortalShape().find(level, at);
        if (m != null) {
            for (int i = 1; i <= 3; i++) {
                for (int j = 1; j <= 3; j++) {
                    BlockPos c = m.getBlock(i, j, 0).getPos();
                    level.destroyBlock(c, true, null);
                    level.setBlock(c, Blocks.END_PORTAL.defaultBlockState(), 2);
                }
            }
            level.globalLevelEvent(1038, m.getBlock(2, 2, 0).getPos(), 0);
        }
        return InteractionResult.SUCCESS;
    }
}
