package com.parallaxmc.create;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;

final class PistonReach {
    final Pistons pistons;

    PistonReach(Pistons pistons) {
        this.pistons = pistons;
    }

    static boolean free(Block b) {
        Material m = b.getType();
        return m.isAir() || b.isLiquid() || b.isReplaceable() && !m.isSolid();
    }

    boolean immovable(Block b) {
        Material m = b.getType();
        if (m == Material.BEDROCK || m == Material.OBSIDIAN || m == Material.CRYING_OBSIDIAN || m == Material.BARRIER || m == Material.END_PORTAL_FRAME
            || m == Material.REINFORCED_DEEPSLATE || m == Material.END_PORTAL || m == Material.NETHER_PORTAL || m.name().contains("COMMAND_BLOCK")
            || m == Material.STRUCTURE_BLOCK || m == Material.JIGSAW || m == Material.MOVING_PISTON || m == Material.PISTON_HEAD) {
            return true;
        }
        if (pistons.parts.containsKey(Pistons.key(b)) || pistons.all.containsKey(Pistons.key(b))) {
            return true;
        }
        if (pistons.e().cells.solid(b) != null) {
            return true;
        }
        return b.getType() == Material.SPAWNER || b.getType() == Material.TRIAL_SPAWNER || b.getType() == Material.VAULT;
    }

    static boolean sticky(Material m) {
        return m == Material.SLIME_BLOCK || m == Material.HONEY_BLOCK;
    }

    public List<Block> collect(Block start, BlockFace f, Block exclude) {
        List<Block> out = new ArrayList<>();
        if (free(start)) {
            return out;
        }
        if (immovable(start)) {
            return null;
        }
        Set<String> seen = new HashSet<>();
        ArrayDeque<Block> q = new ArrayDeque<>();
        q.add(start);
        seen.add(Pistons.key(start));
        while (!q.isEmpty()) {
            Block b = q.poll();
            out.add(b);
            if (out.size() > Pistons.MAX_BLOCKS) {
                return null;
            }
            Block ahead = b.getRelative(f);
            if (!free(ahead) && !seen.contains(Pistons.key(ahead))) {
                if (immovable(ahead)) {
                    return null;
                }
                seen.add(Pistons.key(ahead));
                q.add(ahead);
            }
            if (pistons.plugin.glue != null) {
                for (Block g : pistons.plugin.glue.mates(b)) {
                    if (seen.contains(Pistons.key(g)) || g.equals(exclude) || pistons.all.containsKey(Pistons.key(g))) {
                        continue;
                    }
                    if (immovable(g)) {
                        return null;
                    }
                    seen.add(Pistons.key(g));
                    q.add(g);
                }
            }
            Material m = b.getType();
            if (sticky(m)) {
                for (BlockFace nf : new BlockFace[] {BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                    Block nb = b.getRelative(nf);
                    if (free(nb) || seen.contains(Pistons.key(nb)) || nb.equals(exclude) || immovable(nb)) {
                        continue;
                    }
                    Material o = nb.getType();
                    if (sticky(o) && o != m) {
                        continue;
                    }
                    seen.add(Pistons.key(nb));
                    q.add(nb);
                }
            }
        }
        return out;
    }

    int travel(List<Block> set, BlockFace f, int len, Block headFrom, int sign) {
        Set<String> mine = new HashSet<>();
        for (Block b : set) {
            mine.add(Pistons.key(b));
        }
        int best = 0;
        for (int k = 1; k <= len; k++) {
            boolean ok = true;
            for (Block b : set) {
                Block t = b.getRelative(f.getModX() * k * sign, f.getModY() * k * sign, f.getModZ() * k * sign);
                if (!mine.contains(Pistons.key(t)) && (!free(t) || pistons.parts.containsKey(Pistons.key(t)))) {
                    ok = false;
                    break;
                }
            }
            if (ok && sign > 0 && headFrom != null) {
                Block t = headFrom.getRelative(f.getModX() * k, f.getModY() * k, f.getModZ() * k);
                if (!mine.contains(Pistons.key(t)) && !free(t)) {
                    ok = false;
                }
            }
            if (!ok) {
                break;
            }
            best = k;
        }
        return best;
    }

}
