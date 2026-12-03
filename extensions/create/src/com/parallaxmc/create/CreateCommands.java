package com.parallaxmc.create;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Registry;
import com.parallaxmc.engine.ui.Commands;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

public final class CreateCommands {
    private final Engine e;
    private final CreateModule mod;
    private final Commands c;
    private final Plugin plugin;

    public CreateCommands(Engine e, CreateModule m, Commands c, Plugin plugin) {
        this.e = e;
        this.mod = m;
        this.c = c;
        this.plugin = plugin;
    }

    public void register(Registry r) {
        r.command(this::piston, "engine.help.piston", "piston");
        r.command(this::meca, "engine.commands.meca_mecanique_moteur_arbres_roues", "kinetic", "meca", Lang.raw("create.createcommands.mecanique"), "mecanique");
        r.command(this::schema, null, "ponder", "schema", Lang.raw("create.createcommands.schema"));
    }

    private boolean piston(CommandSender sender, Player p, String sub, String[] args) {
        if (p == null) return c.needPlayer(sender);
        String pistonSub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "donner";
        switch (pistonSub) {
            case "demo" -> pistonDemo(p);
            case "poser", "place" -> {
                if (args.length < 7) {
                    p.sendMessage(Lang.t("create.createcommands.piston_poser_face_course_collant"));
                    return true;
                }
                BlockFace face;
                try {
                    face = BlockFace.valueOf(args[5].toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    p.sendMessage(Lang.t("create.createcommands.face_down_north_south_east"));
                    return true;
                }
                boolean sticky = args.length > 7 && (args[7].equalsIgnoreCase("collant") || args[7].equalsIgnoreCase("sticky"));
                mod.pistons.register(p.getWorld().getBlockAt(Commands.parseInt(args[2], 0), Commands.parseInt(args[3], 0), Commands.parseInt(args[4], 0)), face, Commands.parseInt(args[6], 4), sticky);
                p.sendMessage(Lang.t("create.createcommands.piston_pose", (sticky ? "collant" : "normal")));
            }
            case "cle", "clé", "key", "outil" -> {
                p.getInventory().addItem(Pistons.key());
                p.sendMessage(Lang.t("create.createcommands.cle_reglage_clic_droit_sur"));
            }
            case "actionner", "toggle" -> {
                Pistons.P near = mod.pistons.nearest(p.getLocation(), 24);
                if (near == null) {
                    p.sendMessage(Lang.t("create.createcommands.aucun_piston_mecanique_moins_blocs"));
                } else {
                    mod.pistons.toggle(near, p);
                }
            }
            default -> {
                int len = 4;
                try {
                    len = Integer.parseInt(args.length > 2 ? args[2] : args.length > 1 ? args[1] : "4");
                } catch (NumberFormatException ignored) {
                }
                int l2 = Math.max(1, Math.min(Pistons.MAX_LEN, len));
                p.getInventory().addItem(Pistons.item(l2, false), Pistons.item(l2, true));
                p.sendMessage(Lang.t("create.createcommands.pistons_mecaniques_recus_normal_pousse"));
            }
        }
        return true;
    }

    private boolean meca(CommandSender sender, Player p, String sub, String[] args) {
        if (p == null) return c.needPlayer(sender);
        if (args.length > 1 && args[1].equalsIgnoreCase("info")) {
            mod.kinetics.list(p, 48);
            return true;
        }
        if (args.length > 4 && args[1].equalsIgnoreCase("roulement")) {
            mod.kinetics.bearings.bearing(p.getWorld().getBlockAt(Commands.parseInt(args[2], 0), Commands.parseInt(args[3], 0), Commands.parseInt(args[4], 0)), p);
            return true;
        }
        if (args.length > 6 && args[1].equalsIgnoreCase("poser")) {
            Kinetics.Part kp = Kinetics.Part.valueOf(args[2].toUpperCase(Locale.ROOT));
            String skin = null;
            List<String> rest = new ArrayList<>();
            for (int i = 7; i < args.length; i++) {
                if (args[i].startsWith("texture=")) {
                    skin = args[i].substring(8).toLowerCase(Locale.ROOT);
                } else {
                    rest.add(args[i]);
                }
            }
            Material held = rest.size() > 0 ? Material.matchMaterial(rest.get(0)) : null;
            int count = rest.size() > 1 ? Commands.parseInt(rest.get(1), 64) : 64;
            mod.kinetics.place(kp, p.getWorld().getBlockAt(Commands.parseInt(args[3], 0), Commands.parseInt(args[4], 0), Commands.parseInt(args[5], 0)), Commands.parseInt(args[6], 1), held, count, skin);
            return true;
        }
        for (Kinetics.Part kp : Kinetics.Part.values()) {
            if (args.length < 2 || kp.name().equalsIgnoreCase(args[1]) || kp.label.equalsIgnoreCase(args[1])) {
                p.getInventory().addItem(mod.kinetics.item(kp));
            }
        }
        p.getInventory().addItem(Kinetics.wrench());
        p.sendMessage(Lang.t("create.createcommands.pieces_mecaniques_recues_moteur_manivelle"));
        return true;
    }

    private boolean schema(CommandSender sender, Player p, String sub, String[] args) {
        if (p == null) return c.needPlayer(sender);
        String t = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : mod.ponder.topicFor(p.getInventory().getItemInMainHand());
        if ("stop".equals(t)) {
            mod.ponder.close(p);
            return true;
        }
        if (t == null || !mod.ponder.open(p, t)) {
            mod.ponder.list(p);
        }
        return true;
    }

    private void pistonDemo(Player pl) {
        BlockFace f = pl.getFacing();
        Block floor = pl.getLocation().getBlock().getRelative(f, 3);
        Block base = floor.getRelative(BlockFace.UP);
        BlockFace side = switch (f) {
            case NORTH, SOUTH -> BlockFace.EAST;
            default -> BlockFace.SOUTH;
        };
        floor.setType(Material.SMOOTH_STONE, false);
        mod.pistons.register(base, f, 5, true);
        for (int a = -1; a <= 1; a++) {
            for (int h = 0; h <= 2; h++) {
                Block c = floor.getRelative(f, 1).getRelative(side, a).getRelative(BlockFace.UP, h);
                c.setType(a == 0 && h == 1 ? Material.SLIME_BLOCK : (h == 2 ? Material.GLASS : Material.SMOOTH_STONE), false);
                for (int k = 2; k <= 3; k++) {
                    floor.getRelative(f, k).getRelative(side, a).getRelative(BlockFace.UP, h).setType(k == 3 && h == 2 ? Material.AIR : Material.OAK_PLANKS, false);
                }
            }
        }
        for (int a = -1; a <= 1; a++) {
            for (int h = 0; h <= 2; h++) {
                for (int k = 4; k <= 10; k++) {
                    floor.getRelative(f, k).getRelative(side, a).getRelative(BlockFace.UP, h).setType(Material.AIR, false);
                }
            }
        }
        pl.sendMessage(Lang.t("create.pistons.piston_mecanique_demo_course_alimente"));
    }
}
