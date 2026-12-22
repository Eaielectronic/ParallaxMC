package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import java.util.List;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

public final class Cruise implements Behavior {
    private static final float THRUST = 4f;
    private static final float IDLE = 0.05f;
    private static final double CLIMB = 2.0;
    private static final double CLEAR = 3.0;

    public final double radius;
    public final double speed;
    public final double rise;
    public boolean piloted;
    private boolean flying;
    private boolean released;
    private double hx;
    private double hz;
    private double altitude;

    public Cruise(double radius, double speed, double rise) {
        this.radius = radius;
        this.speed = speed;
        this.rise = rise;
    }

    public static Cruise load(List<Double> v) {
        Cruise k = new Cruise(v.get(0), v.get(1), v.get(2));
        if (v.size() > 5) {
            k.flying = true;
            k.released = true;
            k.hx = v.get(3);
            k.hz = v.get(4);
            k.altitude = v.get(5);
        }
        return k;
    }

    public List<Double> save() {
        return flying ? List.of(radius, speed, rise, hx, hz, altitude) : List.of(radius, speed, rise);
    }

    private static boolean boarded(Structure s) {
        int[] b = s.bounds(0);
        double[] g = new double[3];
        for (Player p : s.world.world.getPlayers()) {
            if (p.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            Location l = p.getLocation();
            s.localGridOfWorld(l.getX(), l.getY(), l.getZ(), g);
            if (g[0] > b[0] && g[0] < b[3] + 1 && g[1] > b[1] + 0.5 && g[1] < b[4] + 1 && g[2] > b[2] && g[2] < b[5] + 1) {
                return true;
            }
        }
        return false;
    }

    private static boolean landed(Structure s) {
        Location l = new Location(s.world.world, s.px, s.py - s.comY + s.bounds(0)[1] + 0.5, s.pz);
        return s.world.world.rayTraceBlocks(l, new Vector(0, -1, 0), CLEAR) != null;
    }

    private void home(Structure s, double up) {
        hx = s.px;
        hz = s.pz;
        altitude = s.py + up;
        flying = true;
    }

    @Override
    public void tick(Structure s, Cmd c, int tick) {
        if (!s.hasInfo || s.aero == null || s.vehicle == null || !s.aero.hasHotAir()) {
            return;
        }
        if (piloted) {
            home(s, 0);
            released = true;
            return;
        }
        if (released) {
            released = false;
            if (landed(s)) {
                s.aero.burner = 0f;
            }
        }
        if (!flying) {
            s.aero.burner = 0f;
            if (tick % 10 == 0 && boarded(s)) {
                home(s, rise);
                s.aero.burner = IDLE;
            }
            return;
        }
        if (s.aero.burner <= 0f) {
            home(s, rise);
            return;
        }
        s.aero.burner = burner(s);
        if (altitude - s.py > rise - CLEAR) {
            return;
        }
        Vector3f f = s.vehicle.heading(s);
        double dx = s.px - hx, dz = s.pz - hz;
        double d = Math.sqrt(dx * dx + dz * dz);
        double rx = d < 1 ? f.z : dx / d, rz = d < 1 ? -f.x : dz / d;
        double inward = Math.max(-1, Math.min(1, (d - radius) / radius * 2));
        double wx = -rz - rx * inward, wz = rx - rz * inward;
        double error = Math.atan2(wx * f.z - wz * f.x, wx * f.x + wz * f.z);
        float turn = (float) Math.max(-0.15, Math.min(0.15, error * 0.3));
        float push = (float) Math.max(0, Math.min(1, (speed - s.lx * f.x - s.lz * f.z) * 0.5));
        float[] w = s.vehicle.control(s, push, turn, 0, THRUST, 0f);
        c.body(Cmd.BODY_FORCE, s.id).f32(w[0]).f32(w[1]).f32(w[2]).f32(w[3]).f32(w[4]).f32(w[5]);
    }

    private float burner(Structure s) {
        float full = 0;
        for (Aero.Balloon b : s.aero.balloons) {
            if (!b.sealed) {
                full += Math.min(b.output, b.capacity) * b.temp;
            }
        }
        float lift = full * Aero.HOT_AIR_UNITS * Aero.pressure(s.py);
        if (lift <= 0f) {
            return s.aero.burner;
        }
        double climb = Math.max(-CLIMB, Math.min(CLIMB, (altitude - s.py) * 0.3));
        double hover = s.mass / 1000f / lift;
        return (float) Math.max(IDLE, Math.min(1, hover * (1 + (climb - s.ly) * 0.2)));
    }

    @Override
    public String describe() {
        return Lang.f("engine.behavior.cruise", speed);
    }
}
