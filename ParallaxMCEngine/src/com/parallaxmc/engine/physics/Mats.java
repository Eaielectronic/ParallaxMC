package com.parallaxmc.engine.physics;

import java.util.EnumMap;
import java.util.Map;
import org.bukkit.Material;

public final class Mats {
    public static final int DEFAULT = 0;
    public static final int WOOD = 1;
    public static final int STONE = 2;
    public static final int METAL = 3;
    public static final int GLASS = 4;
    public static final int WOOL = 5;
    public static final int ICE = 6;
    public static final int LIGHT = 7;
    public static final int DIRT = 8;
    public static final int HEAVY = 9;
    public static final int SLIME = 10;
    public static final int HONEY = 11;

    public static final float[][] TABLE = {
        {1500f, 0.7f, 0.05f},
        {600f, 0.6f, 0.05f},
        {2400f, 0.8f, 0.02f},
        {7800f, 0.5f, 0.05f},
        {2500f, 0.4f, 0.05f},
        {250f, 0.9f, 0.0f},
        {917f, 0.02f, 0.05f},
        {150f, 0.8f, 0.0f},
        {1600f, 0.9f, 0.0f},
        {11000f, 0.6f, 0.02f},
        {1100f, 0.9f, 0.9f},
        {1400f, 1.0f, 0.0f},
    };

    private static final Map<Material, Integer> CACHE = new EnumMap<>(Material.class);

    private Mats() {
    }

    public static void send(Cmd c) {
        for (int i = 0; i < TABLE.length; i++) {
            c.u8(Cmd.MATERIAL).u16(i).f32(TABLE[i][0]).f32(TABLE[i][1]).f32(TABLE[i][2]);
        }
    }

    public static int of(Material m) {
        Integer v = CACHE.get(m);
        if (v != null) {
            return v;
        }
        int r = classify(m);
        CACHE.put(m, r);
        return r;
    }

    private static int classify(Material m) {
        String n = m.name();
        if (n.contains("ICE")) return ICE;
        if (n.contains("SLIME")) return SLIME;
        if (n.contains("HONEY_BLOCK")) return HONEY;
        if (n.contains("WOOL") || n.contains("CARPET") || n.equals("HAY_BLOCK") || n.contains("MOSS")) return WOOL;
        if (n.contains("SPONGE") || n.contains("SHROOMLIGHT") || n.contains("FROGLIGHT") || n.contains("SCAFFOLDING")) return LIGHT;
        if (n.contains("GLASS")) return GLASS;
        if (n.equals("GOLD_BLOCK") || n.equals("NETHERITE_BLOCK") || n.equals("RAW_GOLD_BLOCK") || n.equals("LODESTONE") || n.equals("ANVIL") || n.endsWith("_ANVIL")) return HEAVY;
        if (n.endsWith("CHAIN")) return 1;
        if (n.contains("IRON") || n.contains("COPPER") || n.equals("RAW_IRON_BLOCK") || n.contains("CAULDRON") || n.contains("HOPPER")) return METAL;
        if (n.contains("PLANKS") || n.contains("_LOG") || n.contains("_WOOD") || n.contains("STEM") || n.contains("HYPHAE") || n.contains("BAMBOO")
            || n.contains("FENCE") && !n.contains("NETHER_BRICK") || n.contains("_DOOR") && !n.contains("IRON") || n.contains("TRAPDOOR") && !n.contains("IRON")
            || n.contains("BOOKSHELF") || n.contains("CHEST") || n.contains("BARREL") || n.contains("CRAFTING") || n.contains("_SIGN") || n.contains("LADDER")
            || n.contains("OAK") || n.contains("SPRUCE") || n.contains("BIRCH") || n.contains("JUNGLE") || n.contains("ACACIA") || n.contains("CHERRY")
            || n.contains("MANGROVE") || n.contains("CRIMSON") || n.contains("WARPED") || n.contains("PALE_OAK")) return WOOD;
        if (n.contains("DIRT") || n.contains("GRASS_BLOCK") || n.contains("SAND") && !n.contains("SANDSTONE") || n.contains("GRAVEL") || n.contains("CLAY") || n.contains("MUD") && !n.contains("BRICK")
            || n.contains("SNOW") || n.contains("PODZOL") || n.contains("MYCELIUM") || n.contains("LEAVES")) return DIRT;
        if (n.contains("STONE") || n.contains("BRICK") || n.contains("COBBLE") || n.contains("DEEPSLATE") || n.contains("ANDESITE") || n.contains("GRANITE")
            || n.contains("DIORITE") || n.contains("TUFF") || n.contains("BASALT") || n.contains("BLACKSTONE") || n.contains("PRISMARINE") || n.contains("QUARTZ")
            || n.contains("PURPUR") || n.contains("TERRACOTTA") || n.contains("CONCRETE") || n.contains("OBSIDIAN") || n.contains("END_STONE") || n.contains("NETHERRACK")
            || n.contains("CALCITE") || n.contains("DRIPSTONE") || n.contains("ORE") || n.contains("AMETHYST")) return STONE;
        return DEFAULT;
    }
}
