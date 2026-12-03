package com.parallaxmc.engine.ui;

import com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent;
import com.parallaxmc.engine.Lang;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.player.PlayerToggleSprintEvent;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;

public final class LangScope implements Listener {
    private static final List<Class<? extends Event>> EVENTS = List.of(
        PlayerInteractEvent.class,
        PlayerInteractEntityEvent.class,
        PlayerInteractAtEntityEvent.class,
        PlayerAnimationEvent.class,
        PlayerToggleSneakEvent.class,
        PlayerToggleSprintEvent.class,
        PlayerSwapHandItemsEvent.class,
        PlayerItemHeldEvent.class,
        PlayerDropItemEvent.class,
        PlayerJoinEvent.class,
        PlayerInputEvent.class,
        PlayerMoveEvent.class,
        PlayerBedEnterEvent.class,
        PlayerUseUnknownEntityEvent.class,
        PrePlayerAttackEntityEvent.class,
        BlockPlaceEvent.class,
        BlockBreakEvent.class,
        BlockDamageEvent.class,
        EntityDamageByEntityEvent.class,
        InventoryClickEvent.class,
        InventoryDragEvent.class,
        InventoryCloseEvent.class
    );

    private LangScope() {
    }

    public static void register(Plugin plugin) {
        LangScope self = new LangScope();
        EventExecutor enter = (l, e) -> {
            Player p = playerOf(e);
            if (p != null) {
                Lang.set(p);
            }
        };
        for (Class<? extends Event> type : EVENTS) {
            Bukkit.getPluginManager().registerEvent(type, self, EventPriority.LOWEST, enter, plugin, false);
        }
    }

    private static Player playerOf(Event e) {
        if (e instanceof PlayerEvent pe) {
            return pe.getPlayer();
        }
        if (e instanceof BlockPlaceEvent b) {
            return b.getPlayer();
        }
        if (e instanceof BlockBreakEvent b) {
            return b.getPlayer();
        }
        if (e instanceof BlockDamageEvent b) {
            return b.getPlayer();
        }
        if (e instanceof EntityDamageByEntityEvent d) {
            return d.getDamager() instanceof Player p ? p : null;
        }
        if (e instanceof InventoryClickEvent c) {
            return c.getWhoClicked() instanceof Player p ? p : null;
        }
        if (e instanceof InventoryDragEvent c) {
            return c.getWhoClicked() instanceof Player p ? p : null;
        }
        if (e instanceof InventoryCloseEvent c) {
            return c.getPlayer() instanceof Player p ? p : null;
        }
        return null;
    }
}
