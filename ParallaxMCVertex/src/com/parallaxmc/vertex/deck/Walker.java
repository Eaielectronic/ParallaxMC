package com.parallaxmc.vertex.deck;

public final class Walker {
    public static final double HALF_WIDTH = 0.3;
    public static final double HEIGHT = 1.8;
    public static final double SNEAK_HEIGHT = 1.5;
    public static final double STEP = 0.6;
    private static final double GROUND_FRICTION = 0.546;
    private static final double AIR_DRAG = 0.91;
    private static final double EDGE_STEP = 0.05;
    private static final double CLIMB_SIDE = 0.15;
    private static final double CLIMB_DOWN = -0.15;
    private static final double CLIMB_UP = 0.2;
    private static final double FLY = 0.05;
    private static final double FLY_SPRINT = 0.1;
    private static final double FLY_LIFT = 3 * FLY;
    private static final double FLY_LIFT_DRAG = 0.6;

    public double x;
    public double y;
    public double z;
    public double vx;
    public double vy;
    public double vz;
    public boolean onGround = true;
    public boolean sneaking;
    public boolean hitWall;
    public boolean climbing;
    public double fall;
    public boolean flying;
    private int jumpDelay;

    public Walker(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public double height() {
        return sneaking ? SNEAK_HEIGHT : HEIGHT;
    }

    public double[] box(double px, double py, double pz) {
        return new double[] {px - HALF_WIDTH, py, pz - HALF_WIDTH, px + HALF_WIDTH, py + height(), pz + HALF_WIDTH};
    }

    private static double[] moved(double[] b, double dx, double dy, double dz) {
        return new double[] {b[0] + dx, b[1] + dy, b[2] + dz, b[3] + dx, b[4] + dy, b[5] + dz};
    }

    private void push(double forward, double strafe, double accel, double yaw) {
        double len = forward * forward + strafe * strafe;
        if (len > 1e-7) {
            double n = len > 1 ? Math.sqrt(len) : 1;
            double sin = Math.sin(yaw), cos = Math.cos(yaw);
            double ix = strafe / n * accel, iz = forward / n * accel;
            vx += ix * cos - iz * sin;
            vz += iz * cos + ix * sin;
        }
    }

    private void fly(Space sp, Controls in, double yaw) {
        sneaking = false;
        climbing = false;
        fall = 0;
        double forward = (in.forward ? 1 : 0) - (in.backward ? 1 : 0);
        push(forward, (in.left ? 1 : 0) - (in.right ? 1 : 0), in.sprint && forward > 0 ? FLY_SPRINT : FLY, yaw);
        vy += ((in.jump ? 1 : 0) - (in.sneak ? 1 : 0)) * FLY_LIFT;
        advance(sp, vx, vy, vz);
        flying = !onGround;
        vx *= AIR_DRAG;
        vy *= FLY_LIFT_DRAG;
        vz *= AIR_DRAG;
    }

    private double advance(Space sp, double mx, double my, double mz) {
        double[] r = move(sp, mx, my, mz);
        boolean stopX = Math.abs(r[0] - mx) > 1e-7;
        boolean stopZ = Math.abs(r[2] - mz) > 1e-7;
        boolean stopY = Math.abs(r[1] - my) > 1e-7;
        x += r[0];
        y += r[1];
        z += r[2];
        hitWall = stopX || stopZ;
        onGround = stopY && my < 0;
        if (stopX) {
            vx = 0;
        }
        if (stopZ) {
            vz = 0;
        }
        if (stopY) {
            vy = 0;
        }
        return r[1];
    }

    public double tick(Space sp, Controls in, double yaw, double gx, double gy, double gz) {
        if (flying) {
            fly(sp, in, yaw);
            return 0;
        }
        sneaking = in.sneak;
        double forward = (in.forward ? 1 : 0) - (in.backward ? 1 : 0);
        double strafe = (in.left ? 1 : 0) - (in.right ? 1 : 0);
        if (sneaking) {
            forward *= 0.3;
            strafe *= 0.3;
        }
        boolean run = in.sprint && forward > 0 && !sneaking;
        double speed = run ? 0.13 : 0.1;
        double accel = onGround ? speed * (0.21600002 / (GROUND_FRICTION * GROUND_FRICTION * GROUND_FRICTION)) : (run ? 0.026 : 0.02);
        push(forward, strafe, accel, yaw);
        if (jumpDelay > 0) {
            jumpDelay--;
        }
        if (!in.jump) {
            jumpDelay = 0;
        } else if (onGround && jumpDelay == 0) {
            vy = 0.42;
            if (run) {
                vx -= Math.sin(yaw) * 0.2;
                vz += Math.cos(yaw) * 0.2;
            }
            jumpDelay = 10;
        }
        climbing = sp.climbable(x, y, z);
        if (climbing) {
            vx = Math.max(-CLIMB_SIDE, Math.min(CLIMB_SIDE, vx));
            vz = Math.max(-CLIMB_SIDE, Math.min(CLIMB_SIDE, vz));
            vy = Math.max(CLIMB_DOWN, vy);
            if (sneaking && vy < 0) {
                vy = 0;
            }
            fall = 0;
        }
        double mx = vx;
        double mz = vz;
        if (sneaking && onGround && vy <= 0) {
            double[] b = box(x, y, z);
            while (mx != 0 && sp.free(moved(b, mx, -STEP, 0))) {
                mx = Math.abs(mx) < EDGE_STEP ? 0 : mx - Math.signum(mx) * EDGE_STEP;
            }
            while (mz != 0 && sp.free(moved(b, 0, -STEP, mz))) {
                mz = Math.abs(mz) < EDGE_STEP ? 0 : mz - Math.signum(mz) * EDGE_STEP;
            }
            while (mx != 0 && mz != 0 && sp.free(moved(b, mx, -STEP, mz))) {
                mx = Math.abs(mx) < EDGE_STEP ? 0 : mx - Math.signum(mx) * EDGE_STEP;
                mz = Math.abs(mz) < EDGE_STEP ? 0 : mz - Math.signum(mz) * EDGE_STEP;
            }
        }
        double rise = advance(sp, mx, vy, mz);
        if (climbing && (hitWall || in.jump)) {
            vy = CLIMB_UP;
        }
        double landed = 0;
        if (onGround) {
            landed = fall;
            fall = 0;
        } else if (rise < 0 && !climbing) {
            fall -= rise;
        } else if (rise > 0) {
            fall = 0;
        }
        vx += gx;
        vy += gy;
        vz += gz;
        vy *= 0.98;
        double drag = onGround ? GROUND_FRICTION : AIR_DRAG;
        vx *= drag;
        vz *= drag;
        return landed;
    }

    private double[] move(Space sp, double dx, double dy, double dz) {
        double[] b0 = box(x, y, z);
        double[] r = collideAll(sp, b0, dx, dy, dz);
        boolean stopH = Math.abs(r[0] - dx) > 1e-7 || Math.abs(r[2] - dz) > 1e-7;
        boolean falling = Math.abs(r[1] - dy) > 1e-7 && dy < 0;
        if ((onGround || falling) && stopH) {
            double[] base = falling ? moved(b0, 0, r[1], 0) : b0;
            double lift = sp.collide(1, base, STEP);
            double[] raised = moved(base, 0, lift, 0);
            double[] h = collideHorizontal(sp, raised, dx, dz);
            if (h[0] * h[0] + h[1] * h[1] > r[0] * r[0] + r[2] * r[2] + 1e-9) {
                double[] over = moved(raised, h[0], 0, h[1]);
                double down = sp.collide(1, over, -lift - 1e-4);
                double total = (falling ? r[1] : 0) + lift + down;
                return new double[] {h[0], total, h[1]};
            }
        }
        return r;
    }

    private static double[] collideHorizontal(Space sp, double[] b, double dx, double dz) {
        double rx;
        double rz;
        if (Math.abs(dx) < Math.abs(dz)) {
            rz = sp.collide(2, b, dz);
            rx = sp.collide(0, moved(b, 0, 0, rz), dx);
        } else {
            rx = sp.collide(0, b, dx);
            rz = sp.collide(2, moved(b, rx, 0, 0), dz);
        }
        return new double[] {rx, rz};
    }

    private static double[] collideAll(Space sp, double[] b, double dx, double dy, double dz) {
        double ry = dy == 0 ? 0 : sp.collide(1, b, dy);
        double[] h = collideHorizontal(sp, moved(b, 0, ry, 0), dx, dz);
        return new double[] {h[0], ry, h[1]};
    }

    public static final class Controls {
        public boolean forward;
        public boolean backward;
        public boolean left;
        public boolean right;
        public boolean jump;
        public boolean sneak;
        public boolean sprint;
    }
}
