package com.parallaxmc.render;

import com.parallaxmc.engine.nms.Kinds;
import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Orient;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.Target;
import com.parallaxmc.engine.machines.BlockRules;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Meta;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.physics.SimWorld;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

public final class Handles {
    public static final int MAX = 24;
    public static final double RANGE = 6.5;
    private static final int RESYNC = 600;

    private static final class Slot {
        int id;
        Structure s;
        int voxel;
        double x;
        double y;
        double z;
        float w;
        float h;
        final VecDeltaCodec codec = new VecDeltaCodec();
        int moves;

        Packet<ClientGamePacketListener> to(double tx, double ty, double tz) {
            Vec3 p = new Vec3(tx, ty, tz);
            Packet<ClientGamePacketListener> m = ++moves % RESYNC == 0 ? null : Net.move(codec, id, p);
            codec.setBase(p);
            return m == null ? Net.sync(id, tx, ty, tz) : m;
        }
    }

    private static final class View {
        World world;
        final Map<Long, Slot> slots = new HashMap<>();
    }

    private final Engine e;
    private final Map<UUID, View> views = new HashMap<>();
    private final Map<Structure, int[]> worthy = new WeakHashMap<>();

    public Handles(Engine e) {
        this.e = e;
    }

    private int[] worthy(Structure s) {
        int[] w = worthy.get(s);
        if (w == null) {
            List<Integer> l = new ArrayList<>();
            for (int i = 0; i < s.n; i++) {
                BlockState st = s.states[i];
                if ((BlockRules.worthy(st) || s.kind == Structure.DYNAMIC && BlockShapes.isSeat(st)) && st.getFluidState().isEmpty() && !(st.getBlock() instanceof BaseFireBlock)) {
                    l.add(i);
                }
            }
            w = l.stream().mapToInt(Integer::intValue).toArray();
            worthy.put(s, w);
        }
        return w;
    }

    public void changed(Structure s) {
        worthy.remove(s);
    }

    private static long key(Structure s, int voxel) {
        return ((long) s.id << 32) | (voxel & 0xFFFFFFFFL);
    }

    public Target target(Player p, int entityId) {
        View v = views.get(p.getUniqueId());
        if (v == null) {
            return null;
        }
        for (Slot sl : v.slots.values()) {
            if (sl.id == entityId && sl.s.world.bodies.containsKey(sl.s.id) && sl.voxel < sl.s.n) {
                return new Target(sl.s, sl.voxel, new double[] {sl.x, sl.y + sl.h / 2, sl.z});
            }
        }
        return null;
    }

    public void tick(int tick) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            View v = views.computeIfAbsent(p.getUniqueId(), k -> new View());
            if (v.world != p.getWorld()) {
                v.world = p.getWorld();
                v.slots.clear();
            }
            Frame out = new Frame();
            update(p, v, out);
            if (!out.isEmpty()) {
                Net.send(Net.handle(p), out);
            }
        }
        if (tick % 200 == 0) {
            views.keySet().removeIf(u -> Bukkit.getPlayer(u) == null);
        }
    }

    private void update(Player p, View v, Frame out) {
        SimWorld sw = e.worlds.get(p.getWorld());
        Location eye = p.getEyeLocation();
        List<Object[]> cand = new ArrayList<>();
        if (sw != null && p.getGameMode() != GameMode.SPECTATOR) {
            double[] c = new double[3];
            for (Structure s : sw.bodies.values()) {
                if (!s.hasInfo || s.solid) {
                    continue;
                }
                double dx = s.px - eye.getX(), dy = s.py - eye.getY(), dz = s.pz - eye.getZ();
                double reach = s.radius + RANGE;
                if (dx * dx + dy * dy + dz * dz > reach * reach) {
                    continue;
                }
                for (int i : worthy(s)) {
                    s.center(i, c);
                    double ex = c[0] - eye.getX(), ey = c[1] - eye.getY(), ez = c[2] - eye.getZ();
                    double d2 = ex * ex + ey * ey + ez * ez;
                    if (d2 < RANGE * RANGE) {
                        cand.add(new Object[] {s, i, d2});
                    }
                }
            }
        }
        cand.sort((a, b) -> Double.compare((double) a[2], (double) b[2]));
        Map<Long, Object[]> want = new HashMap<>();
        for (int k = 0; k < Math.min(MAX, cand.size()); k++) {
            Object[] o = cand.get(k);
            want.put(key((Structure) o[0], (int) o[1]), o);
        }
        List<Integer> gone = new ArrayList<>();
        for (Iterator<Map.Entry<Long, Slot>> it = v.slots.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Slot> en = it.next();
            Slot sl = en.getValue();
            Object[] o = want.get(en.getKey());
            if (o == null || o[0] != sl.s) {
                gone.add(sl.id);
                it.remove();
            }
        }
        if (!gone.isEmpty()) {
            out.add(Net.remove(gone.stream().mapToInt(Integer::intValue).toArray()));
        }
        double[] c = new double[3];
        for (Map.Entry<Long, Object[]> en : want.entrySet()) {
            Structure s = (Structure) en.getValue()[0];
            int i = (int) en.getValue()[1];
            AABB bb;
            try {
                VoxelShape sh = s.states[i].getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                bb = sh.isEmpty() ? new AABB(0.25, 0, 0.25, 0.75, 0.5, 0.75) : sh.bounds();
            } catch (RuntimeException ex) {
                bb = new AABB(0, 0, 0, 1, 1, 1);
            }
            if (s.o(i) != 0) {
                int[] m = Orient.M[s.o(i)];
                double lx = Double.MAX_VALUE, ly = Double.MAX_VALUE, lz = Double.MAX_VALUE, hx = -Double.MAX_VALUE, hy = -Double.MAX_VALUE, hz = -Double.MAX_VALUE;
                for (int k = 0; k < 8; k++) {
                    double x = ((k & 1) == 0 ? bb.minX : bb.maxX) - 0.5, y = ((k & 2) == 0 ? bb.minY : bb.maxY) - 0.5, z = ((k & 4) == 0 ? bb.minZ : bb.maxZ) - 0.5;
                    double tx = m[0] * x + m[1] * y + m[2] * z + 0.5, ty = m[3] * x + m[4] * y + m[5] * z + 0.5, tz = m[6] * x + m[7] * y + m[8] * z + 0.5;
                    lx = Math.min(lx, tx);
                    ly = Math.min(ly, ty);
                    lz = Math.min(lz, tz);
                    hx = Math.max(hx, tx);
                    hy = Math.max(hy, ty);
                    hz = Math.max(hz, tz);
                }
                bb = new AABB(lx, ly, lz, hx, hy, hz);
            }
            s.worldOfLocalGrid((float) (s.vx[i] + (bb.minX + bb.maxX) / 2), (float) (s.vy[i] + (bb.minY + bb.maxY) / 2), (float) (s.vz[i] + (bb.minZ + bb.maxZ) / 2), c);
            float w = (float) Math.max(0.3, Math.max(bb.getXsize(), bb.getZsize()) + 0.02);
            float h = (float) Math.max(0.3, bb.getYsize() + 0.02);
            if (!isAxisAligned(s)) {
                float m = Math.max(w, h);
                w = m;
                h = m;
            }
            double x = c[0], y = c[1] - h / 2, z = c[2];
            Slot sl = v.slots.get(en.getKey());
            if (sl == null) {
                sl = new Slot();
                sl.id = Kinds.nextId(p.getWorld());
                sl.s = s;
                sl.voxel = i;
                v.slots.put(en.getKey(), sl);
                sl.x = x;
                sl.y = y;
                sl.z = z;
                sl.codec.setBase(new Vec3(x, y, z));
                out.add(Net.spawn(sl.id, Kinds.INTERACTION, x, y, z));
                out.add(Net.data(sl.id, new Meta().put(Net.HIT_WIDTH, w).put(Net.HIT_HEIGHT, h).put(Net.HIT_RESPONSE, true)));
            } else {
                if (Math.abs(sl.x - x) + Math.abs(sl.y - y) + Math.abs(sl.z - z) > 0.004) {
                    out.add(sl.to(x, y, z));
                    sl.x = x;
                    sl.y = y;
                    sl.z = z;
                }
                if (sl.w != w || sl.h != h) {
                    out.add(Net.data(sl.id, new Meta().put(Net.HIT_WIDTH, w).put(Net.HIT_HEIGHT, h)));
                }
            }
            sl.w = w;
            sl.h = h;
        }
    }

    private static boolean isAxisAligned(Structure s) {
        float ax = Math.abs(s.qx), ay = Math.abs(s.qy), az = Math.abs(s.qz), aw = Math.abs(s.qw);
        float[] v = {ax, ay, az, aw};
        Arrays.sort(v);
        return v[3] > 0.999f || (v[3] - v[2] < 0.002f && v[1] < 0.002f);
    }
}
