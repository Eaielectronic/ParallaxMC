package com.parallaxmc.api;

import java.util.List;
import java.util.Map;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;

public interface PhysicsStructure {
    int id();

    String name();

    World world();

    BodyType type();

    BodyState state();

    boolean exists();

    boolean ready();

    Vector position();

    Quaternionf rotation();

    Vector velocity();

    Vector angularVelocity();

    double mass();

    double radius();

    int blockCount();

    BlockData block(int index);

    Vector localPosition(int index);

    Location toWorld(Vector local);

    void setVelocity(Vector linear, Vector angular);

    void applyImpulse(Vector impulse, Location at);

    void applyForce(Vector force, Vector torque);

    void teleport(Location centre, Quaternionf rotation);

    void setBehavior(StructureBehavior behavior);

    String behavior();

    Map<String, String> data();

    boolean isSeat(int index);

    int seatCount();

    boolean seat(Player player, boolean pilot);

    List<PhysicsStructure> breakBlock(int index, boolean drops);

    int disassemble(boolean force);

    void remove();
}
