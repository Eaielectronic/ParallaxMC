package com.parallaxmc.create;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.physics.Joints;
import java.io.IOException;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

final class KineticStore {
    final Kinetics kinetics;

    KineticStore(Kinetics kinetics) {
        this.kinetics = kinetics;
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        int i = 0;
        for (Kinetics.Node n : kinetics.byId.values()) {
            String k = "k" + (i++);
            y.set(k + ".part", n.part.name());
            y.set(k + ".world", n.world.toString());
            y.set(k + ".x", n.x);
            y.set(k + ".y", n.y);
            y.set(k + ".z", n.z);
            y.set(k + ".axis", n.axis);
            y.set(k + ".facing", n.facing);
            y.set(k + ".rpm", n.motorRpm);
            if (n.skin != null) {
                y.set(k + ".skin", n.skin);
            }
            if (n.held != null) {
                y.set(k + ".held", n.held.name());
                y.set(k + ".count", n.heldCount);
            }
            if (n.bearingJoint >= 0) {
                Joints.Joint j = kinetics.e().joints.all.get(n.bearingJoint);
                y.set(k + ".bearing", j != null);
            }
        }
        try {
            y.save(kinetics.file);
        } catch (IOException ex) {
            kinetics.plugin.getLogger().warning(Lang.t("create.kinetics.kinetics_yml", ex.getMessage()));
        }
    }

    public void load() {
        if (!kinetics.file.exists()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(kinetics.file);
        for (String k : y.getKeys(false)) {
            try {
                Kinetics.Node n = new Kinetics.Node();
                n.id = kinetics.next++;
                n.part = Kinetics.Part.valueOf(y.getString(k + ".part"));
                n.world = UUID.fromString(y.getString(k + ".world"));
                n.x = y.getInt(k + ".x");
                n.y = y.getInt(k + ".y");
                n.z = y.getInt(k + ".z");
                n.axis = y.getInt(k + ".axis");
                n.facing = y.getInt(k + ".facing");
                n.motorRpm = y.getInt(k + ".rpm", 32);
                n.skin = y.getString(k + ".skin");
                String h = y.getString(k + ".held");
                if (h != null) {
                    n.held = Material.valueOf(h);
                    n.heldCount = y.getInt(k + ".count");
                }
                kinetics.register(n);
                if (y.getBoolean(k + ".bearing")) {
                    kinetics.bearings.adoptBearing(n);
                }
            } catch (RuntimeException ex) {
                kinetics.plugin.getLogger().warning(Lang.t("create.kinetics.kinetics_yml_2", k, ex.getMessage()));
            }
        }
    }

}
