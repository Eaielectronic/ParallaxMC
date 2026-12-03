package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import net.minecraft.core.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Bee;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Turtle;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class Twins {
    final Yard yard;

    Twins(Yard yard) {
        this.yard = yard;
    }

    public int exported;

    public static final String TWIN_TAG = "rustengine_jumeau";

    void mirrorBlast(Location l, float power) {
        Structure s = yard.ownerAt(l.getWorld(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
        if (s == null || !s.hasInfo) {
            return;
        }
        double[] c = new double[3];
        yard.worldOf(s, l.getX(), l.getY(), l.getZ(), c);
        World w = s.world.world;
        Bukkit.getScheduler().runTask(yard.plugin, () -> w.createExplosion(c[0], c[1], c[2], power, true, true));
        yard.dirty.add(s.plot);
    }

    void export(Entity en) {
        export(en, 0);
    }

    void export(Entity en, int tries) {
        if (!en.isValid() || !yard.isYard(en.getWorld())) {
            return;
        }
        Location l = en.getLocation();
        Structure s = yard.ownerAt(en.getWorld(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
        if (Yard.debug) {
            yard.plugin.getLogger().info(Lang.t("engine.yard.export", en.getType(), l.getBlockX(), l.getBlockY(), l.getBlockZ(), s == null ? "-" : s.id));
        }
        if (s == null || !s.hasInfo || yard.dirty.contains(s.plot) && tries < 8) {
            if (tries < 40) {
                Bukkit.getScheduler().runTaskLater(yard.plugin, () -> export(en, tries + 1), 5L);
            } else {
                en.remove();
            }
            return;
        }
        double[] c = new double[3];
        yard.worldOf(s, l.getX(), l.getY(), l.getZ(), c);
        Vector3f v = new Quaternionf(s.qx, s.qy, s.qz, s.qw).transform(new Vector3f((float) en.getVelocity().getX(), (float) en.getVelocity().getY(), (float) en.getVelocity().getZ()));
        Location to = new Location(s.world.world, c[0], c[1], c[2], l.getYaw(), l.getPitch());
        if (yard.plugin.engine.shadows != null) {
            yard.plugin.engine.shadows.lift(s.world.world, BlockPos.asLong(to.getBlockX(), to.getBlockY(), to.getBlockZ()));
        }
        Location yardHive = en instanceof Bee bee ? bee.getHive() : null;
        if (en instanceof Turtle turtle) {
            turtle.setHome(to.clone());
        }
        if (en instanceof LivingEntity) {
            exported++;
        }
        en.teleportAsync(to).thenRun(() -> {
            en.setVelocity(new Vector(v.x + s.lx * 0.05, v.y + s.ly * 0.05, v.z + s.lz * 0.05));
            if (en instanceof Bee bee && en.isValid()) {
                yard.hives.adopt(bee, s, yardHive);
            }
        });
    }

}
