package com.parallaxmc.engine.ui;

import com.parallaxmc.engine.diag.DiagLog;
import com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent;
import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Perms;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.Target;
import com.parallaxmc.engine.machines.Yard;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.physics.Aero;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.Joints;
import com.parallaxmc.engine.physics.Pick;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.ui.Commands;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

public final class Interact implements Listener {
    private final Host plugin;
    private final Map<UUID, Long> lastLeft = new HashMap<>();
    private final Map<UUID, Long> lastRight = new HashMap<>();
    private final Map<UUID, Long> hinted = new HashMap<>();
    private final Map<UUID, Long> rightAny = new HashMap<>();

    public Interact(Host plugin) {
        this.plugin = plugin;
    }

    private Engine e() {
        return plugin.engine;
    }

    private static double reach(Player p) {
        AttributeInstance a = p.getAttribute(Attribute.BLOCK_INTERACTION_RANGE);
        return a != null ? a.getValue() : p.getGameMode() == GameMode.CREATIVE ? 5.0 : 4.5;
    }

    public Pick.Hit aim(Player p) {
        SimWorld sw = e().worlds.get(p.getWorld());
        if (sw == null) {
            return null;
        }
        Location eye = p.getEyeLocation();
        Vector d = eye.getDirection().normalize();
        double r = reach(p) + 0.5;
        Pick.Hit h = Pick.structures(sw, eye.getX(), eye.getY(), eye.getZ(), d.getX(), d.getY(), d.getZ(), r, Sight.through(p.getInventory().getItemInMainHand()));
        if (h == null) {
            return null;
        }
        RayTraceResult rt = p.getWorld().rayTraceBlocks(eye, d, h.dist, FluidCollisionMode.NEVER, true);
        if (rt != null && rt.getHitBlock() != null && !hull(rt.getHitBlock()) && e().cells.solid(p.getWorld(), BlockPos.asLong(rt.getHitBlock().getX(), rt.getHitBlock().getY(), rt.getHitBlock().getZ())) == null
            && rt.getHitPosition().distance(eye.toVector()) < h.dist - 0.01) {
            return null;
        }
        return h;
    }

    private static boolean special(ItemStack it) {
        return Tools.kind(it) != null;
    }

    private boolean cooldown(Map<UUID, Long> map, Player p, long ms) {
        long now = System.currentTimeMillis();
        Long prev = map.get(p.getUniqueId());
        if (prev != null && now - prev < ms) {
            return true;
        }
        map.put(p.getUniqueId(), now);
        return false;
    }

    public boolean left(Player p) {
        Long r = rightAny.get(p.getUniqueId());
        if (r != null && System.currentTimeMillis() - r < 250) {
            return false;
        }
        if (special(p.getInventory().getItemInMainHand()) || p.getGameMode() == GameMode.SPECTATOR || e().vertex.sitting(p)) {
            return false;
        }
        Pick.Hit h = aim(p);
        if (h == null) {
            return false;
        }
        if (!p.isSneaking() && Mining.survival(p)) {
            if (Perms.build(p)) {
                plugin.mining.hit(p, h.s, h.voxel, false, h.world);
            }
            return true;
        }
        if (cooldown(lastLeft, p, p.getGameMode() == GameMode.CREATIVE ? 150 : 220)) {
            return true;
        }
        if (p.isSneaking()) {
            Structure s = h.s;
            if (s.kind == Structure.DYNAMIC) {
                Vector d = p.getLocation().getDirection().normalize();
                float m = Math.min(s.mass, 20000f) * e().punch;
                s.world.cmd().body(Cmd.BODY_IMPULSE, s.id).f32((float) (d.getX() * m)).f32((float) (d.getY() * m)).f32((float) (d.getZ() * m)).f64(h.world[0]).f64(h.world[1]).f64(h.world[2]);
            }
            return true;
        }
        if (p.getGameMode() != GameMode.CREATIVE || !Perms.build(p)) {
            return true;
        }
        e().breakVoxel(p, h.s, h.voxel);
        Long hint = hinted.get(p.getUniqueId());
        if (hint == null) {
            hinted.put(p.getUniqueId(), System.currentTimeMillis());
            p.sendMessage(Lang.t("engine.interact.clic_gauche_casser_bloc_structure"));
        }
        return true;
    }

    public boolean right(Player p, ItemStack item) {
        if (special(item) || p.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        Yard yard = e().yard;
        if (Yard.debug) {
            Pick.Hit dh = aim(p);
            plugin.getLogger().info(Lang.t("engine.interact.right_item_hit", p.getName(), (item == null ? null : item.getType()), (dh == null ? null : Lang.t("engine.interact.voxel", dh.s.id, dh.voxel, dh.s.states[dh.voxel]))));
        }
        if (yard != null && !yard.busy() && !(p.isSneaking() && item != null && item.getType().isBlock() && !item.getType().isAir())) {
            Pick.Hit hy = assist(aim(p), p);
            if (DiagLog.on()) {
                DiagLog.line("CLIC droit p=%s objet=%s vise=%s", p.getName(), item == null ? "-" : item.getType(), hy == null ? "-" : hy.s.id + ":" + hy.voxel + " n=" + hy.normal[0] + "," + hy.normal[1] + "," + hy.normal[2]);
            }
            if (hy != null && !sitsInstead(p, hy) && yard.placement.interactive(hy.s, hy.voxel, item)) {
                if (cooldown(lastRight, p, 180)) {
                    if (DiagLog.on()) {
                        DiagLog.line("CLIC ignore p=%s delai", p.getName());
                    }
                    return true;
                }
                float[] hn = {(float) hy.normal[0], (float) hy.normal[1], (float) hy.normal[2]};
                if (yard.placement.use(p, hy.s, hy.voxel, hy.world, hn) || builds(p) && yard.placement.ground(p, hy.s, hy.world, hn, true)) {
                    p.swingMainHand();
                    return true;
                }
            }
        }
        Pick.Hit h = aim(p);
        if (h != null && sitsInstead(p, h) && !e().vertex.sitting(p)) {
            sit(p, h.s);
            return true;
        }
        if (h == null || item == null || !item.getType().isBlock() || item.getType().isAir()) {
            return false;
        }
        if (cooldown(lastRight, p, 180)) {
            return true;
        }
        if (!Perms.build(p) || p.getGameMode() == GameMode.ADVENTURE) {
            return true;
        }
        Structure s = h.s;
        int gx = s.vx[h.voxel] + Math.round(h.normal[0]);
        int gy = s.vy[h.voxel] + Math.round(h.normal[1]);
        int gz = s.vz[h.voxel] + Math.round(h.normal[2]);
        BlockState st = orient(((CraftBlockData) item.getType().createBlockData()).getState(), s, p);
        if (e().placeVoxel(p, s, gx, gy, gz, st)) {
            if (p.getGameMode() != GameMode.CREATIVE) {
                item.setAmount(item.getAmount() - 1);
            }
            p.swingMainHand();
        }
        return true;
    }

    private void handle(Player p, Target ht) {
        Structure s = ht.s();
        if (!s.world.bodies.containsKey(s.id) || e().yard == null || cooldown(lastRight, p, 180)) {
            return;
        }
        if (seatClick(p, s, ht.voxel())) {
            if (!e().vertex.sitting(p)) {
                sit(p, s);
            }
            return;
        }
        Pick.Hit h = aim(p);
        if (h != null && h.s == s && h.voxel == ht.voxel()) {
            if (e().yard.placement.use(p, s, h.voxel, h.world, h.normal)) {
                p.swingMainHand();
            }
            return;
        }
        double[] lp = new double[3];
        Location eye = p.getEyeLocation();
        s.localGridOfWorld(eye.getX(), eye.getY(), eye.getZ(), lp);
        double dx = lp[0] - (s.vx[ht.voxel()] + 0.5), dy = lp[1] - (s.vy[ht.voxel()] + 0.5), dz = lp[2] - (s.vz[ht.voxel()] + 0.5);
        float[] n = Math.abs(dx) >= Math.abs(dy) && Math.abs(dx) >= Math.abs(dz) ? new float[] {(float) Math.signum(dx), 0, 0} : Math.abs(dy) >= Math.abs(dz) ? new float[] {0, (float) Math.signum(dy), 0} : new float[] {0, 0, (float) Math.signum(dz)};
        if (e().yard.placement.use(p, s, ht.voxel(), ht.at(), n)) {
            p.swingMainHand();
        }
    }

    private static boolean builds(Player p) {
        return Perms.build(p) && p.getGameMode() != GameMode.ADVENTURE;
    }

    private static Pick.Hit assist(Pick.Hit h, Player p) {
        if (h == null || p.isSneaking() || BlockShapes.ghost(h.s.states[h.voxel])) {
            return h;
        }
        Structure s = h.s;
        int axis = Math.abs(h.normal[0]) > 0.5f ? 0 : Math.abs(h.normal[1]) > 0.5f ? 1 : 2;
        int[] v = {s.vx[h.voxel], s.vy[h.voxel], s.vz[h.voxel]};
        int[] n = {Math.round(h.normal[0]), Math.round(h.normal[1]), Math.round(h.normal[2])};
        for (int a = 0; a < 3; a++) {
            if (a != axis && Math.abs(h.local[a] - (v[a] + 0.5f)) > 0.42f) {
                return h;
            }
        }
        int j = s.cells().get(Structure.key(v[0] + n[0], v[1] + n[1], v[2] + n[2]));
        if (j < 0 || !(s.states[j].getBlock() instanceof LeverBlock || s.states[j].getBlock() instanceof ButtonBlock)) {
            return h;
        }
        Pick.Hit g = new Pick.Hit();
        g.s = s;
        g.voxel = j;
        g.local = h.local;
        g.normal = h.normal;
        g.dist = h.dist;
        g.world = h.world;
        return g;
    }

    public static boolean sitsInstead(Player p, Pick.Hit h) {
        return seatClick(p, h.s, h.voxel);
    }

    private static boolean seatClick(Player p, Structure s, int voxel) {
        return !p.isSneaking() && p.getInventory().getItemInMainHand().getType().isAir() && s.kind == Structure.DYNAMIC && BlockShapes.isSeat(s.states[voxel]);
    }

    private static BlockState orient(BlockState st, Structure s, Player p) {
        Vector look = p.getLocation().getDirection();
        Vector3f l = s.quat().conjugate().transform(new Vector3f((float) look.getX(), (float) look.getY(), (float) look.getZ()));
        if (st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            Direction d = Direction.getApproximateNearest(l.x, 0, l.z);
            if (d.getAxis().isVertical()) {
                d = Direction.NORTH;
            }
            st = st.setValue(BlockStateProperties.HORIZONTAL_FACING, st.getBlock() instanceof StairBlock ? d : d.getOpposite());
        } else if (st.hasProperty(BlockStateProperties.FACING)) {
            st = st.setValue(BlockStateProperties.FACING, Direction.getApproximateNearest(l.x, l.y, l.z).getOpposite());
        } else if (st.hasProperty(BlockStateProperties.AXIS)) {
            st = st.setValue(BlockStateProperties.AXIS, Direction.getApproximateNearest(l.x, l.y, l.z).getAxis());
        }
        return st;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(PlayerAnimationEvent ev) {
        if (ev.getAnimationType() != PlayerAnimationType.ARM_SWING) {
            return;
        }
        left(ev.getPlayer());
    }

    private boolean hull(Block b) {
        return b != null && e().cells.phantom(b);
    }

    private boolean shade(Block b) {
        if (b == null) {
            return false;
        }
        long k = BlockPos.asLong(b.getX(), b.getY(), b.getZ());
        return e().cells.shadow(b.getWorld(), k) || e().cells.proxy(b.getWorld(), k);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHullBreak(BlockBreakEvent ev) {
        if (shade(ev.getBlock())) {
            ev.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHullBlast(EntityExplodeEvent ev) {
        ev.blockList().removeIf(this::shade);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHullBlockBlast(BlockExplodeEvent ev) {
        ev.blockList().removeIf(this::shade);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent ev) {
        if (hull(ev.getBlockClicked()) || hull(ev.getBlock())) {
            ev.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent ev) {
        if (hull(ev.getBlockClicked()) || hull(ev.getBlock())) {
            ev.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDig(PlayerInteractEvent ev) {
        if (ev.getHand() != EquipmentSlot.HAND && ev.getHand() != null) {
            return;
        }
        if (e().yard != null && (e().yard.busy() || (ev.getClickedBlock() != null && e().yard.isYard(ev.getClickedBlock().getWorld())))) {
            return;
        }
        Player p = ev.getPlayer();
        if (ev.getAction() == Action.LEFT_CLICK_BLOCK && ev.getClickedBlock() != null) {
            Block b = ev.getClickedBlock();
            Structure solid = e().cells.solid(b);
            if (solid != null) {
                ev.setCancelled(true);
                int vi = e().solidVoxel(solid, BlockPos.asLong(b.getX(), b.getY(), b.getZ()));
                if (vi >= 0 && p.getGameMode() != GameMode.SPECTATOR && !special(p.getInventory().getItemInMainHand()) && !p.isSneaking()) {
                    if (Mining.survival(p)) {
                        if (Perms.build(p)) {
                            plugin.mining.hit(p, solid, vi, true);
                        }
                    } else if (p.getGameMode() == GameMode.CREATIVE && Perms.build(p) && !cooldown(lastLeft, p, 150)) {
                        e().breakVoxel(p, solid, vi);
                    }
                } else {
                    left(p);
                }
                resend(p, b, solid);
            }
            return;
        }
        if (ev.getAction() == Action.RIGHT_CLICK_AIR || ev.getAction() == Action.RIGHT_CLICK_BLOCK) {
            rightAny.put(p.getUniqueId(), System.currentTimeMillis());
            if (ev.getHand() != EquipmentSlot.HAND) {
                return;
            }
            Block b = ev.getClickedBlock();
            Structure solid = b == null ? null : e().cells.solid(b);
            if (Yard.debug) {
                plugin.getLogger().info(Lang.t("engine.interact.clic_droit_bloc_structure_face", ev.getAction(), (b == null ? "-" : b.getType() + " " + b.getX() + " " + b.getY() + " " + b.getZ()), (solid == null ? "-" : solid.id), ev.getBlockFace()));
            }
            if (solid != null && e().yard != null && ev.getBlockFace() != null) {
                int vi = e().solidVoxel(solid, BlockPos.asLong(b.getX(), b.getY(), b.getZ()));
                if (Yard.debug) {
                    plugin.getLogger().info(Lang.t("engine.interact.voxel_interactif", vi, (vi >= 0 ? solid.states[vi] : "-"), (vi >= 0 && e().yard.placement.interactive(solid, vi, ev.getItem()))));
                }
                ItemStack held = ev.getItem();
                boolean placing = p.isSneaking() && held != null && held.getType().isBlock() && !held.getType().isAir();
                if (vi >= 0 && !placing && !special(held) && e().yard.placement.interactive(solid, vi, held) && !seatClick(p, solid, vi)) {
                    ev.setCancelled(true);
                    if (DiagLog.on()) {
                        DiagLog.line("CLIC bloc p=%s s=%d v=%d face=%s", p.getName(), solid.id, vi, ev.getBlockFace());
                    }
                    if (!cooldown(lastRight, p, 180)) {
                        Vector3f n = solid.quat().conjugate().transform(new Vector3f(ev.getBlockFace().getModX(), ev.getBlockFace().getModY(), ev.getBlockFace().getModZ()));
                        Location ip = ev.getInteractionPoint();
                        double[] hw = ip != null ? new double[] {ip.getX(), ip.getY(), ip.getZ()} : new double[] {b.getX() + 0.5 + ev.getBlockFace().getModX() * 0.5, b.getY() + 0.5 + ev.getBlockFace().getModY() * 0.5, b.getZ() + 0.5 + ev.getBlockFace().getModZ() * 0.5};
                        float[] sn = {Math.round(n.x), Math.round(n.y), Math.round(n.z)};
                        if (e().yard.placement.use(p, solid, vi, hw, sn) || builds(p) && e().yard.placement.ground(p, solid, hw, sn, true)) {
                            p.swingMainHand();
                        }
                    }
                    resend(p, b, solid);
                    return;
                }
            }
            if (right(p, ev.getItem()) || solid != null) {
                ev.setCancelled(true);
                if (solid != null) {
                    resend(p, b, solid);
                }
            }
        }
    }

    private void resend(Player p, Block b, Structure s) {
        Bukkit.getScheduler().runTask(plugin, Lang.bind(p, () -> {
            SimWorld home = e().worlds.get(b.getWorld());
            if (home == null) {
                return;
            }
            Frame out = new Frame();
            BlockPos c = new BlockPos(b.getX(), b.getY(), b.getZ());
            for (BlockPos bp : new BlockPos[] {c, c.above(), c.below(), c.north(), c.south(), c.east(), c.west()}) {
                long k = bp.asLong();
                BlockState fake = null;
                for (Structure t : home.bodies.values()) {
                    if (!t.solid) {
                        continue;
                    }
                    for (int i = 0; i < t.solidPos.length && i < t.solidStates.length; i++) {
                        if (t.solidPos[i] == k) {
                            fake = t.solidStates[i];
                            break;
                        }
                    }
                    if (fake != null) {
                        break;
                    }
                }
                if (fake != null) {
                    out.add(Net.block(bp, fake));
                } else if (bp.equals(c) || e().cells.phantom(b.getWorld(), k)) {
                    out.add(Net.block(bp, Net.real(home.level, bp)));
                }
            }
            Net.send(Net.handle(p), out);
        }));
    }

    @EventHandler
    public void onUnknown(PlayerUseUnknownEntityEvent ev) {
        Player p = ev.getPlayer();
        if (Tools.is(p.getInventory().getItemInMainHand(), Tools.STAFF)) {
            return;
        }
        Target ht = e().render.handleTarget(p, ev.getEntityId());
        if (ht != null) {
            if (ev.isAttack()) {
                Bukkit.getScheduler().runTask(plugin, Lang.bind(p, () -> {
                    if (!left(p) && ht.s().world.bodies.containsKey(ht.s().id) && !p.isSneaking() && Perms.build(p)) {
                        if (Mining.survival(p)) {
                            plugin.mining.hit(p, ht.s(), ht.voxel(), false, ht.at());
                        } else if (p.getGameMode() == GameMode.CREATIVE && !cooldown(lastLeft, p, 200)) {
                            e().breakVoxel(p, ht.s(), ht.voxel());
                        }
                    }
                }));
                return;
            }
            rightAny.put(p.getUniqueId(), System.currentTimeMillis());
            if (ev.getHand() != EquipmentSlot.HAND) {
                return;
            }
            Bukkit.getScheduler().runTask(plugin, Lang.bind(p, () -> handle(p, ht)));
            return;
        }
        if (ev.isAttack()) {
            Bukkit.getScheduler().runTask(plugin, Lang.bind(p, () -> left(p)));
            return;
        }
        rightAny.put(p.getUniqueId(), System.currentTimeMillis());
        if (ev.getHand() != EquipmentSlot.HAND) {
            return;
        }
        ItemStack held = p.getInventory().getItemInMainHand();
        if (Joints.isTool(held)) {
            Bukkit.getScheduler().runTask(plugin, Lang.bind(p, () -> e().joints.click(p)));
            return;
        }
        Bukkit.getScheduler().runTask(plugin, Lang.bind(p, () -> {
            ItemStack inHand = p.getInventory().getItemInMainHand();
            if (right(p, inHand) || p.isSneaking() && inHand.getType().isBlock() && !inHand.getType().isAir()) {
                return;
            }
            Pick.Hit h = aim(p);
            Structure s = h != null ? h.s : (e().vertex.isCollider(p, ev.getEntityId()) ? plugin.commands.nearest(p, 6) : null);
            if (s == null || s.kind != Structure.DYNAMIC) {
                return;
            }
            if (h != null && s.aero != null && s.aero.hasHotAir() && Aero.burnerOutput(s.states[h.voxel]) >= 0 && p.getInventory().getItemInMainHand().getType().isAir()) {
                float lv = s.aero.burner >= 0.99f ? 0f : Math.min(1f, (float) Math.floor(s.aero.burner * 4 + 1.01f) / 4f);
                s.aero.burner = lv;
                p.sendActionBar(Component.text(Lang.f("engine.interact.bruleur_air_chaud", Math.round(lv * 100), Math.round(s.aero.amount()), s.aero.capacity()), NamedTextColor.GOLD));
                return;
            }
            if (e().vertex.sitting(p) || !p.getInventory().getItemInMainHand().getType().isAir()) {
                return;
            }
            if (h != null && seatClick(p, s, h.voxel) || s.seatCount() == 0 && (s.vehicle != null || e().joints.hasDrive(s))) {
                sit(p, s);
                return;
            }
            if (!e().vertex.seated(p) && !e().vertex.embark(p, s)) {
                p.sendActionBar(Component.text(Lang.t("engine.interact.tiens_toi_sur_pont_pour"), NamedTextColor.GRAY));
            }
        }));
    }

    private void sit(Player p, Structure s) {
        boolean pilot = (s.vehicle != null || e().joints.hasDrive(s)) && !e().vertex.hasPilot(s);
        if (e().vertex.sit(p, s, pilot)) {
            p.sendMessage(ChatColor.GREEN + (pilot ? Lang.t("engine.interact.pilotes", s.id, Commands.controls(s)) : Lang.t("engine.interact.assis_shift_pour_lever")));
        }
    }
}
