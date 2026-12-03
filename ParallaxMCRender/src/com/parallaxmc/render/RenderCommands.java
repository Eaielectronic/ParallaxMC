package com.parallaxmc.render;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Registry;
import com.parallaxmc.engine.ui.Commands;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

public final class RenderCommands {
    private final Engine e;
    private final RenderModule mod;
    private final Commands c;
    private final Plugin plugin;

    public RenderCommands(Engine e, RenderModule m, Commands c, Plugin plugin) {
        this.e = e;
        this.mod = m;
        this.c = c;
        this.plugin = plugin;
    }

    public void register(Registry r) {
        r.completed(this::construction, a -> a.length == 2 ? List.of("on", "off") : List.of(), null, "build", "construction");
        r.completed(this::lunettes, a -> a.length == 2 ? List.of("forces", "contacts", "light") : List.of(), "engine.help.goggles", "goggles", "lunettes");
    }

    private boolean construction(CommandSender sender, Player p, String sub, String[] args) {
        if (!(sender instanceof Player pl)) {
            return true;
        }
        boolean on = args.length > 1 ? args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("oui") : !Editor.building.contains(pl.getUniqueId());
        Editor.setBuilding(pl.getUniqueId(), on);
        pl.sendActionBar(Component.text(on ? Lang.t("render.rendercommands.mode_construction_active_reperes_pose") : Lang.t("render.rendercommands.mode_construction_desactive_interactions_seules"), on ? NamedTextColor.GREEN : NamedTextColor.GRAY));
        return true;
    }

    private boolean lunettes(CommandSender sender, Player p, String sub, String[] args) {
        if (p == null) return c.needPlayer(sender);
        if (args.length > 1) {
            int m = switch (args[1].toLowerCase(Locale.ROOT)) {
                case "contacts", "contact", "solide" -> Goggles.CONTACTS;
                case "leger", "léger", "light" -> Goggles.LIGHT;
                default -> Goggles.FORCES;
            };
            mod.goggles.setMode(p, m);
            return true;
        }
        p.getInventory().addItem(mod.goggles.item());
        p.sendMessage(Lang.t("render.rendercommands.lunettes_ingenieur_porte_les_sur"));
        return true;
    }
}
