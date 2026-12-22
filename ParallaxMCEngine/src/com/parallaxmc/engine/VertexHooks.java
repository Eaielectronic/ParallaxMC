package com.parallaxmc.engine;

import com.parallaxmc.engine.machines.Feel;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.player.Session;
import java.util.BitSet;
import java.util.UUID;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;

public interface VertexHooks {
    VertexHooks NONE = new VertexHooks() {
    };

    default void worldCreated(SimWorld sw) {
    }

    default void configChanged() {
    }

    default void prepare(SimWorld sw) {
    }

    default void player(SimWorld sw, Session v, Player p) {
    }

    default void housekeeping(SimWorld sw) {
    }

    default int flags(Player p, Session v) {
        return baseFlags(p, false);
    }

    static int baseFlags(Player p, boolean inPocket) {
        int flags = 0;
        boolean water = p.isInWater() && !inPocket && p.isSwimming();
        if (p.isFlying() || p.isGliding() || water || p.getGameMode() == GameMode.SPECTATOR || p.isInsideVehicle() || p.isDead() || p.isSleeping() || Feel.climbing(p.getUniqueId())) {
            flags |= 1;
        }
        if (p.isSneaking()) {
            flags |= 2;
        }
        return flags;
    }

    default void hold(Player p, int ticks) {
    }

    default int carrier(Player p) {
        return -1;
    }

    default boolean seated(Player p) {
        return false;
    }

    default Structure aboard(UUID id) {
        return null;
    }

    default boolean sitting(Player p) {
        return false;
    }

    default boolean sit(Player p, Structure s, boolean pilot) {
        return false;
    }

    default boolean embark(Player p, Structure s) {
        return false;
    }

    default boolean hasPilot(Structure s) {
        return false;
    }

    default boolean isCollider(Player p, int entityId) {
        return false;
    }

    default double yaw(Player p) {
        return Math.toRadians(p.getLocation().getYaw());
    }

    default void settle(Player p, double y) {
        Location l = p.getLocation();
        l.setY(y);
        p.teleport(l);
    }

    default boolean sleepAboard(Player p, Structure s, int head) {
        return false;
    }

    default void removed(Structure s) {
    }

    default void rebuilt(Structure old, Structure main, BitSet gone, short[] addAt, BlockState addState, double[] origin) {
    }

    default void join(Player p) {
    }

    default void forget(Player p, Session v, boolean clientCleared) {
    }

    default void quit(Player p, Session v) {
    }

    default void tick(int tick) {
    }

    default void shutdown() {
    }
}
