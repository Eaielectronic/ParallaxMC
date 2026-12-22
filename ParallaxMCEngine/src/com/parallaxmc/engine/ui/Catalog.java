package com.parallaxmc.engine.ui;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Keys;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Perms;
import com.parallaxmc.engine.Registry;
import com.parallaxmc.engine.RenderHooks;
import com.parallaxmc.engine.model.Models;
import com.parallaxmc.engine.physics.Aero;
import com.parallaxmc.engine.physics.Shapes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

public final class Catalog implements Listener {
    public static final String[] CORE = {"blocks", "models", "vehicles", "tools"};
    private static final Material[] CORE_ICONS = {Material.CAMPFIRE, Material.ARMOR_STAND, Material.MINECART, Material.BLAZE_ROD};
    public static final String[] KEYS = {"double-shift", "shift-jump", "f", "shift-f", "none"};
    private final Map<UUID, Long> lastSneak = new HashMap<>();
    private final Set<UUID> jumping = new HashSet<>();
    private static final int PER_PAGE = 45;
    private static final int[] HOME_SLOTS = {19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};

    public record Entry(ItemStack icon, Consumer<Player> action) {
    }

    private final Host plugin;
    private final NamespacedKey keyPref;

    public Catalog(Host plugin) {
        this.plugin = plugin;
        this.keyPref = Keys.of("menu_key");
    }

    private Engine e() {
        return plugin.engine;
    }

    public String keyOf(Player p) {
        String v = p.getPersistentDataContainer().get(keyPref, PersistentDataType.STRING);
        if (v == null) {
            v = plugin.getConfig().getString("menu.key", "double-shift").toLowerCase(Locale.ROOT);
        }
        return v.equals("aucune") ? "none" : v;
    }

    public void setKey(Player p, String v) {
        p.getPersistentDataContainer().set(keyPref, PersistentDataType.STRING, v);
    }

    private static Consumer<Player> give(Material m, int n) {
        return p -> p.getInventory().addItem(new ItemStack(m, n));
    }

    private static Consumer<Player> run(String cmd) {
        return p -> {
            p.closeInventory();
            p.performCommand(cmd);
        };
    }

    private static String[] lines(String key) {
        return Lang.raw(key).split("\n");
    }

    private static Entry block(Material m, int n, String id) {
        String[] lore = lines("menu.block." + id + ".lore");
        String[] l = new String[lore.length + 2];
        System.arraycopy(lore, 0, l, 0, lore.length);
        l[lore.length] = "";
        l[lore.length + 1] = Lang.t("menu.click_receive", n);
        return new Entry(MenuKit.item(m, Lang.raw("menu.block." + id + ".name"), l), give(m, n));
    }

    private static Entry action(Material m, String id, String cmd) {
        return new Entry(MenuKit.item(m, Lang.raw("menu.action." + id + ".name"), lines("menu.action." + id + ".lore")), run(cmd));
    }

    public List<String> ids() {
        List<String> all = new ArrayList<>(List.of(CORE));
        for (String c : e().registry.categories()) {
            if (!all.contains(c)) {
                all.add(c);
            }
        }
        return all;
    }

    public String label(String id) {
        String own = Lang.raw("menu.category." + id);
        return own.equals("menu.category." + id) ? e().registry.categoryLabel(id) : own;
    }

    public Material icon(String id) {
        for (int i = 0; i < CORE.length; i++) {
            if (CORE[i].equals(id)) {
                return CORE_ICONS[i];
            }
        }
        return e().registry.categoryIcon(id);
    }

    public List<Entry> entries(String id) {
        List<Entry> raw = core(id);
        for (Registry.Entry x : e().registry.entries(id)) {
            raw.add(new Entry(x.icon().get(), x.click()));
        }
        List<Entry> out = new ArrayList<>(raw.size());
        for (Entry en : raw) {
            Consumer<Player> act = en.action();
            out.add(new Entry(en.icon(), act == null ? null : p -> {
                if (!Perms.menu(p, id)) {
                    p.sendMessage(Lang.t("engine.perms.denied_menu"));
                    return;
                }
                Perms.asMenu(p, id, () -> act.accept(p));
            }));
        }
        return out;
    }

    private List<Entry> core(String id) {
        List<Entry> out = new ArrayList<>();
        switch (id) {
            case "blocks" -> {
                out.add(block(Material.WHITE_WOOL, 64, "envelope"));
                out.add(block(Material.CAMPFIRE, 4, "burner"));
                out.add(block(Material.SOUL_CAMPFIRE, 4, "strong_burner"));
                out.add(block(Material.MAGMA_BLOCK, 8, "heater"));
                out.add(block(Material.END_STONE_BRICKS, 32, "levitite"));
                out.add(block(Material.END_STONE, 32, "raw_levitite"));
                out.add(block(Material.BIRCH_SLAB, 32, "wing"));
                out.add(block(Material.SPRUCE_TRAPDOOR, 8, "rudder"));
                out.add(block(Material.LODESTONE, 4, "gyroscope"));
                out.add(block(Material.OBSERVER, 8, "propeller"));
                out.add(block(Material.BLAST_FURNACE, 8, "hidden_engine"));
                out.add(block(Material.DISPENSER, 8, "thruster"));
                out.add(block(Material.OAK_STAIRS, 8, "seat"));
                out.add(block(Material.BLACK_CONCRETE, 32, "wheel"));
                out.add(block(Material.SLIME_BLOCK, 16, "slime"));
                out.add(block(Material.HONEY_BLOCK, 16, "honey"));
                out.add(block(Material.GOLD_BLOCK, 16, "ballast"));
                out.add(block(Material.SPONGE, 32, "light"));
                out.add(block(Material.PACKED_ICE, 16, "skid"));
                out.add(block(Material.GLASS, 32, "glass"));
            }
            case "models" -> {
                for (String name : Models.all.keySet()) {
                    Models.Model mo = Models.all.get(name);
                    Material icon = mo.mini > 0 ? Material.ARMOR_STAND : mo.lift > 0 ? Material.WHITE_WOOL : Material.ITEM_FRAME;
                    List<String> lore = new ArrayList<>();
                    lore.add(Lang.raw(mo.mini > 0 ? "menu.model.spawn" : "menu.model.tool"));
                    lore.add(Lang.t("menu.model.parts", mo.parts.size()));
                    if (mo.lift > 0) {
                        lore.add(Lang.f("menu.model.lift", mo.lift * Aero.HOT_AIR_UNITS));
                    }
                    out.add(new Entry(MenuKit.item(icon, Lang.t("menu.model.name", name), lore.toArray(new String[0])), mo.mini > 0 ? run("parallax model spawn " + name) : p -> {
                        p.getInventory().addItem(Tools.model(name));
                        p.closeInventory();
                    }));
                }
            }
            case "vehicles" -> {
                List<String> all = new ArrayList<>(Shapes.NAMES);
                for (String s : Showcase.SHOWCASE) {
                    if (!all.contains(s)) {
                        all.add(s);
                    }
                }
                for (String s : all) {
                    out.add(new Entry(MenuKit.item(vehicleIcon(s), vehicleName(s), lines("menu.vehicle.lore")), run("parallax spawn " + s)));
                }
            }
            case "tools" -> {
                out.add(new Entry(MenuKit.item(Material.WRITABLE_BOOK, Lang.raw("menu.action.guide.name"), lines("menu.action.guide.lore")), p -> {
                    p.closeInventory();
                    MenuKit.guide(p);
                }));
                out.add(action(Material.BLAZE_ROD, "wand", "parallax wand"));
                out.add(action(Material.BREEZE_ROD, "staff", "parallax staff"));
                if (e().render != RenderHooks.NONE) {
                    out.add(action(Material.DIAMOND_PICKAXE, "build_mode", "parallax build"));
                }
                if (plugin.glue != null) {
                    out.add(new Entry(plugin.glue.item(), p -> p.getInventory().addItem(plugin.glue.item())));
                }
                out.add(action(Material.CRAFTING_TABLE, "assemble", "parallax assemble"));
                out.add(action(Material.FEATHER, "assemble_flying", "parallax assemble flying"));
                out.add(action(Material.BLACK_CONCRETE, "assemble_wheel", "parallax assemble wheel"));
                out.add(action(Material.STONE_BRICKS, "assemble_fixed", "parallax assemble fixed"));
                out.add(action(Material.PISTON, "assemble_kinematic", "parallax assemble kinematic"));
                out.add(action(Material.BRICKS, "disassemble", "parallax disassemble"));
                out.add(action(Material.SLIME_BALL, "weld", "parallax link weld"));
                out.add(action(Material.IRON_DOOR, "hinge", "parallax link hinge"));
                out.add(action(Material.MINECART, "motor_hinge", "parallax link hinge motor"));
                out.add(action(Material.CLOCK, "spinning_hinge", "parallax link hinge 1"));
                out.add(action(Material.ENDER_EYE, "ball_joint", "parallax link ball"));
                out.add(action(Material.IRON_CHAIN, "rope", "parallax link rope"));
                out.add(action(Material.SHEARS, "unlink", "parallax unlink"));
                out.add(action(Material.SADDLE, "pilot", "parallax pilot"));
                out.add(action(Material.SPYGLASS, "info", "parallax info"));
                out.add(action(Material.ANVIL, "heavy", "parallax lourd"));
                out.add(action(Material.TNT, "remove", "parallax remove"));
            }
            default -> {
            }
        }
        return out;
    }

    private static Material vehicleIcon(String s) {
        return switch (s) {
            case "car", "kart", "truck", "bus", "monster", "tank" -> Material.MINECART;
            case "boat", "raft", "speedboat", "barge" -> Material.OAK_BOAT;
            case "ship" -> Material.SPRUCE_BOAT;
            case "airship", "balloon", "skyhouse" -> Material.WHITE_WOOL;
            case "skiff" -> Material.END_STONE_BRICKS;
            case "plane", "glider" -> Material.ELYTRA;
            case "helico", "drone" -> Material.PHANTOM_MEMBRANE;
            case "sub" -> Material.NAUTILUS_SHELL;
            case "rocket" -> Material.FIREWORK_ROCKET;
            case "windmill", "ferris", "carousel" -> Material.CLOCK;
            case "rain", "stress", "dominos", "jenga", "bowling" -> Material.SNOWBALL;
            default -> Material.PAPER;
        };
    }

    public void open(Player p, int cat, int page) {
        List<String> ids = ids();
        if (cat < 0 || cat >= ids.size()) {
            home(p);
            return;
        }
        String id = ids.get(cat);
        List<Entry> list = entries(id);
        int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE);
        int pg = Math.max(0, Math.min(page, pages - 1));
        MenuKit.Menu m = new MenuKit.Menu();
        m.inv = Bukkit.createInventory(m, 54, label(id) + (pages > 1 ? " (" + (pg + 1) + "/" + pages + ")" : ""));
        for (int i = 0; i < PER_PAGE && pg * PER_PAGE + i < list.size(); i++) {
            Entry en = list.get(pg * PER_PAGE + i);
            put(m, i, en.icon(), en.action());
        }
        put(m, 45, MenuKit.item(Material.ARROW, Lang.raw("menu.back")), this::home);
        if (pg > 0) {
            put(m, 48, MenuKit.item(Material.SPECTRAL_ARROW, Lang.raw("menu.previous")), p2 -> open(p2, cat, pg - 1));
        }
        put(m, 49, MenuKit.item(Material.PAPER, Lang.t("menu.page", pg + 1, pages), Lang.t("menu.count", list.size())), null);
        if (pg + 1 < pages) {
            put(m, 50, MenuKit.item(Material.SPECTRAL_ARROW, Lang.raw("menu.next")), p2 -> open(p2, cat, pg + 1));
        }
        finish(m, p);
    }

    public void home(Player p) {
        List<String> ids = ids();
        MenuKit.Menu m = new MenuKit.Menu();
        m.inv = Bukkit.createInventory(m, 54, Lang.raw("menu.title"));
        put(m, 4, MenuKit.item(Material.NETHER_STAR, Lang.raw("menu.home.name"), lines("menu.home.lore")), null);
        int slot = 0;
        for (int i = 0; i < ids.size() && slot < HOME_SLOTS.length; i++) {
            int c = i;
            String id = ids.get(i);
            if (!Perms.menu(p, id)) {
                continue;
            }
            put(m, HOME_SLOTS[slot++], MenuKit.item(icon(id), label(id), Lang.t("menu.count", entries(id).size()), Lang.raw("menu.open")), p2 -> open(p2, c, 0));
        }
        if (e().render != RenderHooks.NONE) {
            put(m, 39, MenuKit.item(Material.ENDER_EYE, Lang.raw("menu.graphics.name"), Lang.t("menu.graphics.current", Lang.raw("menu.graphics.level." + e().render.quality(p))), Lang.raw("menu.open")), this::graphics);
        }
        put(m, 40, MenuKit.item(Material.BOOK, Lang.raw("menu.action.guide.name"), lines("menu.action.guide.lore")), p2 -> {
            p2.closeInventory();
            MenuKit.guide(p2);
        });
        put(m, 41, MenuKit.item(Material.TRIPWIRE_HOOK, Lang.raw("menu.key.name"), Lang.t("menu.key.current", Lang.raw("menu.key." + keyOf(p))), Lang.raw("menu.key.cycle")), p2 -> {
            int idx = List.of(KEYS).indexOf(keyOf(p2));
            setKey(p2, KEYS[(idx + 1) % KEYS.length]);
            home(p2);
        });
        List<String> langs = new ArrayList<>(List.of("auto"));
        langs.addAll(Lang.available());
        String pref = Lang.preference(p);
        put(m, 42, MenuKit.item(Material.WRITABLE_BOOK, Lang.raw("menu.language.name"), Lang.t("menu.language.current", pref.equals("auto") ? Lang.t("menu.language.auto", Lang.of(p)) : pref), Lang.raw("menu.key.cycle")), p2 -> {
            int idx = langs.indexOf(Lang.preference(p2));
            Lang.setPreference(p2, langs.get((idx + 1) % langs.size()));
            try (Lang.Scope sc = Lang.use(p2)) {
                home(p2);
            }
        });
        if (p.hasPermission("parallaxmc.admin")) {
            put(m, 43, MenuKit.item(Material.COMPARATOR, Lang.raw("menu.server.name"), lines("menu.server.lore")), this::server);
        }
        finish(m, p);
    }

    public void graphics(Player p) {
        MenuKit.Menu m = new MenuKit.Menu();
        m.inv = Bukkit.createInventory(m, 27, Lang.raw("menu.graphics.name"));
        int cur = e().render.quality(p);
        Material[] icons = {Material.COAL, Material.IRON_INGOT, Material.DIAMOND};
        for (int q = 0; q < 3; q++) {
            int level = q;
            List<String> lore = new ArrayList<>(List.of(lines("menu.graphics.level." + q + ".lore")));
            lore.add("");
            lore.add(Lang.raw(cur == q ? "menu.graphics.selected" : "menu.graphics.select"));
            put(m, 11 + q * 2, MenuKit.item(icons[q], (cur == q ? "§a" : "") + Lang.raw("menu.graphics.level." + q), lore.toArray(new String[0])), p2 -> {
                e().render.setQuality(p2, level);
                graphics(p2);
            });
        }
        put(m, 18, MenuKit.item(Material.ARROW, Lang.raw("menu.back")), this::home);
        put(m, 26, MenuKit.item(Material.BARRIER, Lang.raw("menu.close")), Player::closeInventory);
        p.openInventory(m.inv);
    }

    public void server(Player p) {
        if (!p.hasPermission("parallaxmc.admin")) {
            return;
        }
        Engine e = e();
        MenuKit.Menu m = new MenuKit.Menu();
        m.inv = Bukkit.createInventory(m, 36, Lang.raw("menu.server.name"));
        toggle(m, 10, "lod", e.lodRender, v -> e.lodRender = v, "render.lod.enabled");
        toggle(m, 11, "behind", e.lodBehind, v -> e.lodBehind = v, "render.lod.behind");
        toggle(m, 12, "solidify", e.solidify, v -> e.solidify = v, "render.solidify");
        toggle(m, 13, "slide", e.slide, v -> e.slide = v, "carry.slide");
        toggle(m, 14, "steep", e.steep, v -> e.steep = v, "carry.steep");
        toggle(m, 15, "guard", e.guard, v -> e.guard = v, "carry.guard");
        toggle(m, 16, "hold", e.hold, v -> e.hold = v, "carry.hold");
        step(m, 20, "view", Material.SPYGLASS, () -> String.format(Locale.ROOT, "%.0f", e.viewDistance), d -> {
            e.viewDistance = Math.max(16, Math.min(256, e.viewDistance + d * 16));
            plugin.getConfig().set("render.view-distance", e.viewDistance);
        });
        step(m, 23, "lodnear", Material.LEAD, () -> String.format(Locale.ROOT, "%.0f / %.0f / %.0f", e.lodNear, e.lodMid, e.lodFar), d -> {
            double f = d > 0 ? 1.25 : 0.8;
            e.lodNear = Math.max(4, e.lodNear * f);
            e.lodMid = Math.max(e.lodNear + 4, e.lodMid * f);
            e.lodFar = Math.max(e.lodMid + 8, e.lodFar * f);
            plugin.getConfig().set("render.lod.near", e.lodNear);
            plugin.getConfig().set("render.lod.mid", e.lodMid);
            plugin.getConfig().set("render.lod.far", e.lodFar);
        });
        step(m, 25, "batch", Material.CLOCK, () -> String.format(Locale.ROOT, "%.2f", e.batchError), d -> {
            e.batchError = (float) Math.max(0.01, Math.min(0.5, e.batchError * (d > 0 ? 1.5 : 1 / 1.5)));
            plugin.getConfig().set("render.batch-error", e.batchError);
        });
        put(m, 27, MenuKit.item(Material.ARROW, Lang.raw("menu.back")), this::home);
        put(m, 35, MenuKit.item(Material.BARRIER, Lang.raw("menu.close")), Player::closeInventory);
        p.openInventory(m.inv);
    }

    private void toggle(MenuKit.Menu m, int slot, String id, boolean on, Consumer<Boolean> set, String path) {
        put(m, slot, MenuKit.item(on ? Material.LIME_DYE : Material.GRAY_DYE, Lang.raw("menu.server." + id + ".name") + Lang.raw("menu.sep") + Lang.raw(on ? "menu.on" : "menu.off"),
            lines("menu.server." + id + ".lore")), p2 -> {
                set.accept(!on);
                plugin.getConfig().set(path, !on);
                plugin.saveConfig();
                e().configChanged();
                server(p2);
            });
    }

    private void step(MenuKit.Menu m, int slot, String id, Material icon, Supplier<String> value, IntConsumer change) {
        put(m, slot - 1, MenuKit.item(Material.RED_STAINED_GLASS_PANE, Lang.raw("menu.less")), p2 -> {
            change.accept(-1);
            plugin.saveConfig();
            e().configChanged();
            server(p2);
        });
        put(m, slot, MenuKit.item(icon, Lang.raw("menu.server." + id + ".name") + Lang.raw("menu.sep") + "§f" + value.get(), lines("menu.server." + id + ".lore")), null);
        put(m, slot + 1, MenuKit.item(Material.LIME_STAINED_GLASS_PANE, Lang.raw("menu.more")), p2 -> {
            change.accept(1);
            plugin.saveConfig();
            e().configChanged();
            server(p2);
        });
    }

    private void finish(MenuKit.Menu m, Player p) {
        int size = m.inv.getSize();
        for (int s = size - 9; s < size; s++) {
            if (m.inv.getItem(s) == null) {
                m.inv.setItem(s, MenuKit.item(Material.GRAY_STAINED_GLASS_PANE, " "));
            }
        }
        put(m, size - 1, MenuKit.item(Material.BARRIER, Lang.raw("menu.close")), Player::closeInventory);
        p.openInventory(m.inv);
    }

    private static void put(MenuKit.Menu m, int slot, ItemStack it, Consumer<Player> action) {
        m.inv.setItem(slot, it);
        if (action != null) {
            m.actions.put(slot, action);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        String k = keyOf(p);
        boolean match = k.equals("f") && !p.isSneaking() || k.equals("shift-f") && p.isSneaking();
        if (!match || !p.hasPermission(Perms.MENU)) {
            return;
        }
        e.setCancelled(true);
        home(p);
    }

    private boolean free(Player p) {
        return p.hasPermission(Perms.MENU) && !p.isInsideVehicle() && !p.isFlying() && !e().vertex.sitting(p) && p.getOpenInventory().getTopInventory().getType() == InventoryType.CRAFTING;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent e) {
        Player p = e.getPlayer();
        if (!e.isSneaking() || !keyOf(p).equals("double-shift")) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastSneak.put(p.getUniqueId(), now);
        if (last != null && now - last < 350 && free(p)) {
            lastSneak.remove(p.getUniqueId());
            home(p);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInput(PlayerInputEvent e) {
        Player p = e.getPlayer();
        boolean jump = e.getInput().isJump();
        boolean was = jump ? !jumping.add(p.getUniqueId()) : !jumping.remove(p.getUniqueId());
        if (jump && !was && e.getInput().isSneak() && keyOf(p).equals("shift-jump") && free(p)) {
            home(p);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        lastSneak.remove(e.getPlayer().getUniqueId());
        jumping.remove(e.getPlayer().getUniqueId());
    }

    static String vehicleName(String shape) {
        String n = Lang.raw("menu.vehicle.name." + shape);
        return n.startsWith("menu.vehicle.name.") ? Character.toUpperCase(shape.charAt(0)) + shape.substring(1) : (n.equalsIgnoreCase(shape) ? n : n + " §8(" + shape + ")");
    }
}
