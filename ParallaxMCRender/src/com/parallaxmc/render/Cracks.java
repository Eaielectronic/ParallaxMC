package com.parallaxmc.render;

import com.parallaxmc.engine.nms.Kinds;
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
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class Cracks {
    private static final String[] MAP = {
        "......99..8....7",
        "..7776.....8...7",
        "8....6.....8..5.",
        ".8..6.......45..",
        "..442.......4...",
        ".8..2......4....",
        "..8..11....37...",
        "...55..00.3..77.",
        ".75....3.0.666.9",
        "7.....3..1...9.9",
        ".9....3...12.9..",
        ".....4.8.8..2...",
        "....4..8.8..65..",
        ".9996...8..6..5.",
        "...6.....9.6...9",
        "...6.....99....."
    };
    private static final int[][][] STAGES = stages();
    private static final float PIXEL = 1f / 16f;
    private static final float DEPTH = 0.004f;
    private static final float LIFT = 0.002f;

    private static final class Overlay {
        int voxel;
        int face;
        int stage = -1;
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
        int want = Math.min(STAGES.length - 1, stage);
        if (o.stage >= want) {
            return;
        }
        List<DisplayPart> added = new ArrayList<>();
        for (int k = o.stage + 1; k <= want; k++) {
            for (int[] r : STAGES[k]) {
                added.add(pixels(s, voxel, face, r));
            }
        }
        o.stage = want;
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
            p.id = Kinds.nextId(s.world.world);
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
                out.add(Net.spawn(p.id, Kinds.BLOCK_DISPLAY, s.px, s.py, s.pz));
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

    private static DisplayPart pixels(Structure s, int voxel, int face, int[] r) {
        int axis = face >> 1;
        boolean positive = (face & 1) == 1;
        int ua = axis == 0 ? 1 : 0;
        int va = axis == 2 ? 1 : 2;
        float[] corner = {s.vx[voxel], s.vy[voxel], s.vz[voxel]};
        float[] size = new float[3];
        corner[ua] += r[0] * PIXEL;
        corner[va] += r[1] * PIXEL;
        size[ua] = r[2] * PIXEL;
        size[va] = r[3] * PIXEL;
        size[axis] = DEPTH;
        corner[axis] += positive ? 1f + LIFT : -LIFT - DEPTH;
        return new DisplayPart(def(), new Vector3f(corner[0], corner[1], corner[2]), new Quaternionf(), new Vector3f(size[0], size[1], size[2]), new Vector3f(), new Vector3f(0, 0, 1));
    }

    private static int[][][] stages() {
        int[][][] out = new int[10][][];
        for (int k = 0; k < out.length; k++) {
            boolean[][] left = new boolean[16][16];
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    left[y][x] = MAP[y].charAt(x) == (char) ('0' + k);
                }
            }
            List<int[]> rects = new ArrayList<>();
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    if (left[y][x]) {
                        rects.add(take(left, x, y));
                    }
                }
            }
            out[k] = rects.toArray(new int[0][]);
        }
        return out;
    }

    private static int[] take(boolean[][] left, int x, int y) {
        int w = 1;
        while (x + w < 16 && left[y][x + w]) {
            w++;
        }
        int h = 1;
        while (y + h < 16 && row(left, x, y + h, w)) {
            h++;
        }
        if (h == 1) {
            int tall = 1;
            while (y + tall < 16 && left[y + tall][x]) {
                tall++;
            }
            if (tall > w) {
                w = 1;
                h = tall;
            }
        }
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                left[y + j][x + i] = false;
            }
        }
        return new int[] {x, y, w, h};
    }

    private static boolean row(boolean[][] left, int x, int y, int w) {
        for (int i = 0; i < w; i++) {
            if (!left[y][x + i]) {
                return false;
            }
        }
        return true;
    }

    private static Models.PartDef def() {
        if (def == null) {
            def = new Models.PartDef();
            def.block = Models.state(Material.BLACK_STAINED_GLASS);
        }
        return def;
    }
}
