package com.parallaxmc.engine.nms.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class BlockCompat {
    public record Rule(boolean destroyOnUse, boolean destroyOnLeave, boolean canSleep, boolean canSetSpawn, Optional<Component> error) {
    }

    private static final boolean MODERN = present("net.minecraft.world.level.block.AbstractBedBlock");
    private static final MethodHandle EXPLODES = explodes();
    private static final MethodHandle RULE_M = MODERN ? Moves.modern("BedModern", "rule", Rule.class, BlockState.class, ServerLevel.class, BlockPos.class) : null;
    private static final MethodHandle STRAW_M = MODERN ? Moves.modern("BedModern", "strawLeave", String.class) : null;

    private BlockCompat() {
    }

    public static boolean bed(BlockState st) {
        return st.is(BlockTags.BEDS);
    }

    public static boolean bed(Block b) {
        return b.defaultBlockState().is(BlockTags.BEDS);
    }

    public static boolean head(BlockState st) {
        return st.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD;
    }

    public static Direction other(BlockState st) {
        Direction f = st.getValue(BlockStateProperties.HORIZONTAL_FACING);
        return head(st) ? f.getOpposite() : f;
    }

    public static boolean wire(BlockState st) {
        return st.is(net.minecraft.world.level.block.Blocks.REDSTONE_WIRE);
    }

    public static Rule rule(BlockState st, ServerLevel level, BlockPos pos) {
        if (MODERN) {
            try {
                return (Rule) RULE_M.invokeExact(st, level, pos);
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        }
        BedRule r = level.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE, pos);
        boolean boom = false;
        try {
            boom = EXPLODES != null && (boolean) EXPLODES.invoke(r);
        } catch (Throwable t) {
            boom = false;
        }
        return new Rule(boom, false, r.canSleep(level), r.canSetSpawn(level), r.errorMessage());
    }

    public static String strawLeave() {
        if (!MODERN) {
            return "minecraft:block.wood.break";
        }
        try {
            return (String) STRAW_M.invokeExact();
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static boolean present(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static MethodHandle explodes() {
        try {
            return MethodHandles.publicLookup().findVirtual(BedRule.class, "explodes", MethodType.methodType(boolean.class));
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
