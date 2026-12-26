package com.parallaxmc.vertex.deck;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.diag.DiagLog;
import com.parallaxmc.engine.machines.Feel;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.player.Cushion;
import com.parallaxmc.engine.player.Session;
import com.parallaxmc.vertex.Rider;
import com.parallaxmc.vertex.Seats;
import com.parallaxmc.vertex.VertexModule;
import com.parallaxmc.vertex.nms.DeckSync;
import com.parallaxmc.vertex.nms.ShipSpace;
import com.parallaxmc.vertex.nms.View;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Deck {
    public enum Mode {
        OFF, AUTO, AUTOMID, MOVE, ALWAYS;

        public static Mode parse(String s, Mode def) {
            if (s == null) {
                return def;
            }
            return switch (s.toLowerCase(Locale.ROOT)) {
                case "non", "false", "off", "jamais", "never" -> OFF;
                case "besoin", "auto", "needed", "necessaire", "nécessaire" -> AUTO;
                case "automid", "mid" -> AUTOMID;
                case "move", "bouge", "moving", "zero", "instant" -> MOVE;
                case "toujours", "always", "true", "on", "oui" -> ALWAYS;
                default -> def;
            };
        }

        public String label() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private static final float GRAVITY = 0.08f;
    private static final float UPRIGHT = (float) Math.cos(Math.toRadians(45));
    private static final double NO_FLOOR = 2.5;
    private static final int GROUND_LAG = 3;
    private static final int LANDING_TICKS = 3;
    private static final double FLY_OUT = 1.5;
    private final Engine e;
    private final ShipSpace space;
    private final Walker.Controls controls = new Walker.Controls();
    private final Map<UUID, Mode> personal = new HashMap<>();
    public Mode mode = Mode.MOVE;
    public double roughSpin = 0.3;
    public double roughSpeed = 4.0;
    public double midSpin = 0.06;
    public double midSpeed = 0.6;
    public double moveSpin = 0.005;
    public double moveSpeed = 0.02;
    public int calmTicks = 30;
    public boolean turnView = true;
    public int boarded;
    public int left;

    public Deck(Engine e) {
        this.e = e;
        this.space = new ShipSpace(e);
    }

    public void load(FileConfiguration c) {
        mode = Mode.parse(c.getString("players.deck", "move"), Mode.MOVE);
        roughSpin = c.getDouble("players.deck-spin", roughSpin);
        roughSpeed = c.getDouble("players.deck-speed", roughSpeed);
        midSpin = c.getDouble("players.deck-mid-spin", midSpin);
        midSpeed = c.getDouble("players.deck-mid-speed", midSpeed);
        moveSpin = c.getDouble("players.deck-move-spin", moveSpin);
        moveSpeed = c.getDouble("players.deck-move-speed", moveSpeed);
        calmTicks = c.getInt("players.deck-calm-ticks", calmTicks);
        turnView = c.getBoolean("players.deck-turn-view", turnView);
    }

    public Mode modeOf(Player p) {
        return personal.getOrDefault(p.getUniqueId(), mode);
    }

    public void setPersonal(Player p, Mode m) {
        if (m == null) {
            personal.remove(p.getUniqueId());
        } else {
            personal.put(p.getUniqueId(), m);
        }
    }

    private Seats seats() {
        return VertexModule.of(e).seats;
    }

    private static float upY(Structure s) {
        return s.quat().transform(new Vector3f(0, 1, 0)).y;
    }

    private static final class Motion {
        double px, py, pz;
        float comX, comY, comZ;
        final Quaternionf q = new Quaternionf();
        int tick = Integer.MIN_VALUE;
        double lin;
        double ang;
    }

    private final Map<Integer, Motion> motion = new HashMap<>();

    private Motion motion(Structure s) {
        Motion m = motion.computeIfAbsent(s.id, k -> new Motion());
        int now = s.world.tick;
        if (m.tick == now) {
            return m;
        }
        Quaternionf q = s.quat();
        if (m.tick != Integer.MIN_VALUE && now > m.tick) {
            double dt = (now - m.tick) / 20.0;
            Vector3f shift = m.q.transform(new Vector3f(s.comX - m.comX, s.comY - m.comY, s.comZ - m.comZ));
            double dx = s.px - m.px - shift.x, dy = s.py - m.py - shift.y, dz = s.pz - m.pz - shift.z;
            double lin = Math.sqrt(dx * dx + dy * dy + dz * dz) / dt;
            Quaternionf d = new Quaternionf(m.q).conjugate().mul(q);
            double ang = 2 * Math.acos(Math.min(1.0, Math.abs(d.w))) / dt;
            m.lin = m.lin * 0.6 + lin * 0.4;
            m.ang = m.ang * 0.6 + ang * 0.4;
        }
        m.px = s.px;
        m.py = s.py;
        m.pz = s.pz;
        m.comX = s.comX;
        m.comY = s.comY;
        m.comZ = s.comZ;
        m.q.set(q);
        m.tick = now;
        return m;
    }

    private double linSpeed(Structure s) {
        return Math.max(Math.sqrt(s.lx * s.lx + s.ly * s.ly + s.lz * s.lz), motion(s).lin);
    }

    private double angSpeed(Structure s) {
        return Math.max(Math.sqrt(s.ax * s.ax + s.ay * s.ay + s.az * s.az), motion(s).ang);
    }

    public boolean rough(Structure s, Mode m) {
        if (m == Mode.MOVE) {
            return angSpeed(s) > moveSpin || linSpeed(s) > moveSpeed;
        }
        boolean mid = m == Mode.AUTOMID;
        return angSpeed(s) > (mid ? midSpin : roughSpin) || linSpeed(s) > (mid ? midSpeed : roughSpeed);
    }

    public boolean calm(Structure s, Mode m) {
        if (m == Mode.MOVE) {
            return angSpeed(s) <= moveSpin && linSpeed(s) <= moveSpeed;
        }
        boolean mid = m == Mode.AUTOMID;
        return angSpeed(s) < (mid ? midSpin : roughSpin) * 0.4 && linSpeed(s) < (mid ? midSpeed : roughSpeed) * 0.3;
    }

    private boolean able(Player p) {
        return !VertexModule.of(e).bunks.sleeping(p.getUniqueId()) && p.getGameMode() != GameMode.SPECTATOR && !p.isGliding() && !p.isInsideVehicle() && !p.isSleeping() && !p.isDead() && !p.isSwimming();
    }

    public void tick(SimWorld sw) {
        VertexModule vis = VertexModule.of(e);
        if (sw.tick % 200 == 0) {
            motion.keySet().retainAll(sw.bodies.keySet());
        }
        for (Seats.Seat t : seats().byPlayer.values()) {
            if (t.s.world == sw) {
                motion(t.s);
            }
        }
        for (Player p : sw.world.getPlayers()) {
            Rider v = vis.peek(p);
            if (v != null && v.carrier >= 0) {
                Structure c = sw.bodies.get(v.carrier);
                if (c != null) {
                    motion(c);
                }
            }
        }
        for (Player p : sw.world.getPlayers()) {
            Seats.Seat t = seats().of(p);
            Mode m = modeOf(p);
            if (t != null) {
                if (t.w != null && t.s.world == sw) {
                    land(p, t, m);
                }
                continue;
            }
            if (m == Mode.OFF || !able(p)) {
                continue;
            }
            if (p.isFlying()) {
                Structure in = around(sw, p, m);
                if (in != null && seats().embarkAt(p, in, local(in, p))) {
                    boarded++;
                }
                continue;
            }
            Structure lad = ladder(sw, p);
            if (lad != null) {
                if (seats().embark(p, lad, false, true)) {
                    boarded++;
                    continue;
                }
                if (DiagLog.on()) {
                    DiagLog.line("DECK refus-echelle tick=%d p=%s id=%d", sw.tick, p.getName(), lad.id);
                }
            }
            if (!grounded(sw, p)) {
                continue;
            }
            Rider v = vis.peek(p);
            Structure s = v != null && v.carrying && v.carrier >= 0 ? sw.bodies.get(v.carrier) : null;
            if (s == null || !eligible(s, m)) {
                s = over(sw, p, m);
            }
            if (s != null && eligible(s, m)) {
                if (seats().embark(p, s, false)) {
                    boarded++;
                } else if (DiagLog.on()) {
                    DiagLog.line("DECK refus tick=%d p=%s id=%d", sw.tick, p.getName(), s.id);
                }
            }
        }
    }

    private void land(Player p, Seats.Seat t, Mode m) {
        boolean still = m != Mode.ALWAYS && calm(t.s, m) && (t.w.onGround || t.w.flying) && !t.w.climbing;
        t.calm = still ? t.calm + 1 : 0;
        boolean done = t.quit || !t.manual && (m == Mode.OFF || t.s.solid || t.calm >= calmTicks);
        t.landing = done ? t.landing + 1 : 0;
        if (t.landing > LANDING_TICKS) {
            leave(p, t, !t.w.flying && rough(t.s, Mode.MOVE));
        }
    }

    public static double[] local(Structure s, Player p) {
        double[] at = s.world.aboard(p.getEntityId(), s.id);
        if (at != null) {
            return at;
        }
        Location l = p.getLocation();
        at = new double[3];
        s.localGridOfWorld(l.getX(), l.getY(), l.getZ(), at);
        return at;
    }

    private static boolean within(Structure s, double x, double y, double z, double margin) {
        int[] b = s.bounds(0);
        return x > b[0] - margin && x < b[3] + 1 + margin && y > b[1] - margin && y < b[4] + 1 + margin && z > b[2] - margin && z < b[5] + 1 + margin;
    }

    private Structure around(SimWorld sw, Player p, Mode m) {
        for (Structure s : sw.bodies.values()) {
            if (!eligible(s, m)) {
                continue;
            }
            double[] at = local(s, p);
            if (!within(s, at[0], at[1], at[2], 0)) {
                continue;
            }
            ShipSpace hull = space.bind(s);
            hull.world = false;
            double depth = at[1] - s.bounds(0)[1] + 1;
            boolean floor = hull.collide(1, new Walker(at[0], at[1], at[2]).box(at[0], at[1], at[2]), -depth) > -depth + 1e-6;
            hull.world = true;
            if (floor) {
                return s;
            }
        }
        return null;
    }

    private boolean grounded(SimWorld sw, Player p) {
        if (p.isOnGround() || sw.standing(p.getEntityId())) {
            return true;
        }
        Session v = e.sessions.get(p);
        return v != null && Bukkit.getCurrentTick() - v.grounded <= GROUND_LAG;
    }

    public boolean recover(SimWorld sw, Player p, SimWorld.Setback back) {
        Mode m = modeOf(p);
        Structure s = sw.bodies.get(back.body());
        if (s == null || m == Mode.OFF || !able(p) || !eligible(s, m) || !seats().embarkAt(p, s, back.spot())) {
            return false;
        }
        boarded++;
        return true;
    }

    private boolean eligible(Structure s, Mode m) {
        if (!s.hasInfo || s.solid || s.n == 0 || upY(s) < UPRIGHT) {
            return false;
        }
        if (s.kind == Structure.FIXED) {
            return m == Mode.ALWAYS;
        }
        return m == Mode.ALWAYS || rough(s, m);
    }

    private Structure ladder(SimWorld sw, Player p) {
        Location l = p.getLocation();
        for (Structure s : sw.bodies.values()) {
            double dx = l.getX() - s.px, dy = l.getY() - s.py, dz = l.getZ() - s.pz, r = s.radius + 2;
            if (dx * dx + dy * dy + dz * dz > r * r || !s.hasInfo || s.solid || s.n == 0 || upY(s) < UPRIGHT || Feel.turn(s) != null) {
                continue;
            }
            Vector3f lf = new Quaternionf(s.quat()).conjugate().transform(new Vector3f((float) dx, (float) dy, (float) dz)).add(s.comX, s.comY, s.comZ);
            ShipSpace sp = space.bind(s);
            if (sp.climbable(lf.x, lf.y + 0.01, lf.z)) {
                return s;
            }
        }
        return null;
    }

    private Structure over(SimWorld sw, Player p, Mode m) {
        Location l = p.getLocation();
        if (p.getVelocity().getY() > 0.1) {
            return null;
        }
        for (Structure s : sw.bodies.values()) {
            double dx = l.getX() - s.px, dy = l.getY() - s.py, dz = l.getZ() - s.pz, r = s.radius + 2;
            if (dx * dx + dy * dy + dz * dz > r * r || !eligible(s, m)) {
                continue;
            }
            Vector3f lf = new Quaternionf(s.quat()).conjugate().transform(new Vector3f((float) (l.getX() - s.px), (float) (l.getY() - s.py), (float) (l.getZ() - s.pz))).add(s.comX, s.comY, s.comZ);
            Walker probe = new Walker(lf.x, lf.y, lf.z);
            double[] b = probe.box(lf.x, lf.y + 0.05, lf.z);
            ShipSpace sp = space.bind(s);
            sp.world = false;
            boolean clear = sp.free(b);
            double d = sp.collide(1, b, -0.65);
            sp.world = true;
            if (!clear) {
                continue;
            }
            if (d > -0.65 + 1e-6) {
                return s;
            }
        }
        return null;
    }

    private void velocityAt(Structure s, double[] world, double[] out) {
        Vector3f arm = new Vector3f((float) (world[0] - s.px), (float) (world[1] - s.py), (float) (world[2] - s.pz));
        Vector3f spin = new Vector3f(s.ax, s.ay, s.az).cross(arm);
        out[0] = (s.lx + spin.x) / 20.0;
        out[1] = (s.ly + spin.y) / 20.0;
        out[2] = (s.lz + spin.z) / 20.0;
    }

    public void leave(Player p, Seats.Seat t, boolean aboard) {
        Walker w = t.w;
        Structure s = t.s;
        DiagLog.line("DECK out tick=%d p=%s id=%d local=(%.3f,%.3f,%.3f)", s.world.tick, p.getName(), s.id, w.x, w.y, w.z);
        t.ex = (float) w.x;
        t.ey = (float) w.y + 0.001f;
        t.ez = (float) w.z;
        seats().stand(p, aboard);
        if (!aboard) {
            launch(p, s, w);
        }
        p.setFallDistance((float) w.fall);
        if (w.flying && p.getAllowFlight()) {
            p.setFlying(true);
        }
        left++;
    }

    private void launch(Player p, Structure s, Walker w) {
        double[] at = new double[3];
        s.worldOfLocalGrid((float) w.x, (float) w.y + 0.001f, (float) w.z, at);
        double[] sv = new double[3];
        velocityAt(s, at, sv);
        Vector3f lv = s.quat().transform(new Vector3f((float) w.vx, (float) w.vy, (float) w.vz));
        DeckSync.launch(p, sv[0] + lv.x, sv[1] + Math.max(lv.y, 0), sv[2] + lv.z);
    }

    public static double heading(Quaternionf q) {
        Vector3f f = q.transform(new Vector3f(0, 0, 1));
        if (f.x * f.x + f.z * f.z < 1e-6f) {
            f = q.transform(new Vector3f(1, 0, 0));
            return Math.toDegrees(Math.atan2(-f.x, f.z)) - 90;
        }
        return Math.toDegrees(Math.atan2(-f.x, f.z));
    }

    public boolean step(Seats.Seat t, Player p, Input in) {
        Structure s = t.s;
        Walker w = t.w;
        Quaternionf q = s.quat();
        Quaternionf inv = new Quaternionf(q).conjugate();
        Location l = p.getLocation();
        double yr = Math.toRadians(l.getYaw());
        Vector3f f = inv.transform(new Vector3f((float) -Math.sin(yr), 0f, (float) Math.cos(yr)));
        double localYaw = Math.atan2(-f.x, f.z);
        Vector3f g = upY(s) > UPRIGHT ? new Vector3f(0, -GRAVITY, 0) : inv.transform(new Vector3f(0, -GRAVITY, 0));
        boolean jump = in.isJump() || t.jumpLatch;
        t.jumpLatch = false;
        if (jump && !t.jumpHeld) {
            if (t.age - t.jumpEdge <= 7 && p.getAllowFlight()) {
                w.flying = !w.flying;
                t.jumpEdge = -100;
            } else {
                t.jumpEdge = t.age;
            }
        }
        t.jumpHeld = jump;
        controls.forward = in.isForward();
        controls.backward = in.isBackward();
        controls.left = in.isLeft();
        controls.right = in.isRight();
        controls.jump = jump;
        controls.sneak = in.isSneak();
        controls.sprint = in.isSprint() || p.isSprinting();
        double landed = w.tick(space.bind(s), controls, localYaw, g.x, g.y, g.z);
        if (landed > 3 && p.getGameMode() != GameMode.CREATIVE) {
            p.damage(Math.ceil(landed - 3));
        }
        if (p.getAllowFlight() && p.isFlying() != w.flying) {
            p.setFlying(w.flying);
        }
        t.lx = (float) w.x;
        t.ly = (float) w.y;
        t.lz = (float) w.z;
        if (DiagLog.on()) {
            DiagLog.line("WALK tick=%d p=%s id=%d local=(%.3f,%.3f,%.3f) v=(%.3f,%.3f,%.3f) g=%b wall=%b echelle=%b", s.world.tick, p.getName(), s.id, w.x, w.y, w.z, w.vx, w.vy, w.vz, w.onGround, w.hitWall, w.climbing);
        }
        if (turnView) {
            double h = heading(q);
            if (!Double.isNaN(t.heading)) {
                double d = h - t.heading;
                d = ((d + 540) % 360) - 180;
                if (Math.abs(d) < 45) {
                    t.turning += d;
                }
                double now = t.turning / Math.max(1, Cushion.ticks(e, e.sessions.of(p), s));
                if (Math.abs(now) > 0.01) {
                    View.turn(p, (float) now);
                    t.turning -= now;
                }
            }
            t.heading = h;
        }
        if (w.flying) {
            return !within(s, w.x, w.y, w.z, FLY_OUT);
        }
        ShipSpace hull = space.bind(s);
        hull.world = false;
        double[] box = w.box(w.x, w.y, w.z);
        int[] b = s.bounds(0);
        double depth = Math.max(NO_FLOOR, w.y - b[1] + 1);
        boolean noHull = !w.onGround && !w.climbing && w.vy < 0 && hull.collide(1, box, -depth) <= -depth + 1e-6;
        boolean offHull = w.onGround && hull.collide(1, box, -0.05) <= -0.05 + 1e-9;
        hull.world = true;
        boolean onWorld = offHull && hull.collide(1, box, -0.05) > -0.05 + 1e-9;
        if (noHull || onWorld) {
            DiagLog.line("DECK why tick=%d p=%s %s local=(%.3f,%.3f,%.3f) v=(%.3f,%.3f,%.3f) g=%b", s.world.tick, p.getName(), noHull ? "vide-dessous" : "sol-du-monde", w.x, w.y, w.z, w.vx, w.vy, w.vz, w.onGround);
            return true;
        }
        boolean below = w.y < b[1] - 3;
        boolean outside = !w.onGround && (w.x < b[0] - 1.5 || w.x > b[3] + 2.5 || w.z < b[2] - 1.5 || w.z > b[5] + 2.5) && w.y < b[4] + 1;
        if (below || outside) {
            DiagLog.line("DECK why tick=%d p=%s %s local=(%.3f,%.3f,%.3f)", s.world.tick, p.getName(), below ? "sous" : "dehors", w.x, w.y, w.z);
        }
        return below || outside;
    }
}
