package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Perms;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.ui.Tools;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Joints {
    public static final int WELD = 0;
    public static final int HINGE = 1;
    public static final int BALL = 2;
    public static final int ROPE = 3;
    public static final int ELASTIC = 4;
    public static final int FLEX = 5;
    public static final float SPRING_HZ = 2.2f;
    public static final float SPRING_ZETA = 0.12f;
    public static final float DAMPER_HZ = 1.0f;
    public static final float DAMPER_ZETA = 1.2f;
    public static final float SOFT_HZ = 1.5f;
    public static final float SOFT_ZETA = 0.5f;
    public static final String[] NAMES = {"weld", "hinge", "ball", "rope", "spring", "soft"};

    public static final class Joint {
        public int id;
        public Structure a;
        public Structure b;
        public int kind;
        public double[] ga;
        public double[] gb;
        public float[] axa;
        public float[] axb;
        public float[] rel;
        public float len;
        public float motor;
        public float force;
        public boolean drive;
        public long anchor = Long.MIN_VALUE;
        public float sentLen = -1;
    }

    public static final class Pending {
        public int kind;
        public float motor;
        public boolean drive;
        public Pick.Hit first;
        public long tick;
    }

    private final Engine engine;
    public final Map<Integer, Joint> all = new HashMap<>();
    private final Map<Long, List<Joint>> anchors = new HashMap<>();
    public final Map<UUID, Pending> pending = new HashMap<>();
    private int next = 1;
    private final double[] tmp = new double[3];
    private final double[] tmp2 = new double[3];

    public Joints(Engine engine) {
        this.engine = engine;
    }

    public static int kind(String s) {
        return switch (s) {
            case "soudure", "weld", "fixe" -> WELD;
            case "charniere", "charnière", "hinge", "axe", "roue" -> HINGE;
            case "rotule", "ball" -> BALL;
            case "corde", "rope", "chaine", "chaîne" -> ROPE;
            case "ressort", "elastique", "élastique", "spring", "slime" -> ELASTIC;
            case "souple", "flex", "flexible", "soft" -> FLEX;
            default -> -1;
        };
    }

    public static ItemStack tool() {
        return Tools.link();
    }

    public static boolean isTool(ItemStack it) {
        return Tools.is(it, Tools.LINK);
    }

    public void arm(Player p, int kind, float motor, boolean drive) {
        Pending pd = new Pending();
        pd.kind = kind;
        pd.motor = motor;
        pd.drive = drive;
        pending.put(p.getUniqueId(), pd);
    }

    private static float[] rot(Structure s, float x, float y, float z) {
        Vector3f v = s.quat().transform(new Vector3f(x, y, z));
        return new float[] {v.x, v.y, v.z};
    }

    private static float[] unrot(Structure s, float x, float y, float z) {
        Vector3f v = s.quat().conjugate().transform(new Vector3f(x, y, z));
        return new float[] {v.x, v.y, v.z};
    }

    private static double[] toGrid(Structure s, double x, double y, double z) {
        Vector3f v = s.quat().conjugate().transform(new Vector3f((float) (x - s.px), (float) (y - s.py), (float) (z - s.pz)));
        return new double[] {v.x + s.comX, v.y + s.comY, v.z + s.comZ};
    }

    public void click(Player p) {
        if (!Perms.tools(p)) {
            return;
        }
        Pending pd = pending.get(p.getUniqueId());
        if (pd == null) {
            p.sendMessage(Lang.t("engine.joints.choisis_abord_type_link_soudure"));
            return;
        }
        SimWorld sw = engine.worlds.get(p.getWorld());
        if (sw == null || sw.tick == pd.tick) {
            return;
        }
        pd.tick = sw.tick;
        Location eye = p.getEyeLocation();
        Vector d = eye.getDirection().normalize();
        Pick.Hit h = Pick.structures(sw, eye.getX(), eye.getY(), eye.getZ(), d.getX(), d.getY(), d.getZ(), 24);
        RayTraceResult rt = p.getWorld().rayTraceBlocks(eye, d, 24);
        boolean world = rt != null && rt.getHitBlock() != null && (h == null || rt.getHitPosition().distance(eye.toVector()) < h.dist);
        if (pd.first == null) {
            if (h == null || world) {
                p.sendMessage(Lang.t("engine.joints.vise_abord_une_structure_piece"));
                return;
            }
            pd.first = h;
            p.sendMessage(Lang.t("engine.joints.point_vise_maintenant_autre_structure", h.s.id));
            return;
        }
        Pick.Hit a = pd.first;
        pending.remove(p.getUniqueId());
        if (!sw.bodies.containsKey(a.s.id)) {
            p.sendMessage(Lang.t("engine.joints.premiere_structure_disparu"));
            return;
        }
        Structure b = null;
        double[] wb;
        if (world) {
            Vector hp = rt.getHitPosition();
            wb = new double[] {hp.getX(), hp.getY(), hp.getZ()};
        } else if (h != null && h.s != a.s) {
            b = h.s;
            wb = h.world;
        } else {
            p.sendMessage(Lang.t("engine.joints.faut_viser_une_autre_structure"));
            return;
        }
        float[] la = a.local.clone();
        if (pd.kind == HINGE && (pd.drive || pd.motor != 0)) {
            float[] nrm = a.normal;
            float dot = (la[0] - a.s.comX) * nrm[0] + (la[1] - a.s.comY) * nrm[1] + (la[2] - a.s.comZ) * nrm[2];
            la = new float[] {a.s.comX + nrm[0] * dot, a.s.comY + nrm[1] * dot, a.s.comZ + nrm[2] * dot};
        } else if (pd.kind != ROPE) {
            for (int k = 0; k < 3; k++) {
                if (a.normal[k] == 0) {
                    la[k] = Math.round(la[k] * 2f) / 2f;
                }
            }
        }
        a.s.worldOfLocalGrid(la[0], la[1], la[2], tmp);
        double[] wa = tmp.clone();
        Joint j = create(a.s, b, pd.kind, wa, wb, rot(a.s, a.normal[0], a.normal[1], a.normal[2]), pd.motor, pd.drive);
        if (world) {
            Block hb = rt.getHitBlock();
            anchorTo(j, BlockPos.asLong(hb.getX(), hb.getY(), hb.getZ()));
        }
        String what = switch (j.kind) {
            case WELD -> "soudure";
            case HINGE -> j.drive ? Lang.raw("engine.joints.charniere_motorisee_pilotage") : j.motor != 0 ? String.format(Lang.raw("engine.joints.charniere_avec_moteur_rad"), j.motor) : Lang.raw("engine.joints.charniere");
            case BALL -> "rotule";
            case ELASTIC -> String.format("ressort %.1f Hz", j.motor);
            case FLEX -> String.format("liaison souple %.1f Hz", j.motor);
            default -> String.format(Lang.raw("engine.joints.corde_blocs"), j.len);
        };
        p.sendMessage(Lang.t("engine.joints.liaison_entre", j.id, what, a.s.id, (b == null ? Lang.t("engine.joints.monde") : "#" + b.id)));
    }

    public Joint create(Structure a, Structure b, int kind, double[] wa, double[] wb, float[] axisWorld, float motor, boolean drive) {
        Joint j = new Joint();
        j.id = next++;
        j.a = a;
        j.b = b;
        j.kind = kind;
        double[] anchor = kind == WELD || kind == ELASTIC || kind == FLEX ? new double[] {(wa[0] + wb[0]) * 0.5, (wa[1] + wb[1]) * 0.5, (wa[2] + wb[2]) * 0.5} : wa;
        double[] other = kind == ROPE ? wb : anchor;
        j.ga = toGrid(a, anchor[0], anchor[1], anchor[2]);
        j.gb = b == null ? other.clone() : toGrid(b, other[0], other[1], other[2]);
        j.axa = unrot(a, axisWorld[0], axisWorld[1], axisWorld[2]);
        j.axb = b == null ? axisWorld.clone() : unrot(b, axisWorld[0], axisWorld[1], axisWorld[2]);
        Quaternionf qa = a.quat();
        Quaternionf qb = b == null ? new Quaternionf() : b.quat();
        Quaternionf rel = new Quaternionf(qb).conjugate().mul(qa);
        j.rel = new float[] {rel.x, rel.y, rel.z, rel.w};
        j.len = (float) Math.sqrt(Math.pow(wa[0] - wb[0], 2) + Math.pow(wa[1] - wb[1], 2) + Math.pow(wa[2] - wb[2], 2));
        j.motor = motor;
        j.drive = drive;
        j.force = drive || motor != 0 ? Math.max(200f, (a.mass + (b == null ? a.mass : b.mass)) * 40f) : 0f;
        soften(j, motor, -1f);
        all.put(j.id, j);
        send(j);
        return j;
    }

    public Joint grid(Structure a, Structure b, int kind, double[] ga, double[] gb, float[] axa, float[] axb, float len, float motor, boolean drive) {
        Joint j = new Joint();
        j.id = next++;
        j.a = a;
        j.b = b;
        j.kind = kind;
        j.ga = ga;
        j.gb = gb;
        j.axa = axa;
        j.axb = axb;
        j.rel = new float[] {0, 0, 0, 1};
        j.len = len;
        j.motor = motor;
        j.drive = drive;
        j.force = drive || motor != 0 ? Math.max(4000f, (a.n + (b == null ? a.n : b.n)) * 4000f) : 0f;
        soften(j, motor, -1f);
        all.put(j.id, j);
        send(j);
        return j;
    }

    public Joint soft(Structure a, Structure b, int kind, double[] ga, double[] gb, float hz, float zeta) {
        Joint j = new Joint();
        j.id = next++;
        j.a = a;
        j.b = b;
        j.kind = kind;
        j.ga = ga;
        j.gb = gb;
        j.axa = new float[] {0, 1, 0};
        j.axb = new float[] {0, 1, 0};
        j.rel = new float[] {0, 0, 0, 1};
        soften(j, hz, zeta);
        all.put(j.id, j);
        send(j);
        return j;
    }

    private static void soften(Joint j, float hz, float zeta) {
        if (j.kind != ELASTIC && j.kind != FLEX) {
            return;
        }
        j.drive = false;
        j.motor = hz > 0 ? hz : j.kind == ELASTIC ? SPRING_HZ : SOFT_HZ;
        j.force = zeta >= 0 ? zeta : j.kind == ELASTIC ? SPRING_ZETA : SOFT_ZETA;
    }

    public void detach(Joint j) {
        all.remove(j.id);
        unanchor(j);
    }

    public void copy(Joint o, Structure a, Structure b) {
        Joint j = new Joint();
        j.id = next++;
        j.a = a;
        j.b = b;
        j.kind = o.kind;
        j.ga = o.ga;
        j.gb = o.gb;
        j.axa = o.axa;
        j.axb = o.axb;
        j.rel = o.rel;
        j.len = o.len;
        j.motor = o.motor;
        j.force = o.force;
        j.drive = o.drive;
        all.put(j.id, j);
        send(j);
    }

    public boolean hasDrive(Structure s) {
        for (Joint j : all.values()) {
            if (j.drive && (j.a == s || j.b == s)) {
                return true;
            }
        }
        return false;
    }

    private void anchorTo(Joint j, long key) {
        unanchor(j);
        j.anchor = key;
        if (key != Long.MIN_VALUE) {
            anchors.computeIfAbsent(key, k -> new ArrayList<>()).add(j);
        }
    }

    private void unanchor(Joint j) {
        if (j.anchor == Long.MIN_VALUE) {
            return;
        }
        List<Joint> l = anchors.get(j.anchor);
        if (l != null) {
            l.remove(j);
            if (l.isEmpty()) {
                anchors.remove(j.anchor);
            }
        }
        j.anchor = Long.MIN_VALUE;
    }

    private static boolean holds(World w, int x, int y, int z) {
        return w.isChunkLoaded(x >> 4, z >> 4) && w.getBlockAt(x, y, z).getType().isSolid();
    }

    private void autoAnchor(Joint j) {
        if (j.b != null || j.anchor != Long.MIN_VALUE) {
            return;
        }
        World w = j.a.world.world;
        double[][] probe = {{0, 0, 0}, {0.02, 0, 0}, {-0.02, 0, 0}, {0, 0.02, 0}, {0, -0.02, 0}, {0, 0, 0.02}, {0, 0, -0.02}};
        for (double[] d : probe) {
            int x = (int) Math.floor(j.gb[0] + d[0]);
            int y = (int) Math.floor(j.gb[1] + d[1]);
            int z = (int) Math.floor(j.gb[2] + d[2]);
            if (holds(w, x, y, z)) {
                anchorTo(j, BlockPos.asLong(x, y, z));
                return;
            }
        }
    }

    public void blockChanged(World w, int x, int y, int z) {
        if (anchors.isEmpty()) {
            return;
        }
        List<Joint> l = anchors.get(BlockPos.asLong(x, y, z));
        if (l == null || holds(w, x, y, z)) {
            return;
        }
        for (Joint j : new ArrayList<>(l)) {
            if (j.a.world.world == w) {
                snap(j, j.gb[0], j.gb[1], j.gb[2]);
            }
        }
    }

    public boolean watches(int x, int y, int z) {
        return !anchors.isEmpty() && anchors.containsKey(BlockPos.asLong(x, y, z));
    }

    public void snap(Joint j, double x, double y, double z) {
        remove(j);
        snapDetached(j, x, y, z);
    }

    public void snapDetached(Joint j, double x, double y, double z) {
        World w = j.a.world.world;
        Location at = new Location(w, x, y, z);
        if (j.kind == ROPE) {
            int chains = Math.max(1, Math.round(j.len / 2f));
            w.dropItemNaturally(at, new ItemStack(Material.IRON_CHAIN, chains));
            w.playSound(at, Sound.BLOCK_CHAIN_BREAK, 1f, 0.9f);
            w.spawnParticle(Particle.BLOCK, at, 16, 0.2, 0.2, 0.2, Material.IRON_CHAIN.createBlockData());
        } else {
            w.playSound(at, Sound.BLOCK_WOOD_BREAK, 0.8f, 1.3f);
            w.spawnParticle(Particle.CRIT, at, 10, 0.2, 0.2, 0.2, 0.1);
        }
    }

    public void tick(SimWorld sw) {
        if (sw.tick % 40 != 0) {
            return;
        }
        for (Joint j : new ArrayList<>(all.values())) {
            if (j.a.world != sw) {
                continue;
            }
            if (!sw.bodies.containsKey(j.a.id) || (j.b != null && !sw.bodies.containsKey(j.b.id))) {
                remove(j);
                continue;
            }
            if (j.anchor != Long.MIN_VALUE) {
                int x = BlockPos.getX(j.anchor), y = BlockPos.getY(j.anchor), z = BlockPos.getZ(j.anchor);
                if (sw.world.isChunkLoaded(x >> 4, z >> 4) && !holds(sw.world, x, y, z)) {
                    snap(j, j.gb[0], j.gb[1], j.gb[2]);
                }
            }
        }
    }

    public void send(Joint j) {
        autoAnchor(j);
        Cmd c = j.a.world.cmd();
        c.u8(20).i32(j.id).i32(j.a.id).i32(j.b == null ? -1 : j.b.id).u8(j.kind);
        for (double v : j.ga) {
            c.f64(v);
        }
        for (double v : j.gb) {
            c.f64(v);
        }
        for (float v : j.axa) {
            c.f32(v);
        }
        for (float v : j.axb) {
            c.f32(v);
        }
        for (float v : j.rel) {
            c.f32(v);
        }
        c.f32(j.len).f32(j.drive ? 0f : j.motor).f32(j.force);
    }

    public void remove(Joint j) {
        all.remove(j.id);
        unanchor(j);
        if (engine.worlds.containsValue(j.a.world)) {
            j.a.world.cmd().u8(21).i32(j.id);
        }
    }

    public int removeOf(Structure s) {
        int n = 0;
        for (Joint j : new ArrayList<>(all.values())) {
            if (j.a == s || j.b == s) {
                remove(j);
                n++;
            }
        }
        return n;
    }

    public void removed(Structure s) {
        for (Joint j : new ArrayList<>(all.values())) {
            if (j.a == s || j.b == s) {
                all.remove(j.id);
                unanchor(j);
                    }
        }
    }

    public boolean drive(Structure s, int forward, int turn, double yaw, Cmd c) {
        boolean any = false;
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double lx = fz;
        double lz = -fx;
        for (Joint j : all.values()) {
            if (!j.drive || (j.b != s && j.a != s)) {
                continue;
            }
            Structure wheel = j.a == s ? j.b : j.a;
            if (wheel == null) {
                continue;
            }
            any = true;
            float[] ax = rot(j.a, j.axa[0], j.axa[1], j.axa[2]);
            double roll = ax[0] * lx + ax[2] * lz;
            double side = (wheel.px - s.px) * lx + (wheel.pz - s.pz) * lz;
            double sgn = roll >= 0 ? 1 : -1;
            double speed = j.motor != 0 ? Math.abs(j.motor) : 8;
            double v = speed * (forward - turn * Math.signum(side) * 0.7) * sgn;
            if (j.a != wheel) {
                v = -v;
            }
            float torque = Math.max(j.force, (s.mass + wheel.mass * 4f) * 3f);
            c.u8(22).i32(j.id).f32((float) v).f32(forward == 0 && turn == 0 ? torque * 0.3f : torque);
        }
        if (any && s.hasInfo) {
            Vector3f up = s.quat().transform(new Vector3f(0, 1, 0));
            float yawRate = s.ax * up.x + s.ay * up.y + s.az * up.z;
            float mass = s.mass;
            for (Joint j : all.values()) {
                if (j.drive && (j.a == s || j.b == s)) {
                    Structure w = j.a == s ? j.b : j.a;
                    if (w != null) {
                        mass += w.mass;
                    }
                }
            }
            float inertia = mass * Math.max(s.radius * s.radius * 0.3f, 1f);
            float speed = (float) Math.sqrt(s.lx * s.lx + s.lz * s.lz);
            float dir = forward < 0 ? -1f : 1f;
            float target = turn * 1.3f * dir * Math.min(1f, 0.35f + speed / 4f);
            float gain = turn != 0 || speed > 0.5f ? 3f : 0f;
            Vector3f t = new Vector3f(up).mul((target - yawRate) * inertia * gain);
            c.body(Cmd.BODY_FORCE, s.id).f32(0).f32(0).f32(0).f32(t.x).f32(t.y).f32(t.z);
        }
        return any;
    }

    public void save(YamlConfiguration y) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Joint j : all.values()) {
            Map<String, Object> m = new HashMap<>();
            m.put("a", j.a.id);
            m.put("b", j.b == null ? -1 : j.b.id);
            m.put("kind", j.kind);
            m.put("ga", List.of(j.ga[0], j.ga[1], j.ga[2]));
            m.put("gb", List.of(j.gb[0], j.gb[1], j.gb[2]));
            m.put("axa", List.of((double) j.axa[0], (double) j.axa[1], (double) j.axa[2]));
            m.put("axb", List.of((double) j.axb[0], (double) j.axb[1], (double) j.axb[2]));
            m.put("rel", List.of((double) j.rel[0], (double) j.rel[1], (double) j.rel[2], (double) j.rel[3]));
            m.put("len", (double) j.len);
            m.put("motor", (double) j.motor);
            m.put("force", (double) j.force);
            m.put("drive", j.drive);
            if (j.anchor != Long.MIN_VALUE) {
                m.put("anchor", j.anchor);
            }
            out.add(m);
        }
        y.set("joints", out);
    }

    private static double[] d3(Object o) {
        List<?> l = (List<?>) o;
        return new double[] {((Number) l.get(0)).doubleValue(), ((Number) l.get(1)).doubleValue(), ((Number) l.get(2)).doubleValue()};
    }

    private static float[] f(Object o) {
        List<?> l = (List<?>) o;
        float[] r = new float[l.size()];
        for (int i = 0; i < r.length; i++) {
            r[i] = ((Number) l.get(i)).floatValue();
        }
        return r;
    }

    public int load(ConfigurationSection y, Map<Integer, Structure> byOld) {
        int n = 0;
        for (Map<?, ?> m : y.getMapList("joints")) {
            try {
                Structure a = byOld.get(((Number) m.get("a")).intValue());
                int bo = ((Number) m.get("b")).intValue();
                Structure b = bo < 0 ? null : byOld.get(bo);
                if (a == null || (bo >= 0 && b == null)) {
                    continue;
                }
                Joint j = new Joint();
                j.id = next++;
                j.a = a;
                j.b = b;
                j.kind = ((Number) m.get("kind")).intValue();
                j.ga = d3(m.get("ga"));
                j.gb = d3(m.get("gb"));
                j.axa = f(m.get("axa"));
                j.axb = f(m.get("axb"));
                j.rel = f(m.get("rel"));
                j.len = ((Number) m.get("len")).floatValue();
                j.motor = ((Number) m.get("motor")).floatValue();
                j.force = ((Number) m.get("force")).floatValue();
                j.drive = Boolean.TRUE.equals(m.get("drive"));
                if (m.get("anchor") instanceof Number an) {
                    anchorTo(j, an.longValue());
                }
                all.put(j.id, j);
                send(j);
                n++;
            } catch (RuntimeException ignored) {
            }
        }
        return n;
    }
}
