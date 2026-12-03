package com.parallaxmc.api.event;

import com.parallaxmc.api.PhysicsStructure;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public final class StructureAssembledEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final PhysicsStructure structure;
    private final Player player;

    public StructureAssembledEvent(PhysicsStructure structure, Player player) {
        this.structure = structure;
        this.player = player;
    }

    public PhysicsStructure structure() {
        return structure;
    }

    public Player player() {
        return player;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
