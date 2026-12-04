package com.parallaxmc.render;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.physics.Aero;
import com.parallaxmc.engine.physics.Forces;
import com.parallaxmc.engine.physics.Mats;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.physics.Wind;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Effects {
    public static boolean enabled = true;

    public static boolean fragile = true;
    public static boolean burning = true;

    public static final class Track {
        public int lastBurn;
        public float vx;
        public float vy;
        public float vz;
        public float burner = -1f;
        public int quiet;
    }

    private final Engine engine;
    private final Int2ObjectOpenHashMap<Track> tracks = new Int2ObjectOpenHashMap<>();
    private final double[] tmp = new double[3];
    private final List<Object[]> pending = new ArrayList<>();
    private int burnBudget = 2;

    public Effects(Engine engine) {
        this.engine = engine;
    }

    private Location at(Structure s, float lx, float ly, float lz) {
        Structure.localToWorld(lx - s.comX, ly - s.comY, lz - s.comZ, s.px, s.py, s.pz, s.qx, s.qy, s.qz, s.qw, tmp);
        return new Location(s.world.world, tmp[0], tmp[1], tmp[2]);
    }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private Location voxel(Structure s, int i, float ox, float oy, float oz) {
        return at(s, s.vx[i] + 0.5f + ox, s.vy[i] + 0.5f + oy, s.vz[i] + 0.5f + oz);
    }

    public void tick(SimWorld sw) {
        if (!enabled) {
            return;
        }
        int tick = sw.tick;
        if (tick % 2 != 0) {
            return;
        }
        if (tick % 20 == 0) {
            burnBudget = 2;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        World w = sw.world;
        for (Structure s : sw.bodies.values()) {
            if (!s.hasInfo || s.viewers.isEmpty()) {
                continue;
            }
            Track t = tracks.computeIfAbsent(s.id, k -> new Track());
            float dvx = s.lx - t.vx, dvy = s.ly - t.vy, dvz = s.lz - t.vz;
            float jolt = (float) Math.sqrt(dvx * dvx + dvy * dvy + dvz * dvz);
            t.vx = s.lx;
            t.vy = s.ly;
            t.vz = s.lz;
            float speed = (float) Math.sqrt(s.lx * s.lx + s.ly * s.ly + s.lz * s.lz);
            if (t.quiet > 0) {
                t.quiet--;
            } else if (jolt > 7f && s.kind == Structure.DYNAMIC && s.n > 0) {
                impact(s, w, jolt, r);
                t.quiet = 10;
                if (jolt > 13f && detonate(s, dvx, dvy, dvz)) {
                    continue;
                }
                if (fragile && jolt > 12f) {
                    shatter(s, dvx, dvy, dvz, jolt);
                    continue;
                }
            }
            Quaternionf q = s.quat();
            if (s.vehicle != null && s.throttle != 0f) {
                int n = Math.min(4, s.vehicle.props.length);
                for (int k = 0; k < n; k++) {
                    int i = s.vehicle.props[k];
                    Vector3f d = q.transform(new Vector3f(s.vehicle.propDir[k]));
                    float sign = Math.signum(s.throttle);
                    Location l = voxel(s, i, -s.vehicle.propDir[k].x * 0.7f * sign, -s.vehicle.propDir[k].y * 0.7f * sign, -s.vehicle.propDir[k].z * 0.7f * sign);
                    boolean wet = l.getBlock().isLiquid();
                    float wash = 0.35f + Math.abs(s.throttle) * 0.5f;
                    w.spawnParticle(wet ? Particle.BUBBLE : Particle.CLOUD, l, 0, -d.x * sign * wash, -d.y * sign * wash, -d.z * sign * wash, 1.0);
                    if (tick % 6 == 0 && !wet) {
                        w.spawnParticle(Particle.SMALL_GUST, l, 1, 0.1, 0.1, 0.1, 0);
                    }
                }
            }
            Aero a = s.aero;
            if (a != null) {
                if (a.hasHotAir() && a.burner > 0f) {
                    for (int k = 0; k < Math.min(4, a.burnerIdx.size()); k++) {
                        int i = a.burnerIdx.getInt(k);
                        Location l = voxel(s, i, 0, 0.45f, 0);
                        w.spawnParticle(Particle.FLAME, l, 1 + (int) (a.burner * 2), 0.12, 0.05, 0.12, 0.02 + a.burner * 0.03);
                        if (tick % 4 == 0) {
                            w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, l.add(0, 0.4, 0), 0, 0, 0.07 + a.burner * 0.05, 0, 1.0);
                        }
                    }
                    if (t.burner >= 0 && a.burner > t.burner + 0.01f && a.burnerIdx.size() > 0) {
                        w.playSound(voxel(s, a.burnerIdx.getInt(0), 0, 0.5f, 0), Sound.ITEM_FIRECHARGE_USE, SoundCategory.BLOCKS, 0.5f, 0.6f + a.burner * 0.4f);
                    } else if (tick % 40 == 0 && a.burnerIdx.size() > 0) {
                        w.playSound(voxel(s, a.burnerIdx.getInt(0), 0, 0.5f, 0), Sound.BLOCK_FIRE_AMBIENT, SoundCategory.BLOCKS, 0.4f + a.burner * 0.4f, 0.8f);
                    }
                }
                t.burner = a.burner;
                if (a.wings > 0 && speed > 11f && a.tipA >= 0) {
                    for (int tip : new int[] {a.tipA, a.tipB}) {
                        Location l = voxel(s, tip, 0, 0, 0);
                        w.spawnParticle(Particle.CLOUD, l, 0, -s.lx * 0.02, -s.ly * 0.02, -s.lz * 0.02, 1.0);
                    }
                }
                if (a.levitite > 0 && tick % 4 == 0) {
                    int i = a.leviIdx.getInt(r.nextInt(a.leviIdx.size()));
                    Location l = voxel(s, i, (float) r.nextDouble(-0.4, 0.4), -0.6f, (float) r.nextDouble(-0.4, 0.4));
                    w.spawnParticle(Particle.END_ROD, l, 0, 0, -0.04, 0, 1.0);
                    if (r.nextInt(3) == 0) {
                        w.spawnParticle(Particle.REVERSE_PORTAL, l, 2, 0.3, 0.1, 0.3, 0.01);
                    }
                }
            }
            if (s.n > 0 && s.kind == Structure.DYNAMIC) {
                if (surface(s, w, speed, r, tick) && burning && tick - t.lastBurn > 60) {
                    t.lastBurn = tick;
                    continue;
                }
            }
            if ((s.flags & Structure.F_ROUND) != 0 && speed > 3f && s.n > 0) {
                Location c = new Location(w, s.px, s.py - s.radius * 0.55, s.pz);
                Block under = c.getBlock().getRelative(0, -1, 0);
                if (under.getType().isSolid()) {
                    w.spawnParticle(Particle.BLOCK, c, 2, 0.3, 0.05, 0.3, 0, under.getBlockData());
                }
            }
        }
        for (Object[] job : pending) {
            Structure s = (Structure) job[0];
            if (sw.bodies.get(s.id) == s) {
                engine.destroyVoxel(s, (Integer) job[1], (Particle) job[2]);
            }
        }
        pending.clear();
        if (tick % 200 == 0) {
            tracks.keySet().removeIf(id -> !sw.bodies.containsKey(id));
        }
        for (Player p : w.getPlayers()) {
            if (p.isGliding()) {
                glide(p, tick);
            }
            if (tick % 10 == 0) {
                ambient(p, r);
            }
        }
        for (Map.Entry<UUID, Integer> pe : engine.pilots.entrySet()) {
            Player p = Bukkit.getPlayer(pe.getKey());
            if (p == null || p.getWorld() != w) {
                continue;
            }
            Structure s = sw.bodies.get(pe.getValue());
            if (s == null || p == null) {
                continue;
            }
            streaks(p, s, tick, r);
        }
    }

    public static boolean fragileBlock(BlockState st) {
        String n = st.getBukkitMaterial().name();
        return n.contains("GLASS") || n.equals("ICE") || n.contains("LANTERN") && !n.contains("SEA") || n.equals("GLOWSTONE");
    }

    private boolean detonate(Structure s, float dvx, float dvy, float dvz) {
        Vector3f dir = new Vector3f(-dvx, -dvy, -dvz);
        if (dir.lengthSquared() < 1e-6f) {
            return false;
        }
        dir.normalize();
        Vector3f local = s.quat().conjugate().transform(new Vector3f(dir));
        int best = -1;
        float bestScore = -Float.MAX_VALUE;
        for (int i = 0; i < s.n; i++) {
            if (!(s.states[i].getBlock() instanceof TntBlock)) {
                continue;
            }
            float score = (s.vx[i] + 0.5f - s.comX) * local.x + (s.vy[i] + 0.5f - s.comY) * local.y + (s.vz[i] + 0.5f - s.comZ) * local.z;
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        if (best < 0) {
            return false;
        }
        double[] c = new double[3];
        s.center(best, c);
        BitSet gone = new BitSet(s.n);
        gone.set(best);
        engine.rebuilder.rebuild(s, gone, (short[]) null, null);
        Forces.prime(s.world.world, c[0], c[1] - 0.5, c[2], 1);
        return true;
    }

    private void shatter(Structure s, float dvx, float dvy, float dvz, float jolt) {
        Vector3f dir = new Vector3f(-dvx, -dvy, -dvz);
        if (dir.lengthSquared() < 1e-6f) {
            return;
        }
        dir.normalize();
        Vector3f local = s.quat().conjugate().transform(new Vector3f(dir));
        int best = -1;
        float bestScore = -Float.MAX_VALUE;
        int count = 0;
        for (int i = 0; i < s.n; i++) {
            if (!fragileBlock(s.states[i])) {
                continue;
            }
            count++;
            float score = (s.vx[i] + 0.5f - s.comX) * local.x + (s.vy[i] + 0.5f - s.comY) * local.y + (s.vz[i] + 0.5f - s.comZ) * local.z;
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        if (best < 0 || count == 0) {
            return;
        }
        pending.add(new Object[] {s, best, Particle.CRIT});
    }

    private boolean surface(Structure s, World w, float speed, ThreadLocalRandom r, int tick) {
        int samples = Math.min(4, s.n);
        for (int k = 0; k < samples; k++) {
            int i = r.nextInt(s.n);
            Location l = outside(s, i);
            if (l == null) {
                continue;
            }
            Block b = l.getBlock();
            Material m = b.getType();
            if (m == Material.LAVA) {
                w.spawnParticle(Particle.LAVA, l, 1, 0.3, 0.1, 0.3, 0);
                w.spawnParticle(Particle.LARGE_SMOKE, l.clone().add(0, 0.6, 0), 1, 0.2, 0.1, 0.2, 0.02);
                int mat = s.mats[i] & 0xFF;
                if (mat == Mats.WOOD || mat == Mats.WOOL) {
                    w.spawnParticle(Particle.FLAME, l.clone().add(0, 0.5, 0), 2, 0.3, 0.3, 0.3, 0.01);
                    if (burning && burnBudget > 0 && r.nextInt(12) == 0) {
                        burnBudget--;
                        w.playSound(l, Sound.BLOCK_FIRE_EXTINGUISH, SoundCategory.BLOCKS, 0.8f, 0.9f);
                        pending.add(new Object[] {s, i, Particle.LARGE_SMOKE});
                        return true;
                    }
                }
                if (r.nextInt(6) == 0) {
                    w.playSound(l, Sound.BLOCK_LAVA_EXTINGUISH, SoundCategory.BLOCKS, 0.6f, 0.7f + r.nextFloat() * 0.4f);
                }
            } else if (m == Material.WATER && b.getRelative(0, 1, 0).getType() != Material.WATER) {
                if (s.ly < -4f) {
                    w.spawnParticle(Particle.SPLASH, l.clone().add(0, 0.8, 0), 40, 1.2, 0.2, 1.2, 0.2);
                    w.spawnParticle(Particle.CLOUD, l.clone().add(0, 0.8, 0), 6, 0.8, 0.2, 0.8, 0.05);
                    w.playSound(l, Sound.ENTITY_GENERIC_SPLASH, SoundCategory.BLOCKS, Math.min(1.5f, -s.ly / 8f), 0.7f);
                    return false;
                }
                if (speed > 2.5f) {
                    w.spawnParticle(Particle.SPLASH, l.clone().add(0, 0.8, 0), (int) Math.min(8, speed), 0.4, 0.05, 0.4, 0.05);
                    w.spawnParticle(Particle.BUBBLE_POP, l.clone().add(0, 0.7, 0), 2, 0.4, 0.05, 0.4, 0.02);
                    if (speed > 6f && tick % 4 == 0) {
                        w.spawnParticle(Particle.CLOUD, l.clone().add(0, 0.9, 0), 1, 0.3, 0.05, 0.3, 0.03);
                    }
                }
            }
        }
        return false;
    }

    private Location outside(Structure s, int i) {
        if (!s.pocketed(s.vx[i], s.vy[i] + 1, s.vz[i])) {
            return voxel(s, i, 0, -0.3f, 0);
        }
        for (int[] d : SIDES) {
            if (!s.pocketed(s.vx[i] + d[0], s.vy[i], s.vz[i] + d[1])) {
                return voxel(s, i, d[0], -0.3f, d[1]);
            }
        }
        return null;
    }

    private void impact(Structure s, World w, float jolt, ThreadLocalRandom r) {
        int i = r.nextInt(s.n);
        BlockData data = CraftBlockData.createData(s.states[i]);
        Location c = new Location(w, s.px, s.py - s.radius * 0.4, s.pz);
        int count = (int) Math.min(80, jolt * 4);
        if (!data.getMaterial().isAir()) {
            w.spawnParticle(Particle.BLOCK, c, count, s.radius * 0.4, 0.3, s.radius * 0.4, 0.2, data);
            w.playSound(c, data.getSoundGroup().getBreakSound(), SoundCategory.BLOCKS, Math.min(2f, jolt / 10f), 0.6f);
        }
        if (jolt > 14f) {
            w.spawnParticle(Particle.CRIT, c, 20, s.radius * 0.3, 0.3, s.radius * 0.3, 0.4);
            w.spawnParticle(Particle.POOF, c, 10, s.radius * 0.3, 0.2, s.radius * 0.3, 0.05);
        }
    }

    private void ambient(Player p, ThreadLocalRandom r) {
        Location base = p.getLocation();
        World w = p.getWorld();
        for (int k = 0; k < 24; k++) {
            int x = base.getBlockX() + r.nextInt(-14, 15);
            int z = base.getBlockZ() + r.nextInt(-14, 15);
            int y = base.getBlockY() + r.nextInt(-8, 6);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            Block b = w.getBlockAt(x, y, z);
            Material m = b.getType();
            if (m == Material.WATER) {
                Block above = b.getRelative(0, 1, 0);
                if (above.getType() == Material.WATER) {
                    continue;
                }
                for (int d = 1; d <= 4; d++) {
                    Material under = b.getRelative(0, -d, 0).getType();
                    if (under == Material.LAVA || under == Material.MAGMA_BLOCK) {
                        Location l = b.getLocation().add(0.5, 1.0, 0.5);
                        w.spawnParticle(Particle.CLOUD, l, 0, r.nextDouble(-0.02, 0.02), 0.12, r.nextDouble(-0.02, 0.02), 1.0);
                        w.spawnParticle(Particle.BUBBLE_POP, l.clone().add(0, -0.1, 0), 4, 0.35, 0.02, 0.35, 0.02);
                        w.spawnParticle(Particle.SPLASH, l, 3, 0.3, 0.02, 0.3, 0.05);
                        if (r.nextInt(5) == 0) {
                            w.playSound(l, Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundCategory.AMBIENT, 0.5f, 0.8f);
                        }
                        break;
                    }
                    if (under != Material.WATER) {
                        break;
                    }
                }
            } else if (m == Material.LAVA && b.getRelative(0, 1, 0).getType().isAir()) {
                Location l = b.getLocation().add(0.5, 1.05, 0.5);
                if (r.nextInt(3) == 0) {
                    w.spawnParticle(Particle.WHITE_ASH, l.clone().add(0, 0.6, 0), 6, 0.4, 0.6, 0.4, 0.01);
                }
                if (r.nextInt(8) == 0) {
                    w.spawnParticle(Particle.LAVA, l, 1, 0.2, 0, 0.2, 0);
                }
            }
        }
    }

    public static float heat(Block b) {
        Material m = b.getType();
        return switch (m) {
            case LAVA -> 1f;
            case FIRE, SOUL_FIRE -> 0.7f;
            case CAMPFIRE, SOUL_CAMPFIRE -> b.getBlockData() instanceof Lightable l && l.isLit() ? 0.8f : 0f;
            case MAGMA_BLOCK -> 0.45f;
            default -> 0f;
        };
    }

    private void glide(Player p, int tick) {
        Location l = p.getLocation();
        Block b = l.getBlock();
        float lift = 0f;
        for (int d = 0; d < 28; d++) {
            Block c = b.getRelative(0, -d, 0);
            float h = heat(c);
            if (h > 0f) {
                lift = h * (1f - d / 28f);
                break;
            }
            if (c.getType().isSolid() || c.isLiquid()) {
                break;
            }
        }
        Vector3f wind = Wind.at(l.getX(), l.getY(), l.getZ(), tick);
        double vy = lift * 0.11;
        double vx = wind.x * 0.004;
        double vz = wind.z * 0.004;
        if (vy == 0 && Math.abs(vx) + Math.abs(vz) < 0.002) {
            return;
        }
        Net.send(Net.handle(p), List.of(Net.push(l.getX(), l.getZ(), vx, vy, vz)));
        if (lift > 0 && tick % 6 == 0) {
            p.spawnParticle(Particle.WHITE_ASH, l.clone().add(0, -1, 0), 12, 1.5, 1.5, 1.5, 0.02);
        }
    }

    private void streaks(Player p, Structure s, int tick, ThreadLocalRandom r) {
        if (tick % 4 != 0) {
            return;
        }
        Location eye = p.getEyeLocation();
        Vector3f wind = Wind.at(eye.getX(), eye.getY(), eye.getZ(), tick);
        float ax = wind.x - s.lx, ay = wind.y - s.ly, az = wind.z - s.lz;
        float air = (float) Math.sqrt(ax * ax + ay * ay + az * az);
        if (air < 3f && eye.getY() < 90) {
            return;
        }
        int n = air > 12f ? 3 : 2;
        for (int k = 0; k < n; k++) {
            Location from = eye.clone().add(r.nextDouble(-7, 7), r.nextDouble(-3, 4), r.nextDouble(-7, 7));
            Location to = from.clone().add(ax * 0.6, ay * 0.6, az * 0.6);
            p.spawnParticle(Particle.TRAIL, from, 1, 0, 0, 0, 0, new Particle.Trail(to, Color.fromARGB(255, 235, 245, 255), 12));
        }
    }
}
