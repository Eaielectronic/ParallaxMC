package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BubbleColumnBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Forces implements Listener {
    public static boolean explosions = true;
    public static boolean currents = true;
    public static float currentSpeed = 2.5f;

    private final Host plugin;
    private final double[] tmp = new double[3];

    public Forces(Host plugin) {
        this.plugin = plugin;
    }

    private Engine e() {
        return plugin.engine;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent ev) {
        float r = ev.getEntityType() == EntityType.CREEPER ? 3.5f : ev.getEntityType() == EntityType.END_CRYSTAL ? 6f : ev.getEntityType() == EntityType.WITHER_SKULL ? 2f : 4.5f;
        blast(ev.getLocation(), r);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent ev) {
        blast(ev.getBlock().getLocation().add(0.5, 0.5, 0.5), 5f);
    }

    public void blast(Location c, float r) {
        if (!explosions) {
            return;
        }
        SimWorld sw = e().worlds.get(c.getWorld());
        if (sw == null) {
            return;
        }
        double cx = c.getX(), cy = c.getY(), cz = c.getZ();
        List<Structure> hit = new ArrayList<>();
        for (Structure s : sw.bodies.values()) {
            if (!s.hasInfo) {
                continue;
            }
            double dx = s.px - cx, dy = s.py - cy, dz = s.pz - cz;
            if (dx * dx + dy * dy + dz * dz < (s.radius + r * 2.5) * (s.radius + r * 2.5)) {
                hit.add(s);
            }
        }
        float tear = r * 0.55f;
        for (Structure s : hit) {
            BitSet gone = new BitSet(s.n);
            int count = 0;
            for (int i = 0; i < s.n && count < 48; i++) {
                s.center(i, tmp);
                double dx = tmp[0] - cx, dy = tmp[1] - cy, dz = tmp[2] - cz;
                double d2 = dx * dx + dy * dy + dz * dz;
                float hard = Mats.TABLE[Math.min(Mats.TABLE.length - 1, s.mats[i] & 0xFF)][0] > 5000 ? 0.5f : 1f;
                if (d2 < tear * tear * hard * hard && !s.states[i].getBukkitMaterial().name().contains("OBSIDIAN")) {
                    gone.set(i);
                    count++;
                }
            }
            if (count > 0) {
                BitSet shards = (BitSet) gone.clone();
                for (int i = gone.nextSetBit(0); i >= 0; i = gone.nextSetBit(i + 1)) {
                    if (s.states[i].getBlock() instanceof TntBlock) {
                        shards.clear(i);
                        s.center(i, tmp);
                        prime(s.world.world, tmp[0], tmp[1] - 0.5, tmp[2], 10 + ThreadLocalRandom.current().nextInt(20));
                    }
                }
                debris(s, shards);
                e().rebuilder.rebuild(s, gone, null, null);
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> push(sw, cx, cy, cz, r), 2L);
        push(sw, cx, cy, cz, r);
    }

    public static void prime(World w, double x, double y, double z, int fuse) {
        w.spawn(new Location(w, x, y, z), TNTPrimed.class, t -> t.setFuseTicks(fuse));
    }

    private final Int2IntOpenHashMap expiry = new Int2IntOpenHashMap();
    public static int debrisMax = 16;
    public static int debrisLife = 0;

    private void debris(Structure s, BitSet gone) {
        int made = 0;
        Quaternionf q = s.quat();
        for (int i = gone.nextSetBit(0); i >= 0 && made < debrisMax; i = gone.nextSetBit(i + 1)) {
            if (s.states[i].isAir() || (made > 0 && (i * 31) % 3 == 0)) {
                continue;
            }
            s.center(i, tmp);
            List<short[]> vox = List.<short[]>of(new short[] {0, 0, 0});
            List<BlockState> st = List.of(s.states[i]);
            Structure d = new Structure(e().newId(), s.world, "debris", Structure.DYNAMIC, Structure.F_BUOYANCY, vox, st);
            Vector3f corner = q.transform(new Vector3f(-0.5f, -0.5f, -0.5f));
            e().add(d, tmp[0] + corner.x, tmp[1] + corner.y, tmp[2] + corner.z, new Quaternionf(q));
            if (debrisLife > 0) {
                expiry.put(d.id, s.world.tick + debrisLife + made * 7);
            }
            made++;
        }
    }

    private void push(SimWorld sw, double cx, double cy, double cz, float r) {
        Cmd c = sw.cmd();
        for (Structure s : sw.bodies.values()) {
            if (!s.hasInfo || s.kind != Structure.DYNAMIC) {
                continue;
            }
            int best = -1;
            double bd = Double.MAX_VALUE;
            double[] at = new double[3];
            for (int i = 0; i < s.n; i++) {
                s.center(i, tmp);
                double d2 = (tmp[0] - cx) * (tmp[0] - cx) + (tmp[1] - cy) * (tmp[1] - cy) + (tmp[2] - cz) * (tmp[2] - cz);
                if (d2 < bd) {
                    bd = d2;
                    best = i;
                    at[0] = tmp[0];
                    at[1] = tmp[1];
                    at[2] = tmp[2];
                }
            }
            double d = Math.sqrt(bd);
            double reach = r * 2.5;
            if (best < 0 || d > reach) {
                continue;
            }
            double nx = at[0] - cx, ny = at[1] - cy + 0.6, nz = at[2] - cz;
            double len = Math.max(1e-3, Math.sqrt(nx * nx + ny * ny + nz * nz));
            double fall = 1 - d / reach;
            double dv = 9.0 * fall * fall * Math.min(1.0, 40000.0 / Math.max(s.mass, 1f) + 0.25);
            float m = Math.max(s.mass, 1f);
            c.body(Cmd.BODY_IMPULSE, s.id).f32((float) (nx / len * dv * m)).f32((float) (ny / len * dv * m)).f32((float) (nz / len * dv * m)).f64(at[0]).f64(at[1]).f64(at[2]);
        }
    }

    public void tick(SimWorld sw) {
        if (sw.tick % 20 == 0 && !expiry.isEmpty()) {
            IntArrayList old = new IntArrayList();
            for (Int2IntMap.Entry en : expiry.int2IntEntrySet()) {
                if (en.getIntValue() <= sw.tick) {
                    old.add(en.getIntKey());
                }
            }
            for (int id : old) {
                expiry.remove(id);
                Structure d = sw.bodies.get(id);
                if (d != null && d.name.equals("debris")) {
                    sw.world.spawnParticle(Particle.POOF, d.px, d.py, d.pz, 6, 0.2, 0.2, 0.2, 0.02);
                    e().remove(d);
                }
            }
        }
        if (!currents || sw.tick % 4 != 0) {
            return;
        }
        Cmd c = sw.cmd();
        for (Structure s : sw.bodies.values()) {
            if (!s.hasInfo || s.kind != Structure.DYNAMIC || (s.flags & Structure.F_BUOYANCY) == 0 || s.viewers.isEmpty() || s.n == 0) {
                continue;
            }
            double fx = 0, fz = 0, up = 0;
            int wet = 0;
            int samples = Math.min(8, s.n);
            int stride = Math.max(1, s.n / samples);
            for (int k = 0; k < samples; k++) {
                int i = (k * stride + sw.tick / 4) % s.n;
                s.center(i, tmp);
                BlockPos pos = BlockPos.containing(tmp[0], tmp[1] - 0.6, tmp[2]);
                BlockState bs = sw.level.getBlockStateIfLoaded(pos);
                if (bs == null) {
                    continue;
                }
                if (bs.getBlock() instanceof BubbleColumnBlock) {
                    up += bs.getValue(BubbleColumnBlock.DRAG_DOWN) ? -1 : 1;
                    wet++;
                    continue;
                }
                FluidState fs = bs.getFluidState();
                if (fs.isEmpty()) {
                    continue;
                }
                for (int dy = 1; dy <= 5; dy++) {
                    BlockState below = sw.level.getBlockStateIfLoaded(pos.below(dy));
                    if (below == null) {
                        break;
                    }
                    if (below.is(Blocks.LAVA) || below.is(Blocks.MAGMA_BLOCK)) {
                        up += 1.5 * (1 - (dy - 1) / 5.0);
                        sw.world.spawnParticle(Particle.BUBBLE_COLUMN_UP, tmp[0], tmp[1] - 0.8, tmp[2], 6, 0.4, 0.2, 0.4, 0.05);
                        break;
                    }
                    if (!below.getFluidState().isEmpty()) {
                        continue;
                    }
                    break;
                }
                Vec3 flow = fs.getFlow(sw.level, pos);
                fx += flow.x;
                fz += flow.z;
                if (flow.y < -0.5) {
                    up -= 0.5;
                }
                wet++;
            }
            if (wet == 0) {
                continue;
            }
            float m = Math.max(s.mass, 1f);
            double hx = fx / samples, hz = fz / samples;
            double hl = Math.sqrt(hx * hx + hz * hz);
            float ix = 0, iy = 0, iz = 0;
            if (hl > 0.05) {
                double ux = hx / hl, uz = hz / hl;
                double along = s.lx * ux + s.lz * uz;
                double target = currentSpeed * Math.min(1.0, hl * 1.5);
                double dv = Math.max(0, Math.min(0.6, (target - along) * 0.25));
                ix = (float) (ux * dv * m);
                iz = (float) (uz * dv * m);
            }
            double v = up / samples;
            if (Math.abs(v) > 0.05) {
                double dv = v > 0 ? Math.max(0, Math.min(0.8, (5.0 - s.ly) * 0.2)) * v : Math.max(-0.8, (-4.0 - s.ly) * 0.2) * -v;
                iy = (float) (dv * m);
            }
            if (ix != 0 || iy != 0 || iz != 0) {
                c.body(Cmd.BODY_IMPULSE, s.id).f32(ix).f32(iy).f32(iz).f64(s.px).f64(s.py).f64(s.pz);
            }
        }
    }
}
