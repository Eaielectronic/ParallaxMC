package com.parallaxmc.engine;

import com.parallaxmc.engine.model.Models;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class RoundWheel {
    private RoundWheel() {
    }

    static void apply(Structure s, List<DisplayPart> ps) {
        int[] bb = s.bounds(0);
        int x0 = bb[0], y0 = bb[1], z0 = bb[2], x1 = bb[3] + 1, y1 = bb[4] + 1, z1 = bb[5] + 1;
        int[] ext = {x1 - x0, y1 - y0, z1 - z0};
        int thin = 0;
        for (int k = 1; k < 3; k++) {
            if (ext[k] < ext[thin]) {
                thin = k;
            }
        }
        int a1 = (thin + 1) % 3, a2 = (thin + 2) % 3;
        if (ext[a1] != ext[a2] || ext[a1] <= ext[thin] || ext[a1] < 2) {
            return;
        }
        float r = ext[a1] / 2f;
        float width = ext[thin];
        Vector3f c = new Vector3f((x0 + x1) / 2f, (y0 + y1) / 2f, (z0 + z1) / 2f);
        BlockState tire = null;
        BlockState hub = null;
        float best = -1f;
        float near = Float.MAX_VALUE;
        for (int i = 0; i < s.n; i++) {
            float[] p = {s.vx[i] + 0.5f - c.x, s.vy[i] + 0.5f - c.y, s.vz[i] + 0.5f - c.z};
            float d = p[a1] * p[a1] + p[a2] * p[a2];
            if (d > best) {
                best = d;
                tire = s.states[i];
            }
            if (d < near) {
                near = d;
                hub = s.states[i];
            }
        }
        Vector3f axis = new Vector3f();
        axis.setComponent(thin, 1f);
        int sides = 8;
        float half = (float) (r * Math.tan(Math.PI / (2 * sides)));
        for (int pass = 0; pass < 2; pass++) {
            float rr = pass == 0 ? r : r * 0.42f;
            float hw = pass == 0 ? half : rr * (float) Math.tan(Math.PI / 8);
            float wd = pass == 0 ? width : width + 0.06f;
            int count = pass == 0 ? sides : 4;
            BlockState st = pass == 0 ? tire : hub;
            for (int k = 0; k < count; k++) {
                Models.PartDef d = new Models.PartDef();
                d.block = st;
                Vector3f from = new Vector3f(c);
                Vector3f to = new Vector3f(c);
                from.setComponent(thin, c.get(thin) - wd / 2f);
                to.setComponent(thin, c.get(thin) + wd / 2f);
                from.setComponent(a1, c.get(a1) - rr);
                to.setComponent(a1, c.get(a1) + rr);
                from.setComponent(a2, c.get(a2) - hw);
                to.setComponent(a2, c.get(a2) + hw);
                d.from = from;
                d.to = to;
                d.origin = new Vector3f(c);
                d.rot = new Quaternionf().rotateAxis((float) (k * Math.PI / count), axis.x, axis.y, axis.z);
                Vector3f tm = d.rot.transform(new Vector3f(d.from).sub(d.origin)).add(d.origin);
                Vector3f sc = new Vector3f(d.to).sub(d.from).absolute();
                ps.add(new DisplayPart(d, tm, new Quaternionf(d.rot), sc, new Vector3f(c), new Vector3f(axis)));
            }
        }
        Arrays.fill(s.hidden, true);
        s.spinAxis = new Vector3f(axis);
        s.spinCenter = new Vector3f(c);
    }
}
