package com.parallaxmc.vertex;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Registry;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.ui.Commands;
import com.parallaxmc.vertex.deck.Deck;
import com.parallaxmc.vertex.nms.NoPush;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

public final class VertexCommands {
    private final Engine e;
    private final VertexModule mod;
    private final Commands c;
    private final Plugin plugin;

    public VertexCommands(Engine e, VertexModule m, Commands c, Plugin plugin) {
        this.e = e;
        this.mod = m;
        this.c = c;
        this.plugin = plugin;
    }

    public void register(Registry r) {
        r.command(this::pilot, null, "pilot");
        r.completed(this::pont, a -> a.length == 2 ? List.of("off", "auto", "automid", "move", "always", "default", "global", "info") : a.length == 3 && a[1].equalsIgnoreCase("global") ? List.of("off", "auto", "automid", "move", "always") : List.of(), null, "deck", "pont");
        r.command(this::seat, null, "seat", "sit");
        r.command(this::trace, "engine.commands.trace_all_off_journal_par", "trace");
        r.command(this::garde, null, "guard", "garde");
        r.command(this::ancre, null, "hold", "ancre");
        r.command(this::dormir, null, "sleep", "dormir");
        r.command(this::pente, null, "steep", "pente");
        r.command(this::glisse, null, "slide", "glisse");
        r.command(this::robot, null, "robot");
        r.command(this::nopush, null, "nopush");
    }

    private boolean pilot(CommandSender sender, Player p, String sub, String[] args) {
        if (p == null) return c.needPlayer(sender);
        Rider v = mod.rider(p);
        if (mod.seats.seated(p.getUniqueId())) {
            Seats.Seat seat = mod.seats.of(p);
            Structure on = seat == null ? null : seat.s;
            if (seat != null && !seat.pilot && !seat.walker && on.kind == Structure.DYNAMIC && mod.seats.pilotOf(on) == null) {
                mod.seats.stand(p, false);
                if (mod.seats.sit(p, on, true)) {
                    sender.sendMessage(Lang.t("vertex.vertexcommands.pilotes_assis", on.id, Commands.controls(on)));
                    return true;
                }
            }
            mod.seats.stand(p, true);
            sender.sendMessage(Lang.t("vertex.vertexcommands.pilotage_arrete"));
            return true;
        }
        Integer piloted = e.pilots.get(p.getUniqueId());
        if (piloted != null) {
            Structure s = c.byId(piloted);
            if (s != null) s.world.cmd().body(Cmd.BODY_FORCE, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
            e.pilots.remove(p.getUniqueId());
            sender.sendMessage(Lang.t("vertex.vertexcommands.pilotage_arrete"));
            return true;
        }
        Structure s = v.carrier >= 0 ? c.byId(v.carrier) : null;
        if (s == null) {
            for (Structure n : c.near(p, 16)) {
                if (n.kind == Structure.DYNAMIC && n.seatCount() > 0 && mod.seats.pilotOf(n) == null) {
                    s = n;
                    break;
                }
            }
        }
        if (s == null) s = c.nearest(p, 16);
        if (s == null) return c.noTarget(sender);
        if (s.kind != Structure.DYNAMIC) {
            sender.sendMessage(Lang.t("vertex.vertexcommands.seule_une_structure_dynamique_pilote"));
            return true;
        }
        if (!mod.seats.sit(p, s, true)) {
            sender.sendMessage(Lang.t("vertex.vertexcommands.monte_sur_engin_abord_pose"));
            return true;
        }
        sender.sendMessage(Lang.t("vertex.vertexcommands.pilotes_assis", s.id, Commands.controls(s)));
        return true;
    }

    private boolean pont(CommandSender sender, Player p, String sub, String[] args) {
        if (p == null) return c.needPlayer(sender);
        Deck deck = mod.deck;
        if (args.length >= 2) {
            boolean global = args[1].equalsIgnoreCase("global") || args[1].equalsIgnoreCase("serveur");
            String word = global ? (args.length >= 3 ? args[2] : "") : args[1];
            if (word.equalsIgnoreCase("perso") || word.equalsIgnoreCase("default") || word.equalsIgnoreCase("defaut") || word.equalsIgnoreCase("défaut")) {
                deck.setPersonal(p, null);
                sender.sendMessage(Lang.t("vertex.vertexcommands.mode_pont_reglage_serveur", deck.mode.label()));
                return true;
            }
            Deck.Mode m = Deck.Mode.parse(word, null);
            if (m == null) {
                if (!word.equalsIgnoreCase("info")) {
                    sender.sendMessage(Lang.t("vertex.vertexcommands.pont_non_besoin_toujours_defaut"));
                } else {
                    sender.sendMessage(Lang.t("vertex.vertexcommands.serveur_toi_embarquements_sorties", deck.mode.label(), deck.modeOf(p).label(), deck.boarded, deck.left, (mod.seats.walking(p.getUniqueId()) ? Lang.t("vertex.vertexcommands.mode_pont") : "")));
                }
                return true;
            }
            if (global) {
                if (!sender.hasPermission("parallaxmc.admin")) {
                    sender.sendMessage(Lang.t("vertex.vertexcommands.reserve_aux_administrateurs"));
                    return true;
                }
                deck.mode = m;
                e.plugin.getConfig().set("players.deck", m.label());
                e.plugin.saveConfig();
                sender.sendMessage(Lang.t("vertex.vertexcommands.mode_pont_serveur", m.label()));
            } else {
                deck.setPersonal(p, m);
                sender.sendMessage(Lang.t("vertex.vertexcommands.ton_mode_pont", m.label(), (m == Deck.Mode.AUTO ? Lang.t("vertex.vertexcommands.passager_seulement_quand_structure_penche") : m == Deck.Mode.AUTOMID ? Lang.t("vertex.vertexcommands.passager_des_que_structure_bouge") : m == Deck.Mode.MOVE ? Lang.t("vertex.vertexcommands.passager_au_moindre_mouvement") : m == Deck.Mode.ALWAYS ? Lang.t("vertex.vertexcommands.passager_sur_toute_structure_mouvement") : Lang.t("vertex.vertexcommands.boites_collision_seules"))));
            }
            return true;
        }
        if (mod.seats.walking(p.getUniqueId())) {
            deck.leave(p, mod.seats.of(p));
            sender.sendMessage(Lang.t("vertex.vertexcommands.mode_pont_desactive"));
            return true;
        }
        if (mod.seats.seated(p.getUniqueId())) {
            mod.seats.stand(p, true);
            return true;
        }
        Structure s = mod.rider(p).carrier >= 0 ? c.byId(mod.rider(p).carrier) : c.nearest(p, 4);
        if (s == null || !mod.seats.embark(p, s)) {
            sender.sendMessage(Lang.t("vertex.vertexcommands.tiens_toi_sur_pont_une"));
        }
        return true;
    }

    private boolean seat(CommandSender sender, Player p, String sub, String[] args) {
        if (p == null) return c.needPlayer(sender);
        if (mod.seats.seated(p.getUniqueId())) {
            mod.seats.stand(p, true);
            return true;
        }
        if (mod.rider(p).carrier < 0) {
            List<Structure> near = c.near(p, 8);
            if (near.isEmpty()) return c.noTarget(sender);
            for (Structure n : near) {
                if (n.seatCount() > 0 && mod.seats.sit(p, n, false)) return true;
            }
        }
        Structure s = mod.rider(p).carrier >= 0 ? c.byId(mod.rider(p).carrier) : c.nearest(p, 8);
        if (s == null) return c.noTarget(sender);
        if (!mod.seats.sit(p, s, false)) sender.sendMessage(Lang.t("vertex.vertexcommands.aucun_siege_libre_escalier_pose"));
        else sender.sendMessage(Lang.t("vertex.vertexcommands.assis_shift_pour_lever"));
        return true;
    }

    private boolean trace(CommandSender sender, Player p, String sub, String[] args) {
        if (mod.trace == null) {
            mod.trace = new Trace(e.plugin.getDataFolder().toPath().resolve("traces"));
        }
        String mode = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "on";
        if (mode.equals("all")) {
            mod.trace.all = true;
            c.diagSwitch(true);
            sender.sendMessage(Lang.t("vertex.vertexcommands.trace_activee_pour_tous_les"));
        } else if (mode.equals("off")) {
            mod.trace.all = false;
            for (Player pl : Bukkit.getOnlinePlayers()) mod.trace.stop(pl.getUniqueId());
            c.diagSwitch(false);
            sender.sendMessage(Lang.t("vertex.vertexcommands.trace_arretee"));
        } else if (p != null) {
            c.diagSwitch(true);
            mod.trace.players.add(p.getUniqueId());
            sender.sendMessage(Lang.t("vertex.vertexcommands.trace_activee_pour_toi_une"));
        }
        return true;
    }

    private boolean garde(CommandSender sender, Player p, String sub, String[] args) {
        if (args.length >= 2) {
            e.guard = args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("oui");
        }
        sender.sendMessage(Lang.t("vertex.vertexcommands.garde_sur_structure_mouvement", (e.guard ? Lang.t("vertex.vertexcommands.activee_joueur_est_replace_traverse") : Lang.t("vertex.vertexcommands.desactivee"))));
        return true;
    }

    private boolean ancre(CommandSender sender, Player p, String sub, String[] args) {
        if (args.length >= 2) {
            e.hold = args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("oui");
        }
        sender.sendMessage(Lang.t("vertex.vertexcommands.ancrage_sur_structure_mouvement", (e.hold ? Lang.t("vertex.vertexcommands.active_joueur_immobile_est_ramene") : Lang.t("vertex.vertexcommands.desactive"))));
        return true;
    }

    private boolean dormir(CommandSender sender, Player p, String sub, String[] args) {
        if (p == null) return c.needPlayer(sender);
        Structure s = c.nearest(p, 8);
        int head = -1;
        double best = Double.MAX_VALUE;
        double[] c = new double[3];
        for (int i = 0; s != null && i < s.n; i++) {
            if (s.states[i].getBlock() instanceof AbstractBedBlock && s.states[i].getValue(AbstractBedBlock.PART) == BedPart.HEAD) {
                s.center(i, c);
                double d = p.getLocation().toVector().distanceSquared(new Vector(c[0], c[1], c[2]));
                if (d < best) {
                    best = d;
                    head = i;
                }
            }
        }
        if (head < 0) {
            sender.sendMessage(Lang.t("vertex.vertexcommands.aucun_lit_structure_proximite"));
            return true;
        }
        sender.sendMessage(e.vertex.sleepAboard(p, s, head) ? Lang.t("vertex.vertexcommands.couche_dans_lit", s.id) : Lang.t("vertex.vertexcommands.impossible_dormir"));
        return true;
    }

    private boolean pente(CommandSender sender, Player p, String sub, String[] args) {
        if (args.length >= 2) {
            e.steep = args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("oui");
        }
        sender.sendMessage(Lang.t("vertex.vertexcommands.pentes_raides", (e.steep ? Lang.t("vertex.vertexcommands.active_dela_joueur_glisse_peut") : Lang.t("vertex.vertexcommands.desactive"))));
        return true;
    }

    private boolean glisse(CommandSender sender, Player p, String sub, String[] args) {
        if (args.length >= 2) {
            e.slide = args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("oui");
        }
        sender.sendMessage(Lang.t("vertex.vertexcommands.glisse_sur_structure_mouvement", (e.slide ? Lang.t("vertex.vertexcommands.activee_friction_trainee_reduites_tant") : Lang.t("vertex.vertexcommands.desactivee"))));
        return true;
    }

    private boolean robot(CommandSender sender, Player p, String sub, String[] args) {
        Player t = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
        if (t == null) {
            sender.sendMessage(Lang.t("vertex.vertexcommands.robot_joueur_script_stop_prend"));
            return true;
        }
        String act = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "stop";
        switch (act) {
            case "take", "prend" -> {
                double v = args.length > 3 ? Commands.parseDouble(args[3], 2) : 2;
                boolean swing = args.length > 4 && (args[4].toLowerCase(Locale.ROOT).startsWith("va") || args[4].equalsIgnoreCase("swing"));
                Structure s = c.target(t, new String[0], 1);
                if (s == null) {
                    sender.sendMessage(Lang.t("vertex.vertexcommands.aucune_structure_pres", t.getName()));
                    return true;
                }
                e.remote.take(t, s, v, swing);
                sender.sendMessage(Lang.t("vertex.vertexcommands.telecommande_blocs", t.getName(), s.id, v, (swing ? Lang.t("vertex.vertexcommands.vient") : "")));
            }
            case "board" -> {
                Structure s = args.length > 6 ? c.byId(Commands.parseInt(args[3], -1)) : null;
                if (s == null || !s.hasInfo) {
                    return true;
                }
                double[] w = new double[3];
                s.worldOfLocalGrid((float) Commands.parseDouble(args[4], 0), (float) Commands.parseDouble(args[5], 0), (float) Commands.parseDouble(args[6], 0), w);
                Location to = new Location(s.world.world, w[0], w[1], w[2], t.getLocation().getYaw(), t.getLocation().getPitch());
                t.teleport(to);
                sender.sendMessage(String.format(Locale.ROOT, "board %d %.3f %.3f %.3f", s.id, w[0], w[1], w[2]));
            }
            case "release", "lache" -> sender.sendMessage(e.remote.release(t) ? Lang.t("vertex.vertexcommands.telecommande_lachee") : Lang.t("vertex.vertexcommands.aucune_structure_main"));
            case "trace" -> {
                if (mod.trace == null) {
                    mod.trace = new Trace(e.plugin.getDataFolder().toPath().resolve("traces"));
                }
                boolean on = args.length < 4 || !args[3].equalsIgnoreCase("off");
                c.diagSwitch(on);
                if (on) {
                    mod.trace.players.add(t.getUniqueId());
                } else {
                    mod.trace.stop(t.getUniqueId());
                }
                sender.sendMessage(Lang.t("vertex.vertexcommands.trace_pour", (on ? Lang.t("vertex.vertexcommands.activee") : Lang.t("vertex.vertexcommands.arretee")), t.getName()));
            }
            default -> {
                String script = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                if (!t.getListeningPluginChannels().contains("rustengine:pilot")) {
                    sender.sendMessage(Lang.t("vertex.vertexcommands.pas_mod_rustdiag_plus", t.getName()));
                    return true;
                }
                t.sendPluginMessage(plugin, "rustengine:pilot", script.getBytes(StandardCharsets.UTF_8));
                sender.sendMessage(Lang.t("vertex.vertexcommands.script_envoye", t.getName(), script));
            }
        }
        return true;
    }

    private boolean nopush(CommandSender sender, Player p, String sub, String[] args) {
        boolean on = args.length < 2 || !args[1].equalsIgnoreCase("off");
        mod.nopushOn = on;
        for (Player pl : Bukkit.getOnlinePlayers()) {
            if (on) NoPush.apply(pl);
            else NoPush.remove(pl);
        }
        sender.sendMessage(Lang.t("vertex.vertexcommands.poussee_des_boites_sur_les", (on ? Lang.t("vertex.vertexcommands.desactivee") : Lang.t("vertex.vertexcommands.retablie"))));
        return true;
    }
}
