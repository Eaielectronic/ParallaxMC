package com.parallaxmc.engine.nms.compat;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.bukkit.Particle;

public final class Features {
    public static final Block POTENT_SULFUR = block("POTENT_SULFUR");
    public static final Particle GEYSER = particle("GEYSER");

    private Features() {
    }

    public static boolean sulfur(BlockState st) {
        return POTENT_SULFUR != null && st.is(POTENT_SULFUR);
    }

    public static boolean erupting(BlockState st) {
        for (Property<?> p : st.getProperties()) {
            String v = name(st.getValue(p));
            if (v.equals("erupting") || v.equals("continuous")) {
                return true;
            }
        }
        return false;
    }

    public static boolean tip(BlockState st) {
        Property<?> p = st.getBlock().getStateDefinition().getProperty("thickness");
        return p != null && name(st.getValue(p)).equals("tip");
    }

    private static String name(Comparable<?> v) {
        return v instanceof StringRepresentable r ? r.getSerializedName() : String.valueOf(v);
    }

    private static Block block(String field) {
        try {
            return (Block) Blocks.class.getField(field).get(null);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static Particle particle(String name) {
        try {
            return Particle.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
