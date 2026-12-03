package com.parallaxmc.engine;

import java.util.Set;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class Perms {
    public static final String ADMIN = "parallaxmc.admin";
    public static final String USE = "parallaxmc.use";
    public static final String MENU = "parallaxmc.menu";
    public static final String TOOLS = "parallaxmc.tools";
    public static final String BUILD = "parallaxmc.build";
    public static final String MENU_PREFIX = "parallaxmc.menu.";
    public static final String COMMAND_PREFIX = "parallaxmc.command.";
    public static final Set<String> BASIC = Set.of("menu", "gui", "key", "touche", "lang", "langue", "language", "guide", "aide", "parts", "pieces", "pièces");
    private static final ThreadLocal<String> grant = new ThreadLocal<>();

    private Perms() {
    }

    public static boolean command(CommandSender sender, String sub) {
        if (sender.hasPermission(ADMIN)) {
            return true;
        }
        if (sub == null) {
            return sender.hasPermission(USE);
        }
        if (BASIC.contains(sub) && sender.hasPermission(USE)) {
            return true;
        }
        if (sender.hasPermission(COMMAND_PREFIX + sub)) {
            return true;
        }
        String g = grant.get();
        return g != null && sender.hasPermission(g);
    }

    public static boolean menu(Player p, String category) {
        return p.hasPermission(ADMIN) || p.hasPermission(MENU) && p.hasPermission(MENU_PREFIX + category);
    }

    public static boolean tools(Player p) {
        return p.hasPermission(ADMIN) || p.hasPermission(TOOLS);
    }

    public static boolean build(Player p) {
        return p.hasPermission(ADMIN) || p.hasPermission(BUILD);
    }

    public static void asMenu(Player p, String category, Runnable action) {
        String prev = grant.get();
        grant.set(MENU_PREFIX + category);
        try {
            action.run();
        } finally {
            if (prev == null) {
                grant.remove();
            } else {
                grant.set(prev);
            }
        }
    }
}
