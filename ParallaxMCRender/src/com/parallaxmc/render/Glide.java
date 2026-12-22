package com.parallaxmc.render;

import com.parallaxmc.engine.DisplayPart;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.model.Models;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.nms.Turn;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import org.joml.Quaternionf;

final class Glide {
    private static final int SPAN = 16;
    private static final int GROW = 3;
    private static final int MARGIN = 2;
    private static final float DRIFT = 0.02f;
    private static final float STILL = 0.002f;
    private static final float RESTED = 0.0002f;

    static final class Plan {
        private int tick = -1000;
        private int from;
        private int span;
        private int told = -1;
        private int reach = SPAN;
        private boolean join;
        private boolean timed;
        private Quaternionf a;
        private Quaternionf b;
        private int[] ids;
        private float comX;
        private float comY;
        private float comZ;
        private Frame frame;
        private Frame animated;
    }

    private final Map<Structure, Map<Integer, Plan>> plans = new WeakHashMap<>();

    static boolean fits(Structure s) {
        return !s.wheelMode && !s.exact && s.batch == 1 && s.state != 3;
    }

    boolean restart(Structure s) {
        Map<Integer, Plan> live = plans.get(s);
        if (live == null) {
            return false;
        }
        for (Plan p : live.values()) {
            p.join = true;
        }
        return true;
    }

    void send(Frame out, Watch.Lod st, Structure s, int lag, int m, int tick) {
        Plan p = plans.computeIfAbsent(s, k -> new HashMap<>()).computeIfAbsent(lag * 16 + m, k -> new Plan());
        advance(p, s, lag, DRIFT * m, tick);
        if (st.glide != p) {
            st.glide = p;
            if (p.frame == null) {
                p.join = true;
            } else if (!p.timed) {
                p.frame = pose(s, p.b, p.span, false);
                p.timed = true;
            }
            for (DisplayPart pt : s.parts) {
                if (pt.def.anim != Models.ANIM_NONE) {
                    out.add(Net.data(pt.id, Net.interpolation(lag)));
                }
            }
        }
        if (p.frame != null) {
            out.addAll(p.frame);
        }
        if (p.animated != null) {
            out.addAll(p.animated);
        }
    }

    private static float apart(Quaternionf p, Quaternionf q) {
        float x = p.w * q.x - p.x * q.w - p.y * q.z + p.z * q.y;
        float y = p.w * q.y + p.x * q.z - p.y * q.w - p.z * q.x;
        float z = p.w * q.z - p.x * q.y + p.y * q.x - p.z * q.w;
        return 2f * (float) Math.sqrt(x * x + y * y + z * z);
    }

    private static Quaternionf predicted(Structure s, float ticks) {
        float[] r = s.predictedRotation(ticks * 0.05f);
        return Motion.shown(s, new Quaternionf(r[0], r[1], r[2], r[3]));
    }

    private static Quaternionf target(Structure s, Quaternionf q, int span, int lag) {
        return span == lag ? q : predicted(s, span - lag);
    }

    private static Quaternionf at(Plan p, int age) {
        return new Quaternionf(p.a).slerp(p.b, Math.min(1f, age / (float) p.span));
    }

    private void advance(Plan p, Structure s, int lag, float drift, int tick) {
        if (p.tick == tick) {
            return;
        }
        boolean fresh = tick - p.tick > 1 || p.a == null;
        p.tick = tick;
        p.frame = null;
        p.animated = s.rotQ == null ? null : pose(s, s.rotQ, -1, true);
        Quaternionf q = Motion.shown(s, s.quat());
        float r = Math.max(1f, s.radius);
        int age = tick - p.from;
        boolean reset = fresh || p.join || p.ids != s.riderIds || s.interpFrame != null || p.comX != s.comX || p.comY != s.comY || p.comZ != s.comZ;
        boolean cut = false;
        if (!reset) {
            if (age >= p.span - Math.max(lag - 1, MARGIN)) {
                if (apart(p.b, q) * r <= (s.awake() ? STILL : RESTED)) {
                    return;
                }
            } else if (apart(at(p, age + lag), q) * r <= drift) {
                return;
            } else {
                cut = true;
            }
        }
        p.a = fresh ? predicted(s, -lag) : at(p, age);
        p.reach = cut ? Math.max(lag, p.reach / 2) : Math.min(SPAN, p.reach + GROW);
        float turn = 0.05f * (float) Math.sqrt(s.ax * s.ax + s.ay * s.ay + s.az * s.az);
        int span = reset || turn * r < RESTED ? lag : (int) Math.min(p.reach, Math.sqrt(4 * drift / r) / turn);
        p.span = Math.max(1, Math.max(lag, span));
        p.b = target(s, q, p.span, lag);
        while (p.span > lag && apart(new Quaternionf(p.a).slerp(p.b, lag / (float) p.span), q) * r > drift) {
            p.span--;
            p.b = target(s, q, p.span, lag);
        }
        p.from = tick;
        p.join = false;
        p.ids = s.riderIds;
        p.comX = s.comX;
        p.comY = s.comY;
        p.comZ = s.comZ;
        p.timed = reset || p.span != p.told;
        p.frame = pose(s, p.b, p.timed ? p.span : -1, false);
        p.told = p.span;
        s.rotFrames++;
    }

    static Frame pose(Structure s, Quaternionf q, int ticks, boolean animated) {
        Frame l = new Frame(s.riderIds.length);
        Turn turn = new Turn(q, ticks);
        for (int k = 0; k < s.visible.length && !animated; k++) {
            l.add(Net.data(s.displayIds[k], turn.of(s, s.visible[k])));
        }
        for (DisplayPart pt : s.parts) {
            if (pt.def.anim != Models.ANIM_NONE == animated) {
                l.add(Net.data(pt.id, Net.rotation(s.partTranslation(pt, q), s.partRotation(pt, q), ticks)));
            }
        }
        return l;
    }
}
