package com.parallaxmc.vertex;


import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.Structure;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

public final class Trace {
    private final Path dir;
    public final Set<UUID> players = new HashSet<>();
    public boolean all;
    private final Map<UUID, BufferedWriter> files = new HashMap<>();
    private final Map<UUID, double[]> last = new HashMap<>();
    private final Map<UUID, double[]> support = new HashMap<>();
    private final Map<UUID, int[]> boxCount = new HashMap<>();
    private int rows;

    public Trace(Path dir) {
        this.dir = dir;
    }

    public boolean active(Player p) {
        return all || players.contains(p.getUniqueId());
    }

    public void box(Player p, double[] b) {
        if (!active(p)) {
            return;
        }
        int[] cnt = boxCount.computeIfAbsent(p.getUniqueId(), k -> new int[1]);
        if ((int) b[1] == 0) {
            support.put(p.getUniqueId(), b[2] == 0 ? null : b);
        }
        cnt[0]++;
    }

    public void row(SimWorld sw, Rider v, Player p, double[] c, double[] push, double ax, double ay, double az, double px, double py, double pz, double g) {
        if (!active(p)) {
            return;
        }
        BufferedWriter w = files.get(p.getUniqueId());
        try {
            if (w == null) {
                Files.createDirectories(dir);
                String name = p.getName() + "-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".csv";
                w = Files.newBufferedWriter(dir.resolve(name));
                w.write("tick,ms,x,y,z,yaw,pitch,client_ground,in_water,in_pocket,swim,vx,vy,vz,moves,carrier,flags,dx,dy,dz,dyaw,push_x,push_y,push_z,crush,ax,ay,az,shift_x,shift_y,shift_z,gravity,support_top,support_size,box_updates,below,nearest,nearest_dist,nearest_state,nearest_vy\n");
                files.put(p.getUniqueId(), w);
            }
            Location l = p.getLocation();
            double[] prev = last.get(p.getUniqueId());
            double vx = prev == null ? 0 : l.getX() - prev[0];
            double vy = prev == null ? 0 : l.getY() - prev[1];
            double vz = prev == null ? 0 : l.getZ() - prev[2];
            last.put(p.getUniqueId(), new double[] {l.getX(), l.getY(), l.getZ()});
            double[] sup = support.get(p.getUniqueId());
            int[] cnt = boxCount.computeIfAbsent(p.getUniqueId(), k -> new int[1]);
            Block below = l.clone().subtract(0, 0.2, 0).getBlock();
            Structure near = null;
            double nd = 1e9;
            for (Structure s : sw.bodies.values()) {
                double d = Math.sqrt(Math.pow(s.px - l.getX(), 2) + Math.pow(s.py - l.getY(), 2) + Math.pow(s.pz - l.getZ(), 2)) - s.radius;
                if (d < nd) {
                    nd = d;
                    near = s;
                }
            }
            StringBuilder b = new StringBuilder(320);
            b.append(sw.tick).append(',').append(System.currentTimeMillis()).append(',');
            f(b, l.getX()); f(b, l.getY()); f(b, l.getZ()); f(b, l.getYaw()); f(b, l.getPitch());
            b.append(p.isOnGround() ? 1 : 0).append(',').append(p.isInWater() ? 1 : 0).append(',').append(v.inPocket ? 1 : 0).append(',').append(p.isSwimming() ? 1 : 0).append(',');
            f(b, vx); f(b, vy); f(b, vz);
            b.append(v.s.moves).append(',');
            v.s.moves = 0;
            if (c != null) {
                b.append((int) c[0]).append(',').append((int) c[5]).append(',');
                f(b, c[1]); f(b, c[2]); f(b, c[3]); f(b, c[4]);
            } else {
                b.append("-1,0,0,0,0,0,");
            }
            if (push != null) {
                f(b, push[0]); f(b, push[1]); f(b, push[2]); b.append((int) push[6]).append(',');
            } else {
                b.append("0,0,0,0,");
            }
            f(b, ax); f(b, ay); f(b, az); f(b, px); f(b, py); f(b, pz); f(b, g);
            if (sup != null) {
                f(b, sup[4] + sup[6]); f(b, sup[6]);
            } else {
                b.append(",,");
            }
            b.append(cnt[0]).append(',');
            cnt[0] = 0;
            b.append(below.getType().name()).append(',');
            if (near != null) {
                b.append(near.id).append(',');
                f(b, nd);
                b.append(near.stateName()).append(',');
                f(b, near.ly);
            } else {
                b.append("-1,,,");
            }
            b.setLength(b.length() - 1);
            b.append('\n');
            w.write(b.toString());
            if (++rows % 40 == 0) {
                w.flush();
            }
        } catch (IOException e) {
            players.remove(p.getUniqueId());
        }
    }

    private static void f(StringBuilder b, double v) {
        b.append(String.format(Locale.ROOT, "%.4f", v)).append(',');
    }

    public void stop(UUID id) {
        players.remove(id);
        BufferedWriter w = files.remove(id);
        if (w != null) {
            try {
                w.close();
            } catch (IOException ignored) {
            }
        }
        last.remove(id);
    }

    public void close() {
        for (BufferedWriter w : files.values()) {
            try {
                w.close();
            } catch (IOException ignored) {
            }
        }
        files.clear();
    }
}
