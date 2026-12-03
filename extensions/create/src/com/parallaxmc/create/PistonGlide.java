package com.parallaxmc.create;

import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.Behavior;
import com.parallaxmc.engine.physics.Cmd;
import java.util.function.IntConsumer;

public final class PistonGlide implements Behavior {
    private static final double STALL_GAIN = 0.01;
    private static final int STALL_TICKS = 10;

    public final double ox;
    public final double oy;
    public final double oz;
    public final double speed;
    public final Runnable done;
    public double sx;
    public double sy;
    public double sz;
    public boolean init;
    public boolean fired;
    public int ticks;
    public int hold = 4;
    public int held;
    public Runnable go;
    public double[] target;
    public int snapped = -1;
    public IntConsumer stall;
    private double best = Double.MAX_VALUE;
    private int still;

    public PistonGlide(double ox, double oy, double oz, double speed, Runnable done) {
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
        this.speed = speed;
        this.done = done;
    }

    @Override
    public void tick(Structure s, Cmd c, int tick) {
        if (!s.hasInfo || fired) {
            return;
        }
        if (!init) {
            init = true;
            sx = s.px;
            sy = s.py;
            sz = s.pz;
        }
        if (held < hold) {
            held++;
            double tot = Math.max(1e-6, Math.sqrt(ox * ox + oy * oy + oz * oz));
            float creep = 0.2f;
            c.body(Cmd.BODY_VEL, s.id).f32((float) (ox / tot * creep)).f32((float) (oy / tot * creep)).f32((float) (oz / tot * creep)).f32(0).f32(0).f32(0);
            if (held == hold && go != null) {
                go.run();
            }
            return;
        }
        ticks++;
        double dx = sx + ox - s.px;
        double dy = sy + oy - s.py;
        double dz = sz + oz - s.pz;
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double total = Math.sqrt(ox * ox + oy * oy + oz * oz);
        if (snapped >= 0) {
            snapped++;
            if (d < 1e-3 || snapped >= 4) {
                fired = true;
                done.run();
            }
            return;
        }
        if (d < best - STALL_GAIN) {
            best = d;
            still = 0;
        } else if (stall != null && d >= 0.01 && ++still >= STALL_TICKS) {
            fired = true;
            c.body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
            stall.accept((int) Math.floor(total - d + STALL_GAIN));
            return;
        }
        if (d < 0.01 || ticks > (int) (total / speed * 20) + 60) {
            c.body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
            if (target != null) {
                c.body(Cmd.BODY_TELEPORT, s.id).f64(target[0]).f64(target[1]).f64(target[2]).f32(s.qx).f32(s.qy).f32(s.qz).f32(s.qw);
            }
            snapped = 0;
            return;
        }
        double accel = 0.8 + ticks * 0.6;
        double v = Math.min(speed, Math.min(accel, Math.max(0.25, Math.sqrt(2 * 12.0 * d))));
        v = Math.min(v, d / 0.05);
        c.body(Cmd.BODY_VEL, s.id).f32((float) (dx / d * v)).f32((float) (dy / d * v)).f32((float) (dz / d * v)).f32(0).f32(0).f32(0);
    }

    @Override
    public String describe() {
        return "piston";
    }
}
