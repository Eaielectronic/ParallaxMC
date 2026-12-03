package com.parallaxmc.engine;

import org.bukkit.NamespacedKey;

public final class Keys {
    public static final String NAMESPACE = "parallaxmc";

    private Keys() {
    }

    public static NamespacedKey of(String key) {
        return new NamespacedKey(NAMESPACE, key);
    }
}
