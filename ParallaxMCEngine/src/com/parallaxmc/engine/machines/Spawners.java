package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;

final class Spawners {
    final Yard yard;

    Spawners(Yard yard) {
        this.yard = yard;
    }

    final Map<Long, Integer> spawnerWait = new HashMap<>();

    public int bred;

    void tick() {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        Set<Long> live = new HashSet<>();
        for (Structure s : yard.owners.values()) {
            if (yard.chunks.asleep(s)) {
                continue;
            }
            if (!s.hasInfo || s.plot <= 0) {
                continue;
            }
            for (int i : yard.markers.of(s).spawners()) {
                if (i >= s.n) {
                    continue;
                }
                BlockPos at = yard.pos(s, i);
                if (!(yard.world(s).getBlockAt(at.getX(), at.getY(), at.getZ()).getState(false) instanceof CreatureSpawner cs) || cs.getSpawnedType() == null) {
                    continue;
                }
                double[] c = new double[3];
                s.center(i, c);
                World w = s.world.world;
                Location here = new Location(w, c[0], c[1], c[2]);
                double need = cs.getRequiredPlayerRange();
                boolean near = false;
                for (Player p : w.getPlayers()) {
                    if (p.getGameMode() != GameMode.SPECTATOR && p.getLocation().distanceSquared(here) <= need * need) {
                        near = true;
                        break;
                    }
                }
                long k = at.asLong();
                live.add(k);
                if (!near) {
                    continue;
                }
                int wait = spawnerWait.getOrDefault(k, Math.max(20, cs.getDelay())) - 10;
                if (wait > 0) {
                    spawnerWait.put(k, wait);
                    continue;
                }
                int lo = cs.getMinSpawnDelay(), hi = Math.max(lo + 1, cs.getMaxSpawnDelay());
                spawnerWait.put(k, lo + rnd.nextInt(hi - lo));
                EntityType type = cs.getSpawnedType();
                int range = cs.getSpawnRange();
                int crowd = 0;
                for (Entity en : w.getNearbyEntities(here, range * 2 + 1, 4, range * 2 + 1)) {
                    if (en.getType() == type) {
                        crowd++;
                    }
                }
                Long2IntOpenHashMap cells = s.cells();
                double[] lp = new double[3];
                for (int n = 0; n < cs.getSpawnCount() && crowd < cs.getMaxNearbyEntities(); n++) {
                    for (int tries = 0; tries < 6; tries++) {
                        Location l = here.clone().add((rnd.nextDouble() * 2 - 1) * range, rnd.nextInt(3) - 1, (rnd.nextDouble() * 2 - 1) * range);
                        Block b = l.getBlock();
                        s.localGridOfWorld(l.getX(), l.getY(), l.getZ(), lp);
                        if (cells.get(Structure.key((int) Math.floor(lp[0]), (int) Math.floor(lp[1]), (int) Math.floor(lp[2]))) >= 0 || cells.get(Structure.key((int) Math.floor(lp[0]), (int) Math.floor(lp[1]) + 1, (int) Math.floor(lp[2]))) >= 0) {
                            continue;
                        }
                        if (!b.isPassable() || !b.getRelative(BlockFace.UP).isPassable() || b.isLiquid()) {
                            continue;
                        }
                        Location spot = new Location(w, b.getX() + 0.5, b.getY(), b.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
                        Entity made = w.spawnEntity(spot, type, CreatureSpawnEvent.SpawnReason.SPAWNER);
                        if (made.isValid()) {
                            w.spawnParticle(Particle.POOF, spot.clone().add(0, 0.5, 0), 12, 0.3, 0.4, 0.3, 0.02);
                            crowd++;
                            bred++;
                        }
                        break;
                    }
                }
            }
        }
        spawnerWait.keySet().retainAll(live);
    }

}
