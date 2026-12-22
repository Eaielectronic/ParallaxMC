package com.parallaxmc.engine.ui;

import com.parallaxmc.engine.player.Cushion;
import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Prof;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.Behavior;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.SimWorld;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

final class Tuning {
    final Commands commands;

    Tuning(Commands commands) {
        this.commands = commands;
    }

    void stats(CommandSender sender) {
        Engine e = commands.e();
        double main = e.mainTicks == 0 ? 0 : e.mainNanosTotal / 1e6 / e.mainTicks;
        sender.sendMessage(Lang.f("engine.commands.rustengine_thread_principal_moy_max", main, e.mainNanosMax / 1e6, e.lastPackets, e.packetsTotal));
        if (e.mainTicks > 0) {
            double t = e.mainTicks * 1e6;
            sender.sendMessage(Lang.f("engine.commands.par_tick_attente_natif_comportements", e.phaseTotal[0] / t, e.phaseTotal[1] / t, e.phaseTotal[2] / t, e.phaseTotal[3] / t, e.phaseTotal[4] / t, (double) e.packetsTotal / e.mainTicks));
        }
        for (String line : Prof.report(e.mainTicks, 14)) {
            sender.sendMessage("§8  " + line);
        }
        Prof.reset();
        for (SimWorld sw : e.worlds.values()) {
            double avg = sw.steps == 0 ? 0 : sw.stepUsTotal / 1000.0 / sw.steps;
            sender.sendMessage(Lang.f("engine.commands.corps_actifs_endormis_geles_sections", sw.world.getName(), sw.bodies.size(), sw.active, sw.sleeping, sw.frozen, sw.sections, avg, sw.stepUs / 1000.0, sw.stepUsMax / 1000.0, sw.failed ? Lang.raw("engine.commands.arrete") + sw.error : ""));
            List<Map.Entry<String, Double>> np = new ArrayList<>(sw.nativeProf.entrySet());
            np.sort((x, y) -> Double.compare(y.getValue(), x.getValue()));
            StringBuilder sb = new StringBuilder("§8  native:");
            for (int k = 0; k < Math.min(12, np.size()); k++) {
                sb.append(String.format(" %s %.0f µs", np.get(k).getKey(), np.get(k).getValue()));
            }
            sender.sendMessage(sb.toString());
        }
        sender.sendMessage(Lang.f("engine.commands.nettoyeur_passage_entite_retiree_memoire", e.gcRuns, e.retired.size(), e.gcGhostSlots));
        Runtime rt = Runtime.getRuntime();
        sender.sendMessage(Lang.f("engine.commands.tas_java_tps_mspt", (rt.totalMemory() - rt.freeMemory()) >> 20, rt.maxMemory() >> 20, Bukkit.getTPS()[0], Bukkit.getAverageTickTime()));
        e.mainNanosMax = 0;
        e.mainNanosTotal = 0;
        e.mainTicks = 0;
        e.packetsTotal = 0;
        Arrays.fill(e.phaseTotal, 0);
        for (SimWorld sw : e.worlds.values()) {
            sw.stepUsTotal = 0;
            sw.steps = 0;
        }
        for (SimWorld sw : e.worlds.values()) sw.stepUsMax = 0;
    }

    void tune(CommandSender sender, String[] args) {
        Engine e = commands.e();
        if (args.length < 3) {
            sender.sendMessage(Lang.f("engine.commands.reglages_carry_interp_lead_rotateview", e.carryMode, e.interp, e.rotateView, e.slots, e.slotRadius, e.viewDistance, e.gravity, e.substeps, e.solver, e.buoyancy, e.weight, e.playerMass, e.drag, e.fastRadius, e.simRadius, e.punch, e.thrust));
            sender.sendMessage(Lang.t("engine.commands.tune_cle_valeur_carry_velocity"));
            return;
        }
        String k = args[1].toLowerCase(Locale.ROOT);
        String v = args[2];
        switch (k) {
            case "carry" -> e.carryMode = v.equalsIgnoreCase("off") ? "off" : "velocity";
            case "aboard" -> Cushion.aboard = Math.max(0, Math.min(10, commands.parseInt(v, Cushion.aboard)));
            case "interp" -> e.interp = Math.max(0, Math.min(10, commands.parseInt(v, e.interp)));
            case "rotateview" -> e.rotateView = Boolean.parseBoolean(v);
            case "slots" -> e.slots = Math.max(0, Math.min(255, commands.parseInt(v, e.slots)));
            case "slotradius" -> e.slotRadius = (float) commands.parseDouble(v, e.slotRadius);
            case "view" -> e.viewDistance = commands.parseDouble(v, e.viewDistance);
            case "lod" -> e.lodRender = Boolean.parseBoolean(v);
            case "lodmin" -> e.lodMin = Math.max(0, commands.parseInt(v, e.lodMin));
            case "lodnear" -> e.lodNear = commands.parseDouble(v, e.lodNear);
            case "lodmid" -> e.lodMid = commands.parseDouble(v, e.lodMid);
            case "lodfar" -> e.lodFar = commands.parseDouble(v, e.lodFar);
            case "lodbehind" -> e.lodBehind = Boolean.parseBoolean(v);
            case "lodmax" -> e.lodMaxTicks = Math.max(1, Math.min(64, commands.parseInt(v, e.lodMaxTicks)));
            case "lodsag" -> e.lodSag = (float) commands.parseDouble(v, e.lodSag);
            case "stagger" -> e.stagger = Boolean.parseBoolean(v);
            case "batcherror" -> e.batchError = (float) commands.parseDouble(v, e.batchError);
            case "gravity" -> e.gravity = (float) commands.parseDouble(v, e.gravity);
            case "substeps" -> e.substeps = Math.max(1, Math.min(8, commands.parseInt(v, e.substeps)));
            case "solver" -> e.solver = Math.max(1, Math.min(16, commands.parseInt(v, e.solver)));
            case "buoyancy" -> e.buoyancy = Boolean.parseBoolean(v);
            case "weight" -> e.weight = Boolean.parseBoolean(v);
            case "playermass" -> e.playerMass = (float) commands.parseDouble(v, e.playerMass);
            case "drag" -> e.drag = (float) commands.parseDouble(v, e.drag);
            case "fast" -> e.fastRadius = (float) commands.parseDouble(v, e.fastRadius);
            case "sim" -> e.simRadius = (float) commands.parseDouble(v, e.simRadius);
            case "punch" -> e.punch = (float) commands.parseDouble(v, e.punch);
            case "thrust" -> e.thrust = (float) commands.parseDouble(v, e.thrust);
            case "solidify" -> e.solidify = Boolean.parseBoolean(v);
            default -> {
                sender.sendMessage(Lang.t("engine.commands.cle_inconnue"));
                return;
            }
        }
        e.configChanged();
        sender.sendMessage(ChatColor.GREEN + k + " = " + v);
    }

    static int axis(String a) {
        return switch (a.toLowerCase(Locale.ROOT)) {
            case "x" -> 0;
            case "y" -> 1;
            case "z" -> 2;
            default -> -1;
        };
    }

    Structure rotated(CommandSender sender, Player p, String[] args, int idx) {
        if (p == null) {
            Structure s = args.length > idx ? commands.byId(commands.parseInt(args[idx], -1)) : null;
            if (s == null) sender.sendMessage(Lang.t("engine.commands.donne_numero_structure"));
            return s;
        }
        if (args.length > idx) return commands.target(p, args, idx);
        int carrier = commands.e().vertex.carrier(p);
        Structure s = carrier >= 0 ? commands.byId(carrier) : null;
        return s != null ? s : commands.target(p, args, idx);
    }

    boolean rotation(CommandSender p, Player pl, String[] args) {
        String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        String help = Lang.raw("engine.commands.rotation_degres_rotation_continu_rotation");
        switch (sub) {
            case "stop", "arret", "arrêt" -> {
                Structure s = rotated(p, pl, args, 2);
                if (s == null) return true;
                if (s.behavior instanceof Behavior.Turn) s.behavior = null;
                s.world.cmd().body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
                p.sendMessage(Lang.t("engine.commands.tourne_plus", s.id));
            }
            case "remise", "reset", "plat" -> {
                Structure s = rotated(p, pl, args, 2);
                if (s == null) return true;
                if (s.behavior instanceof Behavior.Turn) s.behavior = null;
                s.world.cmd().body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
                s.world.cmd().body(Cmd.BODY_TELEPORT, s.id).f64(s.px - s.comX).f64(s.py - s.comY).f64(s.pz - s.comZ).f32(0).f32(0).f32(0).f32(1);
                p.sendMessage(Lang.t("engine.commands.remise_plat", s.id));
            }
            case "continu", "continue", "boucle", "loop" -> {
                int a = args.length > 2 ? axis(args[2]) : -1;
                if (a < 0) {
                    p.sendMessage(help);
                    return true;
                }
                double deg = args.length > 3 ? commands.parseDouble(args[3], 20) : 20;
                Structure s = rotated(p, pl, args, 4);
                if (s == null) return true;
                s.kind = Structure.KINEMATIC;
                s.world.cmd().body(Cmd.BODY_KIND, s.id).u8(Structure.KINEMATIC);
                s.behavior = new Behavior.Turn(a, Math.toRadians(deg), Double.NaN, (pl == null ? null : pl.getUniqueId()));
                p.sendMessage(Lang.t("engine.commands.tourne_continu_autour_rotation_stop", s.id, args[2].toUpperCase(Locale.ROOT), deg));
            }
            default -> {
                int a = axis(sub);
                if (a < 0 || args.length < 3) {
                    p.sendMessage(help);
                    return true;
                }
                double deg = commands.parseDouble(args[2], 90);
                double speed = Math.abs(args.length > 3 ? commands.parseDouble(args[3], 30) : 30);
                if (speed < 0.1) speed = 30;
                Structure s = rotated(p, pl, args, 4);
                if (s == null) return true;
                s.kind = Structure.KINEMATIC;
                s.world.cmd().body(Cmd.BODY_KIND, s.id).u8(Structure.KINEMATIC);
                s.behavior = new Behavior.Turn(a, Math.toRadians(Math.copySign(speed, deg)), Math.toRadians(Math.abs(deg)), (pl == null ? null : pl.getUniqueId()));
                p.sendMessage(Lang.t("engine.commands.tourne_autour", s.id, deg, sub.toUpperCase(Locale.ROOT), speed));
            }
        }
        return true;
    }

}
