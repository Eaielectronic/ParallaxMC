package com.parallaxmc.engine.machines;

import com.destroystokyo.paper.event.player.PlayerSetSpawnEvent;
import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightningRodBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.SignSide;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.weather.LightningStrikeEvent;
import org.bukkit.event.world.GenericGameEvent;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class YardEvents implements Listener {
    private final Yard yard;

    YardEvents(Yard yard) {
        this.yard = yard;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWake(PlayerBedLeaveEvent ev) {
        UUID id = ev.getPlayer().getUniqueId();
        if (yard.beds.slept.containsKey(id)) {
            Bukkit.getScheduler().runTask(yard.plugin, () -> yard.beds.unsleep(id));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSetSpawn(PlayerSetSpawnEvent ev) {
        if (ev.getCause() == PlayerSetSpawnEvent.Cause.PLUGIN || yard.beds.slept.containsKey(ev.getPlayer().getUniqueId())) {
            return;
        }
        yard.beds.anchors.remove(ev.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent ev) {
        Beds.Anchor a = yard.beds.anchors.get(ev.getPlayer().getUniqueId());
        if (a == null) {
            return;
        }
        Structure s = yard.owners.get(a.plot());
        if (s == null || !s.hasInfo) {
            return;
        }
        int i = s.cells().get(Structure.key(a.x(), a.y(), a.z()));
        boolean bedHere = i >= 0 && s.states[i].getBlock() instanceof AbstractBedBlock;
        boolean anchorHere = false;
        if (i >= 0 && s.states[i].getBlock() instanceof RespawnAnchorBlock) {
            BlockPos ap = yard.pos(s, i);
            BlockState as = yard.level(s).getBlockState(ap);
            int ch = as.hasProperty(RespawnAnchorBlock.CHARGE) ? as.getValue(RespawnAnchorBlock.CHARGE) : 0;
            if (ch > 0) {
                yard.level(s).setBlock(ap, as.setValue(RespawnAnchorBlock.CHARGE, ch - 1), 3);
                yard.dirty.add(s.plot);
                anchorHere = true;
            }
        }
        if (!bedHere && !anchorHere) {
            yard.beds.anchors.remove(ev.getPlayer().getUniqueId());
            return;
        }
        double[] c = new double[3];
        s.center(i, c);
        ev.setRespawnLocation(new Location(s.world.world, c[0], c[1] + 0.6, c[2], ev.getRespawnLocation().getYaw(), 0));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent ev) {
        if (!yard.isYard(ev.getBlock().getWorld())) {
            return;
        }
        Block to = ev.getToBlock();
        Structure s = yard.ownerAt(to.getWorld(), to.getX(), to.getY(), to.getZ());
        if (s == null || yard.tipped.containsKey(s.plot)) {
            ev.setCancelled(true);
            return;
        }
        int[] lc = Plots.local(s.plot, to.getX(), to.getY(), to.getZ());
        int x = lc[0], y = lc[1], z = lc[2];
        int[] b = s.bounds(0);
        boolean out = x < b[0] || x > b[3] || y < b[1] || y > b[4] || z < b[2] || z > b[5];
        if (!out) {
            boolean held = false;
            Long2IntOpenHashMap cells = s.cells();
            for (int yy = y - 1; yy >= b[1]; yy--) {
                int vi = cells.get(Structure.key(x, yy, z));
                if (vi >= 0 && !(s.states[vi].getBlock() instanceof LiquidBlock)) {
                    held = true;
                    break;
                }
            }
            out = !held;
        }
        if (out) {
            ev.setCancelled(true);
            if (s.solid || Bridge.settled(s)) {
                yard.springs.pour(s, ev.getBlock(), ev.getFace(), x, y, z);
            }
            return;
        }
        yard.dirty.add(s.plot);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGame(GenericGameEvent ev) {
        if (!yard.isYard(ev.getWorld())) {
            yard.markers.hear(ev);
            return;
        }
        Location l = ev.getLocation();
        Structure s = yard.ownerAt(ev.getWorld(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
        if (s == null || !s.hasInfo) {
            return;
        }
        yard.dirty.add(s.plot);
        if (yard.ears.active()) {
            return;
        }
        String k = ev.getEvent().getKey().getKey();
        Block b = ev.getWorld().getBlockAt(l.getBlockX(), l.getBlockY(), l.getBlockZ());
        String n = b.getType().name();
        Sound snd = null;
        float pitch = 1f;
        boolean on = k.endsWith("open") || k.endsWith("activate") && !k.endsWith("deactivate");
        switch (k) {
            case "container_open", "container_close" -> {
                int vi = Yard.cellIndex(s, l.getBlockX(), l.getBlockY(), l.getBlockZ());
                if (vi >= 0 && !n.contains("BARREL")) {
                    BlockEntity be = yard.level(s).getBlockEntity(new BlockPos(l.getBlockX(), l.getBlockY(), l.getBlockZ()));
                    boolean open = on;
                    if (be instanceof ChestBlockEntity cbe) {
                        open = ChestBlockEntity.getOpenCount(yard.level(s), be.getBlockPos()) > 0 || on;
                    }
                    yard.plugin.engine.render.lid(s, vi, open);
                }
                if (n.contains("BARREL")) {
                    snd = on ? Sound.BLOCK_BARREL_OPEN : Sound.BLOCK_BARREL_CLOSE;
                } else if (n.contains("SHULKER")) {
                    snd = on ? Sound.BLOCK_SHULKER_BOX_OPEN : Sound.BLOCK_SHULKER_BOX_CLOSE;
                } else if (n.contains("ENDER")) {
                    snd = on ? Sound.BLOCK_ENDER_CHEST_OPEN : Sound.BLOCK_ENDER_CHEST_CLOSE;
                } else {
                    snd = on ? Sound.BLOCK_CHEST_OPEN : Sound.BLOCK_CHEST_CLOSE;
                }
            }
            case "block_open", "block_close" -> {
                if (n.contains("IRON_TRAPDOOR")) {
                    snd = on ? Sound.BLOCK_IRON_TRAPDOOR_OPEN : Sound.BLOCK_IRON_TRAPDOOR_CLOSE;
                } else if (n.contains("IRON_DOOR")) {
                    snd = on ? Sound.BLOCK_IRON_DOOR_OPEN : Sound.BLOCK_IRON_DOOR_CLOSE;
                } else if (n.contains("TRAPDOOR")) {
                    snd = on ? Sound.BLOCK_WOODEN_TRAPDOOR_OPEN : Sound.BLOCK_WOODEN_TRAPDOOR_CLOSE;
                } else if (n.contains("GATE")) {
                    snd = on ? Sound.BLOCK_FENCE_GATE_OPEN : Sound.BLOCK_FENCE_GATE_CLOSE;
                } else if (n.contains("DOOR")) {
                    snd = on ? Sound.BLOCK_WOODEN_DOOR_OPEN : Sound.BLOCK_WOODEN_DOOR_CLOSE;
                }
            }
            case "block_activate", "block_deactivate" -> {
                if (n.contains("LEVER")) {
                    snd = Sound.BLOCK_LEVER_CLICK;
                    pitch = on ? 0.6f : 0.5f;
                } else if (n.contains("BUTTON")) {
                    snd = n.contains("STONE") || n.contains("BLACKSTONE") ? (on ? Sound.BLOCK_STONE_BUTTON_CLICK_ON : Sound.BLOCK_STONE_BUTTON_CLICK_OFF) : (on ? Sound.BLOCK_WOODEN_BUTTON_CLICK_ON : Sound.BLOCK_WOODEN_BUTTON_CLICK_OFF);
                } else if (n.contains("PRESSURE_PLATE")) {
                    snd = on ? Sound.BLOCK_STONE_PRESSURE_PLATE_CLICK_ON : Sound.BLOCK_STONE_PRESSURE_PLATE_CLICK_OFF;
                }
            }
            case "block_place" -> snd = b.getBlockData().getSoundGroup().getPlaceSound();
            case "prime_fuse" -> snd = Sound.ENTITY_TNT_PRIMED;
            default -> {
            }
        }
        if (snd == null) {
            return;
        }
        double[] c = new double[3];
        yard.worldOf(s, l.getX(), l.getY(), l.getZ(), c);
        s.world.world.playSound(new Location(s.world.world, c[0], c[1], c[2]), snd, SoundCategory.BLOCKS, 0.8f, pitch);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent ev) {
        Block b = ev.getBlock();
        if (yard.plugin.engine.cells.shadow(b)) {
            ev.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLightning(LightningStrikeEvent ev) {
        if (yard.markers.striking || yard.isYard(ev.getWorld()) || ev.getLightning().isEffect()) {
            return;
        }
        Location l = ev.getLightning().getLocation();
        boolean natural = ev.getCause() == LightningStrikeEvent.Cause.WEATHER;
        if (natural && l.getBlock().getRelative(BlockFace.DOWN).getType().name().contains("LIGHTNING_ROD")) {
            return;
        }
        double range = natural ? LightningRodBlock.RANGE : 2.5;
        Structure best = null;
        int bi = -1;
        double bd = range * range;
        double[] c = new double[3];
        for (Structure s : yard.owners.values()) {
            if (yard.chunks.asleep(s)) {
                continue;
            }
            if (!s.hasInfo || s.plot <= 0 || s.world.world != ev.getWorld()) {
                continue;
            }
            for (int i : yard.markers.of(s).rods()) {
                if (i >= s.n) {
                    continue;
                }
                s.center(i, c);
                double dx = c[0] - l.getX(), dz = c[2] - l.getZ(), dy = natural ? 0 : c[1] - l.getY();
                double d = dx * dx + dz * dz + dy * dy;
                if (d < bd) {
                    bd = d;
                    best = s;
                    bi = i;
                }
            }
        }
        if (best == null) {
            return;
        }
        BlockState st = best.states[bi];
        float[] up = new float[3];
        Direction f = st.hasProperty(BlockStateProperties.FACING) ? st.getValue(BlockStateProperties.FACING) : Direction.UP;
        best.worldOfLocalGrid(best.vx[bi] + 0.5f + f.getStepX() * 0.5f, best.vy[bi] + 0.5f + f.getStepY() * 0.5f, best.vz[bi] + 0.5f + f.getStepZ() * 0.5f, c);
        ev.setCancelled(true);
        yard.markers.striking = true;
        try {
            Location hit = new Location(ev.getWorld(), c[0], c[1], c[2]);
            ev.getWorld().strikeLightningEffect(hit);
            for (Entity en : ev.getWorld().getNearbyEntities(hit, 3, 3, 3)) {
                if (en instanceof LivingEntity le && !(en instanceof Player pl && pl.getGameMode() == GameMode.CREATIVE)) {
                    le.damage(5);
                    le.setFireTicks(Math.max(le.getFireTicks(), 160));
                }
            }
        } finally {
            yard.markers.striking = false;
        }
        BlockPos at = yard.pos(best, bi);
        BlockState real = yard.level(best).getBlockState(at);
        if (real.getBlock() instanceof LightningRodBlock rod) {
            rod.onLightningStrike(real, yard.level(best), at);
            yard.dirty.add(best.plot);
            yard.markers.struck++;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProjectile(ProjectileHitEvent ev) {
        Block hb = ev.getHitBlock();
        Projectile pr = ev.getEntity();
        if (yard.world() == null || hb == null || yard.isYard(hb.getWorld()) || pr.getScoreboardTags().contains(Twins.TWIN_TAG)) {
            return;
        }
        long key = BlockPos.asLong(hb.getX(), hb.getY(), hb.getZ());
        Structure s = yard.plugin.engine.cells.solid(hb.getWorld(), key);
        if (Yard.debug) {
            yard.plugin.getLogger().info(Lang.t("engine.yard.impact_sur_structure", pr.getType(), hb.getType(), hb.getX(), hb.getY(), hb.getZ(), (s == null ? "-" : s.id)));
        }
        if (s == null) {
            return;
        }
        int vi = yard.plugin.engine.solidVoxel(s, key);
        boolean alive = vi >= 0 && BlockRules.worthy(s.states[vi]);
        if (vi >= 0 && !alive && ev.getHitBlockFace() != null) {
            Block front = hb.getRelative(ev.getHitBlockFace());
            int fi = yard.plugin.engine.solidVoxel(s, BlockPos.asLong(front.getX(), front.getY(), front.getZ()));
            alive = fi >= 0 && BlockRules.worthy(s.states[fi]);
        }
        if (!alive) {
            return;
        }
        yard.ensure(s);
        if (s.plot <= 0) {
            return;
        }
        Location l = pr.getLocation();
        Vector v = pr.getVelocity();
        Quaternionf inv = new Quaternionf(s.qx, s.qy, s.qz, s.qw).conjugate();
        Vector3f lv = inv.transform(new Vector3f((float) v.getX(), (float) v.getY(), (float) v.getZ()));
        double[] lp = new double[3];
        double len = Math.max(1e-3, v.length());
        s.localGridOfWorld(l.getX() - v.getX() / len * 0.6, l.getY() - v.getY() / len * 0.6, l.getZ() - v.getZ() / len * 0.6, lp);
        Location from = new Location(yard.world(s), Plots.originX(s.plot) + lp[0], Plots.BASE_Y + lp[1], lp[2]);
        boolean burning = pr.getFireTicks() > 0;
        EntityType type = pr.getType();
        Bukkit.getScheduler().runTask(yard.plugin, () -> {
            Entity twin;
            try {
                twin = from.getWorld().spawnEntity(from, type, CreatureSpawnEvent.SpawnReason.CUSTOM, e -> e.addScoreboardTag(Twins.TWIN_TAG));
            } catch (RuntimeException ex) {
                return;
            }
            twin.setVelocity(new Vector(lv.x, lv.y, lv.z));
            if (burning) {
                twin.setFireTicks(100);
            }
            if (twin instanceof AbstractArrow ar) {
                ar.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            }
            Bukkit.getScheduler().runTaskLater(yard.plugin, twin::remove, 40L);
            yard.dirty.add(s.plot);
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onYardBlast(BlockExplodeEvent ev) {
        if (yard.isYard(ev.getBlock().getWorld())) {
            ev.setCancelled(true);
            yard.twins.mirrorBlast(ev.getBlock().getLocation().add(0.5, 0.5, 0.5), 5f);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onYardEntityBlast(EntityExplodeEvent ev) {
        if (yard.isYard(ev.getLocation().getWorld())) {
            ev.setCancelled(true);
            yard.twins.mirrorBlast(ev.getLocation(), 4f);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFall(EntityChangeBlockEvent ev) {
        if (ev.getEntity() instanceof FallingBlock && !yard.isYard(ev.getBlock().getWorld()) && !ev.getTo().isAir()) {
            Block below = ev.getBlock().getRelative(0, -1, 0);
            long bk = BlockPos.asLong(below.getX(), below.getY(), below.getZ());
            if (yard.plugin.engine.cells.phantom(below.getWorld(), bk)) {
                Structure s = yard.plugin.engine.cells.solid(below.getWorld(), bk);
                if (s != null && s.hasInfo) {
                    ev.setCancelled(true);
                    ev.getEntity().remove();
                    double[] lp = new double[3];
                    Block b = ev.getBlock();
                    s.localGridOfWorld(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5, lp);
                    Map<Long, BlockState> put = new HashMap<>();
                    put.put(Structure.key((int) Math.floor(lp[0]), (int) Math.floor(lp[1]), (int) Math.floor(lp[2])), ((CraftBlockData) ev.getBlockData()).getState());
                    yard.plugin.engine.rebuilder.rebuild(s, new BitSet(s.n), put);
                }
            }
            return;
        }
        if (!yard.isYard(ev.getBlock().getWorld()) || !(ev.getEntity() instanceof FallingBlock)) {
            return;
        }
        Block b = ev.getBlock();
        Structure s = yard.ownerAt(b.getWorld(), b.getX(), b.getY(), b.getZ());
        if (s == null || !s.hasInfo) {
            ev.setCancelled(true);
            return;
        }
        yard.dirty.add(s.plot);
        if (!ev.getTo().isAir()) {
            return;
        }
        int fi = Yard.cellIndex(s, b.getX(), b.getY(), b.getZ());
        if (yard.scanner.anchoring(s.plot) || fi >= 0 && s.anchored(fi)) {
            ev.setCancelled(true);
            return;
        }
        int[] bb = s.bounds(0);
        int span = bb[4] - bb[1] + Math.max(bb[3] - bb[0], bb[5] - bb[2]) + 2;
        boolean floor = false;
        for (int y = b.getY() - 1; y >= b.getY() - span; y--) {
            if (!yard.level(s).getBlockState(new BlockPos(b.getX(), y, b.getZ())).isAir()) {
                floor = true;
                break;
            }
        }
        if (floor && yard.tipped.get(s.plot) == null) {
            return;
        }
        ev.setCancelled(true);
        BlockState st = yard.level(s).getBlockState(new BlockPos(b.getX(), b.getY(), b.getZ()));
        yard.level(s).setBlock(new BlockPos(b.getX(), b.getY(), b.getZ()), Blocks.AIR.defaultBlockState(), 3);
        double[] c = new double[3];
        yard.worldOf(s, b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5, c);
        c[1] -= 0.5;
        World w = s.world.world;
        Location at = new Location(w, c[0], c[1], c[2]);
        if (yard.plugin.engine.shadows != null) {
            yard.plugin.engine.shadows.lift(w, BlockPos.asLong(at.getBlockX(), at.getBlockY(), at.getBlockZ()));
        }
        Bukkit.getScheduler().runTask(yard.plugin, () -> {
            FallingBlock fb = w.spawnFallingBlock(at, CraftBlockData.createData(st));
            fb.setVelocity(new Vector(s.lx * 0.05, s.ly * 0.05, s.lz * 0.05));
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSpawn(EntitySpawnEvent ev) {
        Entity en = ev.getEntity();
        if (!yard.isYard(en.getWorld())) {
            return;
        }
        if (Yard.debug) {
            yard.plugin.getLogger().info(Lang.t("engine.yard.naissance", en.getType(), ev.isCancelled()));
        }
        if (en.getScoreboardTags().contains(Doubles.DOUBLE_TAG) || en.getScoreboardTags().contains(Twins.TWIN_TAG)) {
            return;
        }
        if (en instanceof FallingBlock) {
            return;
        }
        Bukkit.getScheduler().runTask(yard.plugin, () -> yard.twins.export(en));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPing(PaperServerListPingEvent ev) {
        if (yard.ears.count() > 0) {
            ev.setNumPlayers(Bukkit.getOnlinePlayers().size());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSign(SignChangeEvent ev) {
        Block b = ev.getBlock();
        long k = BlockPos.asLong(b.getX(), b.getY(), b.getZ());
        Signs.SignEdit e = yard.signs.signEdits.get(k);
        if (e == null) {
            return;
        }
        if (!ev.isCancelled()) {
            org.bukkit.block.BlockState ps = yard.levelOf(e.plot()).getWorld().getBlockAt(e.plotPos().getX(), e.plotPos().getY(), e.plotPos().getZ()).getState();
            if (ps instanceof Sign sign) {
                SignSide side = sign.getSide(ev.getSide());
                for (int i = 0; i < 4; i++) {
                    Component c = ev.line(i);
                    side.line(i, c == null ? Component.empty() : c);
                }
                sign.update(true, false);
            }
        }
        World w = b.getWorld();
        Bukkit.getScheduler().runTask(yard.plugin, () -> {
            yard.signs.closeSign(w, k);
            Structure s = yard.owners.get(e.plot());
            if (s == null || !s.solid) {
                return;
            }
            var pk = yard.dataPacket(s, e.voxel(), BlockPos.of(k), e.state());
            if (pk == null) {
                return;
            }
            for (Player p : w.getPlayers()) {
                if (p.getLocation().distanceSquared(new Location(w, b.getX(), b.getY(), b.getZ())) < 96 * 96) {
                    ((CraftPlayer) p).getHandle().connection.send(pk);
                }
            }
        });
    }
}
