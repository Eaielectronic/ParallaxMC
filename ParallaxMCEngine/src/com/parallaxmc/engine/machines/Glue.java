package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Keys;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Perms;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

public final class Glue implements Listener {
    public static final int MAX_VOLUME = 32768;

    public record Region(UUID world, int x0, int y0, int z0, int x1, int y1, int z1) {
        public boolean contains(Block b) {
            return b.getWorld().getUID().equals(world) && b.getX() >= x0 && b.getX() <= x1 && b.getY() >= y0 && b.getY() <= y1 && b.getZ() >= z0 && b.getZ() <= z1;
        }

        public boolean touches(Block b) {
            return b.getWorld().getUID().equals(world) && b.getX() >= x0 - 1 && b.getX() <= x1 + 1 && b.getY() >= y0 - 1 && b.getY() <= y1 + 1 && b.getZ() >= z0 - 1 && b.getZ() <= z1 + 1;
        }
    }

    private final Host plugin;
    private final NamespacedKey key;
    public final List<Region> regions = new ArrayList<>();
    private final Map<UUID, Block> first = new HashMap<>();
    private final File file;
    public int version;

    public Glue(Host plugin) {
        this.plugin = plugin;
        this.key = Keys.of("glue");
        this.file = new File(plugin.getDataFolder(), "glue.yml");
    }

    public ItemStack item() {
        ItemStack it = new ItemStack(Material.SLIME_BALL);
        ItemMeta m = it.getItemMeta();
        m.setDisplayName(ChatColor.RESET + "" + ChatColor.GREEN + Lang.raw("engine.tool.glue"));
        m.setLore(List.of(ChatColor.GRAY + Lang.raw("engine.glue.clic_gauche_puis_clic_droit"), ChatColor.GRAY + Lang.raw("engine.glue.les_blocs_colles_bougent_ensemble"), ChatColor.GRAY + Lang.raw("engine.glue.assemblage_roulement_piston_mecanique"), ChatColor.GRAY + Lang.raw("engine.glue.shift_clic_droit_dans_zone"), ChatColor.GRAY + Lang.raw("engine.glue.shift_clic_gauche_decoller")));
        m.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(m);
        return it;
    }

    public boolean isGlue(ItemStack it) {
        return it != null && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    public Block pending(UUID player) {
        return first.get(player);
    }

    public Region regionAt(Block b) {
        for (Region r : regions) {
            if (r.contains(b)) {
                return r;
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(PlayerInteractEvent ev) {
        if (ev.getHand() != EquipmentSlot.HAND || !isGlue(ev.getItem()) || ev.getClickedBlock() == null || !Perms.tools(ev.getPlayer())) {
            return;
        }
        Action a = ev.getAction();
        if (a != Action.LEFT_CLICK_BLOCK && a != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ev.setCancelled(true);
        Player p = ev.getPlayer();
        Block b = ev.getClickedBlock();
        if (p.isSneaking()) {
            Region r = regionAt(b);
            if (r == null) {
                p.sendActionBar(Component.text(Lang.t("engine.glue.pas_colle_ici"), NamedTextColor.GRAY));
                return;
            }
            if (a == Action.LEFT_CLICK_BLOCK) {
                regions.remove(r);
                version++;
                save();
                p.playSound(p.getLocation(), Sound.ENTITY_SLIME_SQUISH, 0.8f, 0.8f);
                p.sendActionBar(Component.text(Lang.t("engine.glue.zone_decollee"), NamedTextColor.YELLOW));
            } else {
                physical(p, r);
            }
            return;
        }
        if (a == Action.LEFT_CLICK_BLOCK) {
            first.put(p.getUniqueId(), b);
            p.sendActionBar(Component.text(Lang.t("engine.glue.colle_coin_pose_clic_droit"), NamedTextColor.GREEN));
            return;
        }
        Block one = first.remove(p.getUniqueId());
        if (one == null || one.getWorld() != b.getWorld()) {
            p.sendActionBar(Component.text(Lang.t("engine.glue.clic_gauche_abord_sur_coin"), NamedTextColor.RED));
            return;
        }
        Region r = new Region(b.getWorld().getUID(), Math.min(one.getX(), b.getX()), Math.min(one.getY(), b.getY()), Math.min(one.getZ(), b.getZ()), Math.max(one.getX(), b.getX()), Math.max(one.getY(), b.getY()), Math.max(one.getZ(), b.getZ()));
        long vol = (long) (r.x1() - r.x0() + 1) * (r.y1() - r.y0() + 1) * (r.z1() - r.z0() + 1);
        if (vol > MAX_VOLUME) {
            p.sendMessage(Lang.t("engine.glue.zone_trop_grande", vol, MAX_VOLUME));
            return;
        }
        regions.add(r);
        version++;
        save();
        int n = blocks(r).size();
        p.playSound(p.getLocation(), Sound.BLOCK_HONEY_BLOCK_PLACE, 1f, 1.2f);
        b.getWorld().spawnParticle(Particle.ITEM_SLIME, (r.x0() + r.x1() + 1) / 2.0, (r.y0() + r.y1() + 1) / 2.0, (r.z0() + r.z1() + 1) / 2.0, 30, (r.x1() - r.x0() + 1) / 3.0, (r.y1() - r.y0() + 1) / 3.0, (r.z1() - r.z0() + 1) / 3.0, 0);
        p.sendActionBar(Component.text(Lang.t("engine.glue.bloc_colles_shift_clic_droit", n), NamedTextColor.GREEN));
    }

    public List<Block> blocks(Region r) {
        World w = Bukkit.getWorld(r.world());
        List<Block> out = new ArrayList<>();
        if (w == null) {
            return out;
        }
        for (int x = r.x0(); x <= r.x1(); x++) {
            for (int y = r.y0(); y <= r.y1(); y++) {
                for (int z = r.z0(); z <= r.z1(); z++) {
                    Block b = w.getBlockAt(x, y, z);
                    Material m = b.getType();
                    if (m.isAir() || b.isLiquid() || m == Material.BEDROCK || m == Material.BARRIER || m == Material.STRUCTURE_VOID) {
                        continue;
                    }
                    out.add(b);
                }
            }
        }
        return out;
    }

    public boolean anyGlued(List<Block> blocks) {
        if (regions.isEmpty()) {
            return false;
        }
        for (Block b : blocks) {
            if (regionAt(b) != null) {
                return true;
            }
        }
        return false;
    }

    public void add(World w, int x0, int y0, int z0, int x1, int y1, int z1) {
        regions.add(new Region(w.getUID(), Math.min(x0, x1), Math.min(y0, y1), Math.min(z0, z1), Math.max(x0, x1), Math.max(y0, y1), Math.max(z0, z1)));
        version++;
        save();
    }

    public List<Region> within(List<Block> set) {
        List<Region> out = new ArrayList<>();
        for (Region r : regions) {
            for (Block b : set) {
                if (r.contains(b)) {
                    out.add(r);
                    break;
                }
            }
        }
        return out;
    }

    public void translate(List<Region> moved, int dx, int dy, int dz) {
        if (moved.isEmpty()) {
            return;
        }
        for (Region r : moved) {
            int i = regions.indexOf(r);
            if (i >= 0) {
                regions.set(i, new Region(r.world(), r.x0() + dx, r.y0() + dy, r.z0() + dz, r.x1() + dx, r.y1() + dy, r.z1() + dz));
            }
        }
        version++;
        save();
    }

    public void drop(List<Block> assembled) {
        if (regions.removeIf(r -> {
            for (Block b : assembled) {
                if (r.contains(b)) {
                    return true;
                }
            }
            return false;
        })) {
            version++;
            save();
        }
    }

    public List<Block> mates(Block b) {
        List<Block> out = new ArrayList<>();
        for (Region r : regions) {
            if (r.contains(b)) {
                out.addAll(blocks(r));
            }
        }
        return out;
    }

    public List<Block> expand(List<Block> in, int cap) {
        if (regions.isEmpty() || in == null) {
            return in;
        }
        Set<Block> set = new LinkedHashSet<>(in);
        Set<Region> used = new HashSet<>();
        boolean grew = true;
        while (grew && set.size() <= cap) {
            grew = false;
            for (Region r : regions) {
                if (used.contains(r)) {
                    continue;
                }
                boolean hit = false;
                for (Block b : set) {
                    if (r.contains(b)) {
                        hit = true;
                        break;
                    }
                }
                if (hit) {
                    used.add(r);
                    grew |= set.addAll(blocks(r));
                }
            }
        }
        return set.size() > cap ? in : new ArrayList<>(set);
    }

    private void physical(Player p, Region r) {
        List<Block> blocks = expand(blocks(r), 8192);
        if (blocks.isEmpty()) {
            p.sendMessage(Lang.t("engine.glue.aucun_bloc_dans_zone_collee"));
            return;
        }
        regions.remove(r);
        version++;
        save();
        plugin.engine.assembler.assemble(p, blocks, "dynamic");
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        List<String> l = new ArrayList<>();
        for (Region r : regions) {
            l.add(r.world() + " " + r.x0() + " " + r.y0() + " " + r.z0() + " " + r.x1() + " " + r.y1() + " " + r.z1());
        }
        y.set("regions", l);
        try {
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning(Lang.t("engine.glue.glue_yml", ex.getMessage()));
        }
    }

    public void load() {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (String s : y.getStringList("regions")) {
            String[] p = s.split(" ");
            if (p.length == 7) {
                try {
                    regions.add(new Region(UUID.fromString(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]), Integer.parseInt(p[5]), Integer.parseInt(p[6])));
                } catch (RuntimeException ignored) {
                }
            }
        }
    }
}
