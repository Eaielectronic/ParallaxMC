package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.model.Models;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.bukkit.entity.Player;
import org.joml.Vector3f;

public final class Aero {
    public static final int SURFACE = 1;
    public static final int LEVI = 2;
    public static final int DRAG = 3;
    public static final float HOT_AIR_UNITS = 1.5f;
    public static final float FILL_TICKS = 180f;
    public static final float LEVI_UNITS = 10f;
    public static final float GYRO_UNITS = 60f;
    public static final float ENVELOPE_DRAG = 0.6f;
    public static float wingLift = 6f;
    public static int burnerRange = 48;

    public static final class Balloon {
        public float cx;
        public float cy;
        public float cz;
        public int capacity;
        public float output;
        public boolean sealed;
        public float amount;
        public float sent = -1f;
        public float temp = 1f;
        public final IntArrayList burners = new IntArrayList();
    }

    public static float heatGain = 0.6f;
    public static float heatMax = 2.5f;

    public float heat(Balloon b, float power) {
        if (b.sealed || b.capacity <= 0) {
            return 1f;
        }
        float h = b.output * power / b.capacity;
        return 1f + heatGain * Math.max(0f, Math.min(heatMax, h - 1f));
    }

    public final List<float[]> els = new ArrayList<>();
    public final IntArrayList leviIdx = new IntArrayList();
    public final IntArrayList burnerIdx = new IntArrayList();
    public int tipA = -1;
    public float tipMin;
    public float tipMax;
    public int tipB = -1;
    public final List<Balloon> balloons = new ArrayList<>();
    public int levitite;
    public int wings;
    public int rudders;
    public int elevators;
    public int gyros;
    public int envelope;
    public int burnerCount;
    public float burner = 0.5f;
    public float sentSteer;
    public float sentPitch;

    private Aero() {
    }

    public static boolean airtight(BlockState st) {
        if (st.getBlock() instanceof SlabBlock || st.getBlock() instanceof TrapDoorBlock) {
            return false;
        }
        return st.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    public static boolean levitite(BlockState st) {
        Block b = st.getBlock();
        return b == Blocks.END_STONE || b == Blocks.END_STONE_BRICKS || b == Blocks.END_STONE_BRICK_SLAB || b == Blocks.END_STONE_BRICK_STAIRS || b == Blocks.END_STONE_BRICK_WALL;
    }

    public static float burnerOutput(BlockState st) {
        Block b = st.getBlock();
        if (b instanceof CampfireBlock) {
            if (st.hasProperty(BlockStateProperties.LIT) && !st.getValue(BlockStateProperties.LIT)) {
                return 0f;
            }
            return b == Blocks.SOUL_CAMPFIRE ? 900f : 500f;
        }
        if (b == Blocks.MAGMA_BLOCK) {
            return 120f;
        }
        return -1f;
    }

    public static boolean gyro(BlockState st) {
        return st.getBlock() == Blocks.LODESTONE;
    }

    public static boolean envelope(BlockState st, byte mat) {
        return (mat & 0xFF) == Mats.WOOL && st.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    public static Aero scan(Structure s) {
        Aero a = new Aero();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int i = 0; i < s.n; i++) {
            minX = Math.min(minX, s.vx[i]);
            minY = Math.min(minY, s.vy[i]);
            minZ = Math.min(minZ, s.vz[i]);
            maxX = Math.max(maxX, s.vx[i]);
            maxY = Math.max(maxY, s.vy[i]);
            maxZ = Math.max(maxZ, s.vz[i]);
        }
        Vector3f fwd = new Vector3f();
        if (s.vehicle != null) {
            for (Vector3f d : s.vehicle.propDir) {
                fwd.add(d);
            }
            fwd.y = 0;
            if (fwd.lengthSquared() > 1e-4f) {
                fwd.normalize();
            } else {
                fwd.set(0);
            }
        }
        Vector3f right = new Vector3f(fwd).cross(0, 1, 0);
        double cmx = 0, cmz = 0, cm = 0;
        for (int i = 0; i < s.n; i++) {
            int mi = s.mats[i] & 0xFF;
            double m = mi < Mats.TABLE.length ? Mats.TABLE[mi][0] : 1000;
            cmx += (s.vx[i] + 0.5) * m;
            cmz += (s.vz[i] + 0.5) * m;
            cm += m;
        }
        float comAlong = cm <= 0 ? 0 : (float) ((cmx / cm) * fwd.x + (cmz / cm) * fwd.z);
        IntArrayList burners = new IntArrayList();
        FloatList outputs = new FloatList();
        for (int i = 0; i < s.n; i++) {
            BlockState st = s.states[i];
            float x = s.vx[i] + 0.5f;
            float y = s.vy[i] + 0.5f;
            float z = s.vz[i] + 0.5f;
            if (envelope(st, s.mats[i])) {
                a.envelope++;
                a.els.add(new float[] {DRAG, 0, x, y, z, 0, 0, 0, 0, 0, 0, ENVELOPE_DRAG, 0});
            }
            if (levitite(st)) {
                a.levitite++;
                a.leviIdx.add(i);
                float units = st.getBlock() instanceof SlabBlock && st.getValue(BlockStateProperties.SLAB_TYPE) != SlabType.DOUBLE ? LEVI_UNITS * 0.5f : LEVI_UNITS;
                a.els.add(new float[] {LEVI, 0, x, y, z, 0, 1, 0, 0, 0, 0, units, 0});
            }
            if (gyro(st)) {
                a.gyros++;
            }
            float out = burnerOutput(st);
            if (out >= 0f) {
                a.burnerCount++;
                a.burnerIdx.add(i);
                if (out > 0f) {
                    burners.add(i);
                    outputs.add(out);
                }
            }
            if (st.getBlock() instanceof SlabBlock && st.getValue(BlockStateProperties.SLAB_TYPE) != SlabType.DOUBLE && !levitite(st)) {
                a.wings++;
                float side = right.lengthSquared() > 0 ? x * right.x + z * right.z : x;
                if (a.tipA < 0 || side < a.tipMin) {
                    a.tipA = i;
                    a.tipMin = side;
                }
                if (a.tipB < 0 || side > a.tipMax) {
                    a.tipB = i;
                    a.tipMax = side;
                }
                a.els.add(new float[] {SURFACE, 0, x, y, z, 0, 1, 0, 0, 0, 0, 0.475f * wingLift, 0.75f});
            } else if (st.getBlock() instanceof TrapDoorBlock) {
                boolean open = st.getValue(BlockStateProperties.OPEN);
                Direction f = st.getValue(BlockStateProperties.HORIZONTAL_FACING);
                float nx = open ? f.getStepX() : 0;
                float ny = open ? 0 : 1;
                float nz = open ? f.getStepZ() : 0;
                int chan = 0;
                float axx = 0, axy = 0, axz = 0;
                if (fwd.lengthSquared() > 0) {
                    float along = x * fwd.x + z * fwd.z - comAlong;
                    float sign = along < 0 ? 1f : -1f;
                    if (open && Math.abs(nx * fwd.x + nz * fwd.z) < 0.3f) {
                        chan = 1;
                        axy = -sign;
                        a.rudders++;
                    } else if (!open) {
                        chan = 2;
                        axx = -right.x * sign;
                        axz = -right.z * sign;
                        a.elevators++;
                    }
                }
                a.els.add(new float[] {SURFACE, chan, x, y, z, nx, ny, nz, axx, axy, axz, 0f, 1.75f});
            }
        }
        if (!burners.isEmpty()) {
            a.findBalloons(s, minX, minY, minZ, maxX, maxY, maxZ, burners, outputs);
        }
        for (Structure.Attach at : s.attach) {
            Models.Model m = Models.all.get(at.model());
            if (m == null || m.lift <= 0 || at.voxel() < 0 || at.voxel() >= s.n) {
                continue;
            }
            Balloon b = new Balloon();
            b.cx = s.vx[at.voxel()] + 0.5f;
            b.cy = s.vy[at.voxel()] + 2.5f;
            b.cz = s.vz[at.voxel()] + 0.5f;
            b.capacity = Math.round(m.lift);
            b.output = m.lift;
            b.sealed = true;
            b.amount = m.lift;
            a.balloons.add(b);
        }
        if (a.els.isEmpty() && a.balloons.isEmpty() && a.gyros == 0) {
            return null;
        }
        return a;
    }

    private void findBalloons(Structure s, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, IntArrayList burners, FloatList outputs) {
        int x0 = minX - 1, y0 = minY - 1, z0 = minZ - 1;
        int w = maxX - minX + 3, h = maxY - minY + 3 + 1, d = maxZ - minZ + 3;
        long cells = (long) w * h * d;
        if (cells > 2_000_000L) {
            return;
        }
        boolean[] wall = new boolean[(int) cells];
        for (int i = 0; i < s.n; i++) {
            if (airtight(s.states[i])) {
                wall[idx(s.vx[i] - x0, s.vy[i] - y0, s.vz[i] - z0, w, d)] = true;
            }
        }
        boolean[] leak = new boolean[(int) cells];
        int[] queue = new int[(int) cells];
        int qh = 0, qt = 0;
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                for (int z = 0; z < d; z++) {
                    if (x == 0 || y >= h - 2 || z == 0 || x == w - 1 || z == d - 1 || y == 0) {
                        int k = idx(x, y, z, w, d);
                        if (!wall[k]) {
                            leak[k] = true;
                            queue[qt++] = k;
                        }
                    }
                }
            }
        }
        int plane = w * d;
        while (qh < qt) {
            int k = queue[qh++];
            int y = k / plane;
            int rem = k % plane;
            int x = rem / d;
            int z = rem % d;
            int[][] from = {{x - 1, y, z}, {x + 1, y, z}, {x, y, z - 1}, {x, y, z + 1}, {x, y - 1, z}};
            for (int[] f : from) {
                if (f[0] < 0 || f[1] < 0 || f[2] < 0 || f[0] >= w || f[1] >= h || f[2] >= d) {
                    continue;
                }
                int j = idx(f[0], f[1], f[2], w, d);
                if (!wall[j] && !leak[j]) {
                    leak[j] = true;
                    queue[qt++] = j;
                }
            }
        }
        int[] comp = new int[(int) cells];
        Arrays.fill(comp, -1);
        List<int[]> stats = new ArrayList<>();
        for (int k = 0; k < cells; k++) {
            if (wall[k] || leak[k] || comp[k] >= 0) {
                continue;
            }
            int id = stats.size();
            long sx = 0, sy = 0, sz = 0;
            int count = 0;
            qh = 0;
            qt = 0;
            queue[qt++] = k;
            comp[k] = id;
            while (qh < qt) {
                int c = queue[qh++];
                int y = c / plane;
                int rem = c % plane;
                int x = rem / d;
                int z = rem % d;
                sx += x;
                sy += y;
                sz += z;
                count++;
                int[][] nb = {{x - 1, y, z}, {x + 1, y, z}, {x, y - 1, z}, {x, y + 1, z}, {x, y, z - 1}, {x, y, z + 1}};
                for (int[] f : nb) {
                    if (f[0] < 0 || f[1] < 0 || f[2] < 0 || f[0] >= w || f[1] >= h || f[2] >= d) {
                        continue;
                    }
                    int j = idx(f[0], f[1], f[2], w, d);
                    if (!wall[j] && !leak[j] && comp[j] < 0) {
                        comp[j] = id;
                        queue[qt++] = j;
                    }
                }
            }
            stats.add(new int[] {count, (int) sx, (int) sy, (int) sz});
        }
        if (stats.isEmpty()) {
            return;
        }
        Balloon[] found = new Balloon[stats.size()];
        for (int bi = 0; bi < burners.size(); bi++) {
            int i = burners.getInt(bi);
            int bx = s.vx[i] - x0, by = s.vy[i] - y0, bz = s.vz[i] - z0;
            for (int y = by + 1; y < h && y <= by + burnerRange; y++) {
                int k = idx(bx, y, bz, w, d);
                if (wall[k]) {
                    break;
                }
                if (comp[k] >= 0) {
                    int c = comp[k];
                    if (found[c] == null) {
                        int[] st = stats.get(c);
                        Balloon b = new Balloon();
                        b.capacity = st[0];
                        b.cx = st[1] / (float) st[0] + x0 + 0.5f;
                        b.cy = st[2] / (float) st[0] + y0 + 0.5f;
                        b.cz = st[3] / (float) st[0] + z0 + 0.5f;
                        found[c] = b;
                        balloons.add(b);
                    }
                    found[c].output += outputs.get(bi);
                    found[c].burners.add(i);
                    break;
                }
            }
        }
    }

    private static int idx(int x, int y, int z, int w, int d) {
        return (y * w + x) * d + z;
    }

    public void send(Structure s, Cmd c) {
        c.u8(23).i32(s.id).u16(els.size());
        for (float[] e : els) {
            c.u8((int) e[0]).u8((int) e[1]);
            for (int k = 2; k < 13; k++) {
                c.f32(e[k]);
            }
        }
        c.u16(balloons.size());
        for (Balloon b : balloons) {
            c.f32(b.cx).f32(b.cy).f32(b.cz).f32(b.amount * HOT_AIR_UNITS * b.temp);
            b.sent = b.amount * b.temp;
        }
        c.f32(gyros * GYRO_UNITS);
    }

    public void tick(Structure s, Cmd c) {
        for (int i = 0; i < balloons.size(); i++) {
            Balloon b = balloons.get(i);
            if (b.sealed) {
                continue;
            }
            float target = Math.min(b.output, b.capacity) * burner;
            float diff = target - b.amount;
            float rate = Math.max(1f, Math.min(4f, b.capacity <= 0 ? 1f : b.output * burner / b.capacity));
            float nudge = diff / FILL_TICKS * (diff > 0 ? rate : 1f);
            float x = diff / (b.capacity * 0.05f);
            nudge *= 1f + 5f / (1f + 3f * x * x);
            b.amount = Math.max(0f, b.amount + nudge);
            b.temp += (heat(b, burner) - b.temp) / (FILL_TICKS * 1.5f);
            float eff = b.amount * b.temp;
            if (Math.abs(eff - b.sent) > Math.max(0.25f, b.capacity * 0.002f)) {
                c.u8(24).i32(s.id).u16(i).f32(eff * HOT_AIR_UNITS);
                b.sent = eff;
            }
        }
    }

    public void control(Structure s, Cmd c, float steer, float pitch) {
        if (rudders + elevators == 0) {
            return;
        }
        if (steer != sentSteer || pitch != sentPitch) {
            c.u8(25).i32(s.id).f32(steer).f32(pitch).f32(0f);
            sentSteer = steer;
            sentPitch = pitch;
        }
    }

    public void inherit(Aero old) {
        if (old == null) {
            return;
        }
        burner = old.burner;
        float total = 0;
        int cap = 0;
        for (Balloon b : old.balloons) {
            if (!b.sealed) {
                total += b.amount;
            }
        }
        for (Balloon b : balloons) {
            if (!b.sealed) {
                cap += b.capacity;
            }
        }
        if (cap <= 0) {
            return;
        }
        for (Balloon b : balloons) {
            if (!b.sealed) {
                b.amount = Math.min(b.capacity, total * b.capacity / cap);
            }
        }
    }

    public boolean hasHotAir() {
        for (Balloon b : balloons) {
            if (!b.sealed) {
                return true;
            }
        }
        return false;
    }

    public float lift() {
        float t = 0;
        for (Balloon b : balloons) {
            t += b.amount * HOT_AIR_UNITS;
        }
        return t;
    }

    public int capacity() {
        int t = 0;
        for (Balloon b : balloons) {
            if (!b.sealed) {
                t += b.capacity;
            }
        }
        return t;
    }

    public float amount() {
        float t = 0;
        for (Balloon b : balloons) {
            if (!b.sealed) {
                t += b.amount;
            }
        }
        return t;
    }

    public String summary() {
        List<String> parts = new ArrayList<>();
        if (capacity() > 0) {
            parts.add(Lang.f("engine.aero.balloon_air", Math.round(amount()), capacity()));
        }
        int sealed = 0;
        for (Balloon b : balloons) {
            if (b.sealed) {
                sealed++;
            }
        }
        if (sealed > 0) {
            parts.add(sealed + Lang.raw("engine.aero.ballon_gonfle"));
        }
        if (burnerCount > 0) {
            parts.add(burnerCount + Lang.raw("engine.aero.bruleur"));
        }
        if (levitite > 0) {
            parts.add(levitite + Lang.raw("engine.aero.levitite"));
        }
        if (wings > 0) {
            parts.add(Lang.f("engine.aero.count_wings", wings));
        }
        if (rudders > 0) {
            parts.add(Lang.f("engine.aero.count_rudders", rudders));
        }
        if (elevators > 0) {
            parts.add(Lang.f("engine.aero.count_elevators", elevators));
        }
        if (gyros > 0) {
            parts.add(Lang.f("engine.aero.count_gyros", gyros));
        }
        if (envelope > 0) {
            parts.add(Lang.f("engine.aero.count_envelopes", envelope));
        }
        return String.join(", ", parts);
    }

    private static final float[][] PRESSURE = {
        {-38.366277f, 1.5f, -0.006f},
        {63f, 1f, -0.004f},
        {263f, 0.449329f, -0.001797f},
        {280f, 0.419786f, -0.001679f},
        {320f, 0f, -0.020989f},
    };

    public static float pressure(double yy) {
        float y = (float) yy;
        if (y <= PRESSURE[0][0]) {
            return PRESSURE[0][1];
        }
        for (int i = 0; i + 1 < PRESSURE.length; i++) {
            float x0 = PRESSURE[i][0], v0 = PRESSURE[i][1], s0 = PRESSURE[i][2];
            float x1 = PRESSURE[i + 1][0], v1 = PRESSURE[i + 1][1], s1 = PRESSURE[i + 1][2];
            if (y <= x1) {
                float h = x1 - x0;
                float t = (y - x0) / h;
                float t2 = t * t;
                float t3 = t2 * t;
                float v = (2 * t3 - 3 * t2 + 1) * v0 + (t3 - 2 * t2 + t) * h * s0 + (-2 * t3 + 3 * t2) * v1 + (t3 - t2) * h * s1;
                return Math.max(0f, Math.min(1.5f, v));
            }
        }
        return 0f;
    }

    public float potential() {
        float potential = 0;
        for (Balloon b : balloons) {
            potential += (b.sealed ? b.capacity : Math.min(b.capacity, b.output)) * HOT_AIR_UNITS * heat(b, 1f);
        }
        return potential;
    }

    public float temperature() {
        float t = 0;
        int n = 0;
        for (Balloon b : balloons) {
            if (!b.sealed) {
                t += b.temp;
                n++;
            }
        }
        return n == 0 ? 1f : t / n;
    }

    public float liftTonnes(Structure s) {
        return potential() + Math.min(levitite * LEVI_UNITS, s.mass / 1000f);
    }

    public String builder(Structure s) {
        StringBuilder sb = new StringBuilder();
        float mass = s.mass / 1000f;
        float potential = potential();
        float levi = levitite * LEVI_UNITS;
        if (capacity() > 0 || potential > 0) {
            sb.append(Lang.f("engine.aero.balloon_capacity", capacity(), potential));
        } else if (envelope > 0) {
            sb.append(envelope).append(Lang.raw("engine.aero.laine_pas_poche_chauffee_ferme"));
        }
        if (levi > 0) {
            sb.append(sb.length() > 0 ? " · " : "").append(String.format(Lang.raw("engine.aero.levitite_2"), levi));
        }
        if (wings > 0) {
            sb.append(sb.length() > 0 ? " · " : "").append(Lang.f("engine.aero.count_wings", wings));
        }
        if (rudders + elevators > 0) {
            sb.append(sb.length() > 0 ? " · " : "").append(Lang.f("engine.aero.count_surfaces", rudders + elevators));
        }
        if (gyros > 0) {
            sb.append(sb.length() > 0 ? " · " : "").append(gyros).append(" gyro");
        }
        float lift = potential + Math.min(levi, mass);
        if (lift > 0) {
            sb.append(sb.length() > 0 ? " · " : "").append(lift >= mass ? "peut voler" : String.format("manque %.0f t", mass - lift));
        }
        return sb.toString();
    }

    public static void hud(Player p, Structure s) {
        Aero a = s.aero;
        StringBuilder sb = new StringBuilder();
        if (a.hasHotAir()) {
            sb.append(String.format(Lang.raw("engine.aero.bruleur_air_chaud_chaleur"), Math.round(a.burner * 100), Math.round(a.amount()), a.capacity(), a.temperature()));
        }
        if (a.levitite > 0) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append(Lang.raw("engine.aero.levitite_3")).append(a.levitite);
        }
        if (sb.length() > 0) {
            sb.append(" · ");
        }
        float lift = a.lift() * pressure(s.py) + Math.min(a.levitite * LEVI_UNITS, s.mass / 1000f);
        sb.append(String.format(Lang.raw("engine.aero.lift_line"), lift, s.mass / 1000f, (int) Math.floor(s.py), pressure(s.py)));
        Vector3f w = Wind.at(s.px, s.py, s.pz, s.world.tick);
        float ws = w.length();
        if (ws > 0.3f) {
            sb.append(String.format(Lang.raw("engine.aero.vent_vers"), ws, Wind.compass((float) Math.toDegrees(Math.atan2(w.z, w.x)))));
        }
        p.sendActionBar(Component.text(sb.toString(), lift >= s.mass / 1000f ? NamedTextColor.AQUA : NamedTextColor.GOLD));
    }

    public static final class FloatList {
        private float[] v = new float[8];
        private int n;

        public void add(float f) {
            if (n == v.length) {
                v = Arrays.copyOf(v, n * 2);
            }
            v[n++] = f;
        }

        public float get(int i) {
            return v[i];
        }
    }
}
