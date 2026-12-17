package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.diag.DiagLog;
import com.parallaxmc.engine.nms.compat.BlockCompat;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Orient;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.TurnedPlace;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.TripWireHookBlock;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.portal.PortalShape;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.CompassMeta;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Placement {
    final Yard yard;

    Placement(Yard yard) {
        this.yard = yard;
    }

    boolean portalIn(Structure s, int o, int idx, float[] normal) {
        if (s.plot <= 0) {
            return false;
        }
        Direction face = Orient.apply(Orient.inv(o), Direction.getApproximateNearest(normal[0], normal[1], normal[2]));
        BlockPos at = Plots.cell(s.plot, o, s.vx[idx], s.vy[idx], s.vz[idx]).relative(face);
        ServerLevel lv = yard.level(s);
        if (!lv.getBlockState(at).isAir()) {
            return false;
        }
        for (Direction.Axis a : new Direction.Axis[] {Direction.Axis.X, Direction.Axis.Z}) {
            if (PortalShape.findEmptyPortalShape(lv, at, a).isPresent()) {
                return true;
            }
        }
        return false;
    }

    static boolean igniting(Player p, BlockState clicked) {
        Material m = p.getInventory().getItemInMainHand().getType();
        if (m != Material.FLINT_AND_STEEL && m != Material.FIRE_CHARGE) {
            return false;
        }
        return p.isSneaking() || !(BlockRules.usable(clicked) || clicked.hasProperty(BlockStateProperties.LIT));
    }

    void spill(Structure s, int x, int y, int z, BlockState st) {
        double[] c = new double[3];
        s.worldOfLocalGrid(x + 0.5f, y + 0.5f, z + 0.5f, c);
        World w = s.world.world;
        boolean lava = st.getFluidState().getType().isSame(Fluids.LAVA);
        w.spawnParticle(lava ? Particle.DRIPPING_LAVA : Particle.FALLING_WATER, c[0], c[1], c[2], 12, 0.3, 0.3, 0.3, 0);
        w.playSound(new Location(w, c[0], c[1], c[2]), lava ? Sound.BLOCK_LAVA_POP : Sound.ENTITY_GENERIC_SPLASH, 0.6f, 1.2f);
        Block bl = w.getBlockAt((int) Math.floor(c[0]), (int) Math.floor(c[1]), (int) Math.floor(c[2]));
        if (!lava && s.world.level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, new Vec3(c[0], c[1], c[2]))) {
            fizz(w, c[0], c[1], c[2]);
            return;
        }
        if (bl.getType().isAir()) {
            bl.setType(lava ? Material.LAVA : Material.WATER, false);
            if (bl.getBlockData() instanceof Levelled lv) {
                lv.setLevel(8);
                bl.setBlockData(lv, true);
            }
        }
    }

    public boolean destroy(Player p, Structure s, int idx) {
        ServerLevel level = yard.level(s);
        if (yard.mainWorld == null || yard.busy || s.plot <= 0 || idx < 0 || idx >= s.n) {
            return false;
        }
        BlockPos at = yard.pos(s, idx);
        if (level.getBlockState(at).isAir()) {
            return false;
        }
        ServerPlayer sp = ((CraftPlayer) p).getHandle();
        ServerLevel home = (ServerLevel) sp.level();
        yard.busy = true;
        boolean ok;
        double[] lp0 = new double[3];
        s.localGridOfWorld(p.getLocation().getX(), p.getLocation().getY(), p.getLocation().getZ(), lp0);
        yard.ears.begin(sp, s, Plots.originX(s.plot) + lp0[0], Plots.BASE_Y + lp0[1], lp0[2]);
        try {
            sp.setLevel(level);
            sp.gameMode.setLevel(level);
            ok = sp.gameMode.destroyBlock(at);
        } finally {
            yard.ears.end();
            sp.setLevel(home);
            sp.gameMode.setLevel(home);
            yard.busy = false;
        }
        if (ok) {
            yard.dirty.add(s.plot);
        }
        return ok;
    }

    static void fizz(World w, double x, double y, double z) {
        w.playSound(new Location(w, x, y, z), Sound.BLOCK_FIRE_EXTINGUISH, 0.5f, 2.6f + (ThreadLocalRandom.current().nextFloat() - ThreadLocalRandom.current().nextFloat()) * 0.8f);
        w.spawnParticle(Particle.LARGE_SMOKE, x, y, z, 8, 0.3, 0.3, 0.3, 0);
    }

    boolean buckets(Player p, Structure s, BlockPos at, Direction face, Material type, ItemStack held) {
        ServerLevel level = yard.level(s);
        if (type == Material.WATER_BUCKET || type == Material.LAVA_BUCKET) {
            BlockPos to = at.relative(face);
            if (level.getBlockState(to).isAir() || level.getBlockState(to).canBeReplaced()) {
                if (type == Material.WATER_BUCKET && level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, to)) {
                    double[] lp = Plots.localPoint(s.plot, to.getX() + 0.5, to.getY() + 0.5, to.getZ() + 0.5);
                    double[] c = new double[3];
                    s.worldOfLocalGrid((float) lp[0], (float) lp[1], (float) lp[2], c);
                    fizz(s.world.world, c[0], c[1], c[2]);
                    if (p.getGameMode() != GameMode.CREATIVE) {
                        p.getInventory().setItemInMainHand(new ItemStack(Material.BUCKET));
                    }
                    return true;
                }
                level.setBlock(to, (type == Material.WATER_BUCKET ? Blocks.WATER : Blocks.LAVA).defaultBlockState(), 3);
                if (p.getGameMode() != GameMode.CREATIVE) {
                    p.getInventory().setItemInMainHand(new ItemStack(Material.BUCKET));
                }
                p.playSound(p.getLocation(), type == Material.WATER_BUCKET ? Sound.ITEM_BUCKET_EMPTY : Sound.ITEM_BUCKET_EMPTY_LAVA, 1f, 1f);
                yard.dirty.add(s.plot);
                return true;
            }
        }
        if (type == Material.BUCKET) {
            BlockState st = level.getBlockState(at);
            if (st.getBlock() instanceof LiquidBlock && st.getFluidState().isSource()) {
                boolean lava = st.getFluidState().getType().isSame(Fluids.LAVA);
                level.setBlock(at, Blocks.AIR.defaultBlockState(), 3);
                ItemStack full = new ItemStack(lava ? Material.LAVA_BUCKET : Material.WATER_BUCKET);
                if (p.getGameMode() == GameMode.CREATIVE) {
                    p.getInventory().addItem(full);
                } else if (held.getAmount() <= 1) {
                    p.getInventory().setItemInMainHand(full);
                } else {
                    held.setAmount(held.getAmount() - 1);
                    p.getInventory().addItem(full);
                }
                p.playSound(p.getLocation(), lava ? Sound.ITEM_BUCKET_FILL_LAVA : Sound.ITEM_BUCKET_FILL, 1f, 1f);
                yard.dirty.add(s.plot);
                return true;
            }
        }
        return false;
    }

    public boolean interactive(Structure s, int idx, ItemStack item) {
        if (yard.mainWorld == null) {
            return false;
        }
        if (s.plot > 0) {
            return true;
        }
        return BlockRules.worthy(s.states[idx]) || (item != null && (BlockRules.worthy(item.getType()) || BlockRules.shaped(item.getType())));
    }

    final Map<net.minecraft.world.level.block.Block, Boolean> clings = new HashMap<>();

    boolean clinging(Structure s, Player p) {
        if (!(CraftItemStack.asNMSCopy(p.getInventory().getItemInMainHand()).getItem() instanceof BlockItem bi)) {
            return false;
        }
        net.minecraft.world.level.block.Block b = bi.getBlock();
        return clings.computeIfAbsent(b, k -> {
            BlockPos high = new BlockPos(Plots.originX(s.plot), yard.level(s).getMaxY() - 2, 0);
            try {
                return !k.defaultBlockState().canSurvive(yard.level(s), high);
            } catch (RuntimeException ex) {
                return false;
            }
        });
    }

    static int cling(Structure s, int oc, float[] normal, boolean stick) {
        Direction local = Direction.getApproximateNearest(normal[0], normal[1], normal[2]);
        Vector3f world = s.quat().transform(new Vector3f(local.getStepX(), local.getStepY(), local.getStepZ()));
        if (!stick && world.y < 0.5f) {
            return Orient.upright(s.quat());
        }
        int best = oc;
        float score = -1f;
        for (int o = 0; o < Orient.COUNT; o++) {
            if (Orient.apply(Orient.inv(o), local) != Direction.UP) {
                continue;
            }
            float dot = Math.abs(Orient.Q[o].dot(Orient.Q[oc]));
            if (dot > score) {
                score = dot;
                best = o;
            }
        }
        return best;
    }

    static boolean restsOn(Player p, int o, float[] normal) {
        Direction face = Orient.apply(Orient.inv(o), Direction.getApproximateNearest(normal[0], normal[1], normal[2]));
        if (face == Direction.UP) {
            return true;
        }
        Item item = CraftItemStack.asNMSCopy(p.getInventory().getItemInMainHand()).getItem();
        if (item instanceof StandingAndWallBlockItem) {
            return face != Direction.DOWN;
        }
        net.minecraft.world.level.block.Block b = item instanceof BlockItem bi ? bi.getBlock() : null;
        return b instanceof FaceAttachedHorizontalDirectionalBlock || b instanceof LadderBlock || b instanceof TripWireHookBlock;
    }

    record Frame(int o, BlockPos at, Vec3 hit, Direction face, float yaw, float pitch, double[] feet, Direction viewFace, Vec3 viewHit) {
        boolean turned() {
            return viewFace != null;
        }

        BlockPlaceContext context(ServerLevel level, ServerPlayer sp, net.minecraft.world.item.ItemStack item) {
            if (turned()) {
                return new TurnedPlace(level, sp, item, at, face, hit, viewFace, viewHit);
            }
            return new BlockPlaceContext(level, sp, InteractionHand.MAIN_HAND, item, new BlockHitResult(hit, face, at, false));
        }
    }

    Frame frame(Player p, Structure s, int idx, double[] hitWorld, float[] normal, boolean placing, int forced) {
        int up = Orient.mul(Orient.upright(s.quat()), placing ? yard.plugin.engine.render.turn(p) : 0);
        int oc = s.o(idx);
        int o = oc;
        if (forced >= 0) {
            o = forced;
        } else if (placing && (p.isSneaking() || !BlockRules.usable(s.states[idx])) && clinging(s, p)) {
            o = yard.plugin.engine.render.turn(p) == 0 ? cling(s, oc, normal, false) : restsOn(p, up, normal) ? up : cling(s, up, normal, true);
        } else if (up != oc && placing && (p.isSneaking() || !BlockRules.usable(s.states[idx])) && !(yard.plugin.engine.render.turn(p) == 0 && CraftItemStack.asNMSCopy(p.getInventory().getItemInMainHand()).getItem() instanceof BlockItem bi && BlockRules.isotropic(bi.getBlock().defaultBlockState()))) {
            o = up;
        } else if (!placing && igniting(p, s.states[idx]) && !portalIn(s, oc, idx, normal)) {
            o = Orient.upright(s.quat());
        }
        if (o != oc) {
            yard.proxies.sweep(s, o);
            yard.proxies.around(s, o, s.vx[idx], s.vy[idx], s.vz[idx], 2);
            if (!placing && igniting(p, s.states[idx])) {
                yard.proxies.frame(s, o, s.vx[idx], s.vy[idx], s.vz[idx]);
            }
        }
        int inv = Orient.inv(o);
        BlockPos at = Plots.cell(s.plot, o, s.vx[idx], s.vy[idx], s.vz[idx]);
        double[] lp = new double[3];
        s.localGridOfWorld(hitWorld[0], hitWorld[1], hitWorld[2], lp);
        double[] hp = Plots.plotPoint(s.plot, o, lp[0], lp[1], lp[2]);
        Direction local = Direction.getApproximateNearest(normal[0], normal[1], normal[2]);
        Direction face = Orient.apply(inv, local);
        boolean turned = placing && forced < 0 && o == up && o != Orient.upright(s.quat());
        int view = turned ? Orient.upright(s.quat()) : o;
        Direction viewFace = null;
        Vec3 viewHit = null;
        if (turned) {
            viewFace = Orient.apply(Orient.inv(view), local);
            double[] vp = Plots.plotPoint(s.plot, view, lp[0], lp[1], lp[2]);
            BlockPos vc = Plots.cell(s.plot, view, s.vx[idx], s.vy[idx], s.vz[idx]);
            viewHit = new Vec3(at.getX() + vp[0] - vc.getX(), at.getY() + vp[1] - vc.getY(), at.getZ() + vp[2] - vc.getZ());
        }
        Quaternionf full = new Quaternionf(s.qx, s.qy, s.qz, s.qw).mul(Orient.Q[view]).conjugate();
        Vector3f look = full.transform(new Vector3f((float) p.getLocation().getDirection().getX(), (float) p.getLocation().getDirection().getY(), (float) p.getLocation().getDirection().getZ()));
        float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        float pitch = (float) Math.toDegrees(-Math.asin(Math.max(-1f, Math.min(1f, look.y))));
        double[] lf = new double[3];
        s.localGridOfWorld(p.getLocation().getX(), p.getLocation().getY(), p.getLocation().getZ(), lf);
        return new Frame(o, at, new Vec3(hp[0], hp[1], hp[2]), face, yaw, pitch, Plots.plotPoint(s.plot, o, lf[0], lf[1], lf[2]), viewFace, viewHit);
    }

    public BlockState second;

    public final int[] secondCell = new int[3];

    public BlockState predict(Player p, Structure s, int idx, double[] hitWorld, float[] normal, int[] local) {
        BlockState st = predict(p, s, idx, hitWorld, normal, local, -1);
        if (st == null && s.anyOrient() && !clinging(s, p) && s.o(idx) != Orient.mul(Orient.upright(s.quat()), yard.plugin.engine.render.turn(p))) {
            st = predict(p, s, idx, hitWorld, normal, local, s.o(idx));
        }
        return st;
    }

    BlockState predict(Player p, Structure s, int idx, double[] hitWorld, float[] normal, int[] local, int forced) {
        ServerLevel level = yard.level(s);
        second = null;
        ItemStack held = p.getInventory().getItemInMainHand();
        if (yard.mainWorld == null || yard.busy || !BlockRules.shaped(held.getType())) {
            return null;
        }
        yard.ensure(s);
        if (s.plot <= 0 || !(CraftItemStack.asNMSCopy(held).getItem() instanceof BlockItem bi)) {
            return null;
        }
        Frame f = frame(p, s, idx, hitWorld, normal, true, forced);
        if (!propped(p, s, idx, f, normal)) {
            return null;
        }
        ServerPlayer sp = ((CraftPlayer) p).getHandle();
        float oy = sp.getYRot(), ox = sp.getXRot();
        try {
            sp.setYRot(f.yaw());
            sp.setXRot(f.pitch());
            BlockPlaceContext ctx = f.context(level, sp, CraftItemStack.asNMSCopy(held));
            if (!ctx.canPlace()) {
                return null;
            }
            BlockPos cp = ctx.getClickedPos();
            BlockState st = bi.getBlock().getStateForPlacement(ctx);
            if (st == null || !st.canSurvive(level, cp)) {
                return null;
            }
            int[] lc = Plots.local(s.plot, cp.getX(), cp.getY(), cp.getZ());
            int occupied = s.cells().get(Structure.key(lc[0], lc[1], lc[2]));
            if (occupied >= 0 && s.o(occupied) != f.o()) {
                return null;
            }
            local[0] = lc[0];
            local[1] = lc[1];
            local[2] = lc[2];
            if (local.length > 3) {
                local[3] = f.o();
            }
            BlockPos cp2 = null;
            BlockState st2 = null;
            if (st.hasProperty(BlockStateProperties.BED_PART) && st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                cp2 = cp.relative(st.getValue(BlockStateProperties.HORIZONTAL_FACING));
                st2 = st.setValue(BlockStateProperties.BED_PART, BedPart.HEAD);
            } else if (st.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
                cp2 = cp.above();
                st2 = st.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER);
            }
            if (cp2 != null) {
                int[] l2 = Plots.local(s.plot, cp2.getX(), cp2.getY(), cp2.getZ());
                secondCell[0] = l2[0];
                secondCell[1] = l2[1];
                secondCell[2] = l2[2];
                second = st2;
            }
            return st;
        } catch (RuntimeException ex) {
            return null;
        } finally {
            sp.setYRot(oy);
            sp.setXRot(ox);
        }
    }

    public boolean use(Player p, Structure s, int idx, double[] hitWorld, float[] normal) {
        return use(p, s, idx, hitWorld, normal, -1);
    }

    static void note(Player p, Structure s, int idx, Frame fr, String what) {
        if (DiagLog.on()) {
            DiagLog.line("POSE p=%s s=%d v=%d o=%d->%d case=%s face=%s tourne=%b %s", p.getName(), s.id, idx, s.o(idx), fr.o(), fr.at().toShortString(), fr.face(), fr.turned(), what);
        }
    }

    boolean propped(Player p, Structure s, int idx, Frame fr, float[] normal) {
        if (fr.o() == s.o(idx) || !clinging(s, p) || s.states[idx].canBeReplaced()) {
            return true;
        }
        Direction own = Orient.apply(Orient.inv(s.o(idx)), Direction.getApproximateNearest(normal[0], normal[1], normal[2]));
        BlockPos at = yard.pos(s, idx);
        return yard.level(s).getBlockState(at).isFaceSturdy(yard.level(s), at, own, SupportType.CENTER);
    }

    boolean cellTaken(Structure s, Frame fr, BlockState clicked) {
        BlockPos target = clicked.canBeReplaced() ? fr.at() : fr.at().relative(fr.face());
        int[] lc = Plots.local(s.plot, target.getX(), target.getY(), target.getZ());
        int occupied = s.cells().get(Structure.key(lc[0], lc[1], lc[2]));
        return occupied >= 0 && s.o(occupied) != fr.o();
    }

    boolean use(Player p, Structure s, int idx, double[] hitWorld, float[] normal, int forced) {
        ServerLevel level = yard.level(s);
        if (yard.mainWorld == null || yard.busy) {
            return false;
        }
        yard.ensure(s);
        if (s.plot <= 0) {
            return false;
        }
        ServerPlayer sp = ((CraftPlayer) p).getHandle();
        boolean placing = CraftItemStack.asNMSCopy(p.getInventory().getItemInMainHand()).getItem() instanceof BlockItem;
        Frame fr = frame(p, s, idx, hitWorld, normal, placing, forced);
        if (placing && !BlockRules.usable(s.states[idx]) && cellTaken(s, fr, level.getBlockState(fr.at()))) {
            note(p, s, idx, fr, "case-prise");
            return false;
        }
        if (placing && !propped(p, s, idx, fr, normal)) {
            note(p, s, idx, fr, "sans-appui");
            return false;
        }
        Direction face = fr.face();
        BlockPos at = yard.pos(s, idx);
        Vec3 hit = fr.hit();
        ItemStack held = p.getInventory().getItemInMainHand();
        Material type = held.getType();
        if (BlockCompat.bed(level.getBlockState(at)) && !p.isSneaking()) {
            return yard.beds.bed(p, s, idx, at);
        }
        if (level.getBlockState(at).is(Blocks.DRAGON_EGG) && !(placing && p.isSneaking())) {
            return teleportEgg(s, idx);
        }
        BlockState anchorState = level.getBlockState(at);
        if (anchorState.getBlock() instanceof RespawnAnchorBlock && anchorState.getValue(RespawnAnchorBlock.CHARGE) > 0 && type != Material.GLOWSTONE && yard.attribute(s, idx, EnvironmentAttributes.RESPAWN_ANCHOR_WORKS)) {
            double[] c = new double[3];
            s.center(idx, c);
            yard.beds.anchors.put(p.getUniqueId(), new Beds.Anchor(s.plot, s.vx[idx], s.vy[idx], s.vz[idx]));
            p.setRespawnLocation(new Location(s.world.world, c[0], c[1] + 0.6, c[2]), true);
            p.sendActionBar(net.kyori.adventure.text.Component.translatable("block.minecraft.set_spawn"));
            s.world.world.playSound(new Location(s.world.world, c[0], c[1], c[2]), Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN, 1f, 1f);
            return true;
        }
        at = fr.at();
        float yaw = fr.yaw();
        float pitch = fr.pitch();
        float oy = sp.getYRot(), ox = sp.getXRot(), oh = sp.getYHeadRot();
        yard.busy = true;
        InteractionResult res;
        ServerLevel home = (ServerLevel) sp.level();
        double[] lp1 = fr.feet();
        yard.ears.begin(sp, s, lp1[0], lp1[1], lp1[2]);
        try {
            sp.setYRot(yaw);
            sp.setXRot(pitch);
            sp.setYHeadRot(yaw);
            sp.setLevel(level);
            sp.gameMode.setLevel(level);
            res = fr.turned() && sp.getMainHandItem().getItem() instanceof BlockItem tb ? tb.place(fr.context(level, sp, sp.getMainHandItem())) : Uses.use(sp, level, at, hit);
            if (res == null) {
                res = sp.gameMode.useItemOn(sp, level, sp.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, at, false));
            }
        } finally {
            yard.ears.end();
            sp.setLevel(home);
            sp.gameMode.setLevel(home);
            sp.setYRot(oy);
            sp.setXRot(ox);
            sp.setYHeadRot(oh);
            yard.busy = false;
        }
        note(p, s, idx, fr, res.toString());
        yard.scanner.touchRegion(s, fr.o());
        if (yard.decor.wants(level.getBlockState(at)) || yard.decor.wants(level.getBlockState(at.relative(face)))) {
            yard.decor.redecorate(s);
        }
        if (placing && forced < 0 && !res.consumesAction() && fr.o() != s.o(idx) && sp.containerMenu == sp.inventoryMenu && !clinging(s, p)) {
            return use(p, s, idx, hitWorld, normal, s.o(idx));
        }
        if (!placing && forced < 0 && !res.consumesAction() && fr.o() != s.o(idx) && igniting(p, s.states[idx])) {
            return use(p, s, idx, hitWorld, normal, s.o(idx));
        }
        if (yard.plugin.engine.render.building(p)) {
            yard.scanner.anchorUntil.put(s.plot, yard.tick + 60);
        }
        if (sp.containerMenu == sp.inventoryMenu && res.consumesAction() && !p.isSneaking()) {
            MenuProvider mp = level.getBlockState(at).getMenuProvider(level, at);
            if (mp == null && level.getBlockEntity(at) instanceof MenuProvider bm) {
                mp = bm;
            }
            if (mp == null && level.getBlockEntity(at) instanceof EnderChestBlockEntity ebe) {
                PlayerEnderChestContainer ec = sp.getEnderChestInventory();
                ec.setActiveChest(ebe);
                mp = new SimpleMenuProvider((cid, pinv, pl) -> ChestMenu.threeRows(cid, pinv, ec), net.minecraft.network.chat.Component.translatable("container.enderchest"));
            }
            if (mp != null) {
                yard.busy = true;
                try {
                    sp.setLevel(level);
                    sp.gameMode.setLevel(level);
                    OptionalInt r = sp.openMenu(mp);
                    if (Yard.debug) {
                        yard.plugin.getLogger().info(Lang.t("engine.yard.menu_secours", mp.getClass().getSimpleName(), r, sp.containerMenu.getClass().getSimpleName()));
                    }
                } finally {
                    sp.setLevel(home);
                    sp.gameMode.setLevel(home);
                    yard.busy = false;
                }
            }
        }
        if (sp.containerMenu != sp.inventoryMenu) {
            sp.containerMenu.checkReachable = false;
        }
        if (!res.consumesAction() && buckets(p, s, at, face, type, held)) {
            return true;
        }
        if (type == Material.COMPASS && res.consumesAction()) {
            bindCompasses(p, s, idx);
        }
        if (type == Material.BONE_MEAL && res.consumesAction()) {
            double[] c = new double[3];
            s.center(idx, c);
            s.world.world.spawnParticle(Particle.HAPPY_VILLAGER, c[0], c[1] + 0.3, c[2], 12, 0.35, 0.3, 0.35, 0);
        }
        if (Yard.debug) {
            yard.plugin.getLogger().info(Lang.t("engine.yard.chantier_use_voxel_face_menu", s.id, type, idx, level.getBlockState(at), face, res, sp.containerMenu.getClass().getSimpleName()));
        }
        yard.dirty.add(s.plot);
        return res.consumesAction() || sp.containerMenu != sp.inventoryMenu;
    }

    public boolean ground(Player p, Structure s, double[] hitWorld, float[] normal, boolean apply) {
        if (yard.busy || yard.plugin.engine.render.turn(p) != 0 || !clinging(s, p)) {
            return false;
        }
        ServerPlayer sp = ((CraftPlayer) p).getHandle();
        ServerLevel level = s.world.level;
        if (sp.level() != level) {
            return false;
        }
        Vector3f n = s.quat().transform(new Vector3f(normal[0], normal[1], normal[2]));
        BlockPos cell = BlockPos.containing(hitWorld[0] + n.x * 0.5, hitWorld[1] + n.y * 0.5, hitWorld[2] + n.z * 0.5);
        if (yard.plugin.engine.cells.phantom(s.world.world, cell.asLong()) || !level.getBlockState(cell).canBeReplaced()) {
            return false;
        }
        BlockHitResult hit = new BlockHitResult(new Vec3(hitWorld[0], hitWorld[1], hitWorld[2]), Direction.getApproximateNearest(n.x, n.y, n.z), cell, false);
        net.minecraft.world.item.ItemStack held = sp.getMainHandItem();
        if (!apply) {
            BlockPlaceContext ctx = new BlockPlaceContext(level, sp, InteractionHand.MAIN_HAND, held, hit);
            BlockState st = ctx.canPlace() && held.getItem() instanceof BlockItem bi ? bi.getBlock().getStateForPlacement(ctx) : null;
            return st != null && st.canSurvive(level, ctx.getClickedPos());
        }
        int count = held.getCount();
        yard.busy = true;
        try {
            InteractionResult res = held.useOn(new UseOnContext(sp, InteractionHand.MAIN_HAND, hit));
            if (sp.isCreative()) {
                held.setCount(count);
            }
            return res.consumesAction();
        } finally {
            yard.busy = false;
        }
    }

    public boolean teleportEgg(Structure s, int idx) {
        if (idx < 0 || idx >= s.n || !s.states[idx].is(Blocks.DRAGON_EGG)) {
            return false;
        }
        double[] c = new double[3];
        s.center(idx, c);
        World w = s.world.world;
        ServerLevel wl = s.world.level;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double[] lp = new double[3];
        Long2IntOpenHashMap cells = s.cells();
        int bx = (int) Math.floor(c[0]), by = (int) Math.floor(c[1]), bz = (int) Math.floor(c[2]);
        for (int k = 0; k < 1000; k++) {
            BlockPos to = new BlockPos(bx + r.nextInt(16) - r.nextInt(16), by + r.nextInt(8) - r.nextInt(8), bz + r.nextInt(16) - r.nextInt(16));
            if (!wl.isInWorldBounds(to) || !wl.getWorldBorder().isWithinBounds(to) || !wl.getBlockState(to).isAir()) {
                continue;
            }
            long key = to.asLong();
            if (yard.plugin.engine.cells.phantom(w, key)) {
                continue;
            }
            s.localGridOfWorld(to.getX() + 0.5, to.getY() + 0.5, to.getZ() + 0.5, lp);
            if (cells.get(Structure.key((int) Math.floor(lp[0]), (int) Math.floor(lp[1]), (int) Math.floor(lp[2]))) >= 0) {
                continue;
            }
            BitSet gone = new BitSet(s.n);
            gone.set(idx);
            yard.plugin.engine.rebuilder.rebuild(s, gone, null);
            wl.setBlock(to, Blocks.DRAGON_EGG.defaultBlockState(), 3);
            for (int j = 0; j < 128; j++) {
                double f = j / 127.0;
                w.spawnParticle(Particle.PORTAL, c[0] + (to.getX() + 0.5 - c[0]) * f + (r.nextDouble() - 0.5), c[1] - 0.5 + (to.getY() + 0.5 - c[1]) * f + r.nextDouble() - 0.5, c[2] + (to.getZ() + 0.5 - c[2]) * f + (r.nextDouble() - 0.5), 0, (r.nextFloat() - 0.5f) * 0.2f, (r.nextFloat() - 0.5f) * 0.2f, (r.nextFloat() - 0.5f) * 0.2f);
            }
            return true;
        }
        return false;
    }

    void bindCompasses(Player p, Structure s, int idx) {
        double[] c = new double[3];
        s.center(idx, c);
        Location real = new Location(s.world.world, Math.floor(c[0]), Math.floor(c[1]), Math.floor(c[2]));
        for (ItemStack it : p.getInventory().getContents()) {
            if (it == null || it.getType() != Material.COMPASS || !(it.getItemMeta() instanceof CompassMeta cm) || !cm.hasLodestone() || cm.getLodestone() == null || !yard.isYard(cm.getLodestone().getWorld())) {
                continue;
            }
            cm.setLodestone(real);
            cm.setLodestoneTracked(false);
            it.setItemMeta(cm);
        }
    }

}
