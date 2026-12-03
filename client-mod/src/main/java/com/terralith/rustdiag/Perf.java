package com.terralith.rustdiag;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;

public final class Perf {
    private static final double SPIKE_MS = 80;
    private static final double[] EDGES = {8, 16, 33, 50, 100};

    private static long frameAt;
    private static long renderAt;
    private static long worldAt;
    private static long tickAt;
    private static double frameRender;
    private static double frameWorld;
    private static double frameTick;
    private static long modNs;

    private static int frames;
    private static double frameSum;
    private static double frameMax;
    private static final int[] buckets = new int[EDGES.length + 1];
    private static double renderSum;
    private static double renderMax;
    private static int renderN;
    private static double worldSum;
    private static double worldMax;
    private static int worldN;
    private static double tickSum;
    private static double tickMax;
    private static int tickN;
    private static int spikes;
    private static long lastGcCount;
    private static long lastGcMs;
    private static long lastModNs;

    private Perf() {
    }

    private static double ms(long from) {
        return (System.nanoTime() - from) / 1e6;
    }

    public static void frameBegin() {
        frameAt = System.nanoTime();
        frameRender = 0;
        frameWorld = 0;
        frameTick = 0;
    }

    public static void frameEnd() {
        if (frameAt == 0 || !Diag.on()) {
            return;
        }
        double dt = ms(frameAt);
        frames++;
        frameSum += dt;
        frameMax = Math.max(frameMax, dt);
        int b = 0;
        while (b < EDGES.length && dt >= EDGES[b]) {
            b++;
        }
        buckets[b]++;
        if (dt >= SPIKE_MS) {
            spikes++;
            Runtime rt = Runtime.getRuntime();
            Diag.line("SPIKE ms=" + Diag.f(dt) + " render=" + Diag.f(frameRender) + " monde=" + Diag.f(frameWorld) + " tick=" + Diag.f(frameTick)
                + " tas=" + (rt.totalMemory() - rt.freeMemory()) / 1048576 + "/" + rt.maxMemory() / 1048576 + " gc=" + gcMs() + " now=" + System.currentTimeMillis());
        }
    }

    public static void renderBegin() {
        renderAt = System.nanoTime();
    }

    public static void renderEnd() {
        if (renderAt == 0 || !Diag.on()) {
            return;
        }
        frameRender = ms(renderAt);
        renderSum += frameRender;
        renderMax = Math.max(renderMax, frameRender);
        renderN++;
    }

    public static void worldBegin() {
        worldAt = System.nanoTime();
    }

    public static void worldEnd() {
        if (worldAt == 0 || !Diag.on()) {
            return;
        }
        frameWorld = ms(worldAt);
        worldSum += frameWorld;
        worldMax = Math.max(worldMax, frameWorld);
        worldN++;
    }

    public static void tickBegin() {
        tickAt = System.nanoTime();
    }

    public static void tickEnd() {
        if (tickAt == 0 || !Diag.on()) {
            return;
        }
        frameTick += ms(tickAt);
        double t = ms(tickAt);
        tickSum += t;
        tickMax = Math.max(tickMax, t);
        tickN++;
    }

    public static void modCost(long ns) {
        modNs += ns;
    }

    private static long gcMs() {
        long t = 0;
        for (GarbageCollectorMXBean g : ManagementFactory.getGarbageCollectorMXBeans()) {
            t += Math.max(0, g.getCollectionTime());
        }
        return t;
    }

    private static long gcCount() {
        long t = 0;
        for (GarbageCollectorMXBean g : ManagementFactory.getGarbageCollectorMXBeans()) {
            t += Math.max(0, g.getCollectionCount());
        }
        return t;
    }

    private static String avg(double sum, int n) {
        return n == 0 ? "0" : Diag.f(sum / n);
    }

    private static String cpu() {
        try {
            com.sun.management.OperatingSystemMXBean os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            return String.format(Locale.ROOT, "%.0f/%.0f", os.getProcessCpuLoad() * 100, os.getCpuLoad() * 100);
        } catch (RuntimeException | LinkageError e) {
            return "?";
        }
    }

    public static void config(Minecraft mc) {
        Diag.line(configLine(mc));
    }

    public static String configLine(Minecraft mc) {
        StringBuilder b = new StringBuilder("CFG");
        b.append(" java=").append(System.getProperty("java.version")).append(" os=").append(System.getProperty("os.name")).append(" cpus=").append(Runtime.getRuntime().availableProcessors());
        b.append(" tasMax=").append(Runtime.getRuntime().maxMemory() / 1048576);
        try {
            b.append(" rendu=").append(mc.options.renderDistance().get()).append(" simulation=").append(mc.options.simulationDistance().get())
                .append(" entites=").append(mc.options.entityDistanceScaling().get()).append(" fpsMax=").append(mc.options.framerateLimit().get())
                .append(" vsync=").append(mc.options.enableVsync().get()).append(" preset=").append(mc.options.graphicsPreset().get())
                .append(" ao=").append(mc.options.ambientOcclusion().get()).append(" mipmap=").append(mc.options.mipmapLevels().get())
                .append(" particules=").append(mc.options.particles().get()).append(" fenetre=").append(mc.getWindow().getWidth()).append("x").append(mc.getWindow().getHeight());
        } catch (RuntimeException e) {
            b.append(" options=?");
        }
        try {
            b.append(" gpu=").append(com.mojang.blaze3d.systems.RenderSystem.getBackendDescription()).append(" ").append(String.valueOf(com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo()).replace('\n', ' '));
        } catch (RuntimeException e) {
            b.append(" gpu=?");
        }
        return b.toString();
    }

    public static void sample(Minecraft mc, boolean reset) {
        String line = build(mc, reset);
        if (line != null) {
            Diag.line(line);
        }
    }

    public static String snapshot(Minecraft mc) {
        return build(mc, false);
    }

    private static String build(Minecraft mc, boolean reset) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            return null;
        }
        Runtime rt = Runtime.getRuntime();
        long gc = gcMs();
        long gcN = gcCount();
        long mod = modNs;
        StringBuilder b = new StringBuilder("PERF");
        b.append(" ms=").append(System.currentTimeMillis()).append(" gt=").append(mc.level.getGameTime()).append(" fps=").append(mc.getFps());
        b.append(" images=").append(frames).append(" moy=").append(avg(frameSum, frames)).append(" max=").append(Diag.f(frameMax));
        b.append(" classes=");
        for (int i = 0; i < buckets.length; i++) {
            b.append(i == 0 ? "" : "/").append(buckets[i]);
        }
        b.append(" pics=").append(spikes);
        b.append(" render=").append(avg(renderSum, renderN)).append("/").append(Diag.f(renderMax));
        b.append(" monde=").append(avg(worldSum, worldN)).append("/").append(Diag.f(worldMax));
        b.append(" tick=").append(avg(tickSum, tickN)).append("/").append(Diag.f(tickMax));
        b.append(" mod=").append(Diag.f((mod - lastModNs) / 1e6));
        b.append(" tas=").append((rt.totalMemory() - rt.freeMemory()) / 1048576).append("/").append(rt.totalMemory() / 1048576).append("/").append(rt.maxMemory() / 1048576);
        b.append(" gc=").append(gcN - lastGcCount).append("x").append(gc - lastGcMs).append("ms");
        b.append(" cpu=").append(cpu()).append(" fils=").append(Thread.activeCount());
        Vec3 eye = p.getEyePosition();
        int total = 0, blocks = 0, items = 0, texts = 0, inter = 0, shulkers = 0, inRange = 0, ridden = 0, others = 0;
        Map<String, Integer> types = new HashMap<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            total++;
            if (e instanceof Display d) {
                if (d instanceof Display.BlockDisplay) {
                    blocks++;
                } else if (d instanceof Display.ItemDisplay) {
                    items++;
                } else {
                    texts++;
                }
                if (d.shouldRenderAtSqrDistance(d.position().distanceToSqr(eye))) {
                    inRange++;
                }
                if (d.getVehicle() != null) {
                    ridden++;
                }
            } else if (e.getType() == EntityTypes.INTERACTION) {
                inter++;
            } else if (e.getType() == EntityTypes.SHULKER) {
                shulkers++;
            } else {
                others++;
                types.merge(e.getType().toShortString(), 1, Integer::sum);
            }
        }
        b.append(" entites=").append(mc.level.getEntityCount()).append("/").append(total);
        b.append(" blocs=").append(blocks).append(" objets=").append(items).append(" textes=").append(texts).append(" enRange=").append(inRange).append(" portes=").append(ridden);
        b.append(" interactions=").append(inter).append(" shulkers=").append(shulkers).append(" autres=").append(others);
        List<Map.Entry<String, Integer>> top = new ArrayList<>(types.entrySet());
        top.sort((x, y) -> y.getValue() - x.getValue());
        b.append(" types=");
        for (int i = 0; i < Math.min(6, top.size()); i++) {
            b.append(i == 0 ? "" : ",").append(top.get(i).getKey()).append(":").append(top.get(i).getValue());
        }
        try {
            b.append(" sections=").append(mc.levelRenderer.visibleSections().size());
            b.append(" particules=").append(mc.particleEngine.countParticles());
            b.append(" chunks=").append(mc.level.gatherChunkSourceStats().replace(' ', '_'));
        } catch (RuntimeException e) {
            b.append(" rendu=?");
        }
        b.append(" pos=").append(Diag.v(p.position()));
        if (reset) {
            frames = 0;
            frameSum = 0;
            frameMax = 0;
            java.util.Arrays.fill(buckets, 0);
            renderSum = 0;
            renderMax = 0;
            renderN = 0;
            worldSum = 0;
            worldMax = 0;
            worldN = 0;
            tickSum = 0;
            tickMax = 0;
            tickN = 0;
            spikes = 0;
            lastGcCount = gcN;
            lastGcMs = gc;
            lastModNs = mod;
        }
        return b.toString();
    }
}
