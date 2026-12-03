package com.parallaxmc.engine.ui;

import com.parallaxmc.engine.Keys;
import com.parallaxmc.engine.Lang;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

public final class Tools {
    public static final String WAND = "wand";
    public static final String LINK = "link";
    public static final String MODEL = "model";
    public static final String STAFF = "staff";
    private static final NamespacedKey KIND = Keys.of("tool");
    private static final NamespacedKey ARG = Keys.of("tool_arg");
    private static final String LEGACY_WAND = "Baguette RustEngine";
    private static final String LEGACY_LINK = "Liaison RustEngine";
    private static final String LEGACY_MODEL = "Model tool: ";

    private Tools() {
    }

    public static ItemStack wand() {
        return make(Material.BLAZE_ROD, WAND, null, ChatColor.GOLD + Lang.raw("engine.tool.wand"));
    }

    public static ItemStack staff() {
        ItemStack it = make(Material.BREEZE_ROD, STAFF, null, ChatColor.LIGHT_PURPLE + Lang.raw("engine.tool.staff"));
        ItemMeta m = it.getItemMeta();
        List<String> lore = new ArrayList<>();
        for (String l : Lang.raw("menu.action.staff.lore").split("\n")) {
            lore.add(ChatColor.GRAY + l);
        }
        m.setLore(lore);
        m.setEnchantmentGlintOverride(true);
        it.setItemMeta(m);
        return it;
    }

    public static ItemStack link() {
        return make(Material.LEAD, LINK, null, ChatColor.AQUA + Lang.raw("engine.tool.link"));
    }

    public static ItemStack model(String name) {
        ItemStack it = make(Material.STICK, MODEL, name, ChatColor.RESET + "" + ChatColor.GOLD + Lang.t("engine.tool.model", name));
        ItemMeta m = it.getItemMeta();
        List<String> lore = new ArrayList<>();
        for (String l : Lang.raw("menu.model.tool_lore").split("\n")) {
            lore.add(ChatColor.GRAY + l);
        }
        m.setLore(lore);
        it.setItemMeta(m);
        return it;
    }

    private static ItemStack make(Material mat, String kind, String arg, String name) {
        ItemStack it = new ItemStack(mat);
        ItemMeta m = it.getItemMeta();
        m.setDisplayName(name);
        m.getPersistentDataContainer().set(KIND, PersistentDataType.STRING, kind);
        if (arg != null) {
            m.getPersistentDataContainer().set(ARG, PersistentDataType.STRING, arg);
        }
        it.setItemMeta(m);
        return it;
    }

    public static String kind(ItemStack it) {
        if (it == null || !it.hasItemMeta()) {
            return null;
        }
        ItemMeta m = it.getItemMeta();
        String k = m.getPersistentDataContainer().get(KIND, PersistentDataType.STRING);
        if (k != null) {
            return k;
        }
        if (!m.hasDisplayName()) {
            return null;
        }
        String n = ChatColor.stripColor(m.getDisplayName());
        if (n.equals(LEGACY_WAND)) {
            return WAND;
        }
        if (n.equals(LEGACY_LINK) && it.getType() == Material.LEAD) {
            return LINK;
        }
        return n.startsWith(LEGACY_MODEL) ? MODEL : null;
    }

    public static boolean is(ItemStack it, String kind) {
        return kind.equals(kind(it));
    }

    public static String arg(ItemStack it) {
        if (it == null || !it.hasItemMeta()) {
            return null;
        }
        ItemMeta m = it.getItemMeta();
        String a = m.getPersistentDataContainer().get(ARG, PersistentDataType.STRING);
        if (a != null) {
            return a;
        }
        String n = m.hasDisplayName() ? ChatColor.stripColor(m.getDisplayName()) : "";
        return n.startsWith(LEGACY_MODEL) ? n.substring(LEGACY_MODEL.length()) : null;
    }
}
