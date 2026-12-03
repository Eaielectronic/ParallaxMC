package com.parallaxmc.api;

public final class ParallaxMC {
    public static final int API_VERSION = 1;
    private static volatile ParallaxAPI api;

    private ParallaxMC() {
    }

    public static ParallaxAPI api() {
        ParallaxAPI a = api;
        if (a == null) {
            throw new IllegalStateException("ParallaxMC is not enabled");
        }
        return a;
    }

    public static boolean available() {
        return api != null;
    }

    public static void provide(ParallaxAPI implementation) {
        api = implementation;
    }
}
