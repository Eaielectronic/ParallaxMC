package com.parallaxmc.engine.ui;

import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Structure;
import java.util.HashMap;
import java.util.Map;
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

public final class Mining implements Listener {
    private static final int MAX_STEP = 5;
    private static final int HOLD_IDLE = 6;
    private static final int CLICK_IDLE = 20;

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
        final int source;

        Session(int source) {
            this.source = source;
        }
    }

    private final Host plugin;
    private final Map<UUID, Session> sessions = new HashMap<>();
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
        if (m != null) {
            boolean stale = m.structure != s.id || now - m.last > (m.locked ? HOLD_IDLE : CLICK_IDLE) || m.voxel >= s.n;
            if (!stale && m.voxel != voxel) {
                if (locked) {
                    stale = true;
                } else if (m.locked || ++m.mismatch < 3) {
                    voxel = m.voxel;
                } else {
                    stale = true;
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
        int step = Math.max(0, Math.min(MAX_STEP, now - m.last));
        m.last = now;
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
            Location grid = aligned(s, voxel, c) ? new Location(w, Math.floor(c[0]), Math.floor(c[1]), Math.floor(c[2])) : null;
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
        Location eye = p.getEyeLocation();
        Vector d = eye.getDirection();
        boolean exact = aligned(s, voxel, c) && Math.abs(Math.abs(s.quat().w) - 1f) < 0.001f;
        double x, y, z;
        if (exact) {
            x = c[0];
            y = c[1];
            z = c[2];
        } else {
            double[] h = at != null ? at : c;
            double back = at != null ? 0.05 : 0.55;
            x = h[0] - d.getX() * back;
            y = h[1] - d.getY() * back;
            z = h[2] - d.getZ() * back;
        }
        Location cell = new Location(w, Math.floor(x), Math.floor(y), Math.floor(z));
        if (cell.equals(m.proxy)) {
            return;
        }
        org.bukkit.block.Block b = cell.getBlock();
        boolean free = b.getCollisionShape().getBoundingBoxes().isEmpty() && !p.getBoundingBox().overlaps(cell.toVector(), cell.toVector().add(new Vector(1, 1, 1)));
        unproxy(p, m);
        if (!free) {
            return;
        }
        m.proxy = cell;
        m.locked = true;
        m.shown = exact ? CraftBlockData.createData(state) : Material.BARRIER.createBlockData();
        m.sent = Bukkit.getCurrentTick();
        p.sendBlockChange(cell, m.shown);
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
            if (now - m.last <= (m.locked ? HOLD_IDLE : CLICK_IDLE)) {
                if (m.proxy != null && now - m.sent >= 2) {
                    Player p = Bukkit.getPlayer(en.getKey());
                    if (p != null && m.proxy.getWorld() == p.getWorld()) {
                        m.sent = now;
                        p.sendBlockChange(m.proxy, m.shown);
                    }
                }
                return false;
            }
            Player p = Bukkit.getPlayer(en.getKey());
            if (p != null) {
                clear(p, en.getValue());
            }
            return true;
        });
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

    private static boolean aligned(Structure s, int voxel, double[] c) {
        Quaternionf q = s.quat();
        float ax = Math.abs(q.x), ay = Math.abs(q.y), az = Math.abs(q.z), aw = Math.abs(q.w);
        float big = Math.max(Math.max(ax, ay), Math.max(az, aw));
        boolean square = big > 0.999f || Math.abs(big - 0.70710677f) < 0.002f && (ax + ay + az + aw) < 1.43f;
        return square && Math.abs(c[0] - Math.floor(c[0]) - 0.5) < 0.06 && Math.abs(c[1] - Math.floor(c[1]) - 0.5) < 0.06 && Math.abs(c[2] - Math.floor(c[2]) - 0.5) < 0.06;
    }

    private static String bar(float progress) {
        int n = Math.min(10, Math.max(0, Math.round(progress * 10f)));
        return "▮".repeat(n) + "▯".repeat(10 - n);
    }
}
