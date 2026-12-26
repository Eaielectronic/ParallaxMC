package com.parallaxmc.vertex;

import com.parallaxmc.engine.nms.compat.Attrs;
import com.parallaxmc.engine.nms.Kinds;
import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.diag.DiagLog;
import com.parallaxmc.engine.machines.Feel;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.nms.Terrain;
import com.parallaxmc.engine.physics.Shapes;
import com.parallaxmc.engine.physics.SimWorld;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

public final class Colliders {
    private final Engine e;
    private final double[] tmp = new double[3];

    public Colliders(Engine e) {
        this.e = e;
    }

    public void resetFlight(ServerPlayer sp) {
        if (e.aboveGround != null) {
            e.aboveGround.set(sp.connection, 0);
        }
    }

    public void despawnAll(Player p, Rider v) {
        Frame out = new Frame();
        for (Structure s : v.s.spawned) {
            out.add(Net.remove(s.allIds));
        }
        int k = 0;
        for (boolean b : v.slotSpawned) {
            if (b) {
                k++;
            }
        }
        int[] ids = new int[k * 2];
        int j = 0;
        for (int i = 0; i < v.slotSpawned.length; i++) {
            if (v.slotSpawned[i]) {
                ids[j++] = v.vehicle[i];
                ids[j++] = v.shulker[i];
            }
        }
        if (ids.length > 0) {
            out.add(Net.remove(ids));
        }
        Net.send(Net.handle(p), out);
    }

    public static boolean touching(Rider v) {
        for (boolean b : v.slotSpawned) {
            if (b) {
                return true;
            }
        }
        return v.carrying;
    }

    public void janitor(SimWorld sw) {
        if (sw.tick % 200 != 17 || e.lastTickNanos > 6_000_000L || sw.stepUs > 20_000) {
            return;
        }
        boolean slots = sw.tick % 600 == 17;
        if (!slots) {
            return;
        }
        for (Player p : sw.world.getPlayers()) {
            Rider v = Rider.peek(e.sessions.get(p));
            if (v == null) {
                continue;
            }
            if (!VertexModule.of(e).seats.seated(p.getUniqueId())) {
                DiagLog.line("RB tick=%d p=%s raison=rafraichissement-periodique", sw.tick, p.getName());
                v.resetBoxes = true;
            }
        }
    }

    private static final double LEAP = 7.0;

    public void colliders(SimWorld sw, Rider v, Player p, List<double[]> changes) {
        boolean sweep = sw.resynced.contains(p.getEntityId());
        if (sweep) {
            boolean[] touched = new boolean[v.vehicle.length];
            if (changes != null) {
                for (double[] c : changes) {
                    int i = (int) c[1];
                    if (i < touched.length) {
                        touched[i] = true;
                    }
                }
            }
            for (int i = 0; i < touched.length; i++) {
                if (!touched[i] && v.slotSpawned[i]) {
                    park(v, i, p, v.s.out);
                    e.gcGhostSlots++;
                }
            }
        }
        if (changes == null) {
            return;
        }
        int k = v.vehicle.length;
        for (double[] c : changes) {
            int i = (int) c[1];
            if (i >= k) {
                continue;
            }
            if (VertexModule.of(e).trace != null) {
                VertexModule.of(e).trace.box(p, c);
            }
            if (c[2] == 0) {
                park(v, i, p, v.s.out);
                continue;
            }
            float size = (float) c[6];
            double vx = c[3] - e.riderOffsetX * size;
            double vy = c[4] - e.riderOffset * size;
            double vz = c[5];
            Vec3 at = new Vec3(vx, vy, vz);
            if (v.slotSpawned[i] && v.slotAt[i].distanceToSqr(at) > LEAP * LEAP) {
                park(v, i, p, v.s.out);
            }
            v.slotBody[i] = 1;
            v.slotSize[i] = size;
            v.slotAt[i] = at;
            if (!v.slotSpawned[i]) {
                v.s.out.add(Net.spawn(v.vehicle[i], Kinds.ITEM_DISPLAY, vx, vy, vz));
                v.slotCodec[i] = new VecDeltaCodec();
                v.slotCodec[i].setBase(at);
                v.s.out.add(Net.spawn(v.shulker[i], Kinds.SHULKER, vx, vy, vz));
                v.s.out.add(Net.data(v.shulker[i], Net.shulker()));
                v.s.out.add(Net.passengers(v.vehicle[i], v.shulker[i]));
                v.slotSpawned[i] = true;
                v.gotSize[i] = 1f;
            } else {
                VecDeltaCodec cd = v.slotCodec[i];
                boolean absolute = sweep || v.gotSize[i] != size;
                boolean still = !absolute && cd != null && cd.encodeX(at) == 0 && cd.encodeY(at) == 0 && cd.encodeZ(at) == 0;
                Packet<ClientGamePacketListener> m = absolute || cd == null || still ? null : Net.move(cd, v.vehicle[i], at);
                if (still) {
                    m = null;
                } else if (m != null) {
                    v.s.out.add(m);
                    cd.setBase(at);
                } else {
                    v.s.out.add(Net.sync(v.vehicle[i], vx, vy, vz));
                    if (cd == null) {
                        v.slotCodec[i] = cd = new VecDeltaCodec();
                    }
                    cd.setBase(at);
                }
            }
            if (v.gotSize[i] != size) {
                v.s.out.add(Net.scale(v.shulker[i], size));
                v.gotSize[i] = size;
            }
        }
    }

    public void park(Rider v, int i, Player p, Frame out) {
        v.slotBody[i] = -1;
        if (v.slotSpawned[i]) {
            out.add(Net.remove(new int[] {v.vehicle[i], v.shulker[i]}));
            v.slotSpawned[i] = false;
            v.gotSize[i] = 1f;
        }
    }

    private static final float[] DRY_PROBES = {0f, -0.49f};

    public void pocketsWorld(SimWorld sw) {
        List<Player> ps = sw.world.getPlayers();
        double[] xs = new double[ps.size()], zs = new double[ps.size()];
        for (int i = 0; i < xs.length; i++) {
            Location l = ps.get(i).getLocation();
            xs[i] = l.getX();
            zs[i] = l.getZ();
        }
        for (Structure s : sw.bodies.values()) {
            if (!s.hasInfo || s.pocket.length == 0) {
                continue;
            }
            boolean near = false;
            for (int i = 0; i < xs.length && !near; i++) {
                near = Math.abs(xs[i] - s.px) < s.radius + 48 && Math.abs(zs[i] - s.pz) < s.radius + 48;
            }
            if (!near) {
                continue;
            }
            boolean dry = s.pocketWorld != null && s.pocketWorld.isEmpty();
            int every = s.moved ? (dry ? 5 : 1) : 200;
            if (s.pocketWorld != null && (sw.tick + s.id) % every != 0) {
                continue;
            }
            if (s.pocketSeen == null) {
                s.pocketSeen = new Long2IntOpenHashMap();
            }
            BlockPos.MutableBlockPos bp = new BlockPos.MutableBlockPos();
            int ahead = s.moved ? s.batch + 2 : 0;
            double travel = Math.sqrt(s.lx * s.lx + s.ly * s.ly + s.lz * s.lz) * ahead * 0.05;
            if (s.pocketSeen.isEmpty() && (!Terrain.fluidWithin(sw.level, s.px, s.py, s.pz, s.radius + 1 + travel) || dry && !wetNear(sw, s, bp))) {
                if (!dry) {
                    s.pocketWorld = new LongOpenHashSet();
                }
                s.pocketTick = sw.tick;
                continue;
            }
            long lastKey = Long.MIN_VALUE;
            for (int dt = 0; dt <= ahead; dt += 2) {
                float sec = dt * 0.05f;
                float[] q = dt == 0 ? new float[] {s.qx, s.qy, s.qz, s.qw} : s.predictedRotation(sec);
                double ox = s.px + s.lx * sec, oy = s.py + s.ly * sec, oz = s.pz + s.lz * sec;
                for (int idx = 0; idx < s.pocket.length; idx++) {
                    long pk = s.pocket[idx];
                    for (float[] o : e.POCKET_PROBES) {
                        Structure.localToWorld(Shapes.unX(pk) + 0.5f + o[0] - s.comX, Shapes.unY(pk) + 0.5f + o[1] - s.comY, Shapes.unZ(pk) + 0.5f + o[2] - s.comZ, ox, oy, oz, q[0], q[1], q[2], q[3], tmp);
                        bp.set((int) Math.floor(tmp[0]), (int) Math.floor(tmp[1]), (int) Math.floor(tmp[2]));
                        long k = bp.asLong();
                        if (k == lastKey) {
                            continue;
                        }
                        lastKey = k;
                        if (s.pocketSeen.containsKey(k)) {
                            s.pocketSeen.put(k, sw.tick);
                            continue;
                        }
                        BlockState st = sw.level.getBlockStateIfLoaded(bp);
                        if (st != null && !st.getFluidState().isEmpty() && st.getCollisionShape(sw.level, bp).isEmpty()) {
                            s.pocketSeen.put(k, sw.tick);
                        }
                    }
                }
            }
            int keep = sw.tick - 10;
            s.pocketSeen.long2IntEntrySet().removeIf(en -> en.getIntValue() < keep);
            LongOpenHashSet fresh = new LongOpenHashSet(s.pocketSeen.keySet());
            if (s.pocketWorld == null || !s.pocketWorld.equals(fresh)) {
                s.pocketWorld = fresh;
            }
            s.pocketTick = sw.tick;
        }
    }

    private boolean wetNear(SimWorld sw, Structure s, BlockPos.MutableBlockPos bp) {
        long last = Long.MIN_VALUE;
        for (long pk : s.pocket) {
            for (float dy : DRY_PROBES) {
                Structure.localToWorld(Shapes.unX(pk) + 0.5f - s.comX, Shapes.unY(pk) + 0.5f + dy - s.comY, Shapes.unZ(pk) + 0.5f - s.comZ, s.px, s.py, s.pz, s.qx, s.qy, s.qz, s.qw, tmp);
                bp.set((int) Math.floor(tmp[0]), (int) Math.floor(tmp[1]), (int) Math.floor(tmp[2]));
                long k = bp.asLong();
                if (k == last) {
                    continue;
                }
                last = k;
                BlockState st = sw.level.getBlockStateIfLoaded(bp);
                if (st != null && !st.getFluidState().isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    public void pockets(SimWorld sw, Rider v, Player p) {
        Location l = p.getLocation();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (Structure s : sw.bodies.values()) {
            LongOpenHashSet now = s.pocketWorld;
            boolean near = now != null && !now.isEmpty() && Math.abs(s.px - l.getX()) < s.radius + 40 && Math.abs(s.pz - l.getZ()) < s.radius + 40;
            if (!near && v.pockets.isEmpty()) {
                continue;
            }
            Long2ObjectOpenHashMap<BlockState> had = v.pockets.get(s);
            if (!near) {
                if (had != null) {
                    restore(sw, v, had.keySet());
                    v.pockets.remove(s);
                    v.pocketsFrom.remove(s);
                }
                continue;
            }
            if (had == null) {
                had = new Long2ObjectOpenHashMap<>();
                v.pockets.put(s, had);
            }
            boolean refresh = s.pocketTick == sw.tick && (sw.tick + s.id) % 200 == 0;
            boolean same = v.pocketsFrom.get(s) == now;
            v.pocketsFrom.put(s, now);
            LongIterator it = now.iterator();
            while (it.hasNext()) {
                long k = it.nextLong();
                BlockState st = sw.level.getBlockStateIfLoaded(at.set(k));
                if (st != null && (refresh || had.get(k) != st)) {
                    had.put(k, st);
                    v.s.out.add(Net.block(at.immutable(), dry(st)));
                }
            }
            if (!same) {
                LongIterator old = had.keySet().iterator();
                while (old.hasNext()) {
                    long k = old.nextLong();
                    if (!now.contains(k)) {
                        old.remove();
                        v.s.out.add(Net.blockUpdate(sw.level, BlockPos.of(k)));
                    }
                }
            }
        }
        Iterator<Map.Entry<Structure, Long2ObjectOpenHashMap<BlockState>>> e = v.pockets.entrySet().iterator();
        while (e.hasNext()) {
            Map.Entry<Structure, Long2ObjectOpenHashMap<BlockState>> en = e.next();
            if (!sw.bodies.containsKey(en.getKey().id)) {
                restore(sw, v, en.getValue().keySet());
                v.pocketsFrom.remove(en.getKey());
                e.remove();
            }
        }
        BlockPos eye = BlockPos.containing(l.getX(), p.getEyeLocation().getY(), l.getZ());
        long ek = eye.asLong();
        for (Structure s : sw.bodies.values()) {
            if (s.pocketWorld != null && s.pocketWorld.contains(ek)) {
                if (p.getRemainingAir() < p.getMaximumAir()) {
                    p.setRemainingAir(p.getMaximumAir());
                }
                v.inPocket = true;
                return;
            }
        }
        v.inPocket = false;
    }

    private static BlockState dry(BlockState st) {
        if (st.getFluidState().isEmpty()) {
            return st;
        }
        if (st.hasProperty(BlockStateProperties.WATERLOGGED)) {
            return st.setValue(BlockStateProperties.WATERLOGGED, false);
        }
        return Blocks.AIR.defaultBlockState();
    }

    public void restore(SimWorld sw, Rider v, LongSet set) {
        LongIterator it = set.iterator();
        while (it.hasNext()) {
            v.s.out.add(Net.blockUpdate(sw.level, BlockPos.of(it.nextLong())));
        }
    }

    public void setGravity(Rider v, Player p, double g) {
        if (Math.abs(v.gravitySent - g) < 1e-6) {
            return;
        }
        v.gravitySent = g;
        v.s.out.add(Net.gravity(p.getEntityId(), g));
        org.bukkit.attribute.AttributeInstance a = p.getAttribute(org.bukkit.attribute.Attribute.GRAVITY);
        if (a != null) {
            a.setBaseValue(g);
        }
    }

    public static final double SLIDE_FRICTION = 0.0;
    public static final double SLIDE_AIR = (1.0 - 0.98) / (1.0 - 0.91);

    public void setSlide(Rider v, Player p, boolean on) {
        int want = on ? 1 : 0;
        if (v.slideSent == want) {
            return;
        }
        v.slideSent = want;
        double f = on ? SLIDE_FRICTION : 1.0;
        double d = on ? SLIDE_AIR : 1.0;
        Packet<ClientGamePacketListener> slide = Net.slide(p.getEntityId(), f, d);
        if (slide != null) {
            v.s.out.add(slide);
        }
        ServerPlayer sp = Net.handle(p);
        net.minecraft.world.entity.ai.attributes.AttributeInstance fa = Attrs.FRICTION == null ? null : sp.getAttribute(Attrs.FRICTION);
        if (fa != null) {
            fa.setBaseValue(f);
        }
        net.minecraft.world.entity.ai.attributes.AttributeInstance da = Attrs.AIR_DRAG == null ? null : sp.getAttribute(Attrs.AIR_DRAG);
        if (da != null) {
            da.setBaseValue(d);
        }
    }

    public void resetGravity(Player p) {
        org.bukkit.attribute.AttributeInstance a = p.getAttribute(org.bukkit.attribute.Attribute.GRAVITY);
        if (a != null && Math.abs(a.getBaseValue() - a.getDefaultValue()) > 1e-9) {
            a.setBaseValue(a.getDefaultValue());
        }
        ServerPlayer sp = Net.handle(p);
        for (Holder<net.minecraft.world.entity.ai.attributes.Attribute> h : Attrs.slide()) {
            net.minecraft.world.entity.ai.attributes.AttributeInstance s = sp.getAttribute(h);
            if (s != null && Math.abs(s.getBaseValue() - 1.0) > 1e-9) {
                s.setBaseValue(1.0);
            }
        }
        Rider v = Rider.peek(e.sessions.get(p));
        if (v != null) {
            v.gravitySent = -1;
            v.slideSent = -1;
        }
    }

    public void carry(SimWorld sw, Rider v, Player p, double[] c, double[] r) {
        boolean lying = VertexModule.of(e).bunks.sleeping(p.getUniqueId());
        if (Feel.climbing(p.getUniqueId())) {
            v.carrying = false;
            v.carrier = -1;
            setGravity(v, p, e.GRAVITY_DEFAULT);
            setSlide(v, p, false);
            return;
        }
        if (lying || VertexModule.of(e).seats.seated(p.getUniqueId())) {
            v.carrying = false;
            v.carrier = -1;
            setGravity(v, p, lying ? 0.0 : e.GRAVITY_DEFAULT);
            setSlide(v, p, false);
            return;
        }
        float yaw = e.rotateView && c != null ? (float) c[4] : 0f;
        if (c != null && !e.carryMode.equals("off")) {
            v.carrying = true;
            v.carrier = (int) c[0];
            v.carriedTicks++;
            ServerPlayer sp = Net.handle(p);
            Knock.settle(v, sp, c);
            sp.fallDistance = 0;
            if (e.aboveGround != null) {
                e.aboveGround.set(sp.connection, 0);
            }
        } else if (v.carrying) {
            v.carrying = false;
            v.carrier = -1;
            v.carriedTicks = 0;
        }
        double sx = 0;
        double sy = 0;
        double sz = 0;
        double px = 0;
        double py = 0;
        double pz = 0;
        double g = e.GRAVITY_DEFAULT;
        boolean slide = false;
        if (r != null && !e.carryMode.equals("off")) {
            sx = r[0];
            sy = r[1];
            sz = r[2];
            px = r[3];
            py = r[4];
            pz = r[5];
            g = r[6];
            slide = r[7] != 0;
            if (sy > 0.002) {
                ServerPlayer sp = Net.handle(p);
                sp.fallDistance = 0;
                if (e.aboveGround != null) {
                    e.aboveGround.set(sp.connection, 0);
                }
            }
        }
        if (Bukkit.getCurrentTick() < v.hoverUntil) {
            g = 0.0;
        }
        setGravity(v, p, VertexModule.of(e).bunks.rising(p.getUniqueId()) ? 0.0 : g);
        setSlide(v, p, slide);
        Location l = p.getLocation();
        if (DiagLog.on()) {
            DiagLog.line("OUT tick=%d ms=%d p=%s shift=(%.4f,%.4f,%.4f) yaw=%.4f push=(%.4f,%.4f,%.4f) g=%.4f glisse=%b car=%d carried=%b ground=%b pos=(%.4f,%.4f,%.4f) ping=%d", sw.tick, System.currentTimeMillis(), p.getName(), sx, sy, sz, yaw, px, py, pz, g, slide, v.carrier, v.carrying, p.isOnGround(), l.getX(), l.getY(), l.getZ(), p.getPing());
        }
        if (Math.abs(sx) + Math.abs(sy) + Math.abs(sz) > 1e-7 || Math.abs(yaw) > 1e-4) {
            v.s.out.add(Net.shift(sx, sy, sz, yaw));
        }
        if (Math.abs(px) + Math.abs(py) + Math.abs(pz) > 1e-7) {
            v.s.out.add(Net.push(l.getX(), l.getZ(), px, py, pz));
        }
        if (VertexModule.of(e).trace != null) {
            VertexModule.of(e).trace.row(sw, v, p, c, null, px, py, pz, sx, sy, sz, g);
        }
    }
}
