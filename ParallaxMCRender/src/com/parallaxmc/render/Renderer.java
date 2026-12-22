package com.parallaxmc.render;

import com.parallaxmc.engine.nms.Kinds;
import com.parallaxmc.engine.DisplayPart;
import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Orient;
import com.parallaxmc.engine.Prof;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.model.Models;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Meta;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.physics.Aero;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.player.Session;
import com.parallaxmc.engine.player.Sessions;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Renderer {
    final Engine e;
    final double[] tmp = new double[3];
    private static final int OVERLAP = 2;
    private final Map<Session, List<Stale>> stale = new HashMap<>();

    private static final class Stale {
        final Structure s;
        int[] ids;
        long[] blocks;
        final int tick;
        int due;

        Stale(Structure s, int[] ids, long[] blocks, int tick, int due) {
            this.s = s;
            this.ids = ids;
            this.blocks = blocks;
            this.tick = tick;
            this.due = due;
        }
    }

    private void later(Session v, Structure s, int[] ids, long[] blocks, int now, boolean waitSpawn) {
        if (ids.length == 0 && blocks.length == 0) {
            return;
        }
        stale.computeIfAbsent(v, k -> new ArrayList<>()).add(new Stale(s, ids, blocks, now, waitSpawn ? -1 : now + OVERLAP));
    }

    private static final float SAG = 0.04f;

    final Motion motion = new Motion(this);

    final Solids solids = new Solids(this);

    public Renderer(Engine e) {
        this.e = e;
    }

    public void prepare(SimWorld sw) {
        long q;
        q = Prof.t();
        for (Structure s : sw.bodies.values()) {
            if (settled(s)) {
                continue;
            }
            float w = (float) Math.sqrt(s.ax * s.ax + s.ay * s.ay + s.az * s.az);
            float dw = (float) Math.sqrt((s.ax - s.pax) * (s.ax - s.pax) + (s.ay - s.pay) * (s.ay - s.pay) + (s.az - s.paz) * (s.az - s.paz));
            float lin = (float) Math.sqrt(s.lx * s.lx + s.ly * s.ly + s.lz * s.lz);
            float dl = (float) Math.sqrt((s.lx - s.plx) * (s.lx - s.plx) + (s.ly - s.ply) * (s.ly - s.ply) + (s.lz - s.plz) * (s.lz - s.plz));
            s.pax = s.ax;
            s.pay = s.ay;
            s.paz = s.az;
            s.plx = s.lx;
            s.ply = s.ly;
            s.plz = s.lz;
            int nb = 1;
            float drift = 0.025f * (Math.max(1f, s.radius) * Math.max(0f, dw - 0.002f) + Math.max(0f, dl - 0.003f));
            int bound = drift <= 0f ? 8 : (int) Math.sqrt(e.batchError / drift);
            if (!s.exact && s.state == 0 && (w > 0.01f || lin > 0.05f) && bound >= 2 && (lin < 0.05f || !occupied(sw, s))) {
                int raw = Math.min(8, bound);
                if (w > 0.01f) {
                    float arc = Math.max(0.06f, Math.min(0.25f, (float) Math.sqrt(8f * SAG / Math.max(1f, s.radius))));
                    raw = Math.min(raw, (int) (arc / (w * 0.05f) + 1e-3f));
                }
                if (lin > 0.05f) {
                    raw = Math.min(raw, (int) (0.5f / (lin * 0.05f) + 1e-3f));
                }
                nb = raw >= 8 ? 8 : raw >= 6 ? 6 : raw >= 4 ? 4 : raw >= 3 ? 3 : raw >= 2 ? 2 : 1;
            }
            float dq = Math.abs(s.qx * s.tqx + s.qy * s.tqy + s.qz * s.tqz + s.qw * s.tqw);
            if (1f - dq > e.rotationEps) {
                s.turnTick = sw.tick;
                s.tqx = s.qx;
                s.tqy = s.qy;
                s.tqz = s.qz;
                s.tqw = s.qw;
            }
            if (nb != s.batch) {
                s.batch = nb;
                s.lastRotTick = -1000;
            }
            boolean wheel = nb == 1 && s.state == 0 && s.spinAxis != null && Math.abs(s.wheelSpin()) > (s.wheelMode ? e.WHEEL_MIN_SPIN * 0.5f : e.WHEEL_MIN_SPIN) && s.centeredWheel();
            if (wheel != s.wheelMode) {
                s.wheelMode = wheel;
                s.lastRotTick = -1000;
            }
            int rootWant = s.batch > 1 ? s.batch : s.state == 3 ? e.interp * 4 + 1 : e.interp;
            int want = s.wheelMode ? Math.max(rootWant, e.WHEEL_EVERY) : rootWant;
            if (s.interp < 0) {
                s.interp = want;
            } else if (s.interp != want) {
                s.interp = want;
                var vals = Net.interpolation(want);
                Frame l = new Frame(s.riderIds.length + 1);
                for (int id : s.riderIds) {
                    l.add(Net.data(id, vals));
                }
                if (e.passengers) {
                    l.add(Net.data(s.rootId, Net.root(rootWant)));
                }
                s.interpFrame = l;
            }
        }
        Prof.add("render.batches", q);
        q = Prof.t();
        for (Structure s : sw.bodies.values()) {
            solids.solidState(sw, s);
            animate(s);
        }
        Prof.add("render.state", q);
        if (e.passengers) {
            for (Structure s : sw.bodies.values()) {
                if (s.moved && s.hasInfo && !s.solid && !s.solidChanged && !s.viewers.isEmpty()) {
                    motion.frame(s);
                }
            }
        }
    }

    private boolean settled(Structure s) {
        return !s.moved && s.state == 2 && s.batch == 1 && !s.wheelMode && s.interp == e.interp && s.pax == s.ax && s.pay == s.ay && s.paz == s.az && s.plx == s.lx && s.ply == s.ly && s.plz == s.lz;
    }

    public void player(SimWorld sw, Session v, Player p) {
        Watch wv = Watch.of(v);
        int quality = wv.quality(p);
        Location loc = p.getLocation();
        double x = loc.getX();
        double y = loc.getY();
        double z = loc.getZ();
        for (Structure s : sw.bodies.values()) {
            if (!s.hasInfo) {
                continue;
            }
            if (s.adopt != null && s.adopt.remove(v)) {
                adopt(s, v);
            }
            double dx = s.px - x;
            double dy = s.py - y;
            double dz = s.pz - z;
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz) - s.radius;
            boolean has = v.spawned.contains(s);
            if (!has) {
                if (d < e.viewDistance) {
                    spawn(v, s, Watch.RANGE[quality]);
                }
            } else if (d > e.viewDistance + 8) {
                if (s.solid) {
                    Net.blocks(s.solidPos, null, sw.level, v.out);
                } else {
                    v.out.add(Net.remove(s.allIds));
                }
                v.spawned.remove(s);
                Watch.drop(v, s);
                s.viewers.remove(v);
            } else if (s.solidChanged) {
                if (s.solid) {
                    Net.blocks(s.solidPos, s.solidStates, sw.level, v.out);
                    if (e.yard != null) {
                        e.yard.entityData(s, v.out);
                    }
                    later(v, s, s.allIds.clone(), new long[0], sw.tick, false);
                } else {
                    v.spawned.remove(s);
                    s.viewers.remove(v);
                    spawn(v, s, Watch.RANGE[quality]);
                    later(v, s, new int[0], s.prevSolidPos.clone(), sw.tick, false);
                }
            } else if (s.solid) {
                continue;
            } else {
                if (s.interpFrame != null) {
                    v.out.addAll(s.interpFrame);
                }
                if (s.animFrame != null) {
                    v.out.addAll(s.animFrame);
                }
                if (s.moved) {
                    if (e.passengers) {
                        motion.frame(s);
                        if (s.rootMove != null) {
                            v.out.add(s.rootMove);
                        }
                        motion.rotate(v, wv, s, p, x, y, z, d, sw.tick);
                    } else {
                        v.out.addAll(motion.frame(s));
                    }
                } else if (e.passengers) {
                    Watch.Lod st = wv.lods.get(s);
                    if (st != null && (st.glide != null || st.active && (st.predicted || s.turnTick > st.at))) {
                        motion.rotate(v, wv, s, p, x, y, z, d, sw.tick);
                    }
                }
                if (e.passengers) {
                    motion.cushion(v, wv, s);
                }
            }
        }
        for (Structure s : sw.bodies.values()) {
            if (s.adopt != null && s.hasInfo && s.adopt.isEmpty()) {
                s.adopt = null;
                s.adoptKnown = null;
            }
        }
        List<Stale> late = stale.get(v);
        if (late != null) {
            late.removeIf(st -> {
                boolean ready = st.due >= 0 ? sw.tick >= st.due : sw.tick - st.tick >= 40 || !sw.bodies.containsKey(st.s.id);
                if (ready) {
                    flushStale(v, st);
                }
                return ready;
            });
            if (late.isEmpty()) {
                stale.remove(v);
            }
        }
    }

    public void janitor(SimWorld sw) {
        if (sw.tick % 200 != 17 || e.lastTickNanos > 6_000_000L || sw.stepUs > 20_000) {
            return;
        }
        e.gcRuns++;
        int now = sw.tick;
        e.retired.int2IntEntrySet().removeIf(en -> en.getIntValue() < now);
        int[] ids = e.retired.keySet().toIntArray();
        for (Player p : sw.world.getPlayers()) {
            Session v = e.sessions.get(p);
            if (v == null) {
                continue;
            }
            Frame out = new Frame();
            for (int i = 0; i < ids.length; i += 1024) {
                out.add(Net.remove(Arrays.copyOfRange(ids, i, Math.min(ids.length, i + 1024))));
            }
            for (Structure s : v.spawned) {
                if (!s.solid && s.hasInfo && s.adopt == null && sw.bodies.containsKey(s.id)) {
                    out.add(Net.passengers(s.rootId, v.riders(s)));
                }
            }
            if (!out.isEmpty()) {
                Net.send(Net.handle(p), out);
            }
        }
    }

    public boolean occupied(SimWorld sw, Structure s) {
        for (Player p : sw.world.getPlayers()) {
            Location l = p.getLocation();
            double dx = l.getX() - s.px;
            double dy = l.getY() - s.py;
            double dz = l.getZ() - s.pz;
            if (dx * dx + dy * dy + dz * dz < (s.radius + 6) * (s.radius + 6)) {
                return true;
            }
        }
        return false;
    }

    public void animate(Structure s) {
        s.animFrame = null;
        if (s.parts.length == 0 || !s.hasInfo) {
            return;
        }
        float speed = (float) Math.sqrt(s.lx * s.lx + s.ly * s.ly + s.lz * s.lz) * 0.05f;
        Quaternionf q = null;
        for (DisplayPart pt : s.parts) {
            Models.PartDef d = pt.def;
            if (d.anim == Models.ANIM_NONE) {
                continue;
            }
            float src = switch (d.source) {
                case Models.SRC_THRUST -> s.throttle;
                case Models.SRC_SPEED -> speed;
                case Models.SRC_TURN -> s.steer;
                default -> 1f;
            };
            if (d.source == Models.SRC_KINETIC) {
                double ang = kineticAngle(s, pt);
                if (Double.isNaN(ang)) {
                    continue;
                }
                pt.angle = (float) Math.IEEEremainder(ang * d.rate, Math.PI * 2);
            } else if (d.anim == Models.ANIM_SPIN) {
                float step = Math.max(-0.9f, Math.min(0.9f, d.rate * src));
                pt.angle = (float) ((pt.angle + step) % (Math.PI * 2));
            } else {
                pt.angle += (d.rate * src - pt.angle) * 0.25f;
            }
            float diff = Math.abs(pt.angle - pt.sentAngle);
            if (diff > 0.004f && Math.abs(diff - Math.PI * 2) > 0.004f) {
                pt.sentAngle = pt.angle;
                if (q == null) {
                    q = motion.shown(s, s.quat());
                    s.animFrame = new Frame();
                }
                s.animFrame.add(Net.data(pt.id, Net.rotation(s.partTranslation(pt, q), s.partRotation(pt, q))));
            }
        }
    }

    private double kineticAngle(Structure s, DisplayPart pt) {
        return e.registry.partAngle.angle(s, pt);
    }

    public void adopt(Structure s, Session v) {
        Quaternionf q = motion.shown(s, s.quat());
        int it = s.interp < 0 ? e.interp : s.interp;
        {
            double[] at = motion.rootAt(s, e.displayRiderOffset);
            v.out.add(Net.sync(s.rootId, at[0], at[1], at[2]));
            for (int k = 0; k < s.visible.length; k++) {
                int i = s.visible[k];
                if (!s.adoptKnown.contains(s.displayIds[k])) {
                    v.out.add(Net.spawn(s.displayIds[k], Kinds.BLOCK_DISPLAY, s.px, s.py, s.pz));
                }
                v.out.add(Net.data(s.displayIds[k], Net.blockDisplay(s.states[i], s.translation(i, q, true), s.rot(i, q), s.unitScale[k], it, e.viewRange)));
            }
            for (DisplayPart pt : s.parts) {
                v.out.add(Net.spawn(pt.id, pt.def.item != null ? Kinds.ITEM_DISPLAY : Kinds.BLOCK_DISPLAY, s.px, s.py, s.pz));
                v.out.add(Net.data(pt.id, Net.part(pt.def.block, pt.def.item, s.partTranslation(pt, q), s.partRotation(pt, q), pt.scale, it, e.viewRange, pt.def.rr)));
            }
            v.out.add(Net.passengers(s.rootId, v.riders(s)));
        }
        s.markRotationSent();
    }

    public void rebuilt(Structure s, Structure main, BitSet gone, short[] addAt, BlockState addState, double[] o) {
        SimWorld sw = s.world;
        IntOpenHashSet now = new IntOpenHashSet(main.riderIds);
        IntOpenHashSet old = new IntOpenHashSet(s.riderIds);
        IntOpenHashSet kept = new IntOpenHashSet();
        IntArrayList stale = new IntArrayList();
        IntOpenHashSet broken = new IntOpenHashSet();
        for (int k = 0; k < s.visible.length && k < s.displayIds.length; k++) {
            if (gone.get(s.visible[k])) {
                broken.add(s.displayIds[k]);
            }
        }
        IntArrayList dead = new IntArrayList();
        for (int id : s.riderIds) {
            if (now.contains(id)) {
                kept.add(id);
            } else if (broken.contains(id)) {
                dead.add(id);
            } else {
                stale.add(id);
            }
        }
        Frame early = new Frame();
        if (!s.solid) {
            Quaternionf q0 = s.quat();
            int it0 = s.interp < 0 ? e.interp : s.interp;
            for (int k = 0; k < main.visible.length; k++) {
                int id = main.displayIds[k];
                int i = main.visible[k];
                Vector3f tr = Orient.translation(main.o(i), main.vx[i], main.vy[i], main.vz[i], s.comX, s.comY, s.comZ, q0);
                if (!old.contains(id)) {
                    early.add(Net.spawn(id, Kinds.BLOCK_DISPLAY, s.px, s.py, s.pz));
                    kept.add(id);
                }
                early.add(Net.data(id, Net.blockDisplay(main.states[i], tr, main.rot(i, q0), main.unitScale[k], it0, e.viewRange)));
            }
            early.add(Net.passengers(s.rootId, main.displayIds));
            motion.shownAt(main, s);
        }
        List<Long> keepPos = new ArrayList<>();
        List<BlockState> keepSt = new ArrayList<>();
        IntArrayList keepVox = new IntArrayList();
        List<Long> dropPos = new ArrayList<>();
        Frame solidOut = new Frame();
        if (s.solid) {
            int q = solids.quarter(s);
            Quaternionf snap = new Quaternionf().rotateY((float) (q * Math.PI / 2));
            Rotation brot = switch (Math.floorMod(-q, 4)) {
                case 1 -> Rotation.CLOCKWISE_90;
                case 2 -> Rotation.CLOCKWISE_180;
                case 3 -> Rotation.COUNTERCLOCKWISE_90;
                default -> Rotation.NONE;
            };
            Long2ObjectOpenHashMap<BlockState> before = new Long2ObjectOpenHashMap<>();
            for (int k = 0; k < s.solidPos.length; k++) {
                before.put(s.solidPos[k], s.solidStates[k]);
            }
            LongOpenHashSet placed = new LongOpenHashSet();
            for (int j : main.exposed) {
                Vector3f wv = snap.transform(new Vector3f(main.vx[j] + 0.5f, main.vy[j] + 0.5f, main.vz[j] + 0.5f));
                BlockPos np = BlockPos.containing(o[0] + wv.x, o[1] + wv.y, o[2] + wv.z);
                long key = np.asLong();
                BlockState was = before.get(key);
                if (was == null) {
                    BlockState real = sw.level.getBlockStateIfLoaded(np);
                    if (real == null || !(real.isAir() || e.cells.phantom(sw.world, np.asLong()) || (!real.getFluidState().isEmpty() && real.getCollisionShape(sw.level, np).isEmpty()))) {
                        continue;
                    }
                }
                BlockState st = main.states[j].rotate(brot);
                keepPos.add(key);
                keepSt.add(st);
                keepVox.add(j);
                placed.add(key);
                if (was != st) {
                    solidOut.add(Net.block(np, st));
                }
            }
            for (int k = 0; k < s.solidPos.length; k++) {
                if (!placed.contains(s.solidPos[k])) {
                    dropPos.add(s.solidPos[k]);
                }
            }
            main.solidify(keepPos.stream().mapToLong(Long::longValue).toArray(), keepVox.toIntArray(), keepSt.toArray(new BlockState[0]));
            main.sleepTicks(31);
            main.holdSolid = 80;
        } else {
            main.adopt = new ArrayList<>();
            main.adoptKnown = kept;
        }
        long[] dropArr = dropPos.stream().mapToLong(Long::longValue).toArray();
        for (Session v : Sessions.watchers(s)) {
            Player o2 = Bukkit.getPlayer(v.uuid);
            v.spawned.remove(s);
            Watch.drop(v, s);
            v.spawned.add(main);
            main.viewers.add(v);
            if (o2 == null) {
                continue;
            }
            Frame out = new Frame();
            if (s.solid) {
                if (dropArr.length > 0) {
                    Net.blocks(dropArr, null, sw.level, out);
                }
                out.addAll(solidOut);
            } else {
                if (!dead.isEmpty()) {
                    out.add(Net.remove(dead.toIntArray()));
                }
                if (!stale.isEmpty()) {
                    later(v, s, stale.toIntArray(), new long[0], sw.tick, false);
                }
                out.addAll(early);
                e.retire(sw, dead.toIntArray());
                e.retire(sw, stale.toIntArray());
                main.adopt.add(v);
            }
            Net.send(Net.handle(o2), out);
        }
        s.viewers.clear();
    }

    public void lid(Structure s, int idx, boolean open) {
        if (!s.solid) {
            return;
        }
        for (int j = 0; j < s.solidVoxel.length; j++) {
            if (s.solidVoxel[j] != idx) {
                continue;
            }
            BlockPos bp = BlockPos.of(s.solidPos[j]);
            var pk = Net.blockEvent(bp, s.solidStates[j].getBlock(), 1, open ? 1 : 0);
            for (Session v : Sessions.watchers(s)) {
                Player p = Bukkit.getPlayer(v.uuid);
                if (p != null && v.spawned.contains(s)) {
                    Net.send(Net.handle(p), List.of(pk));
                }
            }
        }
    }

    public void voxel(Structure s, int idx) {
        if (s.solid) {
            int q = solids.quarter(s);
            Rotation rot = switch (Math.floorMod(-q, 4)) {
                case 1 -> Rotation.CLOCKWISE_90;
                case 2 -> Rotation.CLOCKWISE_180;
                case 3 -> Rotation.COUNTERCLOCKWISE_90;
                default -> Rotation.NONE;
            };
            for (int j = 0; j < s.solidVoxel.length && j < s.solidStates.length; j++) {
                if (s.solidVoxel[j] == idx) {
                    s.solidStates[j] = s.states[idx].rotate(rot);
                }
            }
            if (e.shadows != null) {
                e.shadows.invalidate(s.id);
            }
            for (int j = 0; j < s.solidVoxel.length; j++) {
                if (s.solidVoxel[j] != idx) {
                    continue;
                }
                var pk = Net.block(BlockPos.of(s.solidPos[j]), s.solidStates[j]);
                for (Session v : Sessions.watchers(s)) {
                    Player p = Bukkit.getPlayer(v.uuid);
                    if (p != null && v.spawned.contains(s)) {
                        Net.send(Net.handle(p), List.of(pk));
                    }
                }
            }
            return;
        }
        int k = -1;
        for (int j = 0; j < s.visible.length; j++) {
            if (s.visible[j] == idx) {
                k = j;
                break;
            }
        }
        if (k < 0) {
            return;
        }
        Vector3f sc = s.unitScale[k];
        if (sc.x != 1f || sc.y != 1f || sc.z != 1f) {
            restyle(s);
            return;
        }
        var d = new Meta().put(Net.BLOCK, Net.look(s.states[idx]));
        if (s.hasInfo && motion.glide.restart(s)) {
            Quaternionf q = motion.shown(s, s.quat());
            d.addAll(Net.rotation(s.translation(idx, q, true), s.rot(idx, q), s.interp < 0 ? e.interp : s.interp));
        }
        for (Session v : Sessions.watchers(s)) {
            Player p = Bukkit.getPlayer(v.uuid);
            if (p != null && v.spawned.contains(s)) {
                Net.send(Net.handle(p), List.of(Net.data(s.displayIds[k], d)));
            }
        }
    }

    public void landed(Structure s, int light) {
        if (s.solid || s.riderIds == null) {
            return;
        }
        var d = new Meta().put(Net.BRIGHTNESS, light);
        motion.glide.restart(s);
        for (Session v : Sessions.watchers(s)) {
            Player p = Bukkit.getPlayer(v.uuid);
            if (p == null || !v.spawned.contains(s)) {
                continue;
            }
            Frame out = new Frame(s.riderIds.length);
            for (int id : s.riderIds) {
                out.add(Net.data(id, d));
            }
            Net.send(Net.handle(p), out);
        }
    }

    public void removed(Structure s) {
        SimWorld sw = s.world;
        for (Session v : Sessions.watchers(s)) {
            Player p = Bukkit.getPlayer(v.uuid);
            v.spawned.remove(s);
            Watch.drop(v, s);
            if (p != null) {
                later(v, s, s.allIds.clone(), s.solid ? s.solidPos.clone() : new long[0], sw.tick, false);
            }
        }
    }

    public void restyle(Structure s) {
        int[] old = s.allIds;
        e.retire(s.world, Arrays.stream(old).filter(id -> id != s.rootId).toArray());
        Aero prevAero = s.aero;
        s.aero = Aero.scan(s);
        if (s.aero != null) {
            s.aero.inherit(prevAero);
            s.aero.send(s, s.world.cmd());
        } else if (prevAero != null) {
            s.world.cmd().u8(23).i32(s.id).u16(0).u16(0).f32(0f);
        }
        s.style();
        for (Session v : Sessions.watchers(s)) {
            Player p = Bukkit.getPlayer(v.uuid);
            v.spawned.remove(s);
            s.viewers.remove(v);
            if (p != null) {
                int[] gone = Arrays.stream(old).filter(id -> id != s.rootId).toArray();
                later(v, s, gone, s.solid ? s.solidPos.clone() : new long[0], s.world.tick, true);
            }
        }
        s.forgetSolid();
        s.frame = null;
        s.rotNow = null;
    }

    public void chunkLoaded(Player p, int cx, int cz) {
        Session v = e.sessions.get(p);
        SimWorld sw = e.worlds.get(p.getWorld());
        if (v == null || sw == null) {
            return;
        }
        Frame out = new Frame();
        for (Structure s : v.spawned) {
            if (!s.solid) {
                continue;
            }
            List<Long> lp = new ArrayList<>();
            List<BlockState> ls = new ArrayList<>();
            for (int i = 0; i < s.solidPos.length; i++) {
                BlockPos bp = BlockPos.of(s.solidPos[i]);
                if ((bp.getX() >> 4) == cx && (bp.getZ() >> 4) == cz) {
                    lp.add(s.solidPos[i]);
                    ls.add(s.solidStates[i]);
                }
            }
            if (!lp.isEmpty()) {
                Net.blocks(lp.stream().mapToLong(Long::longValue).toArray(), ls.toArray(new BlockState[0]), sw.level, out);
                if (e.yard != null) {
                    e.yard.entityData(s, out);
                }
            }
        }
        if (!out.isEmpty()) {
            Bukkit.getScheduler().runTask(e.plugin, () -> Net.send(Net.handle(p), out));
        }
    }

    public void spawn(Session v, Structure s) {
        spawn(v, s, 1f);
    }

    public void spawn(Session v, Structure s, float rangeScale) {
        float range = e.viewRange * rangeScale;
        if (s.solid) {
            Net.blocks(s.solidPos, s.solidStates, s.world.level, v.out);
            if (e.yard != null) {
                e.yard.entityData(s, v.out);
            }
            v.spawned.add(s);
            s.viewers.add(v);
            replaced(v, s);
            return;
        }
        keepShown(v, s);
        Quaternionf q = motion.shown(s, s.quat());
        int it = s.interp < 0 ? e.interp : s.interp;
        Watch.drop(v, s);
        if (e.passengers) {
            double[] at = motion.rootAt(s, e.displayRiderOffset);
            v.out.add(Net.spawn(s.rootId, Kinds.ITEM_DISPLAY, at[0], at[1], at[2]));
            v.out.add(Net.data(s.rootId, Net.root(it)));
            for (int k = 0; k < s.visible.length; k++) {
                int i = s.visible[k];
                v.out.add(Net.spawn(s.displayIds[k], Kinds.BLOCK_DISPLAY, s.px, s.py, s.pz));
                v.out.add(Net.data(s.displayIds[k], Net.blockDisplay(s.states[i], s.translation(i, q, true), s.rot(i, q), s.unitScale[k], it, range)));
            }
            for (DisplayPart pt : s.parts) {
                v.out.add(Net.spawn(pt.id, pt.def.item != null ? Kinds.ITEM_DISPLAY : Kinds.BLOCK_DISPLAY, s.px, s.py, s.pz));
                v.out.add(Net.data(pt.id, Net.part(pt.def.block, pt.def.item, s.partTranslation(pt, q), s.partRotation(pt, q), pt.scale, it, range, pt.def.rr)));
            }
            v.out.add(Net.passengers(s.rootId, v.riders(s)));
        } else {
            for (int k = 0; k < s.visible.length; k++) {
                int i = s.visible[k];
                s.center(i, tmp);
                v.out.add(Net.spawn(s.displayIds[k], Kinds.BLOCK_DISPLAY, tmp[0], tmp[1], tmp[2]));
                v.out.add(Net.data(s.displayIds[k], Net.blockDisplay(s.states[i], s.translation(i, q, false), s.rot(i, q), it, range)));
            }
        }
        v.spawned.add(s);
        s.viewers.add(v);
        replaced(v, s);
    }

    private void keepShown(Session v, Structure s) {
        List<Stale> late = stale.get(v);
        if (late == null) {
            return;
        }
        IntOpenHashSet live = new IntOpenHashSet(s.allIds);
        for (Stale st : late) {
            if (st.s == s && st.ids.length > 0) {
                st.ids = Arrays.stream(st.ids).filter(id -> !live.contains(id)).toArray();
            }
        }
    }

    private void replaced(Session v, Structure s) {
        List<Stale> late = stale.get(v);
        if (late == null) {
            return;
        }
        LongOpenHashSet now = s.solid ? new LongOpenHashSet(s.solidPos) : null;
        for (Stale st : late) {
            if (st.s == s && st.due < 0) {
                st.due = s.world.tick + OVERLAP;
                if (now != null) {
                    st.blocks = Arrays.stream(st.blocks).filter(k -> !now.contains(k)).toArray();
                }
            }
        }
    }

    private void flushStale(Session v, Stale st) {
        if (st.ids.length > 0) {
            v.out.add(Net.remove(st.ids));
        }
        if (st.blocks.length == 0) {
            return;
        }
        if (st.s.solid && v.spawned.contains(st.s)) {
            LongOpenHashSet keep = new LongOpenHashSet(st.s.solidPos);
            long[] back = Arrays.stream(st.blocks).filter(k -> !keep.contains(k)).toArray();
            if (back.length > 0) {
                Net.blocks(back, null, st.s.world.level, v.out);
            }
        } else {
            Net.blocks(st.blocks, null, st.s.world.level, v.out);
        }
    }

    public void forgetViewer(Session v) {
        stale.remove(v);
    }
}
