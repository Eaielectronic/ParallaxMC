package com.parallaxmc.engine.machines;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BaseCoralPlantTypeBlock;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrushableBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CopperBulbBlock;
import net.minecraft.world.level.block.CoralBlock;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.FrogspawnBlock;
import net.minecraft.world.level.block.FrostedIceBlock;
import net.minecraft.world.level.block.LightningRodBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.SnifferEggBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

final class Wake {
    private Wake() {
    }

    static void cell(ServerLevel level, BlockPos p) {
        BlockState st = level.getBlockState(p);
        FluidState fs = st.getFluidState();
        if (!fs.isEmpty()) {
            level.scheduleTick(p, fs.getType(), fs.getType().getTickDelay(level));
        }
        Block b = st.getBlock();
        if (b instanceof BaseFireBlock) {
            level.scheduleTick(p, b, 20 + level.getRandom().nextInt(10));
        }
        if (b instanceof Fallable && !(b instanceof BrushableBlock)) {
            level.scheduleTick(p, b, 2);
        }
        if (b instanceof CoralBlock || b instanceof BaseCoralPlantTypeBlock) {
            level.scheduleTick(p, b, 60 + level.getRandom().nextInt(40));
        }
        if (b instanceof DiodeBlock || b instanceof RedstoneTorchBlock || b instanceof RedstoneLampBlock || b instanceof CopperBulbBlock) {
            st.handleNeighborChanged(level, p, b, null, false);
        }
        if (placing(b)) {
            st.onPlace(level, p, Blocks.AIR.defaultBlockState(), false);
        }
    }

    private static boolean placing(Block b) {
        return b instanceof FrogspawnBlock || b instanceof SnifferEggBlock || b instanceof ScaffoldingBlock || b instanceof ComposterBlock || b instanceof LightningRodBlock || b instanceof BrushableBlock || b instanceof FrostedIceBlock;
    }
}
