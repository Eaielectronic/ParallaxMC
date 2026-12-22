package com.parallaxmc.engine;

import com.parallaxmc.engine.nms.Kinds;
import com.parallaxmc.engine.model.Models;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.physics.Aero;
import com.parallaxmc.engine.physics.Behavior;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.Collision;
import com.parallaxmc.engine.physics.Mats;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.physics.Vehicle;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Structure {
    public static final int DYNAMIC = 0;
    public static final int KINEMATIC = 1;
    public static final int FIXED = 2;

    public static final int F_BUOYANCY = 1;
    public static final int F_CCD = 2;
    public static final int F_LOCK_ROT = 4;
    public static final int F_NO_CARRY = 8;
    public static final int F_ROUND = 16;
    public static final int F_THIN = 32;

    public final int id;
    public final SimWorld world;
    public final String name;
    public final int n;
    public final short[] vx;
    public final short[] vy;
    public final short[] vz;
    public final BlockState[] states;
    public final byte[] orient;
    public final byte[] mats;
    public int[] visible;
    public int[] exposed;
    public Vector3f[] unitScale;
    public int[] displayIds;
    public int[] riderIds;
    public DisplayPart[] parts = new DisplayPart[0];
    public boolean[] hidden;
    public final List<Attach> attach = new ArrayList<>();
    public final int rootId;
    public VecDeltaCodec codec;
    public int codecAge;
    public boolean exact;
    public float throttle;
    public float steer;
    public Frame animFrame;
    public Long2IntOpenHashMap cellMap;

    public record Attach(int voxel, String model, int dir) {
    }


    public final long[] pocket;
    public LongOpenHashSet pocketWorld;
    private LongOpenHashSet pocketSet;
    public int pocketTick;
    public Long2IntOpenHashMap pocketSeen;
    public boolean solid;
    public boolean solidChanged;
    public int sleepTicks;
    public long[] solidPos = new long[0];
    public int[] solidVoxel = new int[0];
    public BlockState[] solidStates = new BlockState[0];
    public long[] prevSolidPos = new long[0];
    public int[] allIds;
    public final Vehicle vehicle;
    public Aero aero;
    public int kind;
    public int flags;
    public float gravityScale = 1f;
    public float linearDamping;
    public float angularDamping;
    public Behavior behavior;

    public float comX;
    public float comY;
    public float comZ;
    public float mass;
    public float radius;
    public boolean hasInfo;
    public double earDistance;

    public double px;
    public double py;
    public double pz;
    public float qx;
    public float qy;
    public float qz;
    public float qw = 1f;
    public float lx;
    public float ly;
    public float lz;
    public float ax;
    public float ay;
    public float az;
    public int state = -1;

    public boolean moved;
    public boolean stateChanged;
    public float sentQx;
    public float sentQy;
    public float sentQz;
    public float sentQw = 1f;
    public int interp = -1;
    public long rotFrames;
    public Frame frame;
    public Packet<? super ClientGamePacketListener> rootMove;
    public Frame rootRot;
    public Quaternionf rotQ;
    public Frame rotNow;
    public Frame interpFrame;
    public final Set<Observer> viewers = new HashSet<>();
    public final Map<String, String> data = new LinkedHashMap<>();
    public Object handle;
    public Structure successor;
    public double[] spawnPose;

    public Structure(int id, SimWorld world, String name, int kind, int flags, List<short[]> voxels, List<BlockState> states) {
        this(id, world, name, kind, flags, voxels, states, List.of());
    }

    public Structure(int id, SimWorld world, String name, int kind, int flags, List<short[]> voxels, List<BlockState> states, List<Attach> extra) {
        this(id, world, name, kind, flags, voxels, states, extra, -1, null);
    }

    public int holdSolid;
    public int plot = -1;
    public float pax;
    public float plx;
    public float ply;
    public float plz;
    public float pay;
    public float paz;
    public int batch = 1;
    public Vector3f spinAxis;
    public Vector3f spinCenter;
    public float spinPhi;
    public boolean wheelMode;
    public int lastRotTick = -1000;
    public int turnTick = -1000;
    public float tqx;
    public float tqy;
    public float tqz;
    public float tqw = 1f;
    public Int2ObjectOpenHashMap<Frame> lodFrames;
    public List<Observer> adopt;
    public IntOpenHashSet adoptKnown;
    Long2IntOpenHashMap reuse;

    public Structure(int id, SimWorld world, String name, int kind, int flags, List<short[]> voxels, List<BlockState> states, List<Attach> extra, int reuseRoot, Long2IntOpenHashMap reuseIds) {
        this.id = id;
        this.world = world;
        this.name = name;
        this.kind = kind;
        this.flags = flags;
        this.n = voxels.size();
        this.vx = new short[n];
        this.vy = new short[n];
        this.vz = new short[n];
        this.states = new BlockState[n];
        this.orient = new byte[n];
        this.mats = new byte[n];
        Set<Long> occupied = new HashSet<>(n * 2);
        for (int i = 0; i < n; i++) {
            short[] v = voxels.get(i);
            vx[i] = v[0];
            vy[i] = v[1];
            vz[i] = v[2];
            this.states[i] = states.get(i);
            orient[i] = v.length > 3 ? (byte) v[3] : 0;
            mats[i] = (byte) Mats.of(states.get(i).getBukkitMaterial());
            occupied.add(key(v[0], v[1], v[2]));
        }
        rootId = reuseRoot >= 0 ? reuseRoot : Kinds.nextId(world.world);
        pocket = Pocket.compute(occupied, n, vx, vy, vz, bounds(0));
        vehicle = Vehicle.scan(this.states);
        attach.addAll(extra);
        aero = Aero.scan(this);
        reuse = reuseIds;
        style();
        reuse = null;
    }

    public float wheelSpin() {
        if (spinAxis == null) {
            return 0f;
        }
        Vector3f w = quat().transformInverse(new Vector3f(ax, ay, az));
        return w.dot(spinAxis);
    }

    public boolean centeredWheel() {
        return spinCenter != null && Math.abs(spinCenter.x - comX) < 0.05f && Math.abs(spinCenter.y - comY) < 0.05f && Math.abs(spinCenter.z - comZ) < 0.05f;
    }

    public Long2IntOpenHashMap cells() {
        if (cellMap == null) {
            cellMap = new Long2IntOpenHashMap(n * 2);
            cellMap.defaultReturnValue(-1);
            for (int i = 0; i < n; i++) {
                cellMap.put(key(vx[i], vy[i], vz[i]), i);
            }
        }
        return cellMap;
    }

    public interface Decor {
        boolean wants(BlockState st);

        boolean hides(BlockState st);

        List<Models.PartDef> parts(Structure s, int i);
    }

    public static Decor decor;

    private int[] boundsCache;

    public int[] bounds(int margin) {
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            x0 = Math.min(x0, vx[i]);
            y0 = Math.min(y0, vy[i]);
            z0 = Math.min(z0, vz[i]);
            x1 = Math.max(x1, vx[i]);
            y1 = Math.max(y1, vy[i]);
            z1 = Math.max(z1, vz[i]);
        }
        return new int[] {x0 - margin, y0 - margin, z0 - margin, x1 + margin, y1 + margin, z1 + margin};
    }

    public int[] bounds() {
        int[] b = boundsCache;
        if (b == null || b[6] != n) {
            int[] r = bounds(1);
            b = new int[] {r[0], r[1], r[2], r[3], r[4], r[5], n};
            boundsCache = b;
        }
        return b;
    }

    private void decorate(List<DisplayPart> ps) {
        Structure.Decor d = decor;
        if (d == null) {
            return;
        }
        for (int i = 0; i < n; i++) {
            if (!d.wants(states[i])) {
                continue;
            }
            List<Models.PartDef> defs = d.parts(this, i);
            if (defs == null || defs.isEmpty()) {
                continue;
            }
            for (Models.PartDef def : defs) {
                Vector3f center = new Vector3f(def.from).add(def.to).mul(0.5f);
                Vector3f tg = def.rot.transform(center.sub(def.origin)).add(def.origin).add(vx[i], vy[i], vz[i]);
                DisplayPart made = new DisplayPart(def, tg, new Quaternionf(def.rot), new Vector3f(def.to).sub(def.from).absolute(), new Vector3f(tg), new Vector3f(def.axis));
                made.voxel = i;
                ps.add(made);
            }
            if (d.hides(states[i])) {
                hidden[i] = true;
            }
        }
    }

    public void style() {
        List<Structure.Attach> all = new ArrayList<>(attach);
        Set<Integer> explicit = new HashSet<>();
        for (Structure.Attach a : attach) {
            explicit.add(a.voxel());
        }
        if (vehicle != null) {
            for (int i : vehicle.props) {
                if (!explicit.contains(i) && states[i].is(Blocks.OBSERVER)) {
                    all.add(new Attach(i, "propeller", -1));
                }
            }
            for (int i : vehicle.rudders) {
                if (!explicit.contains(i)) {
                    all.add(new Attach(i, "rudder", -1));
                }
            }
        }
        hidden = new boolean[n];
        spinAxis = null;
        spinCenter = null;
        List<DisplayPart> ps = new ArrayList<>();
        for (Structure.Attach a : all) {
            Models.Model m = Models.all.get(a.model());
            if (m == null && Models.dynamic != null) {
                m = Models.dynamic.apply(a.model());
            }
            if (m == null || a.voxel() >= n) {
                continue;
            }
            Vector3f anchor = new Vector3f();
            float c = 0f;
            Quaternionf rf = new Quaternionf();
            if (a.voxel() >= 0) {
                anchor.set(vx[a.voxel()], vy[a.voxel()], vz[a.voxel()]);
                c = 0.5f;
                if (m.facing) {
                    rf = a.dir() >= 0 ? Models.facing(Direction.from3DDataValue(a.dir())) : Models.facing(states[a.voxel()]);
                }
                if (m.replace) {
                    hidden[a.voxel()] = true;
                }
            } else if (m.replace) {
                Arrays.fill(hidden, true);
            }
            Vector3f cc = new Vector3f(c, c, c);
            for (Models.PartDef d : m.parts) {
                Vector3f base = d.item != null ? new Vector3f(d.from).add(d.to).mul(0.5f) : new Vector3f(d.from);
                Vector3f tm = d.rot.transform(base.sub(d.origin)).add(d.origin);
                Vector3f tg = rf.transform(tm.sub(cc)).add(cc).add(anchor);
                Quaternionf rg = new Quaternionf(rf).mul(d.rot);
                Vector3f pv = rf.transform(new Vector3f(d.pivot).sub(cc)).add(cc).add(anchor);
                Vector3f ax = rf.transform(new Vector3f(d.axis));
                Vector3f sc = new Vector3f(d.to).sub(d.from).absolute();
                DisplayPart made = new DisplayPart(d, tg, rg, sc, pv, ax);
                made.voxel = a.voxel();
                ps.add(made);
            }
        }
        decorate(ps);
        if ((flags & F_ROUND) != 0 && n >= 4 && n <= 400 && all.isEmpty()) {
            RoundWheel.apply(this, ps);
        }
        List<Integer> vis = new ArrayList<>();
        Long2IntOpenHashMap occ = cells();
        for (int i = 0; i < n; i++) {
            if (hidden[i]) {
                continue;
            }
            if (!coversAt(occ, vx[i] + 1, vy[i], vz[i]) || !coversAt(occ, vx[i] - 1, vy[i], vz[i])
                || !coversAt(occ, vx[i], vy[i] + 1, vz[i]) || !coversAt(occ, vx[i], vy[i] - 1, vz[i])
                || !coversAt(occ, vx[i], vy[i], vz[i] + 1) || !coversAt(occ, vx[i], vy[i], vz[i] - 1)) {
                vis.add(i);
            }
        }
        exposed = vis.stream().mapToInt(Integer::intValue).toArray();
        boolean[] isExposed = new boolean[n];
        for (int i : exposed) {
            isExposed[i] = true;
        }
        boolean[] used = new boolean[n];
        List<Integer> units = new ArrayList<>();
        List<Vector3f> scales = new ArrayList<>();
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (a, b) -> vy[a] != vy[b] ? vy[a] - vy[b] : vz[a] != vz[b] ? vz[a] - vz[b] : vx[a] - vx[b]);
        for (int i : order) {
            if (used[i] || hidden[i]) {
                continue;
            }
            if (!BlockShapes.uniform(states[i]) || o(i) != 0) {
                used[i] = true;
                if (isExposed[i]) {
                    units.add(i);
                    scales.add(new Vector3f(1, BlockShapes.liquidHeight(states[i]), 1));
                }
                continue;
            }
            int w = 1;
            while (w < 8 && same(occ, used, vx[i] + w, vy[i], vz[i], states[i])) {
                w++;
            }
            int d = 1;
            grow:
            while (d < 8) {
                for (int x = 0; x < w; x++) {
                    if (!same(occ, used, vx[i] + x, vy[i], vz[i] + d, states[i])) {
                        break grow;
                    }
                }
                d++;
            }
            int h = 1;
            growY:
            while (h < 8) {
                for (int x = 0; x < w; x++) {
                    for (int z = 0; z < d; z++) {
                        if (!same(occ, used, vx[i] + x, vy[i] + h, vz[i] + z, states[i])) {
                            break growY;
                        }
                    }
                }
                h++;
            }
            boolean show = false;
            for (int x = 0; x < w; x++) {
                for (int y = 0; y < h; y++) {
                    for (int z = 0; z < d; z++) {
                        int j = occ.get(key(vx[i] + x, vy[i] + y, vz[i] + z));
                        used[j] = true;
                        show |= isExposed[j];
                    }
                }
            }
            if (show) {
                units.add(i);
                scales.add(new Vector3f(w, h, d));
            }
        }
        visible = new int[units.size()];
        unitScale = scales.toArray(new Vector3f[0]);
        displayIds = new int[units.size()];
        for (int i = 0; i < visible.length; i++) {
            visible[i] = units.get(i);
            long rk = key(vx[visible[i]], vy[visible[i]], vz[visible[i]]);
            displayIds[i] = reuse != null && reuse.containsKey(rk) ? reuse.get(rk) : Kinds.nextId(world.world);
        }
        parts = ps.toArray(new DisplayPart[0]);
        riderIds = Arrays.copyOf(displayIds, displayIds.length + parts.length);
        for (int i = 0; i < parts.length; i++) {
            parts[i].id = Kinds.nextId(world.world);
            riderIds[displayIds.length + i] = parts[i].id;
        }
        allIds = Arrays.copyOf(riderIds, riderIds.length + 1);
        allIds[riderIds.length] = rootId;
    }

    private boolean same(Long2IntOpenHashMap occ, boolean[] used, int x, int y, int z, BlockState st) {
        int j = occ.get(key(x, y, z));
        return j >= 0 && !used[j] && !hidden[j] && (orient[j] & 0x1F) == 0 && states[j] == st;
    }

    private boolean coversAt(Long2IntOpenHashMap occ, int x, int y, int z) {
        int j = occ.get(key(x, y, z));
        return j >= 0 && !hidden[j] && states[j].isSolidRender();
    }

    public int quarterTurns() {
        double yaw = Math.atan2(2.0 * (qw * qy + qx * qz), 1.0 - 2.0 * (qy * qy + qx * qx));
        return (int) Math.round(yaw / (Math.PI / 2));
    }

    public boolean aligned() {
        Quaternionf snap = new Quaternionf().rotateY((float) (quarterTurns() * Math.PI / 2));
        float dot = Math.abs(snap.x * qx + snap.y * qy + snap.z * qz + snap.w * qw);
        if (dot < (float) Math.cos(Math.toRadians(1.5) / 2)) {
            return false;
        }
        double[] o = new double[3];
        localToWorld(-comX, -comY, -comZ, px, py, pz, snap.x, snap.y, snap.z, snap.w, o);
        for (double c : o) {
            if (Math.abs(c - Math.rint(c)) > 0.03) {
                return false;
            }
        }
        return true;
    }

    public int seatCount() {
        int c = 0;
        for (int i = 0; i < n; i++) {
            if (BlockShapes.isSeat(states[i])) {
                c++;
            }
        }
        return c;
    }

    public boolean styled() {
        return parts.length > 0 || visible.length == 0;
    }

    public Vector3f partTranslation(DisplayPart p, Quaternionf q) {
        Vector3f t = new Vector3f(p.t);
        if (p.angle != 0f) {
            p.spin().transform(t.sub(p.pivot)).add(p.pivot);
        }
        return q.transform(t.sub(comX, comY, comZ));
    }

    public Quaternionf partRotation(DisplayPart p, Quaternionf q) {
        return new Quaternionf(q).mul(p.spin()).mul(p.r);
    }


    public Vector3f translation(int i, Quaternionf q, boolean passengers) {
        if (!passengers) {
            return Orient.rot(q, o(i)).transform(new Vector3f(-0.5f, -0.5f, -0.5f));
        }
        return Orient.translation(o(i), vx[i], vy[i], vz[i], comX, comY, comZ, q);
    }

    public static final int ANCHOR = 0x40;

    public int o(int i) {
        return orient[i] & 0x1F;
    }

    public boolean anchored(int i) {
        return (orient[i] & ANCHOR) != 0;
    }

    public Quaternionf rot(int i, Quaternionf q) {
        return Orient.rot(q, o(i));
    }

    public boolean anyOrient() {
        for (byte o : orient) {
            if ((o & 0x1F) != 0) {
                return true;
            }
        }
        return false;
    }

    public static long key(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF) << 42) | ((long) (y & 0x1FFFFF) << 21) | (z & 0x1FFFFF);
    }

    private static int unpack(long v) {
        int i = (int) (v & 0x1FFFFF);
        return (i & 0x100000) != 0 ? i - 0x200000 : i;
    }

    public static int kx(long k) {
        return unpack(k >>> 42);
    }

    public static int ky(long k) {
        return unpack(k >>> 21);
    }

    public static int kz(long k) {
        return unpack(k);
    }

    public void writeCreate(Cmd c, double ox, double oy, double oz, Quaternionf rot) {
        c.u8(Cmd.BODY_CREATE).i32(id).u8(kind).u8(flags).f64(ox).f64(oy).f64(oz).f32(rot.x).f32(rot.y).f32(rot.z).f32(rot.w).i32(n);
        for (int i = 0; i < n; i++) {
            c.u16(vx[i]).u16(vy[i]).u16(vz[i]).u16((mats[i] & 0xFF) | BlockShapes.shapeBits(states[i], o(i)));
        }
        int[] shaped = new int[n];
        int count = 0;
        BitSet defined = new BitSet();
        for (int i = 0; i < n; i++) {
            if (BlockShapes.ghost(states[i])) {
                continue;
            }
            int sid = Collision.id(states[i], o(i));
            if (sid < Collision.FIRST) {
                continue;
            }
            if (!defined.get(sid)) {
                defined.set(sid);
                Collision.define(c, sid);
            }
            shaped[count++] = i;
        }
        if (count > 0) {
            c.u8(Cmd.BODY_SHAPES).i32(id).i32(count);
            for (int k = 0; k < count; k++) {
                int i = shaped[k];
                c.u16(vx[i]).u16(vy[i]).u16(vz[i]).u16(Collision.id(states[i], o(i)));
            }
        }
        if (gravityScale != 1f) {
            c.body(Cmd.BODY_GRAVITY, id).f32(gravityScale);
        }
        if (linearDamping != 0f || angularDamping != 0f) {
            c.body(Cmd.BODY_DAMPING, id).f32(linearDamping).f32(angularDamping);
        }
    }

    public Structure current() {
        Structure s = this;
        while (s.successor != null) {
            s = s.successor;
        }
        return s;
    }

    public void inherit(Structure o) {
        data.putAll(o.data);
        px = o.px;
        py = o.py;
        pz = o.pz;
        qx = o.qx;
        qy = o.qy;
        qz = o.qz;
        qw = o.qw;
        lx = o.lx;
        ly = o.ly;
        lz = o.lz;
        ax = o.ax;
        ay = o.ay;
        az = o.az;
        hasInfo = o.hasInfo;
        state = o.state;
        comX = o.comX;
        comY = o.comY;
        comZ = o.comZ;
        mass = o.mass;
        radius = o.radius;
        sentQx = o.sentQx;
        sentQy = o.sentQy;
        sentQz = o.sentQz;
        sentQw = o.sentQw;
        interp = o.interp;
        exact = o.exact;
        codec = o.codec;
        codecAge = o.codecAge;
        throttle = o.throttle;
        steer = o.steer;
        sleepTicks = o.sleepTicks;
        holdSolid = o.holdSolid;
        earDistance = o.earDistance;
    }

    public void pose(double px, double py, double pz, float qx, float qy, float qz, float qw) {
        this.px = px;
        this.py = py;
        this.pz = pz;
        this.qx = qx;
        this.qy = qy;
        this.qz = qz;
        this.qw = qw;
    }

    public void velocity(float lx, float ly, float lz, float ax, float ay, float az) {
        this.lx = lx;
        this.ly = ly;
        this.lz = lz;
        this.ax = ax;
        this.ay = ay;
        this.az = az;
    }

    public void infoReceived() {
        hasInfo = true;
    }

    public void state(int st) {
        state = st;
    }

    public void plot(int p) {
        plot = p;
    }

    public void sleepTicks(int ticks) {
        sleepTicks = ticks;
    }

    public void sleepTick() {
        sleepTicks++;
    }

    public void solidChanged(boolean changed) {
        solidChanged = changed;
    }

    public void solidCells(long[] pos, int[] voxel, BlockState[] states) {
        solidPos = pos;
        solidStates = states;
        solidVoxel = voxel;
    }

    public boolean pocketed(int x, int y, int z) {
        if (pocketSet == null) {
            pocketSet = new LongOpenHashSet(pocket);
        }
        return pocketSet.contains(key(x, y, z));
    }

    public void solidify(long[] pos, int[] voxel, BlockState[] states) {
        solid = world.mark(this, true);
        solidCells(pos, voxel, states);
    }

    public void settleSolid() {
        solid = world.mark(this, solidPos.length > 0);
        solidChanged = solid;
    }

    public void unsolidify() {
        prevSolidPos = solidPos;
        solid = world.mark(this, false);
        solidPos = new long[0];
        solidStates = new BlockState[0];
    }

    public void forgetSolid() {
        solid = world.mark(this, false);
        solidPos = new long[0];
    }

    public Quaternionf quat() {
        return new Quaternionf(qx, qy, qz, qw);
    }

    public boolean rotatedSinceSent(float eps) {
        float d = Math.abs(qx * sentQx + qy * sentQy + qz * sentQz + qw * sentQw);
        return d < 1f - eps;
    }

    public void markRotationSent() {
        sentQx = qx;
        sentQy = qy;
        sentQz = qz;
        sentQw = qw;
    }

    public void center(int i, double[] out) {
        center(i, px, py, pz, qx, qy, qz, qw, out);
    }

    public void center(int i, double ppx, double ppy, double ppz, float rx, float ry, float rz, float rw, double[] out) {
        float x = vx[i] + 0.5f - comX;
        float y = vy[i] + 0.5f - comY;
        float z = vz[i] + 0.5f - comZ;
        localToWorld(x, y, z, ppx, ppy, ppz, rx, ry, rz, rw, out);
    }

    public static void localToWorld(float x, float y, float z, double ppx, double ppy, double ppz, float rx, float ry, float rz, float rw, double[] out) {
        float tx = 2f * (ry * z - rz * y);
        float ty = 2f * (rz * x - rx * z);
        float tz = 2f * (rx * y - ry * x);
        out[0] = ppx + x + rw * tx + (ry * tz - rz * ty);
        out[1] = ppy + y + rw * ty + (rz * tx - rx * tz);
        out[2] = ppz + z + rw * tz + (rx * ty - ry * tx);
    }

    public double[] localBox(double x0, double y0, double z0, double x1, double y1, double z1) {
        double[] lp = new double[3];
        double[] out = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int k = 0; k < 8; k++) {
            localGridOfWorld((k & 1) == 0 ? x0 : x1, (k & 2) == 0 ? y0 : y1, (k & 4) == 0 ? z0 : z1, lp);
            for (int a = 0; a < 3; a++) {
                out[a] = Math.min(out[a], lp[a]);
                out[a + 3] = Math.max(out[a + 3], lp[a]);
            }
        }
        return out;
    }

    public void localGridOfWorld(double wx, double wy, double wz, double[] out) {
        Vector3f d = new Quaternionf(qx, qy, qz, qw).conjugate().transform(new Vector3f((float) (wx - px), (float) (wy - py), (float) (wz - pz)));
        out[0] = d.x + comX;
        out[1] = d.y + comY;
        out[2] = d.z + comZ;
    }

    public void worldOfLocalGrid(float gx, float gy, float gz, double[] out) {
        localToWorld(gx - comX, gy - comY, gz - comZ, px, py, pz, qx, qy, qz, qw, out);
    }

    public float[] predictedRotation(float dt) {
        float hx = ax * dt * 0.5f;
        float hy = ay * dt * 0.5f;
        float hz = az * dt * 0.5f;
        float nx = qx + (hx * qw + hy * qz - hz * qy);
        float ny = qy + (hy * qw + hz * qx - hx * qz);
        float nz = qz + (hz * qw + hx * qy - hy * qx);
        float nw = qw - (hx * qx + hy * qy + hz * qz);
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz + nw * nw);
        return new float[] {nx / len, ny / len, nz / len, nw / len};
    }

    public boolean awake() {
        return state == 0 || state == 3;
    }

    public String stateName() {
        return state >= 0 && state <= 4 ? Lang.raw("engine.state." + state) : "?";
    }
}
