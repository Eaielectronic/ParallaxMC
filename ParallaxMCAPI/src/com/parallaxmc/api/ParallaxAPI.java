package com.parallaxmc.api;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

public interface ParallaxAPI {
    int apiVersion();

    String version();

    boolean rendering();

    boolean collisions();

    Collection<PhysicsStructure> structures();

    Collection<PhysicsStructure> structures(World world);

    Optional<PhysicsStructure> structure(int id);

    Optional<PhysicsStructure> nearest(Location at, double maxDistance);

    Optional<PhysicsStructure> standingOn(Player player);

    Optional<RayHit> raycast(Location origin, Vector direction, double maxDistance);

    Optional<RayHit> look(Player player, double maxDistance);

    PhysicsStructure assemble(List<Block> blocks, BodyType type);

    void command(SubCommand handler, String helpLine, String name, String... aliases);

    void menuCategory(String id, String label, Material icon);

    void menuEntry(String category, Supplier<ItemStack> icon, Consumer<Player> click);

    Subscription onTick(TickPhase phase, TickListener listener);

    long nativeWorld(World world);

    Path nativeLibrary();

    int nativeApiVersion();
}
