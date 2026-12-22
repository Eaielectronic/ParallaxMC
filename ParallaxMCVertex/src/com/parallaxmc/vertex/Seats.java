package com.parallaxmc.vertex;

import com.parallaxmc.engine.nms.Kinds;
import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.diag.DiagLog;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.player.Cushion;
import com.parallaxmc.engine.player.Session;
import com.parallaxmc.vertex.deck.Walker;
import com.parallaxmc.vertex.nms.DeckSync;
import com.parallaxmc.vertex.nms.ShipSpace;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

public final class Seats {
    public static final class Seat {
        public Structure s;
        public final UUID uuid;
        public final int playerId;
        public final int entityId;
        public float lx;
        public float ly;
        public float lz;
        public float ex;
        public float ey;
        public float ez;
        public final boolean pilot;
        public boolean walker;
        public Walker w;
        public boolean manual;
        public int calm;
        public int landing;
        public boolean quit;
        public double heading = Double.NaN;
        public int slow;
        public float yawBias;
        public final Set<Session> shown = new HashSet<>();
        public final Map<Session, Integer> cushions = new HashMap<>();
        public double turning;
        public final double[] ent = new double[3];
        public float[] fwd;
        public int age;
        public int jumpEdge = -100;
        public boolean jumpHeld;
        public boolean jumpLatch;
        public long block = Long.MIN_VALUE;

        public Seat(Structure s, Player p, int entityId, float[] seat, float[] exit, boolean pilot) {
            this.s = s;
            this.uuid = p.getUniqueId();
            this.playerId = p.getEntityId();
            this.entityId = entityId;
            this.lx = seat[0];
            this.ly = seat[1];
            this.lz = seat[2];
            this.ex = exit[0];
            this.ey = exit[1];
            this.ez = exit[2];
            this.pilot = pilot;
        }
    }

    private final Engine engine;
    public final Map<UUID, Seat> byPlayer = new HashMap<>();
    private double rideDelta = Double.NaN;
    private final double[] tmp = new double[3];

    public Seats(Engine engine) {
        this.engine = engine;
    }

    public double yaw(Player p) {
        Seat t = byPlayer.get(p.getUniqueId());
        if (t == null || t.fwd == null) {
            return Math.toRadians(p.getLocation().getYaw());
        }
        Vector3f f = t.s.quat().transform(new Vector3f(t.fwd[0], t.fwd[1], t.fwd[2]));
        return Math.atan2(-f.x, f.z);
    }

    public Seat of(Player p) {
        return byPlayer.get(p.getUniqueId());
    }

    public void moved(Structure from, Structure to) {
        for (Seat t : new ArrayList<>(byPlayer.values())) {
            if (t.s != from) {
                continue;
            }
            boolean kept = t.w != null || (t.block == Long.MIN_VALUE ? column(to, t.ex, t.ez) : seatAt(to, t.block));
            if (t.block != Long.MIN_VALUE || kept) {
                t.s = to;
            }
            Player p = Bukkit.getPlayer(t.uuid);
            if (!kept && t.block != Long.MIN_VALUE && p != null) {
                stand(p, true);
            }
        }
    }

    private static boolean seatAt(Structure s, long key) {
        int i = s.cells().get(key);
        return i >= 0 && i < s.n && isSeat(s.states[i]);
    }

    private static boolean column(Structure s, float x, float z) {
        int gx = (int) Math.floor(x);
        int gz = (int) Math.floor(z);
        for (int i = 0; i < s.n; i++) {
            if (s.vx[i] == gx && s.vz[i] == gz) {
                return true;
            }
        }
        return false;
    }

    public Seat pilotOf(Structure s) {
        for (Seat t : byPlayer.values()) {
            if (t.s == s && t.pilot) {
                return t;
            }
        }
        return null;
    }

    public boolean seated(UUID id) {
        return byPlayer.containsKey(id);
    }

    public Structure aboard(UUID id) {
        Seat t = byPlayer.get(id);
        return t == null ? null : t.s;
    }

    public boolean sitting(UUID id) {
        Seat t = byPlayer.get(id);
        return t != null && t.w == null;
    }

    public boolean walking(UUID id) {
        Seat t = byPlayer.get(id);
        return t != null && t.w != null;
    }

    private boolean taken(Structure s, int voxel) {
        for (Seat t : byPlayer.values()) {
            if (t.s == s && Math.abs(t.lx - (s.vx[voxel] + 0.5f)) < 0.01f && Math.abs(t.lz - (s.vz[voxel] + 0.5f)) < 0.01f && Math.abs(t.ly - (s.vy[voxel] - 0.15f)) < 0.01f) {
                return true;
            }
        }
        return false;
    }

    public static boolean isSeat(BlockState st) {
        return BlockShapes.isSeat(st);
    }

    public static int seatCount(Structure s) {
        return s.seatCount();
    }

    private static boolean unstick(ShipSpace sp, Walker w, double up, boolean hang) {
        if (sp.free(w.box(w.x, w.y + up, w.z))) {
            return true;
        }
        for (int k = 1; k <= UNSTICK_STEPS; k++) {
            double r = k * UNSTICK_STEP;
            for (int a = 0; a < 8; a++) {
                double x = w.x + Math.cos(a * Math.PI / 4) * r, z = w.z + Math.sin(a * Math.PI / 4) * r;
                if ((!hang || sp.climbable(x, w.y, z)) && sp.free(w.box(x, w.y + up, z))) {
                    w.x = x;
                    w.z = z;
                    return true;
                }
            }
        }
        return false;
    }

    private float[] toLocal(Structure s, double x, double y, double z) {
        float dx = (float) (x - s.px);
        float dy = (float) (y - s.py);
        float dz = (float) (z - s.pz);
        Vector3f v = s.quat().conjugate().transform(new Vector3f(dx, dy, dz));
        return new float[] {v.x + s.comX, v.y + s.comY, v.z + s.comZ};
    }

    public boolean sit(Player p, Structure s, boolean pilot) {
        Seat walking = byPlayer.get(p.getUniqueId());
        if (!s.hasInfo || walking != null && walking.w == null) {
            return false;
        }
        Location l = p.getLocation();
        int best = -1;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < s.n; i++) {
            if (!isSeat(s.states[i]) || taken(s, i)) {
                continue;
            }
            s.worldOfLocalGrid(s.vx[i] + 0.5f, s.vy[i] + 0.5f, s.vz[i] + 0.5f, tmp);
            double d = (tmp[0] - l.getX()) * (tmp[0] - l.getX()) + (tmp[1] - l.getY()) * (tmp[1] - l.getY()) + (tmp[2] - l.getZ()) * (tmp[2] - l.getZ());
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        float[] seat;
        float[] exit;
        if (best >= 0) {
            seat = new float[] {s.vx[best] + 0.5f, s.vy[best] - 0.15f, s.vz[best] + 0.5f};
            exit = new float[] {s.vx[best] + 0.5f, s.vy[best] + 1.02f, s.vz[best] + 0.5f};
        } else {
            float[] foot = toLocal(s, l.getX(), l.getY(), l.getZ());
            int gx = (int) Math.floor(foot[0]);
            int gz = (int) Math.floor(foot[2]);
            int top = Integer.MIN_VALUE;
            for (int i = 0; i < s.n; i++) {
                if (s.vx[i] == gx && s.vz[i] == gz && s.vy[i] + 1 <= foot[1] + 0.6f && s.vy[i] + 1 > top) {
                    top = s.vy[i] + 1;
                }
            }
            if (top == Integer.MIN_VALUE) {
                return false;
            }
            seat = new float[] {gx + 0.5f, top - 0.6f, gz + 0.5f};
            exit = new float[] {gx + 0.5f, top + 0.02f, gz + 0.5f};
        }
        if (Double.isNaN(rideDelta)) {
            measure(p);
        }
        if (walking != null) {
            byPlayer.remove(p.getUniqueId());
            hide(walking);
            unsync(walking, p);
        }
        Seat t = new Seat(s, p, Kinds.nextId(s.world.world), seat, exit, pilot);
        if (best >= 0 && s.states[best].hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            Direction d = s.states[best].getValue(BlockStateProperties.HORIZONTAL_FACING);
            t.fwd = new float[] {-d.getStepX(), 0f, -d.getStepZ()};
        }
        if (best >= 0) {
            t.block = Structure.key(s.vx[best], s.vy[best], s.vz[best]);
        }
        byPlayer.put(p.getUniqueId(), t);
        Rider v = Rider.of(engine.sessions.of(p), engine.slots);
        DiagLog.line("RB tick=%d p=%s raison=siege-entree", Bukkit.getCurrentTick(), p.getName());
        v.resetBoxes = true;
        if (pilot) {
            engine.pilots.put(p.getUniqueId(), s.id);
        }
        place(t, p);
        return true;
    }

    private void measure(Player p) {
        try {
            ServerPlayer sp = Net.handle(p);
            Display.ItemDisplay d = new Display.ItemDisplay(Kinds.ITEM_DISPLAY, sp.level());
            d.setPos(0.5, 100.0, 0.5);
            Vec3 rp = d.getPassengerRidingPosition(sp);
            Vec3 at = sp.getVehicleAttachmentPoint(d);
            rideDelta = rp.y - 100.0 - at.y;
            engine.plugin.getLogger().info(Lang.f("vertex.seats.siege_decalage_passager", rideDelta));
        } catch (Throwable e) {
            rideDelta = -0.6;
        }
    }

    public void latchJump(Player p) {
        Seat t = byPlayer.get(p.getUniqueId());
        if (t != null && t.w != null) {
            t.jumpLatch = true;
        }
    }

    public void stand(Player p, boolean teleport) {
        Seat t = byPlayer.remove(p.getUniqueId());
        if (t == null) {
            return;
        }
        Rider v = Rider.peek(engine.sessions.get(p));
        Integer piloted = engine.pilots.get(p.getUniqueId());
        if (t.pilot && piloted != null && piloted == t.s.id) {
            engine.pilots.remove(p.getUniqueId());
            t.s.world.cmd().body(Cmd.BODY_FORCE, t.s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
        }
        hide(t);
        if (v != null && t.landing == 0) {
            DiagLog.line("RB tick=%d p=%s raison=siege-sortie", Bukkit.getCurrentTick(), p.getName());
            v.resetBoxes = true;
        }
        if (teleport && t.s.hasInfo && p.isOnline()) {
            t.s.worldOfLocalGrid(t.ex, t.ey, t.ez, tmp);
            Location l = p.getLocation();
            p.teleport(new Location(p.getWorld(), tmp[0], tmp[1], tmp[2], l.getYaw(), l.getPitch()));
            p.setVelocity(new Vector());
            if (v != null) {
                v.hoverUntil = Bukkit.getCurrentTick() + 12;
            }
        }
        unsync(t, p);
    }

    private void unsync(Seat t, Player p) {
        if (t.w != null && p != null) {
            DeckSync.stop(p);
        }
    }

    private void hide(Seat t) {
        for (Session v : t.shown) {
            Player o = Bukkit.getPlayer(v.uuid);
            if (o != null) {
                Frame out = new Frame(2);
                out.add(Net.passengers(t.entityId));
                out.add(Net.remove(new int[] {t.entityId}));
                Net.send(Net.handle(o), out);
            }
        }
        t.shown.clear();
    }

    public void removed(Structure s) {
        for (Seat t : new ArrayList<>(byPlayer.values())) {
            if (t.s == s) {
                Player p = Bukkit.getPlayer(t.uuid);
                byPlayer.remove(t.uuid);
                hide(t);
                unsync(t, p);
                if (p != null) {
                    p.sendMessage(Lang.t("vertex.seats.ton_siege_disparu"));
                }
            }
        }
    }

    public void quit(Player p) {
        Seat t = byPlayer.remove(p.getUniqueId());
        if (t != null) {
            hide(t);
            unsync(t, p);
        }
    }

    public void forgetViewer(Session v) {
        for (Seat t : byPlayer.values()) {
            t.shown.remove(v);
            t.cushions.remove(v);
        }
    }

    private void seatPos(Seat t, double[] foot, double[] ent) {
        t.s.worldOfLocalGrid(t.lx, t.ly, t.lz, foot);
        ent[0] = foot[0];
        ent[1] = foot[1] - rideDelta;
        ent[2] = foot[2];
    }

    private void place(Seat t, Player p) {
        if (!t.s.hasInfo) {
            return;
        }
        double[] foot = new double[3];
        seatPos(t, foot, t.ent);
        ServerPlayer sp = Net.handle(p);
        sp.setPos(foot[0], foot[1], foot[2]);
        sp.fallDistance = 0;
        sp.level().getChunkSource().move(sp);
    }

    private static final double[] EMBARK_LIFTS = {0.6, 0.4, 0.25, 0.1, 0.02};
    private static final double[] RECOVER_LIFTS = {0, 0.02, 0.1, 0.25, 0.6};
    private static final int UNSTICK_STEPS = 6;
    private static final double UNSTICK_STEP = 0.05;
    public static final float FAST_LIN = 3.5f;
    public static final float FAST_ANG = 0.6f;

    public static boolean fast(Structure s) {
        float lin = (float) Math.sqrt(s.lx * s.lx + s.ly * s.ly + s.lz * s.lz);
        float ang = (float) Math.sqrt(s.ax * s.ax + s.ay * s.ay + s.az * s.az);
        return lin > FAST_LIN || ang > FAST_ANG;
    }

    public boolean embark(Player p, Structure s) {
        return embark(p, s, true);
    }

    public boolean embark(Player p, Structure s, boolean manual) {
        return embark(p, s, manual, false);
    }

    public boolean embark(Player p, Structure s, boolean manual, boolean hang) {
        if (!s.hasInfo || byPlayer.containsKey(p.getUniqueId()) || s.solid || manual && s.kind == Structure.FIXED) {
            return false;
        }
        Location l = p.getLocation();
        float[] foot = toLocal(s, l.getX(), l.getY(), l.getZ());
        Walker w = new Walker(foot[0], foot[1], foot[2]);
        ShipSpace sp = new ShipSpace(engine).bind(s);
        sp.world = false;
        double lift = -1;
        for (double up : EMBARK_LIFTS) {
            if (sp.free(w.box(w.x, w.y + up, w.z))) {
                lift = up;
                break;
            }
        }
        for (int k = 0; !hang && lift < 0 && k < EMBARK_LIFTS.length; k++) {
            if (unstick(sp, w, EMBARK_LIFTS[k], false)) {
                lift = EMBARK_LIFTS[k];
            }
        }
        if (hang && unstick(sp, w, 0, true)) {
            w.onGround = false;
            w.climbing = true;
        } else {
            if (lift < 0) {
                return false;
            }
            double[] high = w.box(w.x, w.y + lift, w.z);
            double drop = sp.collide(1, high, -2.0 - lift);
            if (drop <= -2.0 - lift + 1e-6) {
                return false;
            }
            w.y = w.y + lift + drop;
            w.onGround = true;
        }
        board(p, s, w, manual, lift);
        return true;
    }

    public boolean embarkAt(Player p, Structure s, double[] spot) {
        if (!s.hasInfo || byPlayer.containsKey(p.getUniqueId()) || s.solid) {
            return false;
        }
        Walker w = new Walker(spot[0], spot[1], spot[2]);
        ShipSpace sp = new ShipSpace(engine).bind(s);
        sp.world = false;
        for (double up : RECOVER_LIFTS) {
            if (sp.free(w.box(w.x, w.y + up, w.z))) {
                w.y += up;
                w.onGround = false;
                board(p, s, w, false, up);
                return true;
            }
        }
        return false;
    }

    private void board(Player p, Structure s, Walker w, boolean manual, double lift) {
        if (Double.isNaN(rideDelta)) {
            measure(p);
        }
        float[] at = {(float) w.x, (float) w.y, (float) w.z};
        Seat t = new Seat(s, p, Kinds.nextId(s.world.world), at, at.clone(), false);
        t.walker = true;
        t.w = w;
        w.flying = p.isFlying();
        t.manual = manual;
        byPlayer.put(p.getUniqueId(), t);
        Rider v = Rider.of(engine.sessions.of(p), engine.slots);
        DiagLog.line("DECK in tick=%d p=%s id=%d local=(%.3f,%.3f,%.3f) lift=%.2f", Bukkit.getCurrentTick(), p.getName(), s.id, w.x, w.y, w.z, lift);
        v.resetBoxes = true;
        if (DeckSync.available()) {
            DeckSync.start(p);
        }
        if (manual) {
            p.sendActionBar(Component.text(Lang.t("vertex.seats.mode_pont_marche_normalement"), NamedTextColor.AQUA));
        }
    }

    public void update(SimWorld sw) {
        double[] foot = new double[3];
        for (Seat t : new ArrayList<>(byPlayer.values())) {
            if (t.s.world != sw) {
                continue;
            }
            Player p = Bukkit.getPlayer(t.uuid);
            Lang.set(p);
            if (p == null || !p.isOnline() || p.isDead() || p.getWorld() != sw.world || !sw.bodies.containsKey(t.s.id)) {
                byPlayer.remove(t.uuid);
                hide(t);
                unsync(t, p);
                continue;
            }
            if (!t.s.hasInfo) {
                continue;
            }
            t.age++;
            Input in = p.getCurrentInput();
            if (t.w != null) {
                if (VertexModule.of(engine).deck.step(t, p, in)) {
                    VertexModule.of(engine).deck.leave(p, t);
                    continue;
                }
            }
            boolean flyer = t.pilot && (t.s.vehicle != null && (t.s.vehicle.wings.length > 0 || t.s.gravityScale == 0f) || t.s.aero != null && (t.s.aero.hasHotAir() || t.s.aero.levitite > 0));
            if (t.w == null && t.age > 10 && in.isSneak() && (!flyer || in.isSprint())) {
                stand(p, true);
                continue;
            }
            seatPos(t, foot, t.ent);
            ServerPlayer sp = Net.handle(p);
            sp.setPos(foot[0], foot[1], foot[2]);
            sp.fallDistance = 0;
            sp.level().getChunkSource().move(sp);
            VertexModule.of(engine).colliders.resetFlight(sp);
            if (t.w != null && DeckSync.walking(p)) {
                show(t, p, foot);
            }
        }
    }

    private void show(Seat t, Player p, double[] foot) {
        Structure s = t.s;
        Vector3f arm = new Vector3f((float) (foot[0] - s.px), (float) (foot[1] - s.py), (float) (foot[2] - s.pz));
        Vector3f spin = new Vector3f(s.ax, s.ay, s.az).cross(arm);
        Vector3f walk = s.quat().transform(new Vector3f((float) t.w.vx, t.w.onGround ? 0f : (float) t.w.vy, (float) t.w.vz));
        for (Player o : DeckSync.viewers(p)) {
            Session vs = engine.sessions.get(o);
            double lead = vs == null ? 0 : Math.max(0, Cushion.VANILLA - Cushion.ticks(engine, vs, s));
            Packet<ClientGamePacketListener> pk = DeckSync.position(p, foot[0] + lead * ((s.lx + spin.x) / 20.0 + walk.x), foot[1] + lead * ((s.ly + spin.y) / 20.0 + walk.y), foot[2] + lead * ((s.lz + spin.z) / 20.0 + walk.z), t.w.onGround);
            DeckSync.watch(o);
            if (vs != null) {
                vs.out.add(pk);
            } else {
                Net.handle(o).connection.send(pk);
            }
        }
    }

    public void emit(SimWorld sw, Session v) {
        for (Seat t : byPlayer.values()) {
            if (t.s.world != sw) {
                continue;
            }
            if (!v.spawned.contains(t.s) || t.s.solid || t.w != null && !v.uuid.equals(t.uuid)) {
                if (t.shown.remove(v)) {
                    v.out.add(Net.passengers(t.entityId));
                    v.out.add(Net.remove(new int[] {t.entityId}));
                }
                continue;
            }
            double[] e = t.ent;
            int cushion = Cushion.ticks(engine, v, t.s);
            Integer had = t.cushions.put(v, cushion);
            if (t.shown.add(v)) {
                v.out.add(Net.spawn(t.entityId, Kinds.ITEM_DISPLAY, e[0], e[1], e[2]));
                v.out.add(Net.data(t.entityId, Net.root(cushion)));
                v.out.add(Net.passengers(t.entityId, t.playerId));
                if (t.w != null && !t.manual) {
                    v.out.add(Net.clearActionBar());
                }
            } else {
                if (had == null || had != cushion) {
                    v.out.add(Net.data(t.entityId, Net.root(cushion)));
                }
                v.out.add(Net.teleport(t.entityId, e[0], e[1], e[2]));
                if (t.age % 20 == 1) {
                    v.out.add(Net.passengers(t.entityId, t.playerId));
                }
            }
        }
    }
}
