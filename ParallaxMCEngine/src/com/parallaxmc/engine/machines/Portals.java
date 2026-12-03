package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.BoundingBox;

final class Portals {
    private final Yard yard;
    private final Map<UUID, Integer> inside = new HashMap<>();
    private final Map<UUID, Integer> seen = new HashMap<>();
    public int sent;

    Portals(Yard yard) {
        this.yard = yard;
    }

    static boolean portal(BlockState st) {
        return st.getBlock() instanceof Portal;
    }

    private static boolean carried(Entity en) {
        if (en instanceof Player p) {
            return p.getGameMode() != GameMode.SPECTATOR;
        }
        if (en instanceof Item) {
            return true;
        }
        return en instanceof LivingEntity && !(en instanceof ArmorStand) && !(en instanceof Shulker) && !en.isInsideVehicle();
    }

    void tick(int t) {
        for (Structure s : yard.owners.values()) {
            if (yard.chunks.asleep(s)) {
                continue;
            }
            if (!s.hasInfo || s.plot <= 0) {
                continue;
            }
            int[] idx = yard.markers.of(s).portals();
            if (idx.length == 0) {
                continue;
            }
            World w = s.world.world;
            double r = s.radius + 2;
            for (Entity en : w.getNearbyEntities(new Location(w, s.px, s.py, s.pz), r, r, r)) {
                if (!carried(en)) {
                    continue;
                }
                int hit = touching(s, idx, en.getBoundingBox());
                if (hit < 0) {
                    continue;
                }
                enter(s, hit, en, t);
            }
        }
        inside.values().removeIf(v -> t - v > 2);
        seen.values().removeIf(v -> t - v > 200);
    }

    private int touching(Structure s, int[] idx, BoundingBox bx) {
        double[] lb = s.localBox(bx.getMinX(), bx.getMinY(), bx.getMinZ(), bx.getMaxX(), bx.getMaxY(), bx.getMaxZ());
        double nx = lb[0], ny = lb[1], nz = lb[2], mx = lb[3], my = lb[4], mz = lb[5];
        double shrink = 0.15;
        nx += shrink;
        nz += shrink;
        mx -= shrink;
        mz -= shrink;
        for (int i : idx) {
            if (i >= s.n) {
                continue;
            }
            BlockState st = s.states[i];
            double top = st.getBlock() instanceof EndPortalBlock ? 0.75 : 1;
            if (mx > s.vx[i] && nx < s.vx[i] + 1 && my > s.vy[i] && ny < s.vy[i] + top && mz > s.vz[i] && nz < s.vz[i] + 1) {
                return i;
            }
        }
        return -1;
    }

    private void enter(Structure s, int i, Entity en, int t) {
        BlockState st = s.states[i];
        net.minecraft.world.entity.Entity nms = ((CraftEntity) en).getHandle();
        double[] c = new double[3];
        s.center(i, c);
        BlockPos at = BlockPos.containing(c[0], c[1], c[2]);
        boolean fresh = !inside.containsKey(en.getUniqueId());
        inside.put(en.getUniqueId(), t);
        if (Yard.debug && fresh) {
            yard.plugin.getLogger().info(Lang.t("engine.yard.portail_contact", en.getName(), s.id, i, st, nms.canUsePortal(false), at));
        }
        if (st.getBlock() instanceof EndGatewayBlock) {
            gateway(s, i, en, nms, t);
            return;
        }
        if (!nms.canUsePortal(false)) {
            return;
        }
        if (fresh && en instanceof Player p && st.getBlock() instanceof NetherPortalBlock && !seen.containsKey(en.getUniqueId())) {
            p.playSound(p.getLocation(), Sound.BLOCK_PORTAL_TRIGGER, 0.25f, 0.8f + ThreadLocalRandom.current().nextFloat() * 0.4f);
        }
        seen.put(en.getUniqueId(), t);
        if (st.getBlock() instanceof NetherPortalBlock) {
            yard.links.entering(en, s, i);
        }
        nms.setAsInsidePortal((Portal) st.getBlock(), at);
        sent++;
    }

    private void gateway(Structure s, int i, Entity en, net.minecraft.world.entity.Entity nms, int t) {
        if (nms.isOnPortalCooldown() || !nms.canUsePortal(true)) {
            return;
        }
        ServerLevel lv = yard.level(s);
        BlockEntity be = lv.getBlockEntity(yard.pos(s, i));
        if (!(be instanceof TheEndGatewayBlockEntity g) || g.exitPortal == null) {
            return;
        }
        BlockPos exit = g.exitPortal;
        World w = s.world.world;
        Location to;
        if (g.exactTeleport) {
            to = new Location(w, exit.getX() + 0.5, exit.getY(), exit.getZ() + 0.5, en.getLocation().getYaw(), en.getLocation().getPitch());
        } else {
            BlockPos safe = exit;
            ServerLevel real = s.world.level;
            for (int k = 0; k < 16; k++) {
                BlockPos up = exit.above(k + 1);
                if (real.getBlockState(up).isAir() && real.getBlockState(up.above()).isAir()) {
                    safe = up;
                    break;
                }
            }
            to = new Location(w, safe.getX() + 0.5, safe.getY(), safe.getZ() + 0.5, en.getLocation().getYaw(), en.getLocation().getPitch());
        }
        nms.setPortalCooldown();
        double[] c = new double[3];
        s.center(i, c);
        w.playSound(new Location(w, c[0], c[1], c[2]), Sound.BLOCK_END_GATEWAY_SPAWN, 0.4f, 1.6f);
        en.teleportAsync(to, PlayerTeleportEvent.TeleportCause.END_GATEWAY);
        sent++;
    }
}
