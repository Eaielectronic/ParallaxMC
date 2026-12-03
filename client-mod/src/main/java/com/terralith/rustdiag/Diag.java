package com.terralith.rustdiag;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class Diag {
    public static final int ADDS = 0;
    public static final int REMOVES = 1;
    public static final int TELEPORTS = 2;
    public static final int MOVES = 3;
    public static final int SYNCS = 4;
    public static final int DATAS = 5;
    private static final int CHUNK = 24000;
    private static final double NEAR = 2.5;
    private static final int LISTED = 16;

    private static volatile boolean server;
    private static boolean local;
    private static boolean wasOn;
    private static final StringBuilder buf = new StringBuilder();
    private static final int[] counts = new int[6];
    private static BufferedWriter file;
    private static Path path;
    private static long ticks;
    private static long lastMs;

    private Diag() {
    }

    public static boolean on() {
        return server || local;
    }

    public static void server(boolean v) {
        server = v;
    }

    public static void local(boolean v) {
        local = v;
    }

    public static boolean local() {
        return local;
    }

    public static Path path() {
        return path;
    }

    public static void count(int i) {
        if (on()) {
            synchronized (counts) {
                counts[i]++;
            }
        }
    }

    public static synchronized void line(String s) {
        if (on()) {
            buf.append(s).append('\n');
        }
    }

    public static String f(double v) {
        return String.format(Locale.ROOT, "%.4f", v);
    }

    public static String v(Vec3 v) {
        return f(v.x) + "," + f(v.y) + "," + f(v.z);
    }

    public static String box(AABB b) {
        return String.format(Locale.ROOT, "%.3f,%.3f,%.3f,%.3f,%.3f,%.3f", b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ);
    }

    public static String shapes(List<VoxelShape> list) {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (VoxelShape s : list) {
            if (s.isEmpty()) {
                continue;
            }
            if (n++ < 8) {
                b.append('[').append(box(s.bounds())).append(']');
            }
        }
        return n + (n > 0 ? ":" + b : "");
    }

    public static void flag(Minecraft mc, String note, String how) {
        LocalPlayer p = mc.player;
        if (!on()) {
            if (p != null) {
                p.sendOverlayMessage(net.minecraft.network.chat.Component.literal("Journal inactif : /re trace on"));
            }
            return;
        }
        line("FLAG how=" + how + " ms=" + System.currentTimeMillis() + " pos=" + (p == null ? "-" : v(p.position())) + " vel=" + (p == null ? "-" : v(p.getDeltaMovement())) + " note=" + note);
        if (p != null) {
            p.sendOverlayMessage(net.minecraft.network.chat.Component.literal("Repère noté"));
        }
    }

    private static void open() {
        try {
            Path dir = FabricLoader.getInstance().getGameDir().resolve("rustdiag");
            Files.createDirectories(dir);
            path = dir.resolve("diag-client-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".log");
            file = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            file = null;
        }
    }

    private static void close() {
        try {
            if (file != null) {
                file.close();
            }
        } catch (IOException ignored) {
        }
        file = null;
    }

    private static void send(String text) {
        if (!ClientPlayNetworking.canSend(DiagPayload.TYPE)) {
            return;
        }
        byte[] all = text.getBytes(StandardCharsets.UTF_8);
        int from = 0;
        while (from < all.length) {
            int to = Math.min(all.length, from + CHUNK);
            if (to < all.length) {
                while (to > from && all[to - 1] != '\n') {
                    to--;
                }
                if (to == from) {
                    to = Math.min(all.length, from + CHUNK);
                }
            }
            byte[] part = new byte[to - from];
            System.arraycopy(all, from, part, 0, part.length);
            ClientPlayNetworking.send(new DiagPayload(part));
            from = to;
        }
    }

    public static void tick(Minecraft mc) {
        boolean now = on();
        if (now && !wasOn) {
            open();
            ticks = 0;
            lastMs = 0;
            Ride.reset();
            Perf.config(mc);
        }
        if (!now && wasOn) {
            flush();
            close();
        }
        wasOn = now;
        if (!now) {
            return;
        }
        LocalPlayer p = mc.player;
        if (p != null && mc.level != null) {
            ticks++;
            snapshot(mc, p);
            Ride.tick(mc, p, ticks);
            if (ticks % 20 == 0) {
                Perf.sample(mc, true);
            }
        }
        flush();
    }

    private static void snapshot(Minecraft mc, LocalPlayer p) {
        AABB me = p.getBoundingBox();
        List<Entity> found = mc.level.getEntities((Entity) null, me.inflate(NEAR), e -> e.getType() == EntityTypes.SHULKER);
        List<Entity> sorted = new ArrayList<>(found);
        sorted.sort(Comparator.comparingDouble(e -> e.getBoundingBox().distanceToSqr(p.position())));
        StringBuilder near = new StringBuilder();
        int shown = 0;
        for (Entity e : sorted) {
            if (shown++ >= LISTED) {
                break;
            }
            AABB b = e.getBoundingBox();
            near.append(e.getId()).append(':').append(box(b));
            if (b.intersects(me)) {
                near.append("*OVER");
            } else if (b.intersects(me.inflate(0.01))) {
                near.append("*TOUCH");
            }
            near.append(' ');
        }
        int[] c;
        synchronized (counts) {
            c = counts.clone();
            java.util.Arrays.fill(counts, 0);
        }
        Entity veh = p.getVehicle();
        long nowMs = System.currentTimeMillis();
        long dt = lastMs == 0 ? 0 : nowMs - lastMs;
        lastMs = nowMs;
        int total = 0;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getType() == EntityTypes.SHULKER) {
                total++;
            }
        }
        net.minecraft.world.scores.Team tm = p.getTeam();
        String team = tm == null ? "-" : tm.getName() + "/" + tm.getCollisionRule();
        line("T n=" + ticks + " team=" + team + " dt=" + dt + " fps=" + mc.getFps() + " all=" + total + " ms=" + nowMs + " gt=" + mc.level.getGameTime() + " pos=" + v(p.position()) + " vel=" + v(p.getDeltaMovement())
            + " g=" + (p.onGround() ? 1 : 0) + " hc=" + (p.horizontalCollision ? 1 : 0) + " vc=" + (p.verticalCollision ? 1 : 0) + " vcb=" + (p.verticalCollisionBelow ? 1 : 0)
            + " mhc=" + (p.minorHorizontalCollision ? 1 : 0) + " rot=" + f(p.getYRot()) + "," + f(p.getXRot()) + " sneak=" + (p.isShiftKeyDown() ? 1 : 0) + " ride=" + (veh == null ? -1 : veh.getId())
            + " boxes=" + found.size() + " pk=add" + c[ADDS] + "/rem" + c[REMOVES] + "/tp" + c[TELEPORTS] + "/mv" + c[MOVES] + "/sync" + c[SYNCS] + "/data" + c[DATAS]
            + " near=" + near.toString().trim());
    }

    private static void flush() {
        String text;
        synchronized (Diag.class) {
            if (buf.length() == 0) {
                return;
            }
            text = buf.toString();
            buf.setLength(0);
        }
        try {
            if (file != null) {
                file.write(text);
                file.flush();
            }
        } catch (IOException ignored) {
        }
        if (server) {
            send(text);
        }
    }
}
