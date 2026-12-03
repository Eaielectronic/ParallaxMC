package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SculkCatalystBlockEntity;
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;

public final class Catalysts implements Listener {
    private static final double RADIUS = 8.0;

    private final Yard yard;

    public Catalysts(Yard yard) {
        this.yard = yard;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent ev) {
        int xp = ev.getDroppedExp();
        Location l = ev.getEntity().getLocation();
        if (xp <= 0 || yard.isYard(l.getWorld())) {
            return;
        }
        double[] c = new double[3];
        double[] lp = new double[3];
        for (Structure s : yard.owners.values()) {
            if (yard.chunks.asleep(s)) {
                continue;
            }
            if (!s.hasInfo || s.plot <= 0 || s.world.world != l.getWorld() || l.distanceSquared(new Location(l.getWorld(), s.px, s.py, s.pz)) > (s.radius + RADIUS) * (s.radius + RADIUS)) {
                continue;
            }
            for (int i = 0; i < s.n; i++) {
                if (!s.states[i].is(Blocks.SCULK_CATALYST)) {
                    continue;
                }
                s.center(i, c);
                if (l.distanceSquared(new Location(l.getWorld(), c[0], c[1], c[2])) > RADIUS * RADIUS) {
                    continue;
                }
                ServerLevel level = yard.level(s);
                BlockPos at = yard.pos(s, i);
                if (!(level.getBlockEntity(at) instanceof SculkCatalystBlockEntity be)) {
                    continue;
                }
                s.localGridOfWorld(l.getX(), l.getY(), l.getZ(), lp);
                double[] yp = Plots.plotPoint(s.plot, s.o(i), lp[0], lp[1], lp[2]);
                be.getListener().getSculkSpreader().addCursors(BlockPos.containing(yp[0], yp[1], yp[2]), xp);
                be.getListener().bloom(level, at, level.getBlockState(at), level.getRandom());
                ev.setDroppedExp(0);
                yard.dirty.add(s.plot);
                return;
            }
        }
    }
}
