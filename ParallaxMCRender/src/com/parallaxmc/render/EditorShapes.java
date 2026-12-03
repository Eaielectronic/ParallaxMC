package com.parallaxmc.render;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.Meta;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.physics.Aero;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Material;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class EditorShapes {
    private EditorShapes() {
    }

    static Meta shapeData(Editor.Shape sh, Quaternionf q, boolean initial) {
        Meta v = new Meta();
        if (initial) {
            v.put(Net.BLOCK, sh.state());
            v.put(Net.FLAGS, (byte) 0x40);
            v.put(Net.GLOW, sh.glow());
            v.put(Net.BRIGHTNESS, Editor.FULL_LIGHT);
            v.put(Net.VIEW_RANGE, 2f);
        }
        v.put(Net.TRANSLATION, q.transform(new Vector3f(sh.at())));
        v.put(Net.LEFT_ROT, new Quaternionf(q).mul(sh.rot()));
        v.put(Net.SCALE, new Vector3f(sh.size()));
        v.put(Net.INTERP_DURATION, initial ? 0 : 1);
        v.put(Net.INTERP_START, 0);
        v.put(Net.POS_INTERP, 1);
        return v;
    }

    static Meta labelData(String text, float scale) {
        Meta v = new Meta();
        v.put(Net.TEXT, Net.text(text));
        v.put(Net.BILLBOARD, (byte) 3);
        v.put(Net.TEXT_BG, 0x90000000);
        v.put(Net.LINE_WIDTH, 260);
        v.put(Net.BRIGHTNESS, Editor.FULL_LIGHT);
        v.put(Net.VIEW_RANGE, 1f);
        v.put(Net.SCALE, new Vector3f(scale));
        v.put(Net.POS_INTERP, 2);
        return v;
    }

    static Editor.Shape cube(BlockState st, int glow, Vector3f center, float size) {
        return new Editor.Shape(st, glow, new Vector3f(center).sub(size / 2, size / 2, size / 2), new Vector3f(size), new Quaternionf());
    }

    static void arrow(List<Editor.Shape> out, BlockState st, int glow, Vector3f from, Vector3f dir, float len, float w) {
        Vector3f d = new Vector3f(dir).normalize();
        Quaternionf r = new Quaternionf().rotationTo(new Vector3f(0, 0, 1), d);
        Vector3f at = r.transform(new Vector3f(-w / 2, -w / 2, 0)).add(from);
        out.add(new Editor.Shape(st, glow, at, new Vector3f(w, w, len), r));
        out.add(cube(st, glow, new Vector3f(d).mul(len).add(from), w * 3f));
    }

    static List<Editor.Shape> shapes(Structure s) {
        List<Editor.Shape> out = new ArrayList<>();
        BlockState glass = Blocks.GLASS.defaultBlockState();
        int roles = 0;
        for (int i = 0; i < s.n && roles < Editor.MAX_ROLES; i++) {
            int c = Editor.role(s.states[i]);
            if (c < 0 || c == Editor.PINK) {
                continue;
            }
            roles++;
            out.add(cube(glass, c, new Vector3f(s.vx[i] + 0.5f - s.comX, s.vy[i] + 0.5f - s.comY, s.vz[i] + 0.5f - s.comZ), 1.03f));
        }
        if (s.vehicle != null) {
            BlockState blue = Editor.mat(Material.LIGHT_BLUE_CONCRETE);
            for (int k = 0; k < s.vehicle.props.length; k++) {
                int i = s.vehicle.props[k];
                Vector3f d = s.vehicle.propDir[k];
                Vector3f c = new Vector3f(s.vx[i] + 0.5f - s.comX, s.vy[i] + 0.5f - s.comY, s.vz[i] + 0.5f - s.comZ).add(new Vector3f(d).mul(0.55f));
                arrow(out, blue, Editor.CYAN, c, d, 1.4f, 0.1f);
            }
        }
        Vector3f down = s.quat().conjugate().transform(new Vector3f(0, -1, 0));
        BlockState red = Editor.mat(Material.RED_CONCRETE);
        out.add(cube(red, Editor.RED, new Vector3f(), 0.32f));
        arrow(out, red, Editor.RED, new Vector3f(down).mul(0.2f), down, 1.6f, 0.07f);
        if (s.aero != null) {
            float mass = Math.max(s.mass / 1000f, 0.001f);
            float lift = s.aero.liftTonnes(s);
            if (lift > 0) {
                Vector3f up = new Vector3f(down).negate();
                boolean flies = lift >= mass;
                arrow(out, (flies ? Editor.mat(Material.LIME_CONCRETE) : Editor.mat(Material.ORANGE_CONCRETE)), flies ? Editor.GREEN : Editor.ORANGE, new Vector3f(up).mul(0.2f), up, Math.max(0.3f, Math.min(4f, 1.6f * lift / mass)), 0.09f);
            }
            BlockState flame = Editor.mat(Material.ORANGE_STAINED_GLASS);
            for (Aero.Balloon b : s.aero.balloons) {
                out.add(cube(flame, Editor.FLAME, new Vector3f(b.cx - s.comX, b.cy - s.comY, b.cz - s.comZ), 0.5f));
            }
        }
        return out;
    }

    static float top(Structure s) {
        int max = 0;
        for (int i = 0; i < s.n; i++) {
            max = Math.max(max, s.vy[i]);
        }
        return max + 1 - s.comY + 0.6f;
    }

    static String label(Structure s, boolean full) {
        StringBuilder sb = new StringBuilder();
        sb.append("§e§l").append(s.name).append(" §7#").append(s.id).append('\n');
        sb.append(Lang.f("render.editor.mass", s.n, s.mass / 1000f));
        if (s.aero != null) {
            String b = s.aero.builder(s);
            sb.append('\n').append(b.contains("peut voler") ? "§a" : b.contains("manque") ? "§c" : "§b").append(b);
        }
        StringBuilder parts = new StringBuilder();
        if (s.vehicle != null) {
            parts.append("§3").append(Lang.f("render.editor.count_engines", s.vehicle.props.length)).append("  ");
        }
        int seats = s.seatCount();
        if (seats > 0) {
            parts.append("§a").append(seats).append(Lang.raw("render.editor.siege_2"));
        }
        if (parts.length() > 0) {
            sb.append('\n').append(parts.toString().trim());
        }
        if (full) {
            sb.append('\n').append(Lang.raw("render.editor.legend")).append(Lang.raw("render.editor.centre_masse_poids_portance"));
        } else {
            sb.append(Lang.raw("render.editor.shift_bloc_main_details"));
        }
        return sb.toString();
    }

    static Meta worldCube(BlockState st, int glow, float scale, int interp, boolean initial) {
        Meta v = new Meta();
        if (initial) {
            v.put(Net.BLOCK, st);
            v.put(Net.FLAGS, (byte) 0x40);
            v.put(Net.GLOW, glow);
            v.put(Net.BRIGHTNESS, Editor.FULL_LIGHT);
            v.put(Net.VIEW_RANGE, 3f);
        }
        float off = (1f - scale) / 2f;
        v.put(Net.TRANSLATION, new Vector3f(off));
        v.put(Net.SCALE, new Vector3f(scale));
        v.put(Net.INTERP_DURATION, interp);
        v.put(Net.INTERP_START, 0);
        return v;
    }

}
