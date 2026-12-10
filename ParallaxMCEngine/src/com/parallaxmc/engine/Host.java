package com.parallaxmc.engine;

import com.parallaxmc.engine.machines.Glue;
import com.parallaxmc.engine.machines.SiteWorlds;
import com.parallaxmc.engine.physics.Forces;
import com.parallaxmc.engine.ui.Catalog;
import com.parallaxmc.engine.ui.Commands;
import com.parallaxmc.engine.ui.Interact;
import com.parallaxmc.engine.ui.MenuKit;
import com.parallaxmc.engine.ui.Mining;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.java.JavaPlugin;

public abstract class Host extends JavaPlugin {
    public Engine engine;
    public Glue glue;
    public Forces forces;
    public Commands commands;
    public MenuKit menuKit;
    public Catalog catalog;
    public Interact interact;
    public Mining mining;
    public final Map<UUID, Location> pos1 = new HashMap<>();
    public final Map<UUID, Location> pos2 = new HashMap<>();

    @Override
    public ChunkGenerator getDefaultWorldGenerator(String world, String id) {
        return SiteWorlds.generator(world);
    }
}
