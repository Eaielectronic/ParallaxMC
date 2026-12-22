package com.parallaxmc.render;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.SimWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;

public final class Ambience {
    public static final double RANGE = 32;

    private final Engine e;
    private final Map<Structure, int[]> cache = new WeakHashMap<>();
    final double[] c = new double[3];

    public Ambience(Engine e) {
        this.e = e;
    }

    private static boolean animated(BlockState st) {
        String n = st.getBukkitMaterial().name();
        return n.contains("TORCH") || n.contains("CAMPFIRE") || n.contains("FURNACE") || n.equals("SMOKER") || n.contains("CANDLE") || n.equals("END_ROD") || n.equals("REDSTONE_WIRE") || n.equals("BREWING_STAND")
            || st.getBlock() instanceof BaseFireBlock || st.getBlock() instanceof LiquidBlock || n.equals("SOUL_LANTERN") || n.equals("LANTERN") || n.equals("SPORE_BLOSSOM") || n.contains("LEAVES")
            || n.equals("NETHER_PORTAL") || n.equals("END_PORTAL") || n.equals("END_GATEWAY") || n.equals("CRYING_OBSIDIAN") || n.equals("RESPAWN_ANCHOR") || Flora.handles(st);
    }

    private int[] of(Structure s) {
        int[] a = cache.get(s);
        if (a == null) {
            List<Integer> l = new ArrayList<>();
            for (int i = 0; i < s.n; i++) {
                if (animated(s.states[i])) {
                    l.add(i);
                }
            }
            a = l.stream().mapToInt(Integer::intValue).toArray();
            cache.put(s, a);
        }
        return a;
    }

    public void tick(int tick) {
        if ((tick & 1) != 0) {
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (SimWorld sw : e.worlds.values()) {
            List<Player> players = sw.world.getPlayers();
            if (players.isEmpty()) {
                continue;
            }
            Location[] at = players.stream().map(Player::getLocation).toArray(Location[]::new);
            List<Player> near = new ArrayList<>(2);
            for (Structure s : sw.bodies.values()) {
                if (!s.hasInfo || s.solid) {
                    continue;
                }
                near.clear();
                double reach = RANGE + s.radius;
                for (int i = 0; i < at.length; i++) {
                    double dx = at[i].getX() - s.px, dy = at[i].getY() - s.py, dz = at[i].getZ() - s.pz;
                    if (dx * dx + dy * dy + dz * dz < reach * reach) {
                        near.add(players.get(i));
                    }
                }
                if (near.isEmpty()) {
                    continue;
                }
                int[] idx = of(s);
                int budget = 48;
                for (int i : idx) {
                    if (i >= s.n || budget <= 0) {
                        break;
                    }
                    if (emit(s, i, s.states[i], near, r)) {
                        budget--;
                    }
                }
            }
        }
    }

    void at(Structure s, int i, double ox, double oy, double oz) {
        s.worldOfLocalGrid((float) (s.vx[i] + ox), (float) (s.vy[i] + oy), (float) (s.vz[i] + oz), c);
    }

    static void show(List<Player> near, Particle p, double[] c, int count, double sx, double sy, double sz, double speed) {
        for (Player pl : near) {
            pl.spawnParticle(p, c[0], c[1], c[2], count, sx, sy, sz, speed);
        }
    }

    private static <T> void show(List<Player> near, Particle p, double[] c, int count, double sx, double sy, double sz, double speed, T data) {
        for (Player pl : near) {
            pl.spawnParticle(p, c[0], c[1], c[2], count, sx, sy, sz, speed, data);
        }
    }

    private boolean emit(Structure s, int i, BlockState st, List<Player> near, ThreadLocalRandom r) {
        if (Flora.handles(st)) {
            return Flora.emit(this, s, i, st, near, r);
        }
        String n = st.getBukkitMaterial().name();
        boolean lit = !st.hasProperty(BlockStateProperties.LIT) || st.getValue(BlockStateProperties.LIT);
        if (n.contains("TORCH")) {
            if (!lit || r.nextInt(6) != 0) {
                return false;
            }
            boolean soul = n.contains("SOUL");
            boolean red = n.contains("REDSTONE");
            if (n.contains("WALL") && st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                Direction o = st.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
                at(s, i, 0.5 + 0.27 * o.getStepX(), 0.92, 0.5 + 0.27 * o.getStepZ());
            } else {
                at(s, i, 0.5, 0.7, 0.5);
            }
            if (red) {
                show(near, Particle.DUST, c, 1, 0.02, 0.02, 0.02, 0, new Particle.DustOptions(Color.fromRGB(255, 30, 30), 1f));
            } else {
                show(near, Particle.SMOKE, c, 1, 0, 0, 0, 0);
                show(near, soul ? Particle.SOUL_FIRE_FLAME : Particle.FLAME, c, 1, 0, 0, 0, 0);
            }
            return true;
        }
        if (n.contains("CAMPFIRE")) {
            if (!lit || r.nextInt(4) != 0) {
                return false;
            }
            at(s, i, 0.5 + r.nextDouble(-0.2, 0.2), 0.6, 0.5 + r.nextDouble(-0.2, 0.2));
            show(near, Particle.CAMPFIRE_COSY_SMOKE, c, 0, 0, 0.07, 0, 1);
            if (r.nextInt(8) == 0) {
                show(near, Particle.LAVA, c, 1, 0.1, 0, 0.1, 0);
            }
            if (r.nextInt(20) == 0) {
                for (Player pl : near) {
                    pl.playSound(new Location(pl.getWorld(), c[0], c[1], c[2]), Sound.BLOCK_CAMPFIRE_CRACKLE, SoundCategory.BLOCKS, 0.6f, 1f);
                }
            }
            return true;
        }
        if (n.contains("FURNACE") || n.equals("SMOKER")) {
            if (!lit || r.nextInt(5) != 0 || !st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                return false;
            }
            Direction f = st.getValue(BlockStateProperties.HORIZONTAL_FACING);
            double side = r.nextDouble(-0.3, 0.3);
            at(s, i, 0.5 + f.getStepX() * 0.52 + (f.getStepX() == 0 ? side : 0), r.nextDouble() * 6 / 16, 0.5 + f.getStepZ() * 0.52 + (f.getStepZ() == 0 ? side : 0));
            show(near, Particle.SMOKE, c, 1, 0, 0, 0, 0);
            show(near, n.contains("BLAST") ? Particle.SMOKE : Particle.FLAME, c, 1, 0, 0, 0, 0);
            if (r.nextInt(30) == 0) {
                for (Player pl : near) {
                    pl.playSound(new Location(pl.getWorld(), c[0], c[1], c[2]), n.contains("BLAST") ? Sound.BLOCK_BLASTFURNACE_FIRE_CRACKLE : n.equals("SMOKER") ? Sound.BLOCK_SMOKER_SMOKE : Sound.BLOCK_FURNACE_FIRE_CRACKLE, SoundCategory.BLOCKS, 0.8f, 1f);
                }
            }
            return true;
        }
        if (n.contains("CANDLE")) {
            if (!lit || r.nextInt(6) != 0) {
                return false;
            }
            at(s, i, 0.5, 0.55, 0.5);
            show(near, Particle.SMALL_FLAME, c, 1, 0.04, 0, 0.04, 0);
            return true;
        }
        if (n.equals("END_ROD")) {
            if (r.nextInt(5) != 0) {
                return false;
            }
            at(s, i, 0.5, 0.5, 0.5);
            show(near, Particle.END_ROD, c, 1, 0.1, 0.1, 0.1, 0.01);
            return true;
        }
        if (n.equals("REDSTONE_WIRE")) {
            int power = st.getValue(BlockStateProperties.POWER);
            if (power == 0 || r.nextInt(5) != 0) {
                return false;
            }
            at(s, i, 0.5 + r.nextDouble(-0.2, 0.2), 0.06, 0.5 + r.nextDouble(-0.2, 0.2));
            show(near, Particle.DUST, c, 1, 0, 0, 0, 0, new Particle.DustOptions(Color.fromRGB(80 + power * 11, 0, 0), 0.8f));
            return true;
        }
        if (st.getBlock() instanceof BaseFireBlock) {
            if (r.nextInt(2) != 0) {
                return false;
            }
            at(s, i, r.nextDouble(), r.nextDouble() * 0.8 + 0.1, r.nextDouble());
            show(near, Particle.LARGE_SMOKE, c, 1, 0, 0, 0, 0);
            if (r.nextInt(3) == 0) {
                show(near, n.contains("SOUL") ? Particle.SOUL_FIRE_FLAME : Particle.FLAME, c, 1, 0.1, 0.1, 0.1, 0.01);
            }
            if (r.nextInt(24) == 0) {
                for (Player pl : near) {
                    pl.playSound(new Location(pl.getWorld(), c[0], c[1], c[2]), Sound.BLOCK_FIRE_AMBIENT, SoundCategory.BLOCKS, 0.7f, r.nextFloat(0.7f, 1.3f));
                }
            }
            return true;
        }
        if (st.getBlock() instanceof LiquidBlock) {
            boolean lava = n.equals("LAVA");
            if (r.nextInt(lava ? 10 : 30) != 0) {
                return false;
            }
            at(s, i, r.nextDouble(), 0.9, r.nextDouble());
            if (lava) {
                show(near, Particle.LAVA, c, 1, 0, 0, 0, 0);
            } else {
                show(near, Particle.SPLASH, c, 2, 0.2, 0, 0.2, 0);
            }
            return true;
        }
        if (n.contains("LEAVES")) {
            if (r.nextInt(80) != 0) {
                return false;
            }
            at(s, i, r.nextDouble(), -0.05, r.nextDouble());
            show(near, Particle.FALLING_DUST, c, 1, 0, 0, 0, 0, CraftBlockData.createData(st));
            return true;
        }
        if (n.equals("NETHER_PORTAL")) {
            if (r.nextInt(3) != 0) {
                return false;
            }
            at(s, i, r.nextDouble(), r.nextDouble(), r.nextDouble());
            for (Player pl : near) {
                pl.spawnParticle(Particle.PORTAL, c[0], c[1], c[2], 0, (r.nextDouble() - 0.5) * 0.5, (r.nextDouble() - 0.5) * 0.5, (r.nextDouble() - 0.5) * 0.5);
            }
            if (r.nextInt(50) == 0) {
                for (Player pl : near) {
                    pl.playSound(new Location(pl.getWorld(), c[0], c[1], c[2]), Sound.BLOCK_PORTAL_AMBIENT, SoundCategory.BLOCKS, 0.5f, r.nextFloat() * 0.4f + 0.8f);
                }
            }
            return true;
        }
        if (n.equals("END_PORTAL") || n.equals("END_GATEWAY")) {
            if (r.nextInt(3) != 0) {
                return false;
            }
            at(s, i, r.nextDouble(), 0.8, r.nextDouble());
            show(near, Particle.SMOKE, c, 1, 0, 0, 0, 0);
            return true;
        }
        if (n.equals("CRYING_OBSIDIAN")) {
            if (r.nextInt(5) != 0) {
                return false;
            }
            Direction d = Direction.values()[r.nextInt(6)];
            if (d == Direction.UP) {
                return false;
            }
            at(s, i, 0.5 + d.getStepX() * 0.55 + (d.getStepX() == 0 ? r.nextDouble(-0.4, 0.4) : 0), d == Direction.DOWN ? -0.05 : r.nextDouble(0.05, 0.95), 0.5 + d.getStepZ() * 0.55 + (d.getStepZ() == 0 ? r.nextDouble(-0.4, 0.4) : 0));
            show(near, Particle.DRIPPING_OBSIDIAN_TEAR, c, 1, 0, 0, 0, 0);
            return true;
        }
        if (n.equals("RESPAWN_ANCHOR")) {
            int charge = st.getValue(BlockStateProperties.RESPAWN_ANCHOR_CHARGES);
            if (charge == 0 || r.nextInt(3) != 0) {
                return false;
            }
            at(s, i, r.nextDouble(), 1.05, r.nextDouble());
            for (Player pl : near) {
                pl.spawnParticle(Particle.REVERSE_PORTAL, c[0], c[1], c[2], 0, 0, 0.08, 0);
            }
            if (r.nextInt(100) == 0) {
                for (Player pl : near) {
                    pl.playSound(new Location(pl.getWorld(), c[0], c[1], c[2]), Sound.BLOCK_RESPAWN_ANCHOR_AMBIENT, SoundCategory.BLOCKS, 1f, 1f);
                }
            }
            return true;
        }
        if (n.equals("BREWING_STAND") || n.equals("SPORE_BLOSSOM")) {
            if (r.nextInt(20) != 0) {
                return false;
            }
            at(s, i, 0.5, 0.6, 0.5);
            show(near, n.equals("SPORE_BLOSSOM") ? Particle.FALLING_SPORE_BLOSSOM : Particle.SMOKE, c, 1, 0.2, 0, 0.2, 0);
            return true;
        }
        return false;
    }
}
