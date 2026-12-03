package com.parallaxmc.engine.diag;

import com.parallaxmc.engine.Lang;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import org.bukkit.Bukkit;

public final class DiagLog {
    private static BufferedWriter out;
    private static BufferedWriter clientOut;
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
        boolean want = flag.exists();
        try {
            if (want && out == null) {
                file.getParentFile().mkdirs();
                out = Files.newBufferedWriter(file.toPath(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } else if (!want && out != null) {
                out.close();
                out = null;
            }
            if (want && clientOut == null) {
                clientOut = Files.newBufferedWriter(clientFile.toPath(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } else if (!want && clientOut != null) {
                clientOut.close();
                clientOut = null;
            }
        } catch (IOException e) {
            out = null;
        }
        on = out != null;
    }

    public static synchronized void client(String player, int worldTick, byte[] message) {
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
        try {
            for (String l : new String(message, i, len, StandardCharsets.UTF_8).split("\n")) {
                if (!l.isEmpty()) {
                    clientOut.write(stamp);
                    clientOut.write(l);
                    clientOut.write('\n');
                    if (l.startsWith("FLAG")) {
                        flag(stamp + l);
                    }
                }
            }
            clientOut.flush();
        } catch (IOException e) {
            clientOut = null;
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

    public static synchronized void line(String format, Object... args) {
        if (out == null) {
            return;
        }
        try {
            out.write(String.format(Locale.ROOT, format, args));
            out.write('\n');
            out.flush();
        } catch (IOException e) {
            out = null;
            on = false;
        }
    }
}
