package com.parallaxmc.engine;

import com.parallaxmc.engine.physics.Collision;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class BlockShapes {
    private BlockShapes() {
    }

    public static boolean isSeat(BlockState st) {
        return st.getBlock() instanceof StairBlock && st.hasProperty(BlockStateProperties.HALF)
            && st.getValue(BlockStateProperties.HALF) == Half.BOTTOM;
    }

    public static boolean uniform(BlockState st) {
        if (!st.isSolidRender() || st.hasBlockEntity()) {
            return false;
        }
        String n = st.getBukkitMaterial().name();
        return (n.endsWith("_CONCRETE") || n.endsWith("_CONCRETE_POWDER") || n.endsWith("_WOOL") || (n.endsWith("TERRACOTTA") && !n.contains("GLAZED"))
            || n.equals("SNOW_BLOCK") || n.equals("QUARTZ_BLOCK") || n.equals("SMOOTH_QUARTZ") || n.equals("SMOOTH_SANDSTONE") || n.equals("SMOOTH_RED_SANDSTONE")
            || n.equals("CLAY") || n.equals("PACKED_MUD"));
    }

    public static float liquidHeight(BlockState st) {
        if (!(st.getBlock() instanceof LiquidBlock)) {
            return 1f;
        }
        FluidState fs = st.getFluidState();
        if (fs.isSource()) {
            return 0.875f;
        }
        int level = fs.getAmount();
        return level >= 8 ? 1f : Math.max(0.12f, level / 9f);
    }

    public static boolean ghost(BlockState st) {
        return st.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
    }

    public static int shapeBits(BlockState st, int o) {
        int bits = shapeBits(st);
        if (o == 0 || bits == 0x0800) {
            return bits;
        }
        return 0;
    }

    public static int thinSide(BlockState st) {
        VoxelShape sh = st.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        if (sh.isEmpty() || sh.toAabbs().size() != 1) {
            return -1;
        }
        AABB bb = sh.bounds();
        boolean tall = bb.minY < 0.01 && bb.maxY > 0.99;
        if (tall && bb.maxX - bb.minX <= 0.2 && bb.maxZ - bb.minZ > 0.99) {
            return bb.minX < 0.01 ? 3 : bb.maxX > 0.99 ? 1 : -1;
        }
        if (tall && bb.maxZ - bb.minZ <= 0.2 && bb.maxX - bb.minX > 0.99) {
            return bb.minZ < 0.01 ? 0 : bb.maxZ > 0.99 ? 2 : -1;
        }
        return -1;
    }

    public static int shapeBits(BlockState st) {
        Block b = st.getBlock();
        if (ghost(st) || Collision.openPassage(st) || st.is(BlockTags.CLIMBABLE)) {
            return 0x0800;
        }
        if (b instanceof SlabBlock && st.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.BOTTOM) {
            return 0x8000;
        }
        if (b instanceof CarpetBlock) {
            return 0x8000;
        }
        int thin = thinSide(st);
        if (thin >= 0) {
            return 0x0400 | (thin << 12);
        }
        if (b instanceof StairBlock && st.getValue(BlockStateProperties.HALF) == Half.BOTTOM) {
            int f = switch (st.getValue(BlockStateProperties.HORIZONTAL_FACING)) {
                case EAST -> 1;
                case SOUTH -> 2;
                case WEST -> 3;
                default -> 0;
            };
            return 0x4000 | (f << 12);
        }
        if (!(b instanceof SlabBlock)) {
            AABB bb = st.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).bounds();
            if (bb.maxY <= 0.6 && bb.minY < 0.01 && bb.maxX - bb.minX > 0.8 && bb.maxZ - bb.minZ > 0.8) {
                return 0x8000;
            }
        }
        return 0;
    }

}
