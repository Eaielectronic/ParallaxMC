package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.craftbukkit.entity.CraftBee;
import org.bukkit.entity.Bee;
import org.bukkit.entity.Entity;

final class Hives {
    record Home(int plot, int voxel) {
    }

    private final Yard yard;
    private final Map<UUID, Home> homes = new HashMap<>();
    public int entered;

    Hives(Yard yard) {
        this.yard = yard;
    }

    void adopt(Bee bee, Structure s, Location yardHive) {
        if (yardHive == null || s.plot <= 0) {
            return;
        }
        int i = Yard.cellIndex(s, yardHive.getBlockX(), yardHive.getBlockY(), yardHive.getBlockZ());
        if (i < 0 || !(s.states[i].getBlock() instanceof BeehiveBlock)) {
            bee.setHive(null);
            return;
        }
        homes.put(bee.getUniqueId(), new Home(s.plot, i));
        aim(bee, s, i);
    }

    private static Location center(Structure s, int i) {
        double[] c = new double[3];
        s.center(i, c);
        return new Location(s.world.world, c[0], c[1], c[2]);
    }

    private static void aim(Bee bee, Structure s, int i) {
        Location c = center(s, i);
        bee.setHive(new Location(c.getWorld(), Math.floor(c.getX()), Math.floor(c.getY()), Math.floor(c.getZ())));
    }

    void tick(int t) {
        if (t % 10 != 0 || homes.isEmpty()) {
            return;
        }
        for (Iterator<Map.Entry<UUID, Home>> it = homes.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Home> en = it.next();
            Entity e = Bukkit.getEntity(en.getKey());
            if (!(e instanceof Bee bee) || !bee.isValid()) {
                it.remove();
                continue;
            }
            Home h = en.getValue();
            Structure s = yard.owners.get(h.plot());
            if (s == null || !s.hasInfo || h.voxel() >= s.n || !(s.states[h.voxel()].getBlock() instanceof BeehiveBlock) || s.world.world != bee.getWorld()) {
                bee.setHive(null);
                it.remove();
                continue;
            }
            aim(bee, s, h.voxel());
            Location c = center(s, h.voxel());
            World w = bee.getWorld();
            boolean wants = bee.hasNectar() || Yard.night(w) || w.hasStorm();
            if (!wants || bee.getCannotEnterHiveTicks() > 0 || bee.getLocation().distanceSquared(c) > 2.6) {
                continue;
            }
            if (!(yard.level(s).getBlockEntity(yard.pos(s, h.voxel())) instanceof BeehiveBlockEntity hive) || hive.isFull()) {
                continue;
            }
            hive.addOccupant(((CraftBee) bee).getHandle());
            yard.dirty.add(s.plot);
            entered++;
            it.remove();
        }
    }
}
