package com.parallaxmc.api;

public interface StructureBehavior {
    void tick(PhysicsStructure structure, int tick);

    default String describe() {
        return getClass().getSimpleName();
    }
}
