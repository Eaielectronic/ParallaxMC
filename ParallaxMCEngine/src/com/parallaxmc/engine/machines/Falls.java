package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.FallingBlock;

final class Falls {
    private final Yard yard;
    private final Set<UUID> sent = new HashSet<>();

    Falls(Yard yard) {
        this.yard = yard;
    }

    void tick(int t) {
        if ((t & 1) != 0) {
            return;
        }
        for (World w : yard.sites()) {
            for (FallingBlock fb : w.getEntitiesByClass(FallingBlock.class)) {
                if (sent.contains(fb.getUniqueId())) {
                    continue;
                }
                Location l = fb.getLocation();
                Structure s = yard.ownerAt(w, l.getBlockX(), l.getBlockY(), l.getBlockZ());
                if (s == null || !s.hasInfo) {
                    continue;
                }
                double[] lp = Plots.localPoint(s.plot, l.getX(), l.getY(), l.getZ());
                int[] b = s.bounds();
                if (lp[0] >= b[0] && lp[0] <= b[3] + 1 && lp[1] >= b[1] && lp[1] <= b[4] + 1 && lp[2] >= b[2] && lp[2] <= b[5] + 1) {
                    continue;
                }
                sent.add(fb.getUniqueId());
                yard.twins.export(fb);
            }
        }
        if (t % 200 == 0) {
            sent.removeIf(id -> Bukkit.getEntity(id) == null);
        }
    }
}
