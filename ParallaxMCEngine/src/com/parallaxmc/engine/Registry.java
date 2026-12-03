package com.parallaxmc.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class Registry {
    public interface Sub {
        boolean run(CommandSender sender, Player p, String sub, String[] args);

        default List<String> complete(CommandSender sender, String[] args) {
            return List.of();
        }
    }

    public interface Assembly {
        default String assembled(Structure s, World w, int x0, int y0, int z0) {
            return null;
        }

        default void disassembled(Structure s, int voxel, Block placed, int quarter) {
        }
    }

    public interface PartAngle {
        double angle(Structure s, DisplayPart pt);
    }

    public PartAngle partAngle = (s, pt) -> Double.NaN;

    public record Entry(Supplier<ItemStack> icon, Consumer<Player> click) {
    }

    private final Map<String, Sub> subs = new HashMap<>();
    private final List<String> primary = new ArrayList<>();
    private final List<String> help = new ArrayList<>();
    private final Map<String, List<Entry>> fixed = new LinkedHashMap<>();
    private final Map<String, Material> menuIcons = new LinkedHashMap<>();
    public final List<Assembly> assembly = new ArrayList<>();
    public final List<IntConsumer> ticks = new ArrayList<>();
    public final List<Runnable> shutdown = new ArrayList<>();
    public final List<Runnable> loaded = new ArrayList<>();

    public void command(Sub run, String help, String... names) {
        for (String n : names) {
            subs.put(n, run);
        }
        primary.add(names[0]);
        if (help != null) {
            this.help.add(help);
        }
    }

    public void completed(Sub run, Function<String[], List<String>> complete, String help, String... names) {
        command(new Sub() {
            @Override
            public boolean run(CommandSender sender, Player p, String sub, String[] args) {
                return run.run(sender, p, sub, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                return complete.apply(args);
            }
        }, help, names);
    }

    public Sub sub(String name) {
        return subs.get(name);
    }

    public List<String> names() {
        return Collections.unmodifiableList(primary);
    }

    public List<String> help() {
        return Collections.unmodifiableList(help);
    }

    private final Map<String, String> menuLabels = new HashMap<>();

    public void category(String id, String label, Material icon) {
        fixed.computeIfAbsent(id, k -> new ArrayList<>());
        menuIcons.put(id, icon);
        menuLabels.put(id, label);
    }

    public String categoryLabel(String id) {
        return menuLabels.getOrDefault(id, id);
    }

    public void entry(String category, Supplier<ItemStack> icon, Consumer<Player> click) {
        fixed.computeIfAbsent(category, k -> new ArrayList<>()).add(new Entry(icon, click));
    }

    public List<String> categories() {
        return new ArrayList<>(fixed.keySet());
    }

    public Material categoryIcon(String name) {
        return menuIcons.getOrDefault(name, Material.CHEST);
    }

    public interface MenuSource {
        void add(String category, List<Entry> out);
    }

    public final List<MenuSource> menu = new ArrayList<>();

    public List<Entry> entries(String category) {
        List<Entry> out = new ArrayList<>(fixed.getOrDefault(category, List.of()));
        for (MenuSource m : menu) {
            m.add(category, out);
        }
        return out;
    }
}
