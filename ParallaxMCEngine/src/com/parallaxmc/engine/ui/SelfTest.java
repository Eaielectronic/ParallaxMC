package com.parallaxmc.engine.ui;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.Shapes;
import com.parallaxmc.engine.physics.SimWorld;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

public final class SelfTest {
    private SelfTest() {
    }

    public static void run(Host plugin, Player p) {
        Engine e = plugin.engine;
        p.sendMessage(Lang.t("engine.selftest.selftest_bibliotheque_abi", e.lib.file.getFileName(), e.lib.abi()));
        p.sendMessage(Lang.f("engine.selftest.selftest_hitbox_shulker_montee_decalage", e.riderOffset, e.riderOffsetX));
        Shapes.Built b = Shapes.build("cube", 3);
        b.flags = 0;
        Structure s = plugin.commands.assembling.spawnBuilt(p, b, "cube");
        double startY = p.getLocation().getY() + 2;
        p.sendMessage(Lang.t("engine.selftest.selftest_cube_lache_mesure_dans", s.id));
        long t0 = System.nanoTime();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            boolean ok = s.hasInfo && s.py < startY + 1.5;
            int ground = (int) Math.floor(s.py - 1.5);
            boolean rest = s.state == 1 || Math.abs(s.ly) < 0.05;
            p.sendMessage((ok && rest ? ChatColor.GREEN : ChatColor.RED) + Lang.f("engine.selftest.selftest_cube_centre_vitesse_spectateur", s.py, ok ? Lang.raw("engine.selftest.tombe") : Lang.raw("engine.selftest.pas_tombe"), s.ly, s.stateName(), s.viewers.size()));
            SimWorld sw = s.world;
            p.sendMessage(Lang.f("engine.selftest.selftest_pas_natif_moyen_sections", sw.steps == 0 ? 0 : sw.stepUsTotal / 1000.0 / sw.steps, sw.sections, e.mainTicks == 0 ? 0 : e.mainNanosTotal / 1e6 / e.mainTicks, (System.nanoTime() - t0) / 1_000_000));
            e.remove(s);
            p.sendMessage(Lang.t("engine.selftest.selftest_termine_sol_estime", ground));
        }, 100L);
    }
}
