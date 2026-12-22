package com.parallaxmc.render;

import com.parallaxmc.engine.Keys;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.player.Session;
import java.util.HashMap;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

public final class Watch implements Session.Part {
    public static final class Lod {
        public int m = 1;
        public int t;
        public int at = -1000000;
        public boolean predicted;
        public boolean timed;
        public boolean active;
        Glide.Plan glide;
    }

    public static final NamespacedKey QUALITY = Keys.of("graphics");
    public static final float[] RANGE = {0.6f, 1f, 1.4f};
    public static final double[] TIERS = {0.5, 1.0, 1.6};
    public final HashMap<Structure, Lod> lods = new HashMap<>();
    public final HashMap<Structure, Integer> cushions = new HashMap<>();
    public int quality = -1;

    public int quality(Player p) {
        if (quality < 0) {
            Integer q = p.getPersistentDataContainer().get(QUALITY, PersistentDataType.INTEGER);
            quality = q == null ? 1 : Math.max(0, Math.min(2, q));
        }
        return quality;
    }

    public static Watch of(Session s) {
        if (s.render instanceof Watch w) {
            return w;
        }
        Watch w = new Watch();
        s.render = w;
        return w;
    }

    public static void drop(Session s, Structure st) {
        if (s.render instanceof Watch w) {
            w.lods.remove(st);
            w.cushions.remove(st);
        }
    }

    @Override
    public void forget() {
        lods.clear();
        cushions.clear();
    }
}
