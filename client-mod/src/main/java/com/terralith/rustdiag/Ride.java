package com.terralith.rustdiag;

import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaternionfc;
import org.joml.Vector3d;

public final class Ride {
    private static final double FIND = 24;
    private static final double BOXES = 3;
    private static final double EPS = 1e-7;
    private static final long T0 = System.nanoTime();
    private static final ConcurrentLinkedQueue<String> arrivals = new ConcurrentLinkedQueue<>();
    private static volatile int root = -1;
    private static long lastFrame;
    private static final double SHAKE = 0.03;
    private static final double JOLT = 0.06;
    private static final double SLIDE = 0.5;
    private static final int SLIDE_TICKS = 4;
    private static final java.util.ArrayDeque<Vector3d> locs = new java.util.ArrayDeque<>();
    private static Vec3 prevWorld;
    private static Vec3 prevWorldStep;
    private static final int QUIET = 10;
    private static Vec3 cam1;
    private static Vec3 cam2;
    private static Vec3 world1;
    private static Vec3 world2;
    private static long dtPrev;
    private static String cause = "";
    private static Vector3d prevStep;
    private static Vec3 prevRoot3;
    private static final double JERK = 0.04;
    private static boolean idle;
    private static int idleTicks;
    private static int onTicks;
    private static int frameRoot = -1;
    private static final int SETTLE = 10;
    private static long tickNo;
    private static long lastAlert = -1000;
    private static int prevRoot = -1;
    private static Vector3d prevLoc;
    private static int prevSup = -1;
    private static boolean prevIdle;
    private static int falling;
    private static final java.util.Map<Integer, Integer> inside = new java.util.HashMap<>();
    private static final int[] alerts = new int[4];

    private Ride() {
    }

    public static String t(long nanos) {
        return String.format(Locale.ROOT, "%.2f", (nanos - T0) / 1e6);
    }

    public static void reset() {
        arrivals.clear();
        lastFrame = 0;
        cam1 = cam2 = world1 = world2 = null;
        prevRoot = -1;
        prevLoc = null;
        prevSup = -1;
        falling = 0;
        inside.clear();
        java.util.Arrays.fill(alerts, 0);
        prevStep = null;
        prevRoot3 = null;
        locs.clear();
        prevWorld = null;
        prevWorldStep = null;
    }

    public static void arrive(String kind, int id) {
        if (!Diag.on()) {
            return;
        }
        boolean entity = kind.equals("mv") || kind.equals("sync") || kind.equals("tp");
        if (entity && id != root) {
            return;
        }
        arrivals.add("NET k=" + kind + " id=" + id + " t=" + t(System.nanoTime()));
    }

    public static void tick(Minecraft mc, LocalPlayer p, long n) {
        String a;
        int nEx = 0;
        int nPk = 0;
        int nMv = 0;
        while ((a = arrivals.poll()) != null) {
            Diag.line(a);
            if (a.contains("k=ex")) {
                nEx++;
            } else if (a.contains("k=pk")) {
                nPk++;
            } else {
                nMv++;
            }
        }
        cause = "dernier tick : poussées " + nEx + ", décalages " + nPk + ", paquets structure " + nMv;
        tickNo = n;
        Entity r = findRoot(mc, p);
        if (r == null) {
            root = -1;
            prevRoot = -1;
            prevLoc = null;
            prevStep = null;
            prevRoot3 = null;
            inside.clear();
            return;
        }
        root = r.getId();
        Quaterniond q = rotation(r, 1f);
        Vec3 rel = p.position().subtract(r.position());
        Vector3d loc = q.conjugate(new Quaterniond()).transform(new Vector3d(rel.x, rel.y, rel.z));
        AABB me = p.getBoundingBox();
        int sup = -1;
        int over = 0;
        double deepest = 0;
        double gap = Double.NaN;
        java.util.Map<Integer, Integer> nowInside = new java.util.HashMap<>();
        for (Entity e : mc.level.getEntities((Entity) null, me.inflate(BOXES), e -> e.getType() == EntityTypes.SHULKER)) {
            AABB b = e.getBoundingBox();
            double ox = Math.min(b.maxX, me.maxX) - Math.max(b.minX, me.minX);
            double oy = Math.min(b.maxY, me.maxY) - Math.max(b.minY, me.minY);
            double oz = Math.min(b.maxZ, me.maxZ) - Math.max(b.minZ, me.minZ);
            if (ox > EPS && oz > EPS && Math.abs(b.maxY - me.minY) < 0.002) {
                sup = e.getId();
            }
            if (ox > EPS && oz > EPS && b.maxY <= me.minY + 0.6 && b.maxY > me.minY - 1.0) {
                double g = me.minY - b.maxY;
                if (Double.isNaN(gap) || Math.abs(g) < Math.abs(gap)) {
                    gap = g;
                }
            }
            if (ox > EPS && oy > EPS && oz > EPS) {
                over++;
                deepest = Math.max(deepest, Math.min(ox, Math.min(oy, oz)));
                if (Math.min(ox, oz) > 1e-4 && oy > 1e-4) {
                    nowInside.put(e.getId(), side(me, b, ox <= oz));
                }
            }
        }
        Input k = p.input.keyPresses;
        String keys = (k.forward() ? "F" : "") + (k.backward() ? "B" : "") + (k.left() ? "L" : "") + (k.right() ? "R" : "") + (k.jump() ? "J" : "") + (k.shift() ? "S" : "") + (k.sprint() ? "X" : "");
        boolean still = keys.isEmpty() || keys.equals("S");
        idleTicks = still ? idleTicks + 1 : 0;
        onTicks = sup != -1 || over > 0 ? onTicks + 1 : 0;
        idle = still && idleTicks >= SETTLE && onTicks >= SETTLE;
        detect(mc, p, sup, loc, nowInside, keys);
        Diag.line("RT n=" + n + " t=" + t(System.nanoTime()) + " root=" + root + " rp=" + Diag.v(r.position()) + " rq=" + String.format(Locale.ROOT, "%.5f,%.5f,%.5f,%.5f", q.x, q.y, q.z, q.w)
            + " pp=" + Diag.v(p.position()) + " loc=" + String.format(Locale.ROOT, "%.5f,%.5f,%.5f", loc.x, loc.y, loc.z) + " vel=" + Diag.v(p.getDeltaMovement())
            + " sup=" + sup + " g=" + (p.onGround() ? 1 : 0) + " hc=" + (p.horizontalCollision ? 1 : 0) + " keys=" + (keys.isEmpty() ? "-" : keys) + " yaw=" + Diag.f(p.getYRot())
            + " ov=" + over + ":" + String.format(Locale.ROOT, "%.5f", deepest) + " gap=" + (Double.isNaN(gap) ? "-" : String.format(Locale.ROOT, "%.4f", gap)));
    }

    public static void frame(Minecraft mc, DeltaTracker tracker) {
        if (!Diag.on() || root < 0 || mc.player == null || mc.level == null) {
            return;
        }
        Entity r = mc.level.getEntity(root);
        if (r == null) {
            return;
        }
        long now = System.nanoTime();
        long dt = lastFrame == 0 ? 0 : now - lastFrame;
        lastFrame = now;
        float pt = mc.gameRenderer.mainCamera().getCameraEntityPartialTicks(tracker);
        Vec3 cam = mc.gameRenderer.mainCamera().position();
        Vec3 rr = r.getPosition(pt);
        Vec3 pr = mc.player.getPosition(pt);
        Vec3 rel = cam.subtract(rr);
        if (frameRoot != root) {
            frameRoot = root;
            cam1 = cam2 = world1 = world2 = null;
        }
        if (idle && cam1 != null && cam2 != null && dtPrev > 0 && dt > 0) {
            double ratio = Math.min(4.0, (double) dt / dtPrev);
            Vec3 guess = cam1.add(cam1.subtract(cam2).scale(ratio));
            double err = rel.distanceTo(guess);
            Vec3 wguess = world1.add(world1.subtract(world2).scale(ratio));
            double werr = cam.distanceTo(wguess);
            if (err > SHAKE && werr > JOLT) {
                alert(mc, 0, "saccade", String.format(Locale.ROOT, "la caméra saute de %.0f mm par rapport à la plateforme et de %.0f mm dans le monde (%s)", err * 1000, werr * 1000, cause));
            } else if (err > SHAKE) {
                alert(mc, 3, "plateforme", String.format(Locale.ROOT, "la plateforme saute de %.0f mm à l'écran, caméra fluide dans le monde (%s)", err * 1000, cause));
            } else if (werr > JOLT) {
                alert(mc, 0, "saccade", String.format(Locale.ROOT, "la caméra saute de %.0f mm dans le monde (%s)", werr * 1000, cause));
            }
        }
        cam2 = cam1;
        cam1 = rel;
        world2 = world1;
        world1 = cam;
        dtPrev = dt;
        Quaterniond qi = rotation(r, pt).conjugate();
        Vec3 dp = pr.subtract(rr);
        Vec3 dc = cam.subtract(rr);
        Vector3d lp = qi.transform(new Vector3d(dp.x, dp.y, dp.z));
        Vector3d lc = qi.transform(new Vector3d(dc.x, dc.y, dc.z));
        Diag.line("FR t=" + t(now) + " dt=" + String.format(Locale.ROOT, "%.2f", dt / 1e6) + " pt=" + String.format(Locale.ROOT, "%.3f", pt)
            + " cam=" + Diag.v(dc) + " pl=" + Diag.v(dp) + " rr=" + Diag.v(rr)
            + " lp=" + String.format(Locale.ROOT, "%.4f,%.4f,%.4f", lp.x, lp.y, lp.z) + " lc=" + String.format(Locale.ROOT, "%.4f,%.4f,%.4f", lc.x, lc.y, lc.z));
    }

    private static int side(AABB me, AABB b, boolean alongX) {
        double c = alongX ? (me.minX + me.maxX) - (b.minX + b.maxX) : (me.minZ + me.maxZ) - (b.minZ + b.maxZ);
        return (alongX ? 2 : 4) + (c > 0 ? 1 : 0);
    }

    private static void detect(Minecraft mc, LocalPlayer p, int sup, Vector3d loc, java.util.Map<Integer, Integer> nowInside, String keys) {
        if (prevRoot != root) {
            prevStep = null;
            prevRoot3 = null;
            locs.clear();
        }
        Vec3 world = p.position();
        Vec3 worldStep = prevWorld == null ? null : world.subtract(prevWorld);
        prevWorld = world;
        if (prevRoot == root && prevLoc != null) {
            double dh = Math.hypot(loc.x - prevLoc.x, loc.z - prevLoc.z);
            double dy = loc.y - prevLoc.y;
            Vector3d step = new Vector3d(loc).sub(prevLoc);
            Vec3 rootStep = prevRoot3 == null ? Vec3.ZERO : mc.level.getEntity(root).position().subtract(prevRoot3);
            if (idle && prevIdle && prevStep != null && p.onGround()) {
                double jerk = Math.hypot(step.x - prevStep.x, step.z - prevStep.z);
                double wjerk = worldStep == null || prevWorldStep == null ? 0 : Math.hypot(worldStep.x - prevWorldStep.x, worldStep.z - prevWorldStep.z);
                if (jerk > JERK && wjerk > JERK) {
                    alert(mc, 0, "saccade", String.format(Locale.ROOT, "le joueur glisse par à-coup de %.0f mm/tick sur la plateforme et %.0f mm/tick dans le monde (plateforme %.0f mm/tick ; %s)", jerk * 1000, wjerk * 1000, Math.hypot(rootStep.x, rootStep.z) * 1000, cause));
                } else if (jerk > JERK) {
                    alert(mc, 3, "plateforme", String.format(Locale.ROOT, "la plateforme saute de %.0f mm/tick, joueur fluide dans le monde (plateforme %.0f mm/tick ; %s)", jerk * 1000, Math.hypot(rootStep.x, rootStep.z) * 1000, cause));
                }
            }
            prevStep = step;
            prevWorldStep = worldStep;
            if (!idle) {
                locs.clear();
            }
            locs.addLast(new Vector3d(loc));
            while (locs.size() > SLIDE_TICKS + 1) {
                locs.removeFirst();
            }
            if (idle && locs.size() == SLIDE_TICKS + 1) {
                Vector3d first = locs.peekFirst();
                double slid = Math.hypot(loc.x - first.x, loc.z - first.z);
                if (slid > SLIDE) {
                    alert(mc, 1, "ejection", String.format(Locale.ROOT, "glisse de %.2f bloc en %d ticks sans touche", slid, SLIDE_TICKS));
                    locs.clear();
                }
            }
            if (prevSup != -1 && sup == -1 && !p.onGround() && !keys.contains("J") && onTicks == 0) {
                falling = 1;
            } else if (falling > 0 && !p.onGround() && dy < -0.05) {
                falling++;
                if (falling == 3) {
                    alert(mc, 1, "ejection", String.format(Locale.ROOT, "appui perdu sans saut, chute de %.2f bloc, touches %s", -dy, keys.isEmpty() ? "-" : keys));
                }
            } else if (p.onGround()) {
                falling = 0;
            }
            for (java.util.Map.Entry<Integer, Integer> en : inside.entrySet()) {
                Integer was = en.getValue();
                if (!nowInside.containsKey(en.getKey()) && prevLoc != null) {
                    Entity b = mc.level.getEntity(en.getKey());
                    if (b != null) {
                        int now = side(p.getBoundingBox(), b.getBoundingBox(), was < 4);
                        if (now != was) {
                            alert(mc, 2, "traversee", "boîte " + en.getKey() + " traversée");
                        }
                    }
                }
            }
            for (Integer id : nowInside.keySet()) {
                if (!inside.containsKey(id)) {
                    alert(mc, 3, "dans-boite", "boîte " + id + " dans le joueur (le client l'ignore)");
                }
            }
        }
        inside.clear();
        inside.putAll(nowInside);
        prevRoot = root;
        prevLoc = loc;
        prevRoot3 = mc.level.getEntity(root) == null ? null : mc.level.getEntity(root).position();
        prevSup = sup;
        prevIdle = idle;
    }

    private static void alert(Minecraft mc, int kind, String what, String detail) {
        alerts[kind]++;
        Diag.line("AUTO what=" + what + " n=" + tickNo + " t=" + t(System.nanoTime()) + " pos=" + (mc.player == null ? "-" : Diag.v(mc.player.position())) + " detail=" + detail.replace(' ', '_'));
        if (mc.player != null && tickNo - lastAlert >= QUIET) {
            lastAlert = tickNo;
            mc.player.sendOverlayMessage(net.minecraft.network.chat.Component.literal("§c" + what + "§7 : " + detail + " §8(saccades " + alerts[0] + ", éjections " + alerts[1] + ", traversées " + alerts[2] + ", plateforme " + alerts[3] + ")"));
        }
    }

    private static Entity findRoot(Minecraft mc, LocalPlayer p) {
        Entity best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : mc.level.getEntities((Entity) null, p.getBoundingBox().inflate(FIND), e -> e.getType() == EntityTypes.ITEM_DISPLAY && !e.getPassengers().isEmpty())) {
            if (!(e.getPassengers().getFirst() instanceof Display)) {
                continue;
            }
            double d = e.position().distanceToSqr(p.position());
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    private static Quaterniond rotation(Entity r, float progress) {
        if (r.getPassengers().getFirst() instanceof Display d && d.renderState() != null) {
            Quaternionfc f = d.renderState().transformation().get(d.calculateInterpolationProgress(progress)).leftRotation();
            return new Quaterniond(f.x(), f.y(), f.z(), f.w());
        }
        return new Quaterniond();
    }
}
