package com.parallaxmc.create;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.render.Editor;
import com.parallaxmc.render.Goggles;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class KineticLayer implements Goggles.Layer {
    private final Kinetics k;
    private final Goggles g;

    public KineticLayer(Kinetics k, Goggles g) {
        this.k = k;
        this.g = g;
    }

    @Override
    public String describe(Player p, Block target) {
        return target != null && k.at(target) != null ? k.describe(target) : null;
    }

    @Override
    public void shapes(Player p, Block target, List<Goggles.Shape> out) {
        kinetic(p, target == null ? null : k.at(target), out);
    }

    private void kinetic(Player p, Kinetics.Node aimed, List<Goggles.Shape> out) {
        Location l = p.getLocation();
        List<Kinetics.Node> near = k.near(p.getWorld(), l.getX(), l.getY(), l.getZ(), 16);
        int shown = 0;
        for (Kinetics.Node n : near) {
            boolean same = aimed != null && n.net == aimed.net && aimed.part.kind != 0 && n.part.kind != 0;
            if (!same && n.state == 0 && n != aimed) {
                continue;
            }
            if (shown++ >= Goggles.MAX_KNODES) {
                break;
            }
            int glow = n.state == 2 ? 0xB040FF : n.state == 1 ? Editor.RED : n == aimed ? Editor.YELLOW : Editor.CYAN;
            float e = n == aimed ? 1.04f : 1.01f;
            out.add(new Goggles.Shape(false, n.x, n.y, n.z, g.glass, glow, new Vector3f((1 - e) / 2), new Quaternionf(), new Vector3f(e), null));
            if (n.speed != 0 && n.part.kind != 0 && same) {
                Vector3f ax = axis(n.axis).mul(Math.signum(n.speed));
                float len = 0.35f + Math.min(0.5f, Math.abs(n.speed) / 256f * 0.5f);
                g.arrow(out, n.x + 0.5 + ax.x * 0.6, n.y + 0.5 + ax.y * 0.6, n.z + 0.5 + ax.z * 0.6, ax, len, 0.06f, n.speed > 0 ? g.green : g.cyan, n.speed > 0 ? Editor.GREEN : Editor.CYAN);
            }
        }
        if (aimed != null) {
            out.add(new Goggles.Shape(true, aimed.x + 0.5, aimed.y + 1.35, aimed.z + 0.5, null, 0, new Vector3f(), null, null, panel(aimed)));
        }
    }

    private static Vector3f axis(int a) {
        return switch (a) {
            case 0 -> new Vector3f(1, 0, 0);
            case 1 -> new Vector3f(0, 1, 0);
            default -> new Vector3f(0, 0, 1);
        };
    }

    private String panel(Kinetics.Node n) {
        StringBuilder sb = new StringBuilder();
        sb.append("§6§l⚙ ").append(n.part.label).append('\n');
        if (n.part.kind == 0) {
            sb.append(Lang.raw("create.kineticlayer.chaudiere_chauffe_moteur_vapeur_pose"));
            return sb.toString();
        }
        float rpm = Math.abs(n.speed);
        String pace = rpm == 0 ? Lang.raw("create.kineticlayer.arret") : rpm < 30 ? "§alent" : rpm < 100 ? "§emoyen" : "§crapide";
        sb.append(String.format("§7Vitesse §b%.0f tr/min §7(%s§7)", rpm, pace));
        if (n.speed != 0) {
            sb.append(n.speed > 0 ? " §a↻" : " §3↺");
        }
        sb.append('\n');
        float[] net = k.net(n.net);
        if (n.source != 0 || n.cap > 0) {
            sb.append(String.format(Lang.raw("create.kineticlayer.capacite_fournie"), n.cap));
        }
        if (n.impact > 0) {
            sb.append(String.format("§7Impact §e%.1f SU §7× %.0f = §e%.0f SU\n", n.impact, rpm, n.impact * rpm));
        }
        if (net != null) {
            float stress = net[0], cap = net[1];
            float r = cap <= 0 ? (stress > 0 ? 1.5f : 0f) : stress / cap;
            int filled = (int) Math.min(12, Math.round(r * 12));
            String col = r > 1 ? "§c" : r > 0.75f ? "§6" : "§a";
            sb.append("§7Contrainte ").append(col).append("▌".repeat(filled)).append("§8").append("▌".repeat(12 - filled));
            sb.append(String.format(Lang.raw("create.kineticlayer.piece"), stress, cap, (int) net[3]));
        }
        if (n.state == 1) {
            sb.append(Lang.raw("create.kineticlayer.surcharge_ajoutez_une_source_ralentissez"));
        } else if (n.state == 2) {
            sb.append(Lang.raw("create.kineticlayer.bloque_engrenages_conflit"));
        }
        return sb.toString();
    }

}
