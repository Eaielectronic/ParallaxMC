package com.parallaxmc.engine.nms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class TurnedPlace extends BlockPlaceContext {
    private final BlockPos target;
    private final Direction face;
    private final Vec3 hit;

    public TurnedPlace(Level level, Player player, ItemStack item, BlockPos at, Direction realFace, Vec3 realHit, Direction face, Vec3 hit) {
        super(level, player, InteractionHand.MAIN_HAND, item, new BlockHitResult(realHit, realFace, at, false));
        this.target = super.getClickedPos();
        this.face = face;
        this.hit = hit;
    }

    @Override
    public BlockPos getClickedPos() {
        return target == null ? super.getClickedPos() : target;
    }

    @Override
    public Direction getClickedFace() {
        return face == null ? super.getClickedFace() : face;
    }

    @Override
    public Vec3 getClickLocation() {
        return hit == null ? super.getClickLocation() : hit;
    }
}
