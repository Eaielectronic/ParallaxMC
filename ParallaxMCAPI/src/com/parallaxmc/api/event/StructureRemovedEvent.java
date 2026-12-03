package com.parallaxmc.api.event;

import com.parallaxmc.api.PhysicsStructure;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public final class StructureRemovedEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final PhysicsStructure structure;

    public StructureRemovedEvent(PhysicsStructure structure) {
        this.structure = structure;
    }

    public PhysicsStructure structure() {
        return structure;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
