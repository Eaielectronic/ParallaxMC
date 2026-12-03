package com.parallaxmc.engine;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.stream.Stream;
import org.bukkit.plugin.java.JavaPlugin;

public final class Migration {
    public static final String LEGACY = "RustEngine";

    private Migration() {
    }

    public static void run(JavaPlugin plugin) {
        File target = plugin.getDataFolder();
        File legacy = new File(target.getParentFile(), LEGACY);
        if (!legacy.isDirectory() || new File(target, "structures.yml").exists() || new File(target, ".migrated").exists()) {
            return;
        }
        try {
            Path from = legacy.toPath();
            Path to = target.toPath();
            try (Stream<Path> all = Files.walk(from)) {
                for (Path p : (Iterable<Path>) all::iterator) {
                    Path rel = from.relativize(p);
                    if (rel.startsWith("natives") || rel.startsWith("traces")) {
                        continue;
                    }
                    Path dest = to.resolve(rel.toString());
                    if (Files.isDirectory(p)) {
                        Files.createDirectories(dest);
                    } else if (!Files.exists(dest)) {
                        Files.createDirectories(dest.getParent());
                        Files.copy(p, dest, StandardCopyOption.COPY_ATTRIBUTES);
                    }
                }
            }
            Files.writeString(to.resolve(".migrated"), "from " + from + "\n");
            plugin.getLogger().info(Lang.t("engine.migration.data_migrated_from_plugins", LEGACY, target.getPath()));
        } catch (IOException ex) {
            plugin.getLogger().warning(Lang.t("engine.migration.migration_from_plugins_failed", LEGACY, ex.getMessage()));
        }
    }
}
