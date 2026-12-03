package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import java.util.Locale;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public interface Behavior {
    void tick(Structure s, Cmd c, int tick);

    String describe();

    final class Shuttle implements Behavior {
        public final double ox;
        public final double oy;
        public final double oz;
        public double ax;
        public double ay;
        public double az;
        public double bx;
        public double by;
        public double bz;
        public final double speed;
        public final int pause;
        public boolean towardB = true;
        public int wait;
        public boolean init;

        public Shuttle(double ox, double oy, double oz, double speed, int pause) {
            this.ox = ox;
            this.oy = oy;
            this.oz = oz;
            this.speed = speed;
            this.pause = pause;
        }

        @Override
        public void tick(Structure s, Cmd c, int tick) {
            if (!s.hasInfo || s.state == 2 || s.state == 4) {
                return;
            }
            if (!init) {
                init = true;
                ax = s.px;
                ay = s.py;
                az = s.pz;
                bx = ax + ox;
                by = ay + oy;
                bz = az + oz;
            }
            if (wait > 0) {
                wait--;
                if (wait == 0) {
                    towardB = !towardB;
                }
                c.body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
                return;
            }
            double tx = towardB ? bx : ax;
            double ty = towardB ? by : ay;
            double tz = towardB ? bz : az;
            double dx = tx - s.px;
            double dy = ty - s.py;
            double dz = tz - s.pz;
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double step = speed * 0.05;
            double v;
            if (d <= step) {
                v = d / 0.05;
                wait = pause;
            } else {
                v = speed;
            }
            if (d < 1e-6) {
                c.body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
                wait = Math.max(wait, 1);
                return;
            }
            c.body(Cmd.BODY_VEL, s.id).f32((float) (dx / d * v)).f32((float) (dy / d * v)).f32((float) (dz / d * v)).f32(0).f32(0).f32(0);
        }

        @Override
        public String describe() {
            return Lang.f("engine.behavior.shuttle", speed);
        }
    }

    final class Turn implements Behavior {
        public final int axis;
        public final double omega;
        public final UUID owner;
        public double left;
        public boolean done;
        public boolean stuck;
        public double now;
        private boolean sent;
        private int watched;
        private float wx, wy, wz, ww;

        public Turn(int axis, double omega, double angle, UUID owner) {
            this.axis = axis;
            this.omega = omega;
            this.left = angle;
            this.owner = owner;
        }

        private void watch(Structure s) {
            if (watched == 0) {
                wx = s.qx;
                wy = s.qy;
                wz = s.qz;
                ww = s.qw;
            }
            if (++watched < 20) {
                return;
            }
            watched = 0;
            float dot = Math.abs(wx * s.qx + wy * s.qy + wz * s.qz + ww * s.qw);
            boolean now = dot > 0.999999f;
            if (now && !stuck) {
                Player p = owner == null ? null : Bukkit.getPlayer(owner);
                if (p != null) {
                    p.sendMessage(Lang.t("engine.behavior.peut_pas_tourner_elle_rentrerait", s.id));
                }
            }
            stuck = now;
        }

        public boolean endless() {
            return Double.isNaN(left);
        }

        @Override
        public void tick(Structure s, Cmd c, int tick) {
            if (done) {
                now = 0;
                return;
            }
            watch(s);
            double w = omega;
            if (!endless()) {
                double step = Math.abs(omega) * 0.05;
                if (left <= 1e-9) {
                    done = true;
                    now = 0;
                    c.body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(0).f32(0);
                    return;
                }
                if (left < step) {
                    w = Math.signum(omega) * left / 0.05;
                    left = 0;
                } else {
                    left -= step;
                }
            } else if (sent && tick % 20 != 1 && !s.stateChanged) {
                return;
            }
            sent = true;
            now = w;
            float f = (float) w;
            c.body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(axis == 0 ? f : 0).f32(axis == 1 ? f : 0).f32(axis == 2 ? f : 0);
        }

        @Override
        public String describe() {
            String a = "xyz".substring(axis, axis + 1);
            String d = String.format("%.0f°/s", Math.toDegrees(omega));
            return stuck ? Lang.raw("engine.behavior.rotation_bloquee") + a : endless() ? Lang.f("engine.behavior.rotation_loop", a, d) : done ? Lang.raw("engine.behavior.rotation_done") : Lang.f("engine.behavior.rotation_left", a, d, Math.toDegrees(left));
        }
    }

    final class Spin implements Behavior {
        public final float omega;

        public Spin(float omega) {
            this.omega = omega;
        }

        @Override
        public void tick(Structure s, Cmd c, int tick) {
            if (tick % 20 == 1 || s.stateChanged) {
                c.body(Cmd.BODY_VEL, s.id).f32(0).f32(0).f32(0).f32(0).f32(omega).f32(0);
            }
        }

        @Override
        public String describe() {
            return Lang.raw("engine.behavior.manege") + String.format("%.2f", omega) + " rad/s";
        }
    }

    final class Swell implements Behavior {
        public final double amp;
        public final double speed;
        public final double yaw;
        private int start = -1;

        public Swell(double ampDeg, double speed, double yaw) {
            this.amp = Math.toRadians(ampDeg);
            this.speed = speed;
            this.yaw = yaw;
        }

        @Override
        public void tick(Structure s, Cmd c, int tick) {
            if (start < 0) {
                start = tick;
            }
            double t = (tick - start) * 0.05;
            double w1 = 2 * Math.PI / 6.0, w2 = 2 * Math.PI / 8.5, w3 = 2 * Math.PI / 5.0;
            double wx = amp * w1 * Math.cos(w1 * t);
            double wz = amp * 0.7 * w2 * Math.cos(w2 * t + 1.1);
            double vy = 0.6 * w3 * Math.cos(w3 * t);
            c.body(Cmd.BODY_VEL, s.id).f32((float) speed).f32((float) vy).f32(0).f32((float) wx).f32((float) yaw).f32((float) wz);
        }

        @Override
        public String describe() {
            return String.format(Locale.ROOT, "swell %.0f° %.1f b/s", Math.toDegrees(amp), speed);
        }
    }
}
