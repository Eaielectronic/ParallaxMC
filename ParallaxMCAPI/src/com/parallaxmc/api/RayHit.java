package com.parallaxmc.api;

import org.bukkit.Location;
import org.bukkit.util.Vector;

public record RayHit(PhysicsStructure structure, int blockIndex, Location position, Vector normal, double distance) {
}
