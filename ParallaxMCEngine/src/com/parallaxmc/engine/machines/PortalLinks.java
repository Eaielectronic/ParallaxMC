package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.SimWorld;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.PortalType;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

public final class PortalLinks implements Listener {
    private static final int NEAR = 4;
    private static final int LOOK = 3;

    private static final String KEY = "portail";

    private record Source(String key, int vx, int vy, int vz) {
    }

    private record Link(String world, String uid, int x, int y, int z, String key, int vx, int vy, int vz) {
    }

    private final Yard yard;
    private final Map<UUID, Source> entering = new HashMap<>();
    private final List<Link> links = new ArrayList<>();

    PortalLinks(Yard yard) {
        this.yard = yard;
        load();
    }

    void entering(Entity en, Structure s, int voxel) {
        String key = s.data.computeIfAbsent(KEY, k -> UUID.randomUUID().toString());
        entering.put(en.getUniqueId(), new Source(key, s.vx[voxel], s.vy[voxel], s.vz[voxel]));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLeave(PlayerPortalEvent ev) {
        remember(ev.getPlayer(), ev.getFrom(), ev.getCause() == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLeave(EntityPortalEvent ev) {
        remember(ev.getEntity(), ev.getFrom(), ev.getPortalType() == PortalType.NETHER);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBack(PlayerPortalEvent ev) {
        if (ev.getCause() == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL && back(ev.getPlayer(), ev.getFrom())) {
            ev.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBack(EntityPortalEvent ev) {
        if (ev.getPortalType() == PortalType.NETHER && back(ev.getEntity(), ev.getFrom())) {
            ev.setCancelled(true);
        }
    }

    private void remember(Entity en, Location from, boolean nether) {
        Source src = entering.remove(en.getUniqueId());
        if (src == null || !nether || from.getWorld().getEnvironment() == World.Environment.NETHER) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(yard.plugin, () -> {
            if (!en.isValid() || en.getWorld().getEnvironment() != World.Environment.NETHER) {
                return;
            }
            BlockPos p = nearestPortal(en.getLocation());
            if (p == null) {
                return;
            }
            String w = en.getWorld().getName();
            String uid = en.getWorld().getUID().toString();
            links.removeIf(l -> l.world.equals(w) && close(l, p) || l.key.equals(src.key) && l.vx == src.vx && l.vy == src.vy && l.vz == src.vz);
            links.add(new Link(w, uid, p.getX(), p.getY(), p.getZ(), src.key, src.vx, src.vy, src.vz));
            save();
        }, 5L);
    }

    private boolean back(Entity en, Location from) {
        if (from.getWorld().getEnvironment() != World.Environment.NETHER) {
            return false;
        }
        BlockPos at = BlockPos.containing(from.getX(), from.getY(), from.getZ());
        for (Link l : links) {
            if (!l.world.equals(from.getWorld().getName()) || !l.uid.equals(from.getWorld().getUID().toString()) || !close(l, at)) {
                continue;
            }
            Location to = destination(l);
            if (to == null) {
                return false;
            }
            to.setYaw(en.getLocation().getYaw());
            to.setPitch(en.getLocation().getPitch());
            net.minecraft.world.entity.Entity nms = ((CraftEntity) en).getHandle();
            en.teleportAsync(to, PlayerTeleportEvent.TeleportCause.NETHER_PORTAL).thenRun(nms::setPortalCooldown);
            nms.setPortalCooldown();
            return true;
        }
        return false;
    }

    private Location destination(Link l) {
        Structure s = find(l.key);
        int i = s == null ? -1 : s.cells().get(Structure.key(l.vx, l.vy, l.vz));
        if (i < 0 || !(s.states[i].getBlock() instanceof NetherPortalBlock)) {
            return null;
        }
        while (true) {
            int below = s.cells().get(Structure.key(s.vx[i], s.vy[i] - 1, s.vz[i]));
            if (below < 0 || !(s.states[below].getBlock() instanceof NetherPortalBlock)) {
                break;
            }
            i = below;
        }
        double[] c = new double[3];
        s.worldOfLocalGrid(s.vx[i] + 0.5f, s.vy[i] + 0.02f, s.vz[i] + 0.5f, c);
        return new Location(s.world.world, c[0], c[1], c[2]);
    }

    private Structure find(String key) {
        for (SimWorld sw : yard.plugin.engine.worlds.values()) {
            for (Structure s : sw.bodies.values()) {
                if (s.hasInfo && key.equals(s.data.get(KEY))) {
                    return s;
                }
            }
        }
        return null;
    }

    private static boolean close(Link l, BlockPos p) {
        return Math.abs(l.x - p.getX()) <= NEAR && Math.abs(l.y - p.getY()) <= NEAR && Math.abs(l.z - p.getZ()) <= NEAR;
    }

    private static BlockPos nearestPortal(Location loc) {
        ServerLevel level = ((CraftWorld) loc.getWorld()).getHandle();
        BlockPos c = BlockPos.containing(loc.getX(), loc.getY(), loc.getZ());
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-LOOK, -LOOK, -LOOK), c.offset(LOOK, LOOK, LOOK))) {
            if (level.getBlockState(p).is(Blocks.NETHER_PORTAL)) {
                double d = p.distSqr(c);
                if (d < bd) {
                    bd = d;
                    best = p.immutable();
                }
            }
        }
        return best;
    }

    private File file() {
        return new File(yard.plugin.getDataFolder(), "portails.txt");
    }

    private void save() {
        StringBuilder sb = new StringBuilder();
        for (Link l : links) {
            sb.append(l.world).append(' ').append(l.uid).append(' ').append(l.x).append(' ').append(l.y).append(' ').append(l.z).append(' ').append(l.key).append(' ').append(l.vx).append(' ').append(l.vy).append(' ').append(l.vz).append('\n');
        }
        try {
            yard.plugin.getDataFolder().mkdirs();
            Files.writeString(file().toPath(), sb.toString(), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }

    private void load() {
        File f = file();
        if (!f.exists()) {
            return;
        }
        try {
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                String[] p = line.trim().split(" ");
                if (p.length == 9) {
                    links.add(new Link(p[0], p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]), p[5], Integer.parseInt(p[6]), Integer.parseInt(p[7]), Integer.parseInt(p[8])));
                }
            }
        } catch (Exception ignored) {
        }
    }
}
