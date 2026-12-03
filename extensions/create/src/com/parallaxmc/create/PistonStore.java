package com.parallaxmc.create;

import com.parallaxmc.engine.Lang;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.YamlConfiguration;

final class PistonStore {
    final Pistons pistons;

    PistonStore(Pistons pistons) {
        this.pistons = pistons;
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        int i = 0;
        for (Pistons.P p : pistons.all.values()) {
            String k = "p" + (i++);
            y.set(k + ".world", p.world.toString());
            y.set(k + ".x", p.x);
            y.set(k + ".y", p.y);
            y.set(k + ".z", p.z);
            y.set(k + ".face", p.face.name());
            y.set(k + ".len", p.len);
            y.set(k + ".moved", p.moved);
            y.set(k + ".extended", p.extended && !p.busy || p.busy && p.target > 0);
        }
        List<String> ps = new ArrayList<>();
        for (Map.Entry<String, String> en : pistons.parts.entrySet()) {
            ps.add(en.getKey() + "=" + en.getValue());
        }
        y.set("parts", ps);
        try {
            y.save(pistons.file);
        } catch (IOException ex) {
            pistons.plugin.getLogger().warning(Lang.t("create.pistons.pistons_yml", ex.getMessage()));
        }
    }

    public void load() {
        if (!pistons.file.exists()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(pistons.file);
        for (String k : y.getKeys(false)) {
            if (k.equals("parts")) {
                continue;
            }
            Pistons.P p = new Pistons.P();
            p.world = UUID.fromString(y.getString(k + ".world"));
            p.x = y.getInt(k + ".x");
            p.y = y.getInt(k + ".y");
            p.z = y.getInt(k + ".z");
            p.face = BlockFace.valueOf(y.getString(k + ".face", "NORTH"));
            p.len = y.getInt(k + ".len", 4);
            p.moved = y.getInt(k + ".moved");
            p.extended = y.getBoolean(k + ".extended");
            p.lastPowered = p.extended;
            p.shown = p.extended ? p.moved : 0;
            pistons.all.put(p.world + ":" + p.x + ":" + p.y + ":" + p.z, p);
        }
        for (String s : y.getStringList("parts")) {
            int eq = s.indexOf('=');
            if (eq > 0) {
                pistons.parts.put(s.substring(0, eq), s.substring(eq + 1));
            }
        }
    }

}
