package com.parallaxmc.engine.machines;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;

final class Leftovers {
    interface Fix {
        boolean apply(ServerLevel level, String[] p);
    }

    private Leftovers() {
    }

    static int recover(File f, int plain, Fix fix) {
        List<String> lines = read(f);
        lines.addAll(read(waiting(f)));
        f.delete();
        return run(lines, waiting(f), plain, fix, null);
    }

    static int resume(File f, World w, int plain, Fix fix) {
        File side = waiting(f);
        return side.exists() ? run(read(side), side, plain, fix, w) : 0;
    }

    private static int run(List<String> lines, File side, int plain, Fix fix, World only) {
        List<String> keep = new ArrayList<>();
        int n = 0;
        for (String line : lines) {
            String[] p = line.trim().split(" ");
            if (p.length != plain && p.length != plain + 1) {
                continue;
            }
            World u = Bukkit.getWorld(p[0]);
            if (u == null || only != null && u != only) {
                keep.add(line);
                continue;
            }
            if (p.length == plain + 1) {
                if (!u.getUID().toString().equals(p[1])) {
                    continue;
                }
                String[] q = new String[plain];
                q[0] = p[0];
                System.arraycopy(p, 2, q, 1, plain - 1);
                p = q;
            }
            try {
                if (fix.apply(((CraftWorld) u).getHandle(), p)) {
                    n++;
                }
            } catch (RuntimeException ignored) {
            }
        }
        try {
            if (keep.isEmpty()) {
                side.delete();
            } else {
                Files.write(side.toPath(), keep, StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {
        }
        return n;
    }

    private static File waiting(File f) {
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        return new File(f.getParentFile(), (dot < 0 ? name : name.substring(0, dot)) + "-attente.txt");
    }

    private static List<String> read(File f) {
        try {
            return f.exists() ? new ArrayList<>(Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) : new ArrayList<>();
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }
}
