package com.parallaxmc.engine;

import com.parallaxmc.engine.machines.Yard;
import com.parallaxmc.engine.physics.SimWorld;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;

public final class WorldWatch implements Listener {
    private final Host plugin;

    public WorldWatch(Host plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLoad(WorldLoadEvent e) {
        World w = e.getWorld();
        Engine en = plugin.engine;
        if (en.shadows != null) {
            en.shadows.resume(w);
        }
        if (en.glow != null) {
            en.glow.resume(w);
        }
        if (en.yard != null) {
            en.yard.bridge.resume(w);
        }
        int n = Store.unpark(plugin, w);
        if (n > 0) {
            plugin.getLogger().info(Lang.t("engine.worlds.structures_revenues", w.getName(), n));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onYardUnload(WorldUnloadEvent e) {
        Yard y = plugin.engine.yard;
        if (y != null && y.holds(e.getWorld())) {
            e.setCancelled(true);
            plugin.getLogger().warning(Lang.t("engine.worlds.chantier_garde", e.getWorld().getName()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onUnload(WorldUnloadEvent e) {
        World w = e.getWorld();
        Engine en = plugin.engine;
        SimWorld sw = en.worlds.get(w);
        if (sw != null) {
            int n = Store.park(plugin, sw);
            en.close(sw);
            if (n > 0) {
                plugin.getLogger().info(Lang.t("engine.worlds.structures_rangees", w.getName(), n));
            }
        }
        if (en.shadows != null) {
            en.shadows.forget(w);
        }
        if (en.glow != null) {
            en.glow.forget(w);
        }
        en.cuts.forget(w);
        en.blocks.forget(((CraftWorld) w).getHandle());
        if (en.yard != null) {
            en.yard.closed(w);
        }
    }
}
