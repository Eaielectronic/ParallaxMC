package com.parallaxmc.engine;

import com.parallaxmc.engine.physics.SimWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.CraftWorld;

public final class Cells {
    private final Engine engine;

    Cells(Engine engine) {
        this.engine = engine;
    }

    public boolean shadow(World w, long k) {
        return engine.blocks.owns(level(w), k, WorldBlocks.Owner.SHADOW);
    }

    public boolean shadow(Block b) {
        return shadow(b.getWorld(), key(b));
    }

    public boolean proxy(World w, long k) {
        return engine.blocks.owns(level(w), k, WorldBlocks.Owner.PROXY);
    }

    public boolean phantom(World w, long k) {
        return engine.blocks.owner(level(w), k) != null;
    }

    public boolean phantom(Block b) {
        return phantom(b.getWorld(), key(b));
    }

    public Structure solid(World w, long k) {
        SimWorld sw = engine.worlds.get(w);
        return sw == null ? null : solid(sw, k);
    }

    public static Structure solid(SimWorld sw, long k) {
        for (Structure s : sw.solids) {
            if (sw.bodies.get(s.id) != s) {
                continue;
            }
            for (long p : s.solidPos) {
                if (p == k) {
                    return s;
                }
            }
        }
        return null;
    }

    public static long key(Block b) {
        return BlockPos.asLong(b.getX(), b.getY(), b.getZ());
    }

    public Structure solid(Block b) {
        return solid(b.getWorld(), key(b));
    }

    private static ServerLevel level(World w) {
        return ((CraftWorld) w).getHandle();
    }
}
