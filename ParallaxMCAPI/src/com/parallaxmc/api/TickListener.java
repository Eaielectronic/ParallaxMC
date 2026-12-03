package com.parallaxmc.api;

import org.bukkit.World;

public interface TickListener {
    void tick(World world, int tick);
}
