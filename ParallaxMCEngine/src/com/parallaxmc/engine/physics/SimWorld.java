package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.ints.Int2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import net.minecraft.server.level.ServerLevel;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;

public final class SimWorld {
    public static final int OUT_HEADER = 1;
    public static final int OUT_BODY_INFO = 2;
    public static final int OUT_BODY_POSE = 3;
    public static final int OUT_SECTION_REQ = 4;
    public static final int OUT_CARRY = 5;
    public static final int OUT_BOX_SYNC = 14;
    public static final int OUT_BOX = 6;
    public static final int OUT_PUSH = 7;
    public static final int OUT_LIFT = 8;
    public static final int OUT_SECTION_EVICT = 9;
    public static final int OUT_CONTACTS = 10;
    public static final int OUT_RIDE = 13;
    public static final int OUT_PROF = 15;
    public static final int OUT_SETBACK = 16;

    public boolean standing(int pid) {
        double[] c = carry.get(pid);
        return c != null && ((int) c[5] & 1) == 0;
    }

    public double[] aboard(int pid, int body) {
        double[] c = carry.get(pid);
        return c != null && (int) c[0] == body ? new double[] {c[6], c[7], c[8]} : null;
    }

    public record Setback(double[] at, int body, double[] spot, double[] speed) {
    }

    public final Map<String, Double> nativeProf = new LinkedHashMap<>();

    public final World world;
    public final ServerLevel level;
    public final NativeLib lib;
    public MemorySegment handle;
    private final Cmd[] cmds = {new Cmd(1 << 16), new Cmd(1 << 16)};
    private int fill;
    public final Int2ObjectOpenHashMap<Structure> bodies = new Int2ObjectOpenHashMap<>();
    public final Set<Structure> solids = new LinkedHashSet<>();
    public final LongLinkedOpenHashSet requests = new LongLinkedOpenHashSet();
    public final LongOpenHashSet loaded = new LongOpenHashSet();
    public final LongOpenHashSet dirty = new LongOpenHashSet();
    public final LongOpenHashSet checked = new LongOpenHashSet();
    public final Long2IntOpenHashMap hashes = new Long2IntOpenHashMap();
    public final LongArrayList scan = new LongArrayList();
    public final Int2ObjectOpenHashMap<double[]> carry = new Int2ObjectOpenHashMap<>();
    public final List<double[]> boxes = new ArrayList<>();
    public final Int2ObjectOpenHashMap<double[]> pushes = new Int2ObjectOpenHashMap<>();
    public final Int2ObjectOpenHashMap<double[]> rides = new Int2ObjectOpenHashMap<>();
    public final Int2ObjectOpenHashMap<Setback> setbacks = new Int2ObjectOpenHashMap<>();
    public final IntOpenHashSet resynced = new IntOpenHashSet();
    public final Int2ObjectOpenHashMap<double[]> contacts = new Int2ObjectOpenHashMap<>();
    public final Int2DoubleOpenHashMap lifts = new Int2DoubleOpenHashMap();
    private Future<?> running;
    private volatile long result;
    public boolean failed;
    public String error;

    public int tick;
    public int stepUs;
    public int active;
    public int sleeping;
    public int frozen;
    public int sections;
    public long stepUsTotal;
    public int stepUsMax;
    public long steps;

    public SimWorld(World world, NativeLib lib) {
        this.world = world;
        this.level = ((CraftWorld) world).getHandle();
        this.lib = lib;
        this.handle = lib.worldNew();
    }

    public void drop(Structure s) {
        bodies.remove(s.id);
        solids.remove(s);
    }

    public boolean mark(Structure s, boolean solid) {
        if (solid) {
            solids.add(s);
        } else {
            solids.remove(s);
        }
        return solid;
    }

    public Cmd cmd() {
        return cmds[fill];
    }

    public static long sectionKey(int x, int y, int z) {
        return ((long) (x & 0x3FFFFF) << 42) | ((long) (z & 0x3FFFFF) << 20) | (y & 0xFFFFF);
    }

    public static int keyX(long k) {
        return (int) (k >> 42) << 10 >> 10;
    }

    public static int keyZ(long k) {
        return (int) ((k >> 20) & 0x3FFFFF) << 10 >> 10;
    }

    public static int keyY(long k) {
        return (int) (k & 0xFFFFF) << 12 >> 12;
    }

    public void launch(ExecutorService exec) {
        if (failed || handle == null) {
            return;
        }
        Cmd c = cmds[fill];
        fill ^= 1;
        cmds[fill].reset();
        MemorySegment h = handle;
        running = exec.submit(() -> {
            result = lib.step(h, c.segment(), c.size());
        });
    }

    public boolean join() {
        Future<?> f = running;
        if (f == null) {
            return false;
        }
        try {
            f.get();
        } catch (Exception e) {
            failed = true;
            error = String.valueOf(e);
            running = null;
            return false;
        }
        running = null;
        long r = result;
        if (r < 0) {
            long len = -r - 1;
            MemorySegment out = lib.out(handle, len);
            byte[] b = out.toArray(ValueLayout.JAVA_BYTE);
            failed = true;
            error = new String(b, StandardCharsets.UTF_8);
            return false;
        }
        parse(lib.out(handle, r), r);
        return true;
    }

    private static double[] triple(MemorySegment out, long at) {
        return new double[] {out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, at), out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, at + 8), out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, at + 16)};
    }

    private void parse(MemorySegment out, long len) {
        carry.clear();
        boxes.clear();
        pushes.clear();
        rides.clear();
        setbacks.clear();
        resynced.clear();
        lifts.clear();
        contacts.clear();
        for (Structure s : bodies.values()) {
            s.moved = false;
            s.stateChanged = false;
            s.frame = null;
            s.interpFrame = null;
            s.rotNow = null;
            s.rootRot = null;
            s.lodFrames = null;
            s.rotQ = null;
        }
        long p = 0;
        while (p + 3 <= len) {
            int kind = out.get(ValueLayout.JAVA_BYTE, p) & 0xFF;
            int size = out.get(ValueLayout.JAVA_SHORT_UNALIGNED, p + 1) & 0xFFFF;
            long q = p + 3;
            switch (kind) {
                case OUT_PROF -> {
                    int n = out.get(ValueLayout.JAVA_BYTE, q + 4) & 0xFF;
                    long r = q + 5;
                    nativeProf.clear();
                    for (int k = 0; k < n; k++) {
                        int nl = out.get(ValueLayout.JAVA_BYTE, r) & 0xFF;
                        byte[] name = new byte[nl];
                        for (int c = 0; c < nl; c++) {
                            name[c] = out.get(ValueLayout.JAVA_BYTE, r + 1 + c);
                        }
                        double us = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, r + 1 + nl);
                        nativeProf.put(new String(name, StandardCharsets.US_ASCII), us);
                        r += 1 + nl + 8;
                    }
                }
                case OUT_HEADER -> {
                    tick = out.get(ValueLayout.JAVA_INT_UNALIGNED, q);
                    stepUs = out.get(ValueLayout.JAVA_INT_UNALIGNED, q + 4);
                    active = out.get(ValueLayout.JAVA_SHORT_UNALIGNED, q + 8) & 0xFFFF;
                    sleeping = out.get(ValueLayout.JAVA_SHORT_UNALIGNED, q + 10) & 0xFFFF;
                    frozen = out.get(ValueLayout.JAVA_SHORT_UNALIGNED, q + 12) & 0xFFFF;
                    sections = out.get(ValueLayout.JAVA_INT_UNALIGNED, q + 14);
                    stepUsTotal += stepUs;
                    stepUsMax = Math.max(stepUsMax, stepUs);
                    steps++;
                }
                case OUT_BODY_INFO -> {
                    Structure s = bodies.get(out.get(ValueLayout.JAVA_INT_UNALIGNED, q));
                    if (s != null) {
                        s.comX = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 4);
                        s.comY = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 8);
                        s.comZ = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 12);
                        s.mass = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 16);
                        s.radius = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 24);
                        s.infoReceived();
                    }
                }
                case OUT_BODY_POSE -> {
                    Structure s = bodies.get(out.get(ValueLayout.JAVA_INT_UNALIGNED, q));
                    if (s != null) {
                        s.pose(
                            out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 4),
                            out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 12),
                            out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 20),
                            out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 28),
                            out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 32),
                            out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 36),
                            out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 40));
                        s.velocity(
                            out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 44),
                            out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 48),
                            out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 52),
                            out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 56),
                            out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 60),
                            out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 64));
                        int st = out.get(ValueLayout.JAVA_BYTE, q + 68);
                        if (st != s.state) {
                            s.stateChanged = true;
                            s.state(st);
                        }
                        s.moved = true;
                    }
                }
                case OUT_SECTION_REQ -> {
                    int x = out.get(ValueLayout.JAVA_INT_UNALIGNED, q);
                    int y = out.get(ValueLayout.JAVA_INT_UNALIGNED, q + 4);
                    int z = out.get(ValueLayout.JAVA_INT_UNALIGNED, q + 8);
                    requests.add(sectionKey(x, y, z));
                }
                case OUT_CARRY -> {
                    int pid = out.get(ValueLayout.JAVA_INT_UNALIGNED, q);
                    double[] c = new double[9];
                    c[0] = out.get(ValueLayout.JAVA_INT_UNALIGNED, q + 4);
                    c[1] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 8);
                    c[2] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 16);
                    c[3] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 24);
                    c[4] = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 32);
                    c[5] = out.get(ValueLayout.JAVA_BYTE, q + 36);
                    for (int k = 0; k < 3; k++) {
                        c[6 + k] = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 37 + 4L * k);
                    }
                    carry.put(pid, c);
                }
                case OUT_BOX -> {
                    double[] b = new double[7];
                    b[0] = out.get(ValueLayout.JAVA_INT_UNALIGNED, q);
                    b[1] = out.get(ValueLayout.JAVA_SHORT_UNALIGNED, q + 4) & 0xFFFF;
                    b[2] = out.get(ValueLayout.JAVA_BYTE, q + 6);
                    b[3] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 7);
                    b[4] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 15);
                    b[5] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 23);
                    b[6] = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 31);
                    boxes.add(b);
                }
                case OUT_SECTION_EVICT -> {
                    long k = sectionKey(out.get(ValueLayout.JAVA_INT_UNALIGNED, q), out.get(ValueLayout.JAVA_INT_UNALIGNED, q + 4), out.get(ValueLayout.JAVA_INT_UNALIGNED, q + 8));
                    loaded.remove(k);
                    hashes.remove(k);
                    dirty.remove(k);
                }
                case OUT_CONTACTS -> {
                    int id = out.get(ValueLayout.JAVA_INT_UNALIGNED, q);
                    int n = out.get(ValueLayout.JAVA_SHORT_UNALIGNED, q + 4) & 0xFFFF;
                    double[] c = new double[n * 8];
                    long r = q + 6;
                    for (int k = 0; k < n; k++) {
                        c[k * 8] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, r);
                        c[k * 8 + 1] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, r + 8);
                        c[k * 8 + 2] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, r + 16);
                        c[k * 8 + 3] = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, r + 24);
                        c[k * 8 + 4] = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, r + 28);
                        c[k * 8 + 5] = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, r + 32);
                        c[k * 8 + 6] = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, r + 36);
                        c[k * 8 + 7] = out.get(ValueLayout.JAVA_BYTE, r + 40);
                        r += 41;
                    }
                    contacts.put(id, c);
                }
                case OUT_RIDE -> {
                    int pid = out.get(ValueLayout.JAVA_INT_UNALIGNED, q);
                    double[] r = new double[8];
                    for (int k = 0; k < 7; k++) {
                        r[k] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 4 + k * 8L);
                    }
                    r[7] = out.get(ValueLayout.JAVA_BYTE, q + 60);
                    rides.put(pid, r);
                }
                case OUT_BOX_SYNC -> resynced.add(out.get(ValueLayout.JAVA_INT_UNALIGNED, q));
                case OUT_SETBACK -> setbacks.put(out.get(ValueLayout.JAVA_INT_UNALIGNED, q), new Setback(triple(out, q + 4), out.get(ValueLayout.JAVA_INT_UNALIGNED, q + 28), triple(out, q + 32), triple(out, q + 56)));
                case OUT_LIFT -> lifts.put(out.get(ValueLayout.JAVA_INT_UNALIGNED, q), out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 4));
                case OUT_PUSH -> {
                    int pid = out.get(ValueLayout.JAVA_INT_UNALIGNED, q);
                    double[] c = new double[7];
                    c[0] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 4);
                    c[1] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 12);
                    c[2] = out.get(ValueLayout.JAVA_DOUBLE_UNALIGNED, q + 20);
                    c[3] = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 28);
                    c[4] = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 32);
                    c[5] = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 36);
                    c[6] = out.get(ValueLayout.JAVA_BYTE, q + 40);
                    pushes.put(pid, c);
                }
                default -> {
                }
            }
            if (size < 3) {
                break;
            }
            p += size;
        }
    }

    public void close() {
        join();
        if (handle != null) {
            lib.worldFree(handle);
            handle = null;
        }
    }
}
