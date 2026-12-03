package com.parallaxmc.engine.ui;

import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Perms;
import com.parallaxmc.engine.RenderHooks;
import com.parallaxmc.engine.ui.Commands;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public final class MenuKit implements Listener {

    public static final class Menu implements InventoryHolder {
        public final Map<Integer, Consumer<Player>> actions = new HashMap<>();
        public Inventory inv;

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }


    private final Host plugin;

    public MenuKit(Host plugin) {
        this.plugin = plugin;
    }

    public static ItemStack item(Material m, String name, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.setDisplayName(ChatColor.RESET + "" + ChatColor.GOLD + name);
        List<String> l = new ArrayList<>();
        for (String s : lore) {
            l.add(ChatColor.GRAY + s);
        }
        meta.setLore(l);
        it.setItemMeta(meta);
        return it;
    }

    public static void guide(Player p) {
        p.sendMessage(Lang.t("engine.designer.construire_engin_menu_catalogue"));
        p.sendMessage(Lang.t("engine.designer.principe_rien_est_code_dur"));
        p.sendMessage(Lang.t("engine.designer.ballon_ferme_volume_laine_ouvert"));
        p.sendMessage(Lang.t("engine.designer.levitite_pierre_end_portees_par"));
        p.sendMessage(Lang.t("engine.designer.avion_bateau_observateur_helice_pousse"));
        p.sendMessage(Lang.t("engine.designer.voiture_chassis_siege_chaque_roue"));
        if (Bukkit.getPluginManager().getPlugin("ParallaxMC-Create") != null) {
            p.sendMessage(Lang.t("engine.designer.piston_mecanique_piston_catalogue_pousse"));
            p.sendMessage(Lang.t("engine.designer.mecanique_moteur_manivelle_roue_eau"));
        }
        p.sendMessage(Lang.t("engine.designer.souplesse_chaines_maillons_articules_slime"));
        p.sendMessage(Lang.t("engine.designer.edition_vise_engin_contour_lumineux"));
        p.sendMessage(Lang.t("engine.designer.pilotage_avancer_reculer_tourner_espace"));
        p.sendMessage(Lang.t("engine.designer.modeles_colle_une_commande_summon"));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu m)) {
            return;
        }
        e.setCancelled(true);
        if (e.getClickedInventory() != e.getInventory() || !(e.getWhoClicked() instanceof Player p)) {
            return;
        }
        Consumer<Player> a = m.actions.get(e.getRawSlot());
        if (a != null) {
            Bukkit.getScheduler().runTask(plugin, Lang.bind(p, () -> a.accept(p)));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onModelTool(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !Tools.is(e.getItem(), Tools.MODEL) || !Perms.tools(e.getPlayer())) {
            return;
        }
        String n = Tools.arg(e.getItem());
        if (n == null || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        e.setCancelled(true);
        e.getPlayer().performCommand("parallax model attach " + n);
    }

    public void tick(int tick) {
        if (tick % 5 != 0) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!Commands.isWand(p.getInventory().getItemInMainHand()) || plugin.engine.render != RenderHooks.NONE) {
                continue;
            }
            Location a = plugin.pos1.get(p.getUniqueId());
            Location b = plugin.pos2.get(p.getUniqueId());
            if (a == null && b == null) {
                continue;
            }
            if (a == null || b == null || a.getWorld() != b.getWorld()) {
                Location one = a != null ? a : b;
                if (one.getWorld() == p.getWorld()) {
                    box(p, one.getBlockX(), one.getBlockY(), one.getBlockZ(), one.getBlockX() + 1, one.getBlockY() + 1, one.getBlockZ() + 1);
                }
                continue;
            }
            if (a.getWorld() != p.getWorld()) {
                continue;
            }
            box(p, Math.min(a.getBlockX(), b.getBlockX()), Math.min(a.getBlockY(), b.getBlockY()), Math.min(a.getBlockZ(), b.getBlockZ()),
                Math.max(a.getBlockX(), b.getBlockX()) + 1, Math.max(a.getBlockY(), b.getBlockY()) + 1, Math.max(a.getBlockZ(), b.getBlockZ()) + 1);
        }
    }

    private static void box(Player p, double x0, double y0, double z0, double x1, double y1, double z1) {
        double[][] corners = {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}, {x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
        int[][] edges = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(255, 170, 0), 0.8f);
        for (int[] ed : edges) {
            double[] s = corners[ed[0]];
            double[] t = corners[ed[1]];
            double len = Math.sqrt(Math.pow(t[0] - s[0], 2) + Math.pow(t[1] - s[1], 2) + Math.pow(t[2] - s[2], 2));
            int steps = (int) Math.min(40, Math.max(2, Math.ceil(len * 2)));
            for (int i = 0; i <= steps; i++) {
                double f = i / (double) steps;
                p.spawnParticle(Particle.DUST, s[0] + (t[0] - s[0]) * f, s[1] + (t[1] - s[1]) * f, s[2] + (t[2] - s[2]) * f, 1, 0, 0, 0, 0, dust);
            }
        }
    }
}
