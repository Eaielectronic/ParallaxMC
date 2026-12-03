package com.parallaxmc.create;

import com.parallaxmc.create.Pistons;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Meta;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.render.Editor;
import com.parallaxmc.render.Scene;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.PistonHead;
import org.bukkit.block.data.type.TechnicalPiston;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class PistonView {
    public static final int MAX_SHOWN = 160;

    public static final class View {
        public int[] ids = new int[0];
        public String piston;
        public int len = -1;
        public int count = -1;
        public boolean chosen;
        public World world;
    }

    private static final class Arm {
        Scene scene;
        int hideIn = -1;
        double sent = Double.NaN;
        int segs;
    }

    private final Pistons pistons;
    private final Map<UUID, View> views = new HashMap<>();
    private final Map<String, Arm> arms = new HashMap<>();

    public PistonView(Pistons pistons) {
        this.pistons = pistons;
    }

    private static BlockState state(Material m) {
        return ((CraftBlockData) m.createBlockData()).getState();
    }

    private static Meta box(BlockState st, Vector3f t, Quaternionf q, Vector3f scale, int interp) {
        Meta v = new Meta();
        v.put(Net.BLOCK, st);
        v.put(Net.TRANSLATION, t);
        v.put(Net.LEFT_ROT, q);
        v.put(Net.SCALE, scale);
        v.put(Net.INTERP_DURATION, interp);
        v.put(Net.VIEW_RANGE, 1.5f);
        return v;
    }

    private static Meta move(Vector3f t, Quaternionf q, Vector3f scale, int interp) {
        Meta v = new Meta();
        v.put(Net.TRANSLATION, t);
        v.put(Net.LEFT_ROT, q);
        v.put(Net.SCALE, scale);
        v.put(Net.INTERP_START, 0);
        v.put(Net.INTERP_DURATION, interp);
        return v;
    }

    private static Vector3f[] pose(Pistons.P p, double ext, int i) {
        Vector3f dir = new Vector3f(p.face.getModX(), p.face.getModY(), p.face.getModZ());
        Quaternionf q = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), dir);
        float end = (float) ext + 0.05f;
        int n = end <= Pistons.RECESS ? 0 : (int) Math.ceil(end - Pistons.RECESS);
        float b = end - i;
        float a = Math.max(0.03f, end - i - 1);
        if (i >= n || b <= a) {
            a = 0.03f;
            b = 0.03f;
        }
        float len = b - a;
        Vector3f center = new Vector3f(0.5f, 0.5f, 0.5f).add(new Vector3f(dir).mul((a + b) / 2f - 0.5f));
        Vector3f t = new Vector3f(center).add(q.transform(new Vector3f(-Pistons.POLE / 2, -len / 2, -Pistons.POLE / 2)));
        return new Vector3f[] {t, new Vector3f(Pistons.POLE, len, Pistons.POLE)};
    }

    private void arms(int tick) {
        BlockState wood = state(Material.STRIPPED_OAK_WOOD);
        for (Map.Entry<String, Pistons.P> en : pistons.all.entrySet()) {
            Pistons.P p = en.getValue();
            World w = Bukkit.getWorld(p.world);
            Arm a = arms.get(en.getKey());
            if (w == null || !w.isChunkLoaded(p.x >> 4, p.z >> 4)) {
                continue;
            }
            if (!p.show) {
                if (a == null) {
                    continue;
                }
                if (a.hideIn < 0) {
                    a.hideIn = 3;
                    Vector3f[] tuck = tucked(p);
                    a.scene.update(0, move(tuck[0], new Quaternionf(), tuck[1], 0), box(head(p), tuck[0], new Quaternionf(), tuck[1], 0));
                    for (int i = 0; i < a.segs; i++) {
                        a.scene.update(i + 1, move(new Vector3f(0.5f), new Quaternionf(), new Vector3f(0), 0), box(wood, new Vector3f(0.5f), new Quaternionf(), new Vector3f(0), 0));
                    }
                } else if (--a.hideIn == 0) {
                    a.scene.close();
                    arms.remove(en.getKey());
                }
                continue;
            }
            boolean follow = p.moving != null;
            int interp = follow || Math.abs(p.rate) < 1e-6 ? 1 : 2;
            double max = Math.max(p.len, p.moved);
            double ext = Math.max(0, Math.min(max, follow ? p.shown : p.shown + p.rate * interp));
            Vector3f dir = new Vector3f(p.face.getModX(), p.face.getModY(), p.face.getModZ());
            Quaternionf q = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), dir);
            int segs = (int) Math.ceil(max) + 1;
            if (a == null || a.segs != segs) {
                if (a != null) {
                    a.scene.close();
                }
                a = new Arm();
                a.segs = segs;
                a.scene = new Scene(w, p.x, p.y, p.z);
                a.scene.range = 64;
                List<EntityType<?>> kinds = new ArrayList<>();
                List<Meta> states = new ArrayList<>();
                kinds.add(EntityTypes.BLOCK_DISPLAY);
                states.add(box(head(p), new Vector3f(dir).mul((float) ext), new Quaternionf(), new Vector3f(1), 0));
                for (int i = 0; i < segs; i++) {
                    Vector3f[] ps = pose(p, ext, i);
                    kinds.add(EntityTypes.BLOCK_DISPLAY);
                    states.add(box(wood, ps[0], q, ps[1], 0));
                }
                a.scene.define(kinds, states);
                a.sent = ext;
                arms.put(en.getKey(), a);
                continue;
            }
            a.hideIn = -1;
            if (Math.abs(ext - a.sent) < 1e-4) {
                continue;
            }
            a.sent = ext;
            Vector3f ht = new Vector3f(dir).mul((float) ext);
            a.scene.update(0, move(ht, new Quaternionf(), new Vector3f(1), interp), box(head(p), ht, new Quaternionf(), new Vector3f(1), 0));
            for (int i = 0; i < segs; i++) {
                Vector3f[] ps = pose(p, ext, i);
                a.scene.update(i + 1, move(ps[0], q, ps[1], interp), box(wood, ps[0], q, ps[1], 0));
            }
        }
        arms.keySet().removeIf(k -> {
            if (pistons.all.containsKey(k)) {
                return false;
            }
            arms.get(k).scene.close();
            return true;
        });
    }

    private static Vector3f[] tucked(Pistons.P p) {
        Vector3f t = new Vector3f(p.face.getModX() > 0 ? 0.01f : p.face.getModX() < 0 ? 0.02f : 0f, p.face.getModY() > 0 ? 0.01f : p.face.getModY() < 0 ? 0.02f : 0f, p.face.getModZ() > 0 ? 0.01f : p.face.getModZ() < 0 ? 0.02f : 0f);
        Vector3f sc = new Vector3f(1f - 0.03f * Math.abs(p.face.getModX()), 1f - 0.03f * Math.abs(p.face.getModY()), 1f - 0.03f * Math.abs(p.face.getModZ()));
        return new Vector3f[] {t, sc};
    }

    private static BlockState head(Pistons.P p) {
        return ((CraftBlockData) Material.PISTON_HEAD.createBlockData(d -> {
            PistonHead h = (PistonHead) d;
            h.setFacing(p.face);
            h.setShort(true);
            h.setType(p.sticky ? TechnicalPiston.Type.STICKY : TechnicalPiston.Type.NORMAL);
        })).getState();
    }

    public void shutdown() {
        for (Arm a : arms.values()) {
            a.scene.close();
        }
        arms.clear();
    }

    public void tick(int tick) {
        arms(tick);
        for (Player pl : Bukkit.getOnlinePlayers()) {
            View v = views.computeIfAbsent(pl.getUniqueId(), k -> new View());
            if (v.world != pl.getWorld()) {
                v.ids = new int[0];
                v.piston = null;
                v.world = pl.getWorld();
            }
            Frame out = new Frame();
            update(pl, v, out, tick);
            if (!out.isEmpty()) {
                Net.send(Net.handle(pl), out);
            }
        }
        if (tick % 200 == 0) {
            views.keySet().removeIf(u -> Bukkit.getPlayer(u) == null);
            pistons.selected.keySet().removeIf(u -> Bukkit.getPlayer(u) == null);
            pistons.aimed.keySet().removeIf(u -> Bukkit.getPlayer(u) == null);
        }
    }

    private void update(Player pl, View v, Frame out, int tick) {
        if (!Pistons.isKey(pl.getInventory().getItemInMainHand())) {
            hide(v, out);
            pistons.aimed.remove(pl.getUniqueId());
            return;
        }
        String sk = pistons.selected.get(pl.getUniqueId());
        Pistons.P p = pistons.byKey(sk);
        boolean chosen = p != null;
        if (p == null) {
            Block t = pl.getTargetBlockExact(8);
            if (t != null) {
                p = pistons.all.get(t.getWorld().getUID() + ":" + t.getX() + ":" + t.getY() + ":" + t.getZ());
            }
        }
        if (p == null || !p.world.equals(pl.getWorld().getUID())) {
            hide(v, out);
            pistons.aimed.remove(pl.getUniqueId());
            return;
        }
        int len = chosen ? aimLength(pl, p) : p.len;
        pistons.aimed.put(pl.getUniqueId(), new int[] {len});
        String key = p.world + ":" + p.x + ":" + p.y + ":" + p.z;
        boolean refresh = !key.equals(v.piston) || v.len != len || v.chosen != chosen || tick % 40 == 0;
        if (!refresh) {
            return;
        }
        List<Block> set = pistons.pushed(p);
        int reach = pistons.reach(p, len);
        hide(v, out);
        v.piston = key;
        v.len = len;
        v.chosen = chosen;
        v.count = set == null ? -1 : set.size();
        World w = pl.getWorld();
        BlockFace f = p.face;
        Vector3f dir = new Vector3f(f.getModX(), f.getModY(), f.getModZ());
        List<int[]> ids = new ArrayList<>();
        double bx = p.x, by = p.y, bz = p.z;
        int okLen = Math.min(len, reach);
        Quaternionf q = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), dir);
        float w2 = 0.08f;
        if (okLen > 0) {
            Vector3f center = new Vector3f(0.5f, 0.5f, 0.5f).add(new Vector3f(dir).mul(0.5f + okLen / 2f));
            Vector3f t = new Vector3f(center).add(q.transform(new Vector3f(-w2 / 2, -okLen / 2f, -w2 / 2)));
            spawn(w, out, ids, bx, by, bz, state(Material.LIGHT_BLUE_CONCRETE), Editor.CYAN, t, q, new Vector3f(w2, okLen, w2));
        }
        if (len > okLen) {
            float bad = len - okLen;
            Vector3f center = new Vector3f(0.5f, 0.5f, 0.5f).add(new Vector3f(dir).mul(0.5f + okLen + bad / 2f));
            Vector3f t = new Vector3f(center).add(q.transform(new Vector3f(-w2 / 2, -bad / 2f, -w2 / 2)));
            spawn(w, out, ids, bx, by, bz, state(Material.RED_CONCRETE), Editor.RED, t, q, new Vector3f(w2, bad, w2));
        }
        BlockState head = ((CraftBlockData) Material.PISTON_HEAD.createBlockData(d -> ((PistonHead) d).setFacing(f))).getState();
        spawn(w, out, ids, bx + f.getModX() * len, by + f.getModY() * len, bz + f.getModZ() * len, head, len > okLen ? Editor.RED : Editor.GREEN, new Vector3f(0.01f), new Quaternionf(), new Vector3f(0.98f));
        if (set != null) {
            BlockState glass = state(Material.GLASS);
            int step = Math.max(1, (set.size() + MAX_SHOWN / 2 - 1) / (MAX_SHOWN / 2));
            for (int i = 0; i < set.size(); i += step) {
                Block b = set.get(i);
                spawn(w, out, ids, b.getX(), b.getY(), b.getZ(), glass, Editor.ORANGE, new Vector3f(-0.01f), new Quaternionf(), new Vector3f(1.02f));
                spawn(w, out, ids, b.getX() + f.getModX() * len, b.getY() + f.getModY() * len, b.getZ() + f.getModZ() * len, glass, len > okLen ? Editor.RED : Editor.GREEN, new Vector3f(0.05f), new Quaternionf(), new Vector3f(0.9f));
            }
        }
        String text;
        if (set == null) {
            text = Lang.raw("create.pistonview.bloque_bloc_immobile_plus") + Lang.t("create.pistons.blocks", Pistons.MAX_BLOCKS);
        } else {
            text = String.format(Lang.raw("create.pistonview.course_bloc_bloc_pousse"), len, set.size(), len > okLen ? Lang.raw("create.pistonview.bloque_dela") + okLen : "", chosen ? "§aclic droit : valider §7· Shift + clic droit : annuler" : Lang.raw("create.pistonview.clic_droit_sur_piston_pour"));
        }
        int label = Bukkit.getUnsafe().nextEntityId(w);
        ids.add(new int[] {label});
        double lx = bx + 0.5 + f.getModX() * (len + 1) * 0.5, ly = by + 1.6 + Math.max(0, f.getModY()) * len, lz = bz + 0.5 + f.getModZ() * (len + 1) * 0.5;
        out.add(Net.spawn(label, EntityTypes.TEXT_DISPLAY, lx, ly, lz));
        Meta d = new Meta();
        d.put(Net.TEXT, Net.text(text));
        d.put(Net.BILLBOARD, (byte) 3);
        d.put(Net.TEXT_BG, 0x90000000);
        d.put(Net.LINE_WIDTH, 260);
        d.put(Net.BRIGHTNESS, Editor.FULL_LIGHT);
        out.add(Net.data(label, d));
        v.ids = new int[ids.size()];
        for (int i = 0; i < ids.size(); i++) {
            v.ids[i] = ids.get(i)[0];
        }
    }

    private static void spawn(World w, Frame out, List<int[]> ids, double x, double y, double z, BlockState st, int glow, Vector3f t, Quaternionf q, Vector3f scale) {
        int id = Bukkit.getUnsafe().nextEntityId(w);
        ids.add(new int[] {id});
        out.add(Net.spawn(id, EntityTypes.BLOCK_DISPLAY, x, y, z));
        Meta v = new Meta();
        v.put(Net.BLOCK, st);
        v.put(Net.FLAGS, (byte) 0x40);
        v.put(Net.GLOW, glow);
        v.put(Net.BRIGHTNESS, Editor.FULL_LIGHT);
        v.put(Net.VIEW_RANGE, 3f);
        v.put(Net.TRANSLATION, t);
        v.put(Net.LEFT_ROT, q);
        v.put(Net.SCALE, scale);
        out.add(Net.data(id, v));
    }

    private static void hide(View v, Frame out) {
        if (v.ids.length > 0) {
            out.add(Net.remove(v.ids));
        }
        v.ids = new int[0];
        v.piston = null;
        v.len = -1;
    }

    public static int aimLength(Player pl, Pistons.P p) {
        Location eye = pl.getEyeLocation();
        Vector d = eye.getDirection().normalize();
        BlockFace f = p.face;
        double ax = p.x + 0.5, ay = p.y + 0.5, az = p.z + 0.5;
        double ux = f.getModX(), uy = f.getModY(), uz = f.getModZ();
        double wx = eye.getX() - ax, wy = eye.getY() - ay, wz = eye.getZ() - az;
        double b = ux * d.getX() + uy * d.getY() + uz * d.getZ();
        double dd = ux * wx + uy * wy + uz * wz;
        double e = d.getX() * wx + d.getY() * wy + d.getZ() * wz;
        double den = 1 - b * b;
        double s = den < 1e-6 ? dd : (dd - b * e) / den;
        return (int) Math.max(1, Math.min(Pistons.MAX_LEN, Math.round(s - 1)));
    }
}
