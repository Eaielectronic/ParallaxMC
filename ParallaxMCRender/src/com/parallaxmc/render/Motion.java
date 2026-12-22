package com.parallaxmc.render;

import com.parallaxmc.engine.DisplayPart;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.player.Cushion;
import com.parallaxmc.engine.player.Session;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.world.phys.Vec3;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class Motion {
    final Renderer renderer;

    Motion(Renderer renderer) {
        this.renderer = renderer;
    }

    final Glide glide = new Glide();
    private final Map<Structure, float[]> coms = new WeakHashMap<>();

    public Frame frame(Structure s) {
        if (s.frame != null) {
            return s.frame;
        }
        boolean rot;
        boolean sched = true;
        Quaternionf q;
        if (s.wheelMode) {
            sched = s.world.tick - s.lastRotTick >= renderer.e.WHEEL_EVERY;
            rot = sched;
            q = s.quat();
            if (sched) {
                s.lastRotTick = s.world.tick;
                float dt = renderer.e.WHEEL_EVERY * 0.05f;
                float spin = s.wheelSpin();
                float shown = Math.max(-renderer.e.WHEEL_MAX_STEP / dt, Math.min(renderer.e.WHEEL_MAX_STEP / dt, spin));
                s.spinPhi = (float) ((s.spinPhi + (shown - spin) * dt) % (Math.PI * 2));
                Vector3f w = new Vector3f(s.ax, s.ay, s.az);
                float wl = w.length();
                Quaternionf ahead = wl > 1e-6f ? new Quaternionf().fromAxisAngleRad(w.x / wl, w.y / wl, w.z / wl, wl * dt).mul(q) : new Quaternionf(q);
                q = ahead;
                s.markRotationSent();
            }
            q = shown(s, q);
        } else if (s.batch > 1) {
            sched = s.world.tick - s.lastRotTick >= s.batch;
            boolean spinning = Math.abs(s.ax) + Math.abs(s.ay) + Math.abs(s.az) > 0.01f;
            rot = sched && spinning;
            float[] pr = s.predictedRotation(s.batch * 0.05f);
            q = rot ? new Quaternionf(pr[0], pr[1], pr[2], pr[3]) : s.quat();
            if (sched) {
                s.lastRotTick = s.world.tick;
                s.sentQx = q.x;
                s.sentQy = q.y;
                s.sentQz = q.z;
                s.sentQw = q.w;
            }
            q = shown(s, q);
        } else {
            rot = s.rotatedSinceSent(renderer.e.rotationEps) || (s.stateChanged && s.rotatedSinceSent(1e-9f));
            if (rot) {
                s.markRotationSent();
            }
            q = shown(s, s.quat());
        }
        if (comShifted(s)) {
            if (!rot) {
                rot = true;
                s.markRotationSent();
                q = shown(s, s.quat());
            }
        }
        Frame l;
        if (renderer.e.passengers) {
            l = new Frame(1);
            if (s.batch > 1) {
                float ahead = s.batch * 0.05f;
                s.rootMove = sched ? rootMove(s, s.px + s.lx * ahead, s.py + s.ly * ahead - renderer.e.displayRiderOffset, s.pz + s.lz * ahead) : null;
            } else {
                s.rootMove = rootMove(s, s.px, s.py - renderer.e.displayRiderOffset, s.pz);
            }
            if (s.rootMove != null) {
                l.add(s.rootMove);
            }
            s.rootRot = null;
            s.rotQ = rot ? q : null;
            if (rot) {
                s.rotFrames++;
            }
        } else {
            l = new Frame(s.visible.length * (rot ? 2 : 1));
            var rd = rot ? Net.rotation(s.translation(0, q, false), q) : null;
            for (int k = 0; k < s.visible.length; k++) {
                s.center(s.visible[k], renderer.tmp);
                l.add(Net.teleport(s.displayIds[k], renderer.tmp[0], renderer.tmp[1], renderer.tmp[2]));
                if (rd != null) {
                    int vi = s.visible[k];
                    l.add(Net.data(s.displayIds[k], s.o(vi) == 0 ? rd : Net.rotation(s.translation(vi, q, false), s.rot(vi, q))));
                }
            }
        }
        s.frame = l;
        return l;
    }

    void shownAt(Structure s, Structure from) {
        coms.put(s, new float[] {from.comX, from.comY, from.comZ});
    }

    private boolean comShifted(Structure s) {
        float[] c = coms.get(s);
        if (c != null && c[0] == s.comX && c[1] == s.comY && c[2] == s.comZ) {
            return false;
        }
        coms.put(s, new float[] {s.comX, s.comY, s.comZ});
        return c != null;
    }

    Frame rootRot(Structure s) {
        if (s.rootRot == null && s.rotQ != null) {
            Quaternionf q = s.rotQ;
            Frame r = new Frame(s.riderIds.length);
            for (int k = 0; k < s.visible.length; k++) {
                r.add(Net.data(s.displayIds[k], Net.rotation(s.translation(s.visible[k], q, true), s.rot(s.visible[k], q))));
            }
            for (DisplayPart pt : s.parts) {
                r.add(Net.data(pt.id, Net.rotation(s.partTranslation(pt, q), s.partRotation(pt, q))));
            }
            s.rootRot = r;
        }
        return s.rootRot;
    }

    int lodFactor(Watch.Lod st, Structure s, Player p, double x, double y, double z, double d, int quality) {
        if (!renderer.e.lodRender || s.riderIds.length < renderer.e.lodMin) {
            return 1;
        }
        double k = Watch.TIERS[quality];
        double near = renderer.e.lodNear * k;
        double mid = renderer.e.lodMid * k;
        double far = renderer.e.lodFar * k;
        double h = st.m > 1 ? 3 : 0;
        int m = d < near - h ? 1 : d < mid - h ? 2 : d < far - h ? 4 : 8;
        if (st.m > m && d >= (m == 1 ? near : m == 2 ? mid : far) - 3) {
            m = st.m;
        }
        if (renderer.e.lodBehind && d > 6) {
            double dx = s.px - x;
            double dy = s.py - (y + 1.62);
            double dz = s.pz - z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            Vector look = p.getLocation().getDirection();
            double cos = (look.getX() * dx + look.getY() * dy + look.getZ() * dz) / Math.max(1e-6, dist);
            double ang = Math.acos(Math.max(-1, Math.min(1, cos))) - Math.asin(Math.min(1, s.radius / Math.max(1e-6, dist)));
            if (ang > Math.toRadians(110)) {
                m = Math.min(8, m * 2);
            }
        }
        return m;
    }

    int period(Structure s, int m, double d) {
        int t = s.batch * m;
        if (m > 1) {
            float w = (float) Math.sqrt(s.ax * s.ax + s.ay * s.ay + s.az * s.az);
            float sag = 0.03f + renderer.e.lodSag * (float) Math.max(0, d);
            float cap = (float) Math.sqrt(8 * sag / Math.max(1f, s.radius)) / Math.max(1e-4f, w * 0.05f);
            t = Math.min(t, Math.min(renderer.e.lodMaxTicks, (int) cap));
        }
        if (m == 1) {
            return s.batch;
        }
        int p = 1;
        while (p * 2 <= t) {
            p *= 2;
        }
        return Math.max(s.batch, p);
    }

    void rotate(Session v, Watch wv, Structure s, Player p, double x, double y, double z, double d, int tick) {
        Watch.Lod st = wv.lods.get(s);
        if (st == null) {
            st = new Watch.Lod();
            wv.lods.put(s, st);
        }
        int m = lodFactor(st, s, p, x, y, z, d, wv.quality(p));
        boolean closer = m < st.m;
        st.m = m;
        boolean steady = s.batch > 1 && !s.wheelMode && !s.exact && s.state == 0;
        if (Glide.fits(s)) {
            st.active = false;
            st.predicted = false;
            glide.send(v.out, st, s, Cushion.ticks(renderer.e, v, s), m, tick);
            return;
        }
        boolean lod = !s.wheelMode && !s.exact && (m > 1 || steady);
        if (!lod) {
            if (st.active || st.glide != null) {
                st.active = false;
                st.glide = null;
                st.predicted = false;
                v.out.addAll(interpBack(s));
                v.out.addAll(currentRotation(s));
                return;
            }
            Frame r = rootRot(s);
            if (r != null) {
                v.out.addAll(r);
            }
            return;
        }
        st.active = true;
        st.glide = null;
        if (steady) {
            int t = period(s, m, d);
            if (!st.predicted || st.t != t) {
                v.out.addAll(lodFrame(s, t, 1, tick));
                st.t = t;
                st.predicted = true;
                st.timed = false;
            } else {
                Frame f = lodFrame(s, t, st.timed ? 0 : 3, tick);
                if (!f.isEmpty()) {
                    st.timed = true;
                }
                v.out.addAll(f);
            }
            st.at = tick;
            return;
        }
        int t = Math.min(8, m);
        if (st.predicted || (s.turnTick > st.at && (closer || tick - st.at >= t))) {
            v.out.addAll(lodFrame(s, t, 2, tick));
            st.t = t;
            st.predicted = false;
            st.at = tick;
        }
    }

    void cushion(Session v, Watch wv, Structure s) {
        int usual = s.interp < 0 ? renderer.e.interp : s.interp;
        int want = Cushion.ticks(renderer.e, v, s);
        int had = wv.cushions.getOrDefault(s, usual);
        if (want == had && (want == usual || s.interpFrame == null)) {
            return;
        }
        v.out.add(Net.data(s.rootId, Net.root(want)));
        Watch.Lod st = wv.lods.get(s);
        if (st == null || st.glide == null) {
            v.out.addAll(interpolation(s, want));
        }
        if (want == usual) {
            wv.cushions.remove(s);
        } else {
            wv.cushions.put(s, want);
        }
    }

    Frame interpBack(Structure s) {
        return interpolation(s, s.interp < 0 ? renderer.e.interp : s.interp);
    }

    private static Frame interpolation(Structure s, int ticks) {
        var vals = Net.interpolation(ticks);
        Frame l = new Frame(s.riderIds.length);
        for (int id : s.riderIds) {
            l.add(Net.data(id, vals));
        }
        return l;
    }

    Frame lodFrame(Structure s, int t, int mode, int tick) {
        int key = (t << 2) | mode;
        if (s.lodFrames == null) {
            s.lodFrames = new Int2ObjectOpenHashMap<>();
        }
        Frame l = s.lodFrames.get(key);
        if (l != null) {
            return l;
        }
        int nv = s.visible.length;
        int all = nv + s.parts.length;
        int g = Math.floorMod(tick, t);
        Quaternionf[] ahead = new Quaternionf[t + 1];
        l = new Frame(mode == 0 || mode == 3 ? all / t + 1 : all);
        for (int k = 0; k < all; k++) {
            int ph = renderer.e.stagger ? k % t : 0;
            int dt;
            if (mode == 0 || mode == 3) {
                if (ph != g) {
                    continue;
                }
                dt = t;
            } else if (mode == 1) {
                dt = Math.floorMod(ph - g, t);
                if (dt == 0) {
                    dt = t;
                }
            } else {
                dt = 0;
            }
            Quaternionf q = ahead[dt];
            if (q == null) {
                if (dt == 0) {
                    q = shown(s, s.quat());
                } else {
                    float[] pr = s.predictedRotation(dt * 0.05f);
                    q = shown(s, new Quaternionf(pr[0], pr[1], pr[2], pr[3]));
                }
                ahead[dt] = q;
            }
            int dur = mode == 2 || mode == 3 ? t : mode == 0 ? -1 : dt;
            if (k < nv) {
                l.add(Net.data(s.displayIds[k], Net.rotation(s.translation(s.visible[k], q, true), s.rot(s.visible[k], q), dur)));
            } else {
                DisplayPart pt = s.parts[k - nv];
                l.add(Net.data(pt.id, Net.rotation(s.partTranslation(pt, q), s.partRotation(pt, q), dur)));
            }
        }
        s.lodFrames.put(key, l);
        return l;
    }

    static Packet<ClientGamePacketListener> rootMove(Structure s, double x, double y, double z) {
        Vec3 p = new Vec3(x, y, z);
        if (s.codec != null && ++s.codecAge < 600) {
            if (s.codec.encodeX(p) == 0 && s.codec.encodeY(p) == 0 && s.codec.encodeZ(p) == 0) {
                return null;
            }
            Packet<ClientGamePacketListener> m = Net.move(s.codec, s.rootId, p);
            if (m != null) {
                s.codec.setBase(p);
                return m;
            }
        }
        if (s.codec == null) {
            s.codec = new VecDeltaCodec();
        }
        s.codec.setBase(p);
        s.codecAge = 0;
        return Net.sync(s.rootId, x, y, z);
    }

    static double[] rootAt(Structure s, double offset) {
        if (s.codec != null) {
            Vec3 b = s.codec.getBase();
            return new double[] {b.x, b.y, b.z};
        }
        return new double[] {s.px, s.py - offset, s.pz};
    }

    public static Quaternionf shown(Structure s, Quaternionf q) {
        if (s.spinAxis == null || s.spinPhi == 0f) {
            return q;
        }
        return q.mul(new Quaternionf().fromAxisAngleRad(s.spinAxis, s.spinPhi));
    }

    public Frame currentRotation(Structure s) {
        if (s.rotNow != null) {
            return s.rotNow;
        }
        Quaternionf q = shown(s, s.quat());
        Frame r = new Frame(s.riderIds.length);
        for (int k = 0; k < s.visible.length; k++) {
            r.add(Net.data(s.displayIds[k], Net.rotation(s.translation(s.visible[k], q, true), s.rot(s.visible[k], q))));
        }
        for (DisplayPart pt : s.parts) {
            r.add(Net.data(pt.id, Net.rotation(s.partTranslation(pt, q), s.partRotation(pt, q))));
        }
        s.rotNow = r;
        return r;
    }

}
