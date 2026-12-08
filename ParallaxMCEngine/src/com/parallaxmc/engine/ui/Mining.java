package com.parallaxmc.engine.ui;

import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.diag.DiagLog;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDamageAbortEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Mining implements Listener {
    private static final int MAX_STEP = 5;
    private static final int HOLD_IDLE = 6;
    private static final int MAX_HOLD_IDLE = 40;
    private static final int CLICK_IDLE = 20;
    private static final double UPRIGHT = 5.0E-7;
    private static final double SNAP = 0.005;

    private static final class Session {
        int structure;
        int voxel;
        float progress;
        int last;
        int stage = -1;
        int sound;
        boolean locked;
        int mismatch;
        Location crack;
        Location proxy;
        Structure shape;
        int face = -1;
        BlockData shown;
        int sent;
        int placed;
        int hits;
        boolean grid;
        boolean noGrid;
        double[] aim;
        final int source;

        Session(int source) {
            this.source = source;
        }
    }

    private final Host plugin;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private Occupancy occupancy;
    private int nextSource = -1_900_000;

    public Mining(Host plugin) {
        this.plugin = plugin;
    }

    public static boolean survival(Player p) {
        return p.getGameMode() == GameMode.SURVIVAL;
    }

    public void hit(Player p, Structure s, int voxel) {
        hit(p, s, voxel, false);
    }

    public void hit(Player p, Structure s, int voxel, boolean locked) {
        hit(p, s, voxel, locked, null);
    }

    public void hit(Player p, Structure s, int voxel, boolean locked, double[] aim) {
        if (voxel < 0 || voxel >= s.n || !s.hasInfo) {
            return;
        }
        int now = Bukkit.getCurrentTick();
        Session m = sessions.get(p.getUniqueId());
        String why = m == null ? "neuf" : "suite";
        if (m != null) {
            boolean stale = m.structure != s.id || now - m.last > idle(p, m) || m.voxel >= s.n;
            if (stale) {
                why = m.structure != s.id ? "autre-structure" : m.voxel >= s.n ? "bloc-disparu" : "pause-" + (now - m.last);
            }
            if (!stale && m.voxel != voxel) {
                if (locked) {
                    stale = true;
                    why = "autre-bloc";
                } else if (m.locked || ++m.mismatch < 3) {
                    voxel = m.voxel;
                } else {
                    stale = true;
                    why = "autre-bloc";
                }
            } else if (!stale) {
                m.mismatch = 0;
            }
            if (stale) {
                clear(p, m);
                m = null;
            }
        }
        boolean fresh = m == null;
        if (fresh && p.getGameMode() != GameMode.CREATIVE && s.states[voxel].is(Blocks.DRAGON_EGG) && plugin.engine.yard != null) {
            plugin.engine.yard.placement.teleportEgg(s, voxel);
            return;
        }
        if (fresh) {
            m = new Session(nextSource--);
            m.structure = s.id;
            m.voxel = voxel;
            m.last = now - 1;
            sessions.put(p.getUniqueId(), m);
        }
        if (locked) {
            m.locked = true;
        }
        int step = Math.max(0, Math.min(m.locked ? idle(p, m) : MAX_STEP, now - m.last));
        m.last = now;
        m.hits++;
        if (aim != null) {
            m.aim = aim;
        }
        BlockState state = s.states[voxel];
        double[] c = new double[3];
        s.center(voxel, c);
        World w = s.world.world;
        ServerLevel level = ((CraftWorld) w).getHandle();
        BlockPos pos = BlockPos.containing(c[0], c[1], c[2]);
        ServerPlayer sp = ((CraftPlayer) p).getHandle();
        float perTick = state.getDestroyProgress(sp, level, pos);
        if (perTick <= 0f) {
            return;
        }
        if (!s.solid && perTick < 1f) {
            proxy(p, s, voxel, state, c, aim, m);
            if (m.face < 0) {
                m.face = face(s, voxel, aim, p);
            }
        }
        m.progress += perTick * step;
        if (DiagLog.on()) {
            DiagLog.line("MINE coup tick=%d p=%s s=%d v=%d %s pas=%d prog=%.3f maintenu=%b faux=%s ping=%d", now, p.getName(), s.id, voxel, why, step, m.progress, m.locked, m.proxy == null ? "-" : m.proxy.getBlockX() + "," + m.proxy.getBlockY() + "," + m.proxy.getBlockZ(), p.getPing());
        }
        if (m.progress >= 1f || perTick >= 1f) {
            finish(p, s, voxel, state, sp, level, pos, m);
            return;
        }
        if (step > 0 && (fresh || now - m.sound >= 4)) {
            m.sound = now;
            Location at = new Location(w, c[0], c[1], c[2]);
            w.playSound(at, state.getSoundType().getHitSound().location().toString(), 0.25f, 0.5f);
            w.spawnParticle(Particle.BLOCK, c[0], c[1], c[2], 3, 0.3, 0.3, 0.3, CraftBlockData.createData(state));
        }
        int stage = Math.min(9, (int) (m.progress * 10f));
        if (stage != m.stage) {
            m.stage = stage;
            Location grid = s.solid || exact(s, voxel, c) && !m.noGrid ? new Location(w, Math.floor(c[0]), Math.floor(c[1]), Math.floor(c[2])) : null;
            if (grid == null && !s.solid && m.face >= 0) {
                m.shape = s;
                plugin.engine.render.crack(s, voxel, m.face, stage);
            }
            if (grid != null) {
                m.crack = grid;
                for (Player o : w.getPlayers()) {
                    if (o.getLocation().distanceSquared(grid) < 1024) {
                        o.sendBlockDamage(grid, m.progress, m.source);
                    }
                }
            }
            if (grid == null || !s.solid) {
                p.sendActionBar(Component.text(bar(m.progress), NamedTextColor.GRAY));
            }
        }
    }

    private void proxy(Player p, Structure s, int voxel, BlockState state, double[] c, double[] at, Session m) {
        World w = s.world.world;
        boolean exact = exact(s, voxel, c) && !m.noGrid;
        Location cell = exact ? new Location(w, Math.floor(c[0]), Math.floor(c[1]), Math.floor(c[2])) : hidden(p, s, at != null ? at : c);
        if (cell == null || cell.equals(m.proxy)) {
            return;
        }
        if (exact && !free(p, cell)) {
            unproxy(p, m);
            return;
        }
        unproxy(p, m);
        m.proxy = cell;
        m.locked = true;
        m.shown = exact ? CraftBlockData.createData(state) : Material.BARRIER.createBlockData();
        m.sent = Bukkit.getCurrentTick();
        m.placed = m.sent;
        m.hits = 0;
        m.grid = exact;
        p.sendBlockChange(cell, m.shown);
        if (DiagLog.on()) {
            DiagLog.line("MINE faux-bloc tick=%d p=%s case=%d,%d,%d exact=%b", m.sent, p.getName(), cell.getBlockX(), cell.getBlockY(), cell.getBlockZ(), exact);
        }
    }

    private Location hidden(Player p, Structure s, double[] hit) {
        Location eye = p.getEyeLocation();
        Vector d = eye.getDirection().normalize();
        double ex = eye.getX(), ey = eye.getY(), ez = eye.getZ();
        double along = (hit[0] - ex) * d.getX() + (hit[1] - ey) * d.getY() + (hit[2] - ez) * d.getZ();
        AttributeInstance range = p.getAttribute(Attribute.BLOCK_INTERACTION_RANGE);
        double reach = (range != null ? range.getValue() : 4.5) - 0.05;
        Occupancy occ = occupancy(s);
        Location best = null;
        int bestScore = -1;
        long last = Long.MIN_VALUE;
        for (double depth = -0.05; depth >= -0.6; depth -= 0.05) {
            double t = along + depth;
            int bx = (int) Math.floor(ex + d.getX() * t), by = (int) Math.floor(ey + d.getY() * t), bz = (int) Math.floor(ez + d.getZ() * t);
            long key = BlockPos.asLong(bx, by, bz);
            if (key == last) {
                continue;
            }
            last = key;
            if (entry(ex, ey, ez, d, bx, by, bz) > reach) {
                continue;
            }
            Location cell = new Location(s.world.world, bx, by, bz);
            if (!free(p, cell)) {
                continue;
            }
            int score = occ.covered(s, bx, by, bz);
            if (score > bestScore) {
                bestScore = score;
                best = cell;
            }
        }
        return best;
    }

    private static double entry(double ex, double ey, double ez, Vector d, int bx, int by, int bz) {
        double near = 0;
        double[] o = {ex, ey, ez};
        double[] dir = {d.getX(), d.getY(), d.getZ()};
        int[] lo = {bx, by, bz};
        for (int a = 0; a < 3; a++) {
            if (Math.abs(dir[a]) < 1e-9) {
                continue;
            }
            double t0 = (lo[a] - o[a]) / dir[a], t1 = (lo[a] + 1 - o[a]) / dir[a];
            near = Math.max(near, Math.min(t0, t1));
        }
        return near;
    }

    private static boolean free(Player p, Location cell) {
        org.bukkit.block.Block b = cell.getBlock();
        return b.getCollisionShape().getBoundingBoxes().isEmpty() && !p.getBoundingBox().overlaps(cell.toVector(), cell.toVector().add(new Vector(1, 1, 1)));
    }

    private Occupancy occupancy(Structure s) {
        if (occupancy == null || occupancy.vx != s.vx || occupancy.n != s.n) {
            occupancy = new Occupancy(s);
        }
        return occupancy;
    }

    private static final class Occupancy {
        private static final int STEPS = 6;
        final short[] vx;
        final int n;
        final Set<Long> cells = new HashSet<>();

        Occupancy(Structure s) {
            vx = s.vx;
            n = s.n;
            for (int i = 0; i < s.n; i++) {
                cells.add(BlockPos.asLong(s.vx[i], s.vy[i], s.vz[i]));
            }
        }

        int covered(Structure s, int bx, int by, int bz) {
            Quaternionf inv = s.quat().conjugate(new Quaternionf());
            Vector3f v = new Vector3f();
            double[] q = new double[3];
            int in = 0;
            for (int e = 0; e < 12; e++) {
                int axis = e >> 2;
                int a = (axis + 1) % 3, b = (axis + 2) % 3;
                for (int k = 0; k <= STEPS; k++) {
                    q[axis] = 0.02 + 0.96 * k / STEPS;
                    q[a] = (e & 1) == 0 ? 0.0 : 1.0;
                    q[b] = (e & 2) == 0 ? 0.0 : 1.0;
                    v.set((float) (bx + q[0] - s.px), (float) (by + q[1] - s.py), (float) (bz + q[2] - s.pz));
                    inv.transform(v);
                    if (cells.contains(BlockPos.asLong((int) Math.floor(v.x + s.comX), (int) Math.floor(v.y + s.comY), (int) Math.floor(v.z + s.comZ)))) {
                        in++;
                    }
                }
            }
            return in;
        }
    }

    private static void unproxy(Player p, Session m) {
        if (m.proxy != null) {
            if (m.proxy.getWorld() == p.getWorld()) {
                p.sendBlockChange(m.proxy, m.proxy.getBlock().getBlockData());
            }
            m.proxy = null;
        }
    }

    private void finish(Player p, Structure s, int voxel, BlockState state, ServerPlayer sp, ServerLevel level, BlockPos pos, Session m) {
        if (DiagLog.on()) {
            DiagLog.line("MINE casse tick=%d p=%s s=%d v=%d", Bukkit.getCurrentTick(), p.getName(), s.id, voxel);
        }
        clear(p, m);
        sessions.remove(p.getUniqueId());
        boolean harvest = sp.hasCorrectToolForDrops(state);
        if (harvest) {
            double[] c = new double[3];
            s.center(voxel, c);
            Location at = new Location(s.world.world, c[0], c[1], c[2]);
            for (ItemStack drop : Block.getDrops(state, level, pos, null, sp, sp.getMainHandItem())) {
                if (!drop.isEmpty()) {
                    s.world.world.dropItemNaturally(at, CraftItemStack.asBukkitCopy(drop));
                }
            }
        }
        if (state.getDestroySpeed(level, pos) != 0f && !p.getInventory().getItemInMainHand().getType().isAir()) {
            p.damageItemStack(EquipmentSlot.HAND, 1);
        }
        plugin.engine.breakVoxel(p, s, voxel, false);
    }

    public void forget(Player p) {
        Session m = sessions.remove(p.getUniqueId());
        if (m != null) {
            clear(p, m);
        }
    }

    @EventHandler
    public void onAbort(BlockDamageAbortEvent e) {
        Session m = sessions.get(e.getPlayer().getUniqueId());
        if (m != null && DiagLog.on()) {
            DiagLog.line("MINE abandon-client tick=%d p=%s bloc=%d,%d,%d faux=%b", Bukkit.getCurrentTick(), e.getPlayer().getName(), e.getBlock().getX(), e.getBlock().getY(), e.getBlock().getZ(), m.proxy != null);
        }
        if (m != null && m.locked && m.proxy == null) {
            forget(e.getPlayer());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        forget(e.getPlayer());
    }

    public void tick() {
        if (sessions.isEmpty()) {
            return;
        }
        int now = Bukkit.getCurrentTick();
        sessions.entrySet().removeIf(en -> {
            Session m = en.getValue();
            Player p = Bukkit.getPlayer(en.getKey());
            if (p == null) {
                return true;
            }
            if (m.grid && m.proxy != null && m.hits <= 2 && now - m.placed >= Math.min(idle(p, m), 4 + p.getPing() / 25)) {
                leaveGrid(p, m, now);
                return false;
            }
            if (now - m.last <= idle(p, m)) {
                if (m.proxy != null && now - m.sent >= 2 && m.proxy.getWorld() == p.getWorld()) {
                    m.sent = now;
                    p.sendBlockChange(m.proxy, m.shown);
                }
                return false;
            }
            if (DiagLog.on()) {
                DiagLog.line("MINE expire tick=%d p=%s pause=%d prog=%.3f", now, p.getName(), now - m.last, m.progress);
            }
            clear(p, m);
            return true;
        });
    }

    private void leaveGrid(Player p, Session m, int now) {
        Structure s = plugin.engine.worlds.containsKey(p.getWorld()) ? plugin.engine.worlds.get(p.getWorld()).bodies.get(m.structure) : null;
        if (DiagLog.on()) {
            DiagLog.line("MINE hors-grille tick=%d p=%s coups=%d", now, p.getName(), m.hits);
        }
        clear(p, m);
        m.noGrid = true;
        m.grid = false;
        m.last = now;
        if (s == null || m.voxel >= s.n) {
            return;
        }
        double[] c = new double[3];
        s.center(m.voxel, c);
        proxy(p, s, m.voxel, s.states[m.voxel], c, m.aim, m);
        m.face = face(s, m.voxel, m.aim, p);
        m.hits = 3;
    }

    private void clear(Player p, Session m) {
        unproxy(p, m);
        if (m.shape != null) {
            plugin.engine.render.crack(m.shape, m.voxel, m.face, -1);
            m.shape = null;
        }
        m.face = -1;
        if (m.crack != null) {
            for (Player o : m.crack.getWorld().getPlayers()) {
                if (o.getLocation().distanceSquared(m.crack) < 1024) {
                    o.sendBlockDamage(m.crack, 0f, m.source);
                }
            }
            m.crack = null;
        }
        m.stage = -1;
    }

    private static int face(Structure s, int voxel, double[] aim, Player p) {
        double[] l = new double[3];
        if (aim != null) {
            s.localGridOfWorld(aim[0], aim[1], aim[2], l);
        } else {
            Location eye = p.getEyeLocation();
            s.localGridOfWorld(eye.getX(), eye.getY(), eye.getZ(), l);
        }
        double dx = l[0] - (s.vx[voxel] + 0.5), dy = l[1] - (s.vy[voxel] + 0.5), dz = l[2] - (s.vz[voxel] + 0.5);
        double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
        if (ax >= ay && ax >= az) {
            return dx > 0 ? 1 : 0;
        }
        if (ay >= az) {
            return dy > 0 ? 3 : 2;
        }
        return dz > 0 ? 5 : 4;
    }

    private static int idle(Player p, Session m) {
        if (!m.locked) {
            return CLICK_IDLE;
        }
        return Math.max(HOLD_IDLE, Math.min(MAX_HOLD_IDLE, HOLD_IDLE + p.getPing() / 50));
    }

    private static boolean exact(Structure s, int voxel, double[] c) {
        double w = Math.abs(s.qw);
        return 1.0 - w < UPRIGHT && Math.abs(c[0] - Math.floor(c[0]) - 0.5) < SNAP && Math.abs(c[1] - Math.floor(c[1]) - 0.5) < SNAP && Math.abs(c[2] - Math.floor(c[2]) - 0.5) < SNAP;
    }

    private static String bar(float progress) {
        int n = Math.min(10, Math.max(0, Math.round(progress * 10f)));
        return "▮".repeat(n) + "▯".repeat(10 - n);
    }
}
