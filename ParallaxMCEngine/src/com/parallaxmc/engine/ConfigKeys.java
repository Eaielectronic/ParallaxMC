package com.parallaxmc.engine;

import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.configuration.file.FileConfiguration;

public final class ConfigKeys {
    private static final Map<String, String> RENAMED = new LinkedHashMap<>();

    static {
        RENAMED.put("joueurs.pont", "players.deck");
        RENAMED.put("joueurs.pont-rotation", "players.deck-spin");
        RENAMED.put("joueurs.pont-vitesse", "players.deck-speed");
        RENAMED.put("joueurs.pont-calme-ticks", "players.deck-calm-ticks");
        RENAMED.put("joueurs.pont-tourner-vue", "players.deck-turn-view");
        RENAMED.put("vent.vitesse", "wind.speed");
        RENAMED.put("vent.direction", "wind.direction");
        RENAMED.put("vent.rafales", "wind.gusts");
        RENAMED.put("vent.thermiques", "wind.thermals");
        RENAMED.put("aero.portance-ailes", "aero.wing-lift");
        RENAMED.put("effets.actifs", "effects.enabled");
        RENAMED.put("effets.verre-fragile", "effects.fragile-glass");
        RENAMED.put("effets.combustion-lave", "effects.lava-burning");
        RENAMED.put("effets.explosions", "effects.explosions");
        RENAMED.put("effets.debris-duree-ticks", "effects.debris-ticks");
        RENAMED.put("effets.debris-max", "effects.debris-max");
        RENAMED.put("effets.courants-eau", "effects.water-currents");
        RENAMED.put("effets.vitesse-courant", "effects.current-speed");
        RENAMED.put("menu.touche", "menu.key");
        RENAMED.put("piston.vitesse", "piston.speed");
    }

    private ConfigKeys() {
    }

    public static boolean migrate(FileConfiguration c) {
        boolean changed = false;
        for (Map.Entry<String, String> en : RENAMED.entrySet()) {
            if (c.isSet(en.getKey())) {
                Object v = c.get(en.getKey());
                if (!c.isSet(en.getValue()) || c.getDefaults() != null && c.get(en.getValue()).equals(c.getDefaults().get(en.getValue()))) {
                    c.set(en.getValue(), v instanceof String s && s.equals("aucune") ? "none" : v);
                }
                c.set(en.getKey(), null);
                changed = true;
            }
        }
        for (String old : new String[] {"joueurs", "vent", "effets"}) {
            if (c.isConfigurationSection(old) && c.getConfigurationSection(old).getKeys(false).isEmpty()) {
                c.set(old, null);
            }
        }
        return changed;
    }
}
