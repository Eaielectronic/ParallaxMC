package com.parallaxmc.engine.diag;

import com.parallaxmc.engine.Lang;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import org.bukkit.Bukkit;

public final class DiagLog {
    private static volatile Journal out;
    private static Journal clientOut;
    private static File clientFile;
    private static volatile boolean on;
    private static File flag;
    private static File file;
    private static int lastPoll = -1000;

    private DiagLog() {
    }

    public static void init(File dataFolder) {
        flag = new File(dataFolder, "diag.on");
        file = new File(new File(dataFolder, "traces"), "diag-java.log");
        clientFile = new File(new File(dataFolder, "traces"), "diag-client.log");
    }

    public static boolean on() {
        return on;
    }

    public static void poll(int tick) {
        if (flag == null || tick - lastPoll < 20 && tick >= lastPoll) {
            return;
        }
        lastPoll = tick;
        if (flag.exists()) {
            try {
                out = open(out, file);
                clientOut = open(clientOut, clientFile);
            } catch (IOException e) {
                close();
            }
        } else {
            close();
        }
        on = out != null;
    }

    private static Journal open(Journal had, File file) throws IOException {
        if (had != null && !had.broken()) {
            return had;
        }
        return new Journal(file);
    }

    public static void close() {
        on = false;
        if (out != null) {
            out.close();
            out = null;
        }
        if (clientOut != null) {
            clientOut.close();
            clientOut = null;
        }
    }

    public static void client(String player, int worldTick, byte[] message) {
        if (clientOut == null) {
            return;
        }
        int i = 0;
        int len = 0;
        int shift = 0;
        while (i < message.length) {
            int b = message[i++];
            len |= (b & 0x7f) << shift;
            shift += 7;
            if ((b & 0x80) == 0) {
                break;
            }
        }
        if (len > message.length - i) {
            len = message.length - i;
        }
        String stamp = String.format(Locale.ROOT, "C recv=%d stick=%d btick=%d p=%s | ", System.currentTimeMillis(), worldTick, Bukkit.getCurrentTick(), player);
        for (String l : new String(message, i, len, StandardCharsets.UTF_8).split("\n")) {
            if (!l.isEmpty()) {
                clientOut.add(() -> stamp + l);
                if (l.startsWith("FLAG")) {
                    flag(stamp + l);
                }
            }
        }
    }

    private static void flag(String text) {
        try {
            File f = new File(file.getParentFile(), "flags.log");
            Files.writeString(f.toPath(), "CLIENT " + text + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
        }
        Bukkit.getLogger().info(Lang.t("engine.diaglog.rustengine_repere_client", text));
    }

    public static void line(String format, Object... args) {
        Journal to = out;
        if (to == null) {
            return;
        }
        for (int i = 0; i < args.length; i++) {
            if (args[i] != null && !(args[i] instanceof Number || args[i] instanceof Boolean || args[i] instanceof Character)) {
                args[i] = args[i].toString();
            }
        }
        to.add(() -> String.format(Locale.ROOT, format, args));
    }
}
