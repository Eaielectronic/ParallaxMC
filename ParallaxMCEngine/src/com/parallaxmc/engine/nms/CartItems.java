package com.parallaxmc.engine.nms;

import java.lang.reflect.Field;
import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecartContainer;
import net.minecraft.world.item.ItemStack;

public final class CartItems {
    private static final Field ITEMS = items();

    private CartItems() {
    }

    private static Field items() {
        try {
            Field f = AbstractMinecartContainer.class.getDeclaredField("itemStacks");
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public static void share(AbstractMinecart from, AbstractMinecart to) {
        if (ITEMS == null || !(from instanceof AbstractMinecartContainer) || !(to instanceof AbstractMinecartContainer)) {
            return;
        }
        try {
            ITEMS.set(to, (NonNullList<ItemStack>) ITEMS.get(from));
        } catch (ReflectiveOperationException ignored) {
        }
    }
}
