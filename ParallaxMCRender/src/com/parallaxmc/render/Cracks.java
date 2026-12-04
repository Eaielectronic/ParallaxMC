package com.parallaxmc.render;

import com.parallaxmc.engine.DisplayPart;
import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.model.Models;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.player.Session;
import com.parallaxmc.engine.player.Sessions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.entity.EntityTypes;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class Cracks {
    private static final float[][] SEGMENTS = {
        {0.50f, 0.50f, 0.62f, 0.38f},
        {0.50f, 0.50f, 0.36f, 0.58f},
        {0.62f, 0.38f, 0.78f, 0.34f},
        {0.36f, 0.58f, 0.24f, 0.74f},
        {0.62f, 0.38f, 0.66f, 0.18f},
        {0.50f, 0.50f, 0.55f, 0.72f},
        {0.78f, 0.34f, 0.92f, 0.42f},
        {0.24f, 0.74f, 0.10f, 0.70f},
        {0.55f, 0.72f, 0.70f, 0.86f},
        {0.36f, 0.58f, 0.18f, 0.46f}
    };
    private static final float WIDTH = 0.05f;
    private static final float DEPTH = 0.01f;
    private static final float LIFT = 0.003f;

    private static final class Overlay {
        int voxel;
        int face;
        final List<DisplayPart> shown = new ArrayList<>();
    }

    private final Engine e;
    private final Map<Structure, Overlay> overlays = new HashMap<>();
    private static Models.PartDef def;

    Cracks(Engine e) {
        this.e = e;
    }

    void set(Structure s, int voxel, int face, int stage) {
        Overlay o = overlays.get(s);
        if (o != null && (stage < 0 || o.voxel != voxel || o.face != face || !present(s, o))) {
            drop(s, o);
            o = null;
        }
        if (stage < 0 || !e.passengers || voxel < 0 || voxel >= s.n || !s.hasInfo || s.solid) {
            return;
        }
        if (o == null) {
            o = new Overlay();
            o.voxel = voxel;
            o.face = face;
            overlays.put(s, o);
        }
        int want = Math.min(SEGMENTS.length, stage + 1);
        if (o.shown.size() >= want) {
            return;
        }
        List<DisplayPart> added = new ArrayList<>();
        for (int k = o.shown.size(); k < want; k++) {
            added.add(segment(s, voxel, face, SEGMENTS[k]));
        }
        o.shown.addAll(added);
        attach(s, added);
    }

    void forget(Structure s) {
        overlays.remove(s);
    }

    private static boolean present(Structure s, Overlay o) {
        return o.shown.isEmpty() || Arrays.asList(s.parts).contains(o.shown.get(0));
    }

    private void drop(Structure s, Overlay o) {
        overlays.remove(s);
        List<DisplayPart> keep = new ArrayList<>(Arrays.asList(s.parts));
        if (!keep.removeAll(o.shown)) {
            return;
        }
        int[] ids = o.shown.stream().mapToInt(p -> p.id).toArray();
        rebuild(s, keep);
        for (Session v : Sessions.watchers(s)) {
            Player p = Bukkit.getPlayer(v.uuid);
            if (p != null && v.spawned.contains(s)) {
                Net.send(Net.handle(p), List.of(Net.remove(ids), Net.passengers(s.rootId, v.riders(s))));
            }
        }
    }

    private void attach(Structure s, List<DisplayPart> added) {
        List<DisplayPart> all = new ArrayList<>(Arrays.asList(s.parts));
        for (DisplayPart p : added) {
            p.id = Bukkit.getUnsafe().nextEntityId(s.world.world);
            all.add(p);
        }
        rebuild(s, all);
        Quaternionf q = s.quat();
        int it = s.interp < 0 ? e.interp : s.interp;
        for (Session v : Sessions.watchers(s)) {
            Player pl = Bukkit.getPlayer(v.uuid);
            if (pl == null || !v.spawned.contains(s)) {
                continue;
            }
            List<Packet<? super ClientGamePacketListener>> out = new ArrayList<>();
            for (DisplayPart p : added) {
                out.add(Net.spawn(p.id, EntityTypes.BLOCK_DISPLAY, s.px, s.py, s.pz));
                out.add(Net.data(p.id, Net.part(p.def.block, null, s.partTranslation(p, q), s.partRotation(p, q), p.scale, it, e.viewRange)));
            }
            out.add(Net.passengers(s.rootId, v.riders(s)));
            Net.send(Net.handle(pl), out);
        }
    }

    private static void rebuild(Structure s, List<DisplayPart> parts) {
        s.parts = parts.toArray(new DisplayPart[0]);
        s.riderIds = Arrays.copyOf(s.displayIds, s.displayIds.length + s.parts.length);
        for (int i = 0; i < s.parts.length; i++) {
            s.riderIds[s.displayIds.length + i] = s.parts[i].id;
        }
        s.allIds = Arrays.copyOf(s.riderIds, s.riderIds.length + 1);
        s.allIds[s.riderIds.length] = s.rootId;
        s.rootRot = null;
        s.frame = null;
        if (s.lodFrames != null) {
            s.lodFrames.clear();
        }
    }

    private static DisplayPart segment(Structure s, int voxel, int face, float[] seg) {
        int axis = face >> 1;
        boolean positive = (face & 1) == 1;
        int ua = axis == 0 ? 1 : 0;
        int va = axis == 2 ? 1 : 2;
        Vector3f n = unit(axis, positive ? 1 : -1);
        Vector3f u = unit(ua, 1);
        Vector3f w = unit(va, 1);
        Vector3f dir = new Vector3f(u).mul(seg[2] - seg[0]).add(new Vector3f(w).mul(seg[3] - seg[1]));
        float len = dir.length() + WIDTH;
        dir.normalize();
        Vector3f side = new Vector3f(n).cross(dir);
        Quaternionf r = new Quaternionf().setFromNormalized(new Matrix3f(dir, side, n));
        Vector3f base = new Vector3f(s.vx[voxel], s.vy[voxel], s.vz[voxel]);
        base.add(new Vector3f(u).mul((seg[0] + seg[2]) * 0.5f)).add(new Vector3f(w).mul((seg[1] + seg[3]) * 0.5f));
        if (positive) {
            base.add(n.x * n.x, n.y * n.y, n.z * n.z);
        }
        base.add(new Vector3f(n).mul(LIFT));
        Vector3f corner = new Vector3f(base).sub(new Vector3f(dir).mul(len * 0.5f)).sub(new Vector3f(side).mul(WIDTH * 0.5f));
        return new DisplayPart(def(), corner, r, new Vector3f(len, WIDTH, DEPTH), new Vector3f(), new Vector3f(0, 0, 1));
    }

    private static Vector3f unit(int axis, int sign) {
        return new Vector3f(axis == 0 ? sign : 0, axis == 1 ? sign : 0, axis == 2 ? sign : 0);
    }

    private static Models.PartDef def() {
        if (def == null) {
            def = new Models.PartDef();
            def.block = Models.state(Material.BLACK_CONCRETE);
        }
        return def;
    }
}
