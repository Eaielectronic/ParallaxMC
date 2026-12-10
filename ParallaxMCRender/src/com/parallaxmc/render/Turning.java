package com.parallaxmc.render;

import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Orient;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.machines.BlockRules;
import com.parallaxmc.engine.physics.Pick;
import com.parallaxmc.engine.ui.Interact;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.Direction;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.joml.Vector3f;

public final class Turning implements Listener {
    public static final class Turn {
        public int o;
        public Material item;
        public int changed = -1000;
        public Vector3f axis = new Vector3f(0, 1, 0);
        public int quarters;
        public int pick;
    }

    private static final String[] AXES = {"", "X", "Y", "Z"};

    private static final Map<UUID, Turn> turns = new HashMap<>();
    private final Host plugin;
    private final Interact interact;

    public Turning(Host plugin, Interact interact) {
        this.plugin = plugin;
        this.interact = interact;
    }

    public static Turn of(Player p) {
        return turns.get(p.getUniqueId());
    }

    public static int rotation(Player p) {
        Turn t = turns.get(p.getUniqueId());
        if (t == null) {
            return 0;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (t.item != hand.getType()) {
            turns.remove(p.getUniqueId());
            return 0;
        }
        return t.o;
    }

    private boolean active(Player p, boolean any) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        return Editor.building.contains(p.getUniqueId()) && BlockRules.placed(hand.getType()) != null;
    }

    private Turn turn(Player p) {
        Turn t = turns.computeIfAbsent(p.getUniqueId(), k -> new Turn());
        Material hand = p.getInventory().getItemInMainHand().getType();
        if (t.item != hand) {
            t.o = 0;
            t.quarters = 0;
            t.item = hand;
        }
        return t;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent ev) {
        Player p = ev.getPlayer();
        if (!active(p, true) || interact.aim(p) == null) {
            return;
        }
        ev.setCancelled(true);
        Turn t = turn(p);
        t.o = 0;
        t.quarters = 0;
        t.changed = Bukkit.getCurrentTick();
        p.playSound(p.getLocation(), Sound.BLOCK_WOODEN_TRAPDOOR_CLOSE, 0.4f, 1.6f);
        p.sendActionBar(Component.text(Lang.t("render.turning.rotation_remise_droite_tourner"), NamedTextColor.AQUA));
    }

    private void nextAxis(Player p, Pick.Hit h) {
        Turn t = turn(p);
        t.pick = (t.pick + 1) % AXES.length;
        t.changed = Bukkit.getCurrentTick();
        t.axis = axisOf(h, t.pick);
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.35f, 0.9f + 0.15f * t.pick);
        p.sendActionBar(Component.text(Lang.t("render.turning.axe_choisi", t.pick == 0 ? Lang.raw("render.turning.face_visee") : AXES[t.pick]), NamedTextColor.AQUA));
    }

    private static Direction fixed(int pick) {
        return switch (pick) {
            case 1 -> Direction.EAST;
            case 2 -> Direction.UP;
            default -> Direction.SOUTH;
        };
    }

    private static Vector3f axisOf(Pick.Hit h, int pick) {
        Structure s = h.s;
        Direction n = pick == 0 ? Direction.getApproximateNearest((float) h.normal[0], (float) h.normal[1], (float) h.normal[2]) : Orient.apply(Orient.upright(s.quat()), fixed(pick));
        return s.quat().transform(new Vector3f(n.getStepX(), n.getStepY(), n.getStepZ()));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent ev) {
        Player p = ev.getPlayer();
        if (!active(p, true)) {
            return;
        }
        Pick.Hit h = interact.aim(p);
        if (h == null) {
            return;
        }
        ev.setCancelled(true);
        if (p.isSneaking()) {
            nextAxis(p, h);
            return;
        }
        Turn t = turn(p);
        Structure s = h.s;
        int up = Orient.upright(s.quat());
        Direction inBlock = t.pick == 0 ? Orient.apply(Orient.inv(up), Direction.getApproximateNearest((float) h.normal[0], (float) h.normal[1], (float) h.normal[2])) : fixed(t.pick);
        boolean positive = inBlock.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        t.o = Orient.mul(Orient.turn(inBlock.getAxis(), positive), t.o);
        t.quarters = Math.floorMod(t.quarters + 1, 4);
        t.changed = Bukkit.getCurrentTick();
        t.axis = axisOf(h, t.pick);
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.35f, 1.4f + 0.15f * t.quarters);
        tell(p, t, inBlock.getAxis());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent ev) {
        turns.remove(ev.getPlayer().getUniqueId());
    }

    private static void tell(Player p, Turn t, Direction.Axis axis) {
        String name = switch (axis) {
            case X -> "X";
            case Y -> "Y";
            default -> "Z";
        };
        String key = t.pick == 0 ? "render.turning.rotation_autour_axe_face_visee" : "render.turning.rotation_autour_axe_choisi";
        p.sendActionBar(Component.text(Lang.t(key, (t.quarters * 90), name), NamedTextColor.AQUA));
    }
}
