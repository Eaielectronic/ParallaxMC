package com.parallaxmc.engine.ui;

import com.parallaxmc.api.event.AssembleRequestEvent;
import com.parallaxmc.api.event.StructureAssembledEvent;
import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Perms;
import com.parallaxmc.engine.Prof;
import com.parallaxmc.engine.Registry;
import com.parallaxmc.engine.RenderHooks;
import com.parallaxmc.engine.Store;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.api.Handle;
import com.parallaxmc.engine.machines.Assembly;
import com.parallaxmc.engine.machines.BlockRules;
import com.parallaxmc.engine.machines.Yard;
import com.parallaxmc.engine.model.Models;
import com.parallaxmc.engine.physics.Aero;
import com.parallaxmc.engine.physics.Behavior;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.Flex;
import com.parallaxmc.engine.physics.Joints;
import com.parallaxmc.engine.physics.Pick;
import com.parallaxmc.engine.physics.Shapes;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.physics.Wind;
import com.parallaxmc.engine.ui.Catalog;
import com.parallaxmc.engine.ui.MenuKit;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ProxiedCommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Commands implements TabExecutor {
    static final long REVEAL_TICKS = 8;
    static final int MAX_MANY = 1000;
    final Host plugin;

    public static Engine plugin_engine;

    public final Assembling assembling = new Assembling(this);

    final Showcase showcases = new Showcase(this);

    final Tuning tuning = new Tuning(this);

    public Commands(Host plugin) {
        this.plugin = plugin;
        plugin_engine = plugin.engine;
    }

    Engine e() {
        return plugin.engine;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        try (Lang.Scope scope = Lang.use(sender)) {
            return handle(sender, command, label, args);
        }
    }

    private boolean handle(CommandSender sender, Command command, String label, String[] args) {
        if (!Perms.command(sender, args.length == 0 ? null : args[0].toLowerCase(Locale.ROOT))) {
            sender.sendMessage(Lang.t("engine.commands.permission_refusee"));
            return true;
        }
        if (args.length == 0) {
            help(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        Player p = sender instanceof Player pl ? pl : sender instanceof ProxiedCommandSender px && px.getCallee() instanceof Player cp ? cp : null;
        Registry.Sub ext = e().registry.sub(sub);
        if (ext != null && !sub.equals("en")) {
            return ext.run(sender, p, sub, args);
        }
        if (sub.equals("en") && p == null && args.length >= 3) {
            Player as = Bukkit.getPlayerExact(args[1]);
            if (as == null) {
                sender.sendMessage(Lang.t("engine.commands.joueur_introuvable", args[1]));
                return true;
            }
            return onCommand(as, command, label, Arrays.copyOfRange(args, 2, args.length));
        }
        switch (sub) {
            case "spawn" -> {
                if (p == null) return needPlayer(sender);
                if (args.length < 2) {
                    sender.sendMessage(Lang.t("engine.commands.spawn_taille", String.join("|", Shapes.NAMES)));
                    return true;
                }
                if (args[1].equalsIgnoreCase("block") || args[1].equalsIgnoreCase("bloc")) {
                    Material mat = args.length > 2 ? Material.matchMaterial(args[2]) : null;
                    if (mat == null || !mat.isBlock() || mat.isAir()) {
                        sender.sendMessage(Lang.t("engine.commands.spawn_bloc_usage"));
                        return true;
                    }
                    int count = Math.max(1, Math.min(MAX_MANY, args.length > 3 ? parseInt(args[3], 1) : 1));
                    Structure s = showcases.many(p, mat, count);
                    sender.sendMessage(Lang.t("engine.commands.objets_crees", count, mat.getKey().getKey(), s.id));
                    return true;
                }
                int size = args.length > 2 ? parseInt(args[2], 0) : 0;
                String kindName = args[1].toLowerCase(Locale.ROOT);
                if (showcases.SHOWCASE.contains(kindName)) {
                    Structure s = showcases.showcase(p, kindName, size);
                    sender.sendMessage(Lang.t("engine.commands.assemblage_cree", kindName, s.id, switch (kindName) {
                        case "car", "truck", "kart", "bus", "tank", "monster" -> Lang.raw("engine.commands.clic_droit_dessus_pour_asseoir");
                        case "windmill" -> Lang.raw("engine.commands.rotor_tourne_sur_une_charniere");
                        case "pendulum" -> Lang.raw("engine.commands.boule_demolition_sur_une_corde");
                        case "ferris" -> Lang.raw("engine.commands.grande_roue_motorisee_nacelles_suspendues");
                        case "chainbridge" -> Lang.raw("engine.commands.pont_planches_articulees_marche_dessus");
                        case "seesaw" -> Lang.raw("engine.commands.bascule_sur_charniere_saute_aux");
                        case "bowling" -> Lang.raw("engine.commands.frappe_boule_shift_clic_gauche");
                        case "jenga" -> Lang.raw("engine.commands.tour_blocs_independants_retire_clic");
                        case "stress", "rain" -> Lang.raw("engine.commands.test_charge_regarde_stats");
                        default -> Lang.raw("engine.commands.porte_sur_charniere_pousse");
                    }));
                    return true;
                }
                Shapes.Built b = Shapes.build(kindName, size);
                if (b == null) {
                    sender.sendMessage(Lang.t("engine.commands.forme_inconnue"));
                    return true;
                }
                Structure s = assembling.spawnBuilt(p, b, args[1].toLowerCase(Locale.ROOT));
                sender.sendMessage(Lang.t("engine.commands.structure_creee", s.id, b.name, (Shapes.split(b).size() > 1 ? Lang.t("engine.commands.pieces", Shapes.split(b).size()) : Lang.t("engine.commands.blocs", s.n))));
                if (s.vehicle != null) {
                    sender.sendMessage(Lang.t("engine.commands.engin_helice_gouvernail_aile_siege", s.vehicle.props.length, s.vehicle.rudders.length, s.vehicle.wings.length, s.seatCount(), controls(s)));
                }
            }
            case "wand" -> {
                if (p == null) return needPlayer(sender);
                p.getInventory().addItem(Tools.wand());
                sender.sendMessage(Lang.t("engine.commands.shift_clic_droit_sur_construction"));
            }
            case "staff", "baton", "bâton" -> {
                if (p == null) return needPlayer(sender);
                if (!Perms.tools(p)) return true;
                p.getInventory().addItem(Tools.staff());
                sender.sendMessage(Lang.t("engine.staff.given"));
            }
            case "assemble" -> {
                if (p == null) return needPlayer(sender);
                assembling.assemble(p, args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "dynamic");
            }
            case "disassemble" -> {
                if (p == null) return needPlayer(sender);
                Structure s = target(p, args, 1);
                if (s == null) return true;
                assembling.disassemble(p, s, args.length > 2 && args[2].equalsIgnoreCase("force"));
            }
            case "remove" -> {
                if (p == null && args.length < 2) return needPlayer(sender);
                Structure s = p != null ? target(p, args, 1) : byId(parseInt(args[1], -1));
                if (s == null) return true;
                e().remove(s);
                sender.sendMessage(Lang.t("engine.commands.structure_supprimee", s.id));
            }
            case "cleanup", "nettoyer" -> sender.sendMessage(Lang.t("engine.cleanup.done", e().cleanup.run()));
            case "clear" -> {
                int n = 0;
                for (SimWorld sw : e().worlds.values()) {
                    for (Structure s : new ArrayList<>(sw.bodies.values())) {
                        e().remove(s);
                        n++;
                    }
                }
                sender.sendMessage(Lang.t("engine.commands.structure_supprimee_2", n));
            }
            case "list" -> {
                int n = 0;
                for (SimWorld sw : e().worlds.values()) {
                    for (Structure s : sw.bodies.values()) {
                        n++;
                        sender.sendMessage(Lang.f("engine.commands.blocs_rot", s.id, s.name, sw.world.getName(), s.n, s.mass, s.stateName(), s.rotFrames, s.px, s.py, s.pz, (s.behavior != null ? " §e" + s.behavior.describe() : "") + (s.solid ? Lang.raw("engine.commands.solid_tag") : "")));
                    }
                }
                if (n == 0) sender.sendMessage(Lang.t("engine.commands.aucune_structure"));
            }
            case "push" -> {
                if (p == null) return needPlayer(sender);
                Structure s = nearest(p, 32);
                if (s == null) return noTarget(sender);
                float f = args.length > 1 ? (float) parseDouble(args[1], 6) : 6f;
                Vector d = p.getLocation().getDirection().normalize().multiply(f * s.mass);
                s.world.cmd().body(Cmd.BODY_IMPULSE, s.id).f32((float) d.getX()).f32((float) d.getY()).f32((float) d.getZ()).f64(s.px).f64(s.py).f64(s.pz);
                sender.sendMessage(Lang.t("engine.commands.poussee_sur", s.id));
            }
            case "remote", "rc", "telecommande", "télécommande" -> {
                if (p == null) return needPlayer(sender);
                String rsub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
                switch (rsub) {
                    case "stop", "release", "lacher", "lâcher" -> sender.sendMessage(e().remote.release(p) ? Lang.t("engine.commands.telecommande_lachee_structure_reprend_son") : Lang.t("engine.commands.aucune_structure_main"));
                    case "speed", "vitesse" -> {
                        double v = args.length > 2 ? parseDouble(args[2], 2) : 2;
                        e().remote.speed(p, v);
                        sender.sendMessage(Lang.t("engine.commands.vitesse_telecommande_blocs", v));
                    }
                    default -> {
                        boolean swing = rsub.equals("swing") || rsub.equals("va-et-vient") || rsub.equals("vaetvient") || rsub.equals("auto");
                        int at = swing ? 2 : 1;
                        double v = args.length > at ? parseDouble(args[at], 2) : 2;
                        Structure s = target(p, new String[0], 1);
                        if (s == null) return true;
                        e().remote.take(p, s, v, swing);
                        if (swing) {
                            sender.sendMessage(Lang.t("engine.commands.fait_des_allers_retours_devant", s.id, v));
                        } else {
                            sender.sendMessage(Lang.t("engine.commands.telecommandes_blocs_avec_mod_fleches", s.id, v));
                        }
                    }
                }
                return true;
            }
            case "link" -> {
                if (p == null) return needPlayer(sender);
                if (args.length > 1 && args[1].equalsIgnoreCase("list")) {
                    for (Joints.Joint j : e().joints.all.values()) {
                        sender.sendMessage(Lang.f("engine.commands.liaison_moteur_couple", j.id, Joints.NAMES[j.kind], j.a.id, j.b == null ? Lang.raw("engine.commands.link_world") : "#" + j.b.id, j.motor, j.force, j.drive ? Lang.raw("engine.commands.link_driven") : ""));
                    }
                    if (e().joints.all.isEmpty()) sender.sendMessage(Lang.t("engine.commands.aucune_liaison"));
                    return true;
                }
                if (args.length < 2 || Joints.kind(args[1].toLowerCase(Locale.ROOT)) < 0) {
                    sender.sendMessage(Lang.t("engine.commands.link_soudure_charniere_rotule_corde"));
                    sender.sendMessage(Lang.t("engine.commands.soudure_colle_deux_pieces_charniere"));
                    return true;
                }
                int kind = Joints.kind(args[1].toLowerCase(Locale.ROOT));
                boolean drive = args.length > 2 && (args[2].equalsIgnoreCase("moteur") || args[2].equalsIgnoreCase("motor") || args[2].equalsIgnoreCase("drive"));
                float motor = args.length > 2 && !drive ? (float) parseDouble(args[2], 0) : 0f;
                e().joints.arm(p, kind, motor, drive);
                if (!p.getInventory().containsAtLeast(Joints.tool(), 1)) p.getInventory().addItem(Joints.tool());
                sender.sendMessage(Lang.t("engine.commands.prends_laisse_clic_droit_sur", Lang.raw("engine.tool.link"), (kind == Joints.HINGE ? Lang.t("engine.commands.axe_suit_face_visee") : "")));
            }
            case "unlink" -> {
                if (p == null) return needPlayer(sender);
                Structure s = target(p, args, 1);
                if (s == null) return true;
                sender.sendMessage(Lang.t("engine.commands.liaison_retiree", e().joints.removeOf(s), s.id));
            }
            case "model" -> {
                if (p == null) return needPlayer(sender);
                showcases.model(p, args);
            }
            case "menu", "gui", "catalogue" -> {
                if (p == null) return needPlayer(sender);
                plugin.catalog.home(p);
            }
            case "rotation", "rotate", "rot" -> {
                return tuning.rotation(sender, p, args);
            }
            case "anim" -> {
                if (p == null) return needPlayer(sender);
                if (args.length < 3) {
                    sender.sendMessage(Lang.t("engine.commands.anim_tourner_rad_anim_incliner"));
                    return true;
                }
                Structure s = target(p, args, 2);
                if (s == null) return true;
                switch (args[1].toLowerCase(Locale.ROOT)) {
                    case "tourner", "spin" -> {
                        s.behavior = new Behavior.Spin((float) parseDouble(args.length > 3 ? args[3] : "0.5", 0.5));
                        s.world.cmd().body(Cmd.BODY_KIND, s.id).u8(Structure.KINEMATIC);
                    }
                    case "houle", "swell" -> {
                        s.behavior = new Behavior.Swell(parseDouble(args.length > 3 ? args[3] : "8", 8), parseDouble(args.length > 4 ? args[4] : "1", 1), parseDouble(args.length > 5 ? args[5] : "0.15", 0.15));
                        s.world.cmd().body(Cmd.BODY_KIND, s.id).u8(Structure.KINEMATIC);
                    }
                    case "orienter", "orient" -> {
                        double[] o = new double[3];
                        Structure.localToWorld(-s.comX, -s.comY, -s.comZ, s.px, s.py, s.pz, s.qx, s.qy, s.qz, s.qw, o);
                        Quaternionf q = new Quaternionf().rotateY((float) Math.toRadians(parseDouble(args.length > 3 ? args[3] : "0", 0))).rotateX((float) Math.toRadians(parseDouble(args.length > 4 ? args[4] : "0", 0))).rotateZ((float) Math.toRadians(parseDouble(args.length > 5 ? args[5] : "0", 0)));
                        s.behavior = null;
                        s.world.cmd().body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
                        s.world.cmd().body(Cmd.BODY_TELEPORT, s.id).f64(o[0]).f64(o[1]).f64(o[2]).f32(q.x).f32(q.y).f32(q.z).f32(q.w);
                    }
                    case "incliner", "tilt" -> {
                        double[] o = new double[3];
                        Structure.localToWorld(-s.comX, -s.comY, -s.comZ, s.px, s.py, s.pz, s.qx, s.qy, s.qz, s.qw, o);
                        Quaternionf q = new Quaternionf().rotateX((float) Math.toRadians(parseDouble(args.length > 3 ? args[3] : "90", 90)));
                        s.behavior = null;
                        s.world.cmd().body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
                        s.world.cmd().body(Cmd.BODY_TELEPORT, s.id).f64(o[0]).f64(o[1]).f64(o[2]).f32(q.x).f32(q.y).f32(q.z).f32(q.w);
                    }
                    default -> {
                        s.behavior = null;
                        s.world.cmd().body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
                    }
                }
                sender.sendMessage(ChatColor.GREEN + "#" + s.id + Lang.raw("menu.sep") + "§a" + args[1]);
                return true;
            }
            case "yard", "chantier" -> {
                if (e().yard == null) {
                    sender.sendMessage(Lang.t("engine.commands.chantier_indisponible"));
                    return true;
                }
                if (args.length > 1 && args[1].equalsIgnoreCase("debug")) {
                    Yard.debug = !Yard.debug;
                }
                sender.sendMessage(ChatColor.GOLD + e().yard.describe());
                for (Map.Entry<Integer, Structure> en : e().yard.owners().entrySet()) {
                    sender.sendMessage(Lang.t("engine.commands.parcelle_blocs", en.getKey(), en.getValue().id, en.getValue().name, en.getValue().n, (en.getValue().solid ? Lang.t("engine.commands.posee") : Lang.t("engine.commands.etat_sommeil_alignee", en.getValue().state, en.getValue().sleepTicks, en.getValue().aligned()))));
                }
                return true;
            }
            case "glue", "colle", "supercolle" -> {
                if (p == null) return needPlayer(sender);
                if (args.length > 6) {
                    plugin.glue.add(p.getWorld(), parseInt(args[1], 0), parseInt(args[2], 0), parseInt(args[3], 0), parseInt(args[4], 0), parseInt(args[5], 0), parseInt(args[6], 0));
                    sender.sendMessage(Lang.t("engine.commands.zone_collee"));
                    return true;
                }
                p.getInventory().addItem(plugin.glue.item());
                sender.sendMessage(Lang.t("engine.commands.super_colle_clic_gauche_puis"));
            }
            case "wind", "vent" -> {
                if (args.length > 1) {
                    try {
                        Wind.speed = Math.max(0f, Float.parseFloat(args[1]));
                        if (args.length > 2) Wind.direction = Float.parseFloat(args[2]);
                        if (args.length > 3) Wind.gust = Math.max(0f, Float.parseFloat(args[3]));
                        if (args.length > 4) Wind.thermal = Math.max(0f, Float.parseFloat(args[4]));
                    } catch (NumberFormatException ex) {
                        sender.sendMessage(Lang.t("engine.commands.vent_vitesse_direction_rafales_thermiques"));
                        return true;
                    }
                    e().windChanged();
                }
                sender.sendMessage(Lang.f("engine.commands.vent_vers_rafales_courants_chauds", Wind.speed, Wind.compass(Wind.direction), Wind.direction, Wind.gust * 100, Wind.thermal));
            }
            case "lang", "langue", "language" -> {
                if (p == null) return needPlayer(sender);
                List<String> choices = new ArrayList<>(List.of("auto"));
                choices.addAll(Lang.available());
                String v = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
                if (!choices.contains(v)) {
                    p.sendMessage(Lang.t("engine.commands.lang_usage", String.join("|", choices), Lang.preference(p), Lang.of(p)));
                } else {
                    Lang.setPreference(p, v);
                    Lang.set(p);
                    p.sendMessage(Lang.t("engine.commands.lang_set", Lang.of(p)));
                }
            }
            case "key", "touche" -> {
                if (p == null) return needPlayer(sender);
                String k = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
                if (k.equals("aucune")) k = "none";
                if (!List.of(Catalog.KEYS).contains(k)) {
                    p.sendMessage(Lang.t("engine.commands.touche_shift_aucune_actuelle", plugin.catalog.keyOf(p)));
                } else {
                    plugin.catalog.setKey(p, k);
                    p.sendMessage(Lang.t("engine.commands.touche_menu", k));
                }
            }
            case "guide", "aide" -> {
                if (p == null) return needPlayer(sender);
                MenuKit.guide(p);
            }
            case "parts", "pieces", "pièces" -> {
                sender.sendMessage(Lang.raw("engine.commands.pieces_fonctionnelles"));
                for (String id : List.of("propeller", "hidden_engine", "thruster", "rudder", "wing", "seat", "wheel")) {
                    sender.sendMessage("§e" + Lang.raw("menu.block." + id + ".name") + " §7: §f" + Lang.raw("menu.block." + id + ".lore").replace('\n', ' '));
                }
                sender.sendMessage(Lang.t("engine.commands.modeles_display_model_attach_nom", String.join(", ", Models.all.keySet())));
                sender.sendMessage(Lang.t("engine.commands.liaisons_soudure_charniere_moteur_vitesse"));
                sender.sendMessage(Lang.t("engine.commands.engins_prets_car_truck_kart"));
                sender.sendMessage(Lang.t("engine.commands.tout_menu"));
            }
            case "pos1", "pos2" -> {
                if (p == null) return needPlayer(sender);
                Location at = args.length >= 4
                    ? new Location(p.getWorld(), (int) Math.floor(parseDouble(args[1], 0)), (int) Math.floor(parseDouble(args[2], 0)), (int) Math.floor(parseDouble(args[3], 0)))
                    : p.getLocation().getBlock().getLocation();
                (sub.equals("pos1") ? plugin.pos1 : plugin.pos2).put(p.getUniqueId(), at);
                sender.sendMessage(ChatColor.AQUA + (sub.equals("pos1") ? Lang.t("engine.commands.coin") : Lang.t("engine.commands.coin_2")) + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ());
            }
            case "lourd", "heavy", "gravite" -> {
                if (p == null) return needPlayer(sender);
                Structure s = target(p, args, 2);
                if (s == null) return true;
                float g = s.gravityScale;
                float next = g < 2f ? 2f : g < 4f ? 4f : g < 8f ? 8f : 1f;
                if (args.length > 1) {
                    try {
                        next = Math.max(0f, Math.min(16f, Float.parseFloat(args[1])));
                    } catch (NumberFormatException ex) {
                        sender.sendMessage(Lang.t("engine.commands.lourd_usage"));
                        return true;
                    }
                }
                s.gravityScale = next;
                s.world.cmd().body(Cmd.BODY_GRAVITY, s.id).f32(next);
                sender.sendMessage(Lang.f("engine.commands.lourd", s.id, s.name, next));
                return true;
            }
            case "info" -> {
                if (p == null) return needPlayer(sender);
                Structure s = target(p, args, 1);
                if (s == null) return true;
                sender.sendMessage(Lang.f("engine.commands.blocs_visibles_rayon", s.id, s.name, s.n, s.visible.length, s.mass, s.radius, s.stateName()));
                int turned = 0, glued = 0, lit = 0, targets = 0;
                for (int i = 0; i < s.n; i++) {
                    if (s.o(i) != 0) turned++;
                    if (s.anchored(i)) glued++;
                    if (s.states[i].is(Blocks.TARGET) || s.states[i].is(Blocks.BARRIER)) targets++;
                    if (s.states[i].hasProperty(BlockStateProperties.LIT) && s.states[i].getValue(BlockStateProperties.LIT)) lit++;
                }
                if (turned + glued + lit + targets > 0) sender.sendMessage(Lang.f("engine.commands.orientes_colles_allumes_relais", turned, glued, lit, targets));
                sender.sendMessage(Lang.f("engine.commands.pos_vit_rot_spectateurs_lot", s.px, s.py, s.pz, s.lx, s.ly, s.lz, s.ax, s.ay, s.az, s.viewers.size(), s.batch, s.interp, s.wheelMode));
                if (s.aero != null) {
                    sender.sendMessage(Lang.f("engine.commands.aero_pression_portance_pour", s.aero.summary(), Aero.pressure(s.py), s.aero.lift() + s.aero.levitite * Aero.LEVI_UNITS, s.mass / 1000f));
                }
            }
            case "lab" -> {
                if (p == null) return needPlayer(sender);
                int size = args.length > 1 ? Math.max(12, Math.min(64, parseInt(args[1], 28))) : 28;
                showcases.lab(p, size);
            }
            case "flag" -> {
                if (p == null) return needPlayer(sender);
                flag(p, args.length > 1 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)) : "");
                sender.sendMessage(Lang.t("engine.commands.repere_note_dans_les_logs"));
            }
            case "stats" -> tuning.stats(sender);
            case "tune" -> tuning.tune(sender, args);
            case "selftest" -> {
                if (p == null) return needPlayer(sender);
                SelfTest.run(plugin, p);
            }
            case "save" -> {
                int n = Store.save(plugin);
                sender.sendMessage(Lang.t("engine.commands.structure_sauvegardee", n));
            }
            default -> help(sender);
        }
        return true;
    }

    public void diagSwitch(boolean on) {
        File f = new File(plugin.getDataFolder(), "diag.on");
        try {
            if (on) {
                f.getParentFile().mkdirs();
                f.createNewFile();
            } else {
                f.delete();
            }
        } catch (IOException ignored) {
        }
    }

    private void flag(Player p, String note) {
        SimWorld sw = e().worlds.get(p.getWorld());
        Location l = p.getLocation();
        String line = String.format(Locale.ROOT, "FLAG tick=%d ms=%d joueur=%s pos=(%.3f,%.3f,%.3f) sol=%b ping=%d vit=(%.3f,%.3f,%.3f) vehicule=%b note=%s", sw == null ? -1 : sw.tick, System.currentTimeMillis(), p.getName(), l.getX(), l.getY(), l.getZ(), p.isOnGround(), p.getPing(), p.getVelocity().getX(), p.getVelocity().getY(), p.getVelocity().getZ(), p.isInsideVehicle(), note);
        plugin.getLogger().info(line);
        try {
            Path dir = plugin.getDataFolder().toPath().resolve("traces");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("flags.log"), line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
        }
    }

    public static boolean isWand(ItemStack it) {
        return Tools.is(it, Tools.WAND);
    }

    public static String controls(Structure s) {
        boolean flyer = s.vehicle != null && (s.vehicle.wings.length > 0 || s.gravityScale == 0f) || s.aero != null && (s.aero.hasHotAir() || s.aero.levitite > 0);
        if (s.aero != null && s.aero.hasHotAir() && s.vehicle == null) {
            return Lang.raw("engine.commands.espace_shift_bruleur_plus_fort");
        }
        if (s.vehicle == null) {
            if (plugin_engine != null && plugin_engine.joints.hasDrive(s)) {
                return Lang.raw("engine.commands.avancer_reculer_tourner_shift_pour");
            }
            return Lang.raw("engine.commands.pousser_dans_direction_virer_espace");
        }
        return Lang.raw("engine.commands.drive_keys") + (flyer ? Lang.raw("engine.commands.espace_shift_monter_piquer_ctrl") : Lang.raw("engine.commands.shift_pour_descendre_siege"));
    }

    static void tell(Player p, String msg) {
        if (p != null) {
            p.sendMessage(msg);
        }
    }

    public Structure target(Player p, String[] args, int idx) {
        if (args.length > idx) {
            Structure s = byId(parseInt(args[idx], -1));
            if (s == null) p.sendMessage(Lang.t("engine.commands.aucune_structure_2", args[idx]));
            return s;
        }
        SimWorld sw = e().worlds.get(p.getWorld());
        if (sw != null) {
            Location eye = p.getEyeLocation();
            Vector d = eye.getDirection().normalize();
            Pick.Hit h = Pick.structures(sw, eye.getX(), eye.getY(), eye.getZ(), d.getX(), d.getY(), d.getZ(), 32);
            if (h != null) return h.s;
        }
        Structure s = nearest(p, 48);
        if (s == null) noTarget(p);
        return s;
    }

    public Structure byId(int id) {
        for (SimWorld sw : e().worlds.values()) {
            Structure s = sw.bodies.get(id);
            if (s != null) return s;
        }
        return null;
    }

    public Structure nearest(Player p, double max) {
        SimWorld sw = e().worlds.get(p.getWorld());
        if (sw == null) return null;
        Location l = p.getLocation();
        Structure best = null;
        double bd = max;
        for (Structure s : sw.bodies.values()) {
            if (!s.hasInfo) continue;
            double d = Math.sqrt(Math.pow(s.px - l.getX(), 2) + Math.pow(s.py - l.getY(), 2) + Math.pow(s.pz - l.getZ(), 2)) - s.radius;
            if (d < bd) {
                bd = d;
                best = s;
            }
        }
        return best;
    }

    public List<Structure> near(Player p, double max) {
        List<Structure> out = new ArrayList<>();
        SimWorld sw = e().worlds.get(p.getWorld());
        if (sw == null) return out;
        Location l = p.getLocation();
        Map<Structure, Double> dist = new HashMap<>();
        for (Structure s : sw.bodies.values()) {
            if (!s.hasInfo) continue;
            double d = Math.sqrt(Math.pow(s.px - l.getX(), 2) + Math.pow(s.py - l.getY(), 2) + Math.pow(s.pz - l.getZ(), 2)) - s.radius;
            if (d < max) {
                out.add(s);
                dist.put(s, d);
            }
        }
        out.sort(Comparator.comparingDouble(dist::get));
        return out;
    }

    public boolean needPlayer(CommandSender s) {
        s.sendMessage(Lang.t("engine.commands.commande_joueur_uniquement"));
        return true;
    }

    public boolean noTarget(CommandSender s) {
        s.sendMessage(Lang.t("engine.commands.aucune_structure_proche"));
        return true;
    }

    private void help(CommandSender s) {
        s.sendMessage(Lang.t("engine.commands.rustengine_moteur_physique_serveur_rapier"));
        s.sendMessage(Lang.t("engine.commands.menu_concepteur_pieces_selection_montage"));
        s.sendMessage(Lang.t("engine.commands.spawn_forme_taille", String.join(", ", Shapes.NAMES)));
        s.sendMessage(Lang.t("engine.commands.assemble_vise_construction_tous_les"));
        s.sendMessage(Lang.t("engine.commands.link_soudure_charniere_rotule_corde_2"));
        s.sendMessage(Lang.t("engine.commands.assemble_souple_pont_passerelle_pliable"));
        s.sendMessage(Lang.t("engine.commands.model_list_attach_make_spawn"));
        s.sendMessage(Lang.t("engine.commands.seat_asseoir_escaliers_sieges_clic"));
        s.sendMessage(Lang.t("engine.commands.disassemble_force_reposer_vrais_blocs"));
        s.sendMessage(Lang.t("engine.commands.push_force_pilot_info_list"));
        s.sendMessage(Lang.t("engine.help.glue"));
        s.sendMessage(Lang.t("engine.commands.lab_taille_bassin_eau_dalle"));
        for (String key : e().registry.help()) {
            s.sendMessage(Lang.text(key));
        }
        s.sendMessage(Lang.t("engine.commands.stats_tune_cle_valeur_selftest"));
        s.sendMessage(Lang.t("engine.commands.frapper_une_structure_pousse"));
    }

    public static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public static double parseDouble(String s, double def) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            List<String> names = new ArrayList<>(List.of("menu", "lang", "key", "parts", "guide", "pos1", "pos2", "spawn", "wand", "staff", "cleanup", "assemble", "disassemble", "remove", "clear", "list", "push", "remote", "rotation", "link", "unlink", "model", "glue", "yard", "anim", "info", "lourd", "lab", "flag", "stats", "tune", "selftest", "save"));
            names.addAll(e().registry.names());
            for (String s : names) {
                if (s.startsWith(args[0].toLowerCase(Locale.ROOT)) && Perms.command(sender, s)) out.add(s);
            }
        } else if (e().registry.sub(args[0].toLowerCase(Locale.ROOT)) != null) {
            for (String s : e().registry.sub(args[0].toLowerCase(Locale.ROOT)).complete(sender, args)) {
                if (s.startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))) out.add(s);
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("spawn")) {
            if ("block".startsWith(args[1].toLowerCase(Locale.ROOT))) out.add("block");
            for (String s : Shapes.NAMES) if (s.startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(s);
            for (String s : Showcase.SHOWCASE) if (s.startsWith(args[1].toLowerCase(Locale.ROOT)) && !out.contains(s)) out.add(s);
        } else if (args.length == 3 && args[0].equalsIgnoreCase("spawn") && args[1].equalsIgnoreCase("block")) {
            String w = args[2].toLowerCase(Locale.ROOT);
            for (Material m : Material.values()) {
                if (!m.isLegacy() && m.isBlock() && !m.isAir() && m.getKey().getKey().startsWith(w)) out.add(m.getKey().getKey());
            }
        } else if (args.length == 4 && args[0].equalsIgnoreCase("spawn") && args[1].equalsIgnoreCase("block")) {
            out.addAll(List.of("1", "10", "100"));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("assemble")) {
            out.addAll(List.of("dynamic", "kinematic", "fixed", "flying", "wheel", "soft"));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("tune")) {
            out.addAll(List.of("carry", "interp", "rotateview", "slots", "slotradius", "view", "gravity", "substeps", "solver", "buoyancy", "weight", "playermass", "drag", "fast", "sim", "punch", "thrust", "solidify"));
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("lang") || args[0].equalsIgnoreCase("langue"))) {
            out.add("auto");
            out.addAll(Lang.available());
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("key") || args[0].equalsIgnoreCase("touche"))) {
            out.addAll(List.of(Catalog.KEYS));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("tune") && args[1].equalsIgnoreCase("carry")) {
            out.addAll(List.of("velocity", "off"));
        }
        return out;
    }
}
