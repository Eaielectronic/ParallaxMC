package com.parallaxmc.engine.ui;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

public final class Sight {
    private static final Map<BlockState, Boolean> HOLLOW = new IdentityHashMap<>();
    private static final Predicate<BlockState> PLAIN = st -> hollow(st);
    private static final Predicate<BlockState> FLUIDS = st -> hollow(st) && st.getFluidState().isEmpty();
    private static final Predicate<BlockState> LIGHTS = st -> hollow(st) && !st.is(Blocks.LIGHT);

    private Sight() {
    }

    public static boolean hollow(BlockState st) {
        Boolean h = HOLLOW.get(st);
        if (h == null) {
            boolean v;
            try {
                v = st.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
            } catch (RuntimeException ex) {
                v = false;
            }
            h = v;
            HOLLOW.put(st, h);
        }
        return h;
    }

    public static Predicate<BlockState> through(ItemStack held) {
        Material m = held == null ? Material.AIR : held.getType();
        if (m == Material.BUCKET || m == Material.GLASS_BOTTLE || m == Material.LILY_PAD || m == Material.FROGSPAWN) {
            return FLUIDS;
        }
        if (m == Material.LIGHT) {
            return LIGHTS;
        }
        return PLAIN;
    }
}
