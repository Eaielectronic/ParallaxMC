package com.parallaxmc.engine.machines;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

public final class Assembly {
    private Assembly() {
    }

    public static boolean natural(Material m) {
        if (m.isAir() || m == Material.WATER || m == Material.LAVA || m == Material.BEDROCK) return true;
        String n = m.name();
        return m == Material.GRASS_BLOCK || m == Material.DIRT || m == Material.COARSE_DIRT || m == Material.ROOTED_DIRT || m == Material.PODZOL || m == Material.MYCELIUM
            || m == Material.STONE || m == Material.DEEPSLATE || m == Material.TUFF || m == Material.GRANITE || m == Material.DIORITE || m == Material.ANDESITE || m == Material.CALCITE
            || m == Material.SAND || m == Material.RED_SAND || m == Material.GRAVEL || m == Material.CLAY || m == Material.SANDSTONE || m == Material.RED_SANDSTONE || m == Material.NETHERRACK
            || m == Material.END_STONE || m == Material.SNOW_BLOCK || m == Material.SNOW || m == Material.ICE || m == Material.PACKED_ICE || m == Material.MUD || m == Material.SHORT_GRASS
            || m == Material.TALL_GRASS || m == Material.FERN || m == Material.SEAGRASS || m == Material.TALL_SEAGRASS || m == Material.KELP || m == Material.KELP_PLANT
            || n.endsWith("_ORE") || n.endsWith("_LEAVES") || n.equals("DIRT_PATH") || n.equals("FARMLAND");
    }

    public static int groundLevel(Block start) {
        World w = start.getWorld();
        List<Integer> ys = new ArrayList<>();
        for (int k = 0; k < 24; k++) {
            double a = k * Math.PI * 2 / 24;
            int x = start.getX() + (int) Math.round(Math.cos(a) * 14);
            int z = start.getZ() + (int) Math.round(Math.sin(a) * 14);
            for (int y = Math.min(w.getMaxHeight() - 1, start.getY() + 24); y > w.getMinHeight(); y--) {
                Material m = w.getBlockAt(x, y, z).getType();
                if (m.isAir()) continue;
                if (natural(m)) ys.add(y);
                break;
            }
        }
        if (ys.isEmpty()) return w.getMinHeight();
        Collections.sort(ys);
        return ys.get(ys.size() / 2);
    }

    public static List<Block> flood(Block start, boolean skipNatural, int cap, Glue glue) {
        int ground = skipNatural ? groundLevel(start) : Integer.MIN_VALUE;
        ArrayDeque<Block> q = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        List<Block> blocks = new ArrayList<>();
        q.add(start);
        seen.add(start.getBlockKey());
        while (!q.isEmpty()) {
            Block b = q.poll();
            blocks.add(b);
            if (blocks.size() > cap) return null;
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                int t = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                if (t == 0 || t == 3) continue;
                Block nb = b.getRelative(dx, dy, dz);
                if (!seen.add(nb.getBlockKey())) continue;
                Material m = nb.getType();
                if (m.isAir() || m == Material.WATER || m == Material.LAVA || m == Material.BEDROCK || m == Material.BUBBLE_COLUMN) continue;
                if (skipNatural && natural(m) && nb.getY() <= ground) continue;
                if (m == Material.FIRE || m == Material.SOUL_FIRE) {
                    blocks.add(nb);
                    continue;
                }
                q.add(nb);
            }
        }
        return glue == null ? blocks : glue.expand(blocks, cap);
    }
}
