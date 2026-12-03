package com.parallaxmc.engine;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Logger;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

public final class Lang {
    public static final String DEFAULT = "en";
    public static final List<String> BUNDLED = List.of("en", "fr");
    private static final Map<String, Map<String, String>> tables = new HashMap<>();
    private static final ThreadLocal<String> current = new ThreadLocal<>();
    private static String locale = DEFAULT;
    private static boolean perPlayer = true;
    private static File folder;
    private static Logger log;
    private static final NamespacedKey PREF = new NamespacedKey("parallaxmc", "lang");

    private Lang() {
    }

    public static void init(File dataFolder, String language, Logger logger) {
        init(dataFolder, language, true, logger);
    }

    public static void init(File dataFolder, String language, boolean perPlayerLanguage, Logger logger) {
        folder = new File(dataFolder, "lang");
        locale = language == null || language.isBlank() ? DEFAULT : language.toLowerCase(Locale.ROOT);
        perPlayer = perPlayerLanguage;
        log = logger;
        tables.clear();
    }

    public static String locale() {
        return locale;
    }

    public static Set<String> available() {
        Set<String> out = new TreeSet<>(BUNDLED);
        out.addAll(tables.keySet());
        return out;
    }

    private static Map<String, String> table(String loc) {
        return tables.computeIfAbsent(loc, k -> new HashMap<>());
    }

    public static void module(ClassLoader loader, String module) {
        for (String loc : BUNDLED) {
            read(loader, "lang/" + module + "/" + loc + ".yml", table(loc));
        }
        if (!BUNDLED.contains(locale)) {
            read(loader, "lang/" + module + "/" + locale + ".yml", table(locale));
        }
        File[] custom = folder == null ? null : folder.listFiles((d, n) -> n.endsWith(".yml"));
        if (custom != null) {
            for (File f : custom) {
                String loc = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
                YamlConfiguration y = flat();
                try {
                    y.load(f);
                } catch (Exception ex) {
                    if (log != null) {
                        log.warning("Language file " + f + " unreadable: " + ex.getMessage());
                    }
                    continue;
                }
                Map<String, String> into = table(loc);
                for (String k : y.getKeys(false)) {
                    if (y.isString(k)) {
                        into.put(k, color(y.getString(k)));
                    }
                }
            }
        }
    }

    public static String preference(Player p) {
        String v = p.getPersistentDataContainer().get(PREF, PersistentDataType.STRING);
        return v == null ? "auto" : v;
    }

    public static void setPreference(Player p, String value) {
        if (value == null || value.equals("auto")) {
            p.getPersistentDataContainer().remove(PREF);
        } else {
            p.getPersistentDataContainer().set(PREF, PersistentDataType.STRING, value);
        }
    }

    public static String of(Player p) {
        if (p == null) {
            return locale;
        }
        String pref = preference(p);
        if (!pref.equals("auto") && tables.containsKey(pref)) {
            return pref;
        }
        if (perPlayer) {
            try {
                String c = p.locale().getLanguage().toLowerCase(Locale.ROOT);
                if (tables.containsKey(c)) {
                    return c;
                }
                return DEFAULT;
            } catch (Throwable ignored) {
            }
        }
        return locale;
    }

    public static Scope use(Object audience) {
        String prev = current.get();
        current.set(audience instanceof Player p ? of(p) : locale);
        return () -> {
            if (prev == null) {
                current.remove();
            } else {
                current.set(prev);
            }
        };
    }

    public static Runnable bind(Player p, Runnable r) {
        String loc = of(p);
        return () -> {
            String prev = current.get();
            current.set(loc);
            try {
                r.run();
            } finally {
                if (prev == null) {
                    current.remove();
                } else {
                    current.set(prev);
                }
            }
        };
    }

    public static void set(Player p) {
        current.set(of(p));
    }

    public static void clear() {
        current.remove();
    }

    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    private static void read(ClassLoader loader, String path, Map<String, String> into) {
        try (InputStream in = loader.getResourceAsStream(path)) {
            if (in == null) {
                return;
            }
            YamlConfiguration y = flat();
            y.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String k : y.getKeys(false)) {
                if (y.isString(k)) {
                    into.put(k, color(y.getString(k)));
                }
            }
        } catch (IOException | InvalidConfigurationException ex) {
            if (log != null) {
                log.warning("Language file " + path + " unreadable: " + ex.getMessage());
            }
        }
    }

    private static YamlConfiguration flat() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator('\u0001');
        return y;
    }

    private static String color(String s) {
        return s.replace('&', '§').replace("§§", "&");
    }

    private static String lookup(String key) {
        String loc = current.get();
        if (loc == null) {
            loc = locale;
        }
        Map<String, String> t = tables.get(loc);
        String s = t == null ? null : t.get(key);
        if (s == null && !loc.equals(DEFAULT)) {
            Map<String, String> en = tables.get(DEFAULT);
            s = en == null ? null : en.get(key);
        }
        return s;
    }

    public static String raw(String key) {
        String s = lookup(key);
        return s == null ? key : s;
    }

    public static String text(String keyOrText) {
        String s = lookup(keyOrText);
        return s == null ? color(keyOrText) : s;
    }

    public static String t(String key, Object... args) {
        String s = raw(key);
        if (args.length == 0) {
            return s;
        }
        StringBuilder out = new StringBuilder(s.length() + 32);
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '{' && i + 2 < n) {
                int j = s.indexOf('}', i + 1);
                if (j > i + 1 && j - i <= 3) {
                    int idx = 0;
                    boolean digits = true;
                    for (int k = i + 1; k < j; k++) {
                        char d = s.charAt(k);
                        if (d < '0' || d > '9') {
                            digits = false;
                            break;
                        }
                        idx = idx * 10 + (d - '0');
                    }
                    if (digits && idx < args.length) {
                        out.append(args[idx]);
                        i = j + 1;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    public static String f(String key, Object... args) {
        return String.format(Locale.ROOT, raw(key), args);
    }
}
