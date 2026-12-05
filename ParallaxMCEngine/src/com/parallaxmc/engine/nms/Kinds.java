package com.parallaxmc.engine.nms;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Shulker;
import org.bukkit.Bukkit;
import org.bukkit.UnsafeValues;
import org.bukkit.World;

public final class Kinds {
    public static final EntityType<?> BLOCK_DISPLAY = find("BLOCK_DISPLAY");
    public static final EntityType<?> ITEM_DISPLAY = find("ITEM_DISPLAY");
    public static final EntityType<?> TEXT_DISPLAY = find("TEXT_DISPLAY");
    public static final EntityType<Shulker> SHULKER = typed(find("SHULKER"));
    public static final EntityType<?> INTERACTION = find("INTERACTION");

    private static final MethodHandle NEXT_IN_WORLD = handle(MethodType.methodType(int.class, World.class));
    private static final MethodHandle NEXT = handle(MethodType.methodType(int.class));

    private Kinds() {
    }

    public static int nextId(World w) {
        try {
            if (NEXT_IN_WORLD != null) {
                return (int) NEXT_IN_WORLD.invoke(Bukkit.getUnsafe(), w);
            }
            return (int) NEXT.invoke(Bukkit.getUnsafe());
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static MethodHandle handle(MethodType type) {
        try {
            return MethodHandles.publicLookup().findVirtual(UnsafeValues.class, "nextEntityId", type);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Entity> EntityType<T> typed(EntityType<?> t) {
        return (EntityType<T>) t;
    }

    private static EntityType<?> find(String name) {
        for (String owner : new String[] {"net.minecraft.world.entity.EntityTypes", "net.minecraft.world.entity.EntityType"}) {
            try {
                Object v = Class.forName(owner).getField(name).get(null);
                if (v instanceof EntityType<?> t) {
                    return t;
                }
            } catch (ReflectiveOperationException e) {
                continue;
            }
        }
        throw new IllegalStateException(name);
    }
}
