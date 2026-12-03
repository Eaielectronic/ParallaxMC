package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.WorldBlocks;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.ShadowView;
import com.parallaxmc.engine.physics.SimWorld;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.HayBlock;
import net.minecraft.world.level.block.HoneyBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.MagmaBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SoulSandBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.player.PlayerJoinEvent;

public final class Shadows implements Listener {
    private static final int SET = Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE;
    private static final int CLEAR = Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE | Block.UPDATE_SUPPRESS_DROPS;
    private static final Map<BlockState, BlockState> CACHE = new IdentityHashMap<>();

    private final Host plugin;
    private final Map<Integer, Long2ObjectOpenHashMap<BlockState>> cast = new HashMap<>();
    private final Map<Integer, long[]> basis = new HashMap<>();
    private final Map<Integer, SimWorld> worldOf = new HashMap<>();
    private final Map<World, Long2ObjectOpenHashMap<BlockState>> everywhere = new HashMap<>();
    private final Map<World, Long2ObjectOpenHashMap<ShadowView.Cell>> truth = new HashMap<>();
    private boolean changed;
    private final Map<Integer, Pending> partial = new HashMap<>();

    private record Pending(SimWorld sw, Structure s, Long2IntOpenHashMap cells) {
    }
    private int ticks;
    public static boolean enabled = true;

    public Shadows(Host plugin) {
        this.plugin = plugin;
    }

    public static BlockState shadowOf(BlockState st) {
        BlockState c = CACHE.get(st);
        if (c != null) {
            return c == Blocks.AIR.defaultBlockState() ? null : c;
        }
        c = compute(st);
        CACHE.put(st, c == null ? Blocks.AIR.defaultBlockState() : c);
        return c;
    }

    private static final BlockState FAINT = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 0);

    private static BlockState compute(BlockState st) {
        Block b = st.getBlock();
        if (st.is(BlockTags.CLIMBABLE)) {
            if (b instanceof LadderBlock) {
                return st.setValue(BlockStateProperties.WATERLOGGED, false);
            }
            return Blocks.TWISTING_VINES_PLANT.defaultBlockState();
        }
        if (b instanceof BaseRailBlock) {
            return st.hasProperty(BlockStateProperties.WATERLOGGED) ? st.setValue(BlockStateProperties.WATERLOGGED, false) : st;
        }
        if (b instanceof SlimeBlock || b instanceof HoneyBlock || b instanceof HayBlock || b instanceof MagmaBlock || b instanceof AbstractBedBlock || b instanceof CampfireBlock || b instanceof SoulSandBlock) {
            return st.hasProperty(BlockStateProperties.WATERLOGGED) ? st.setValue(BlockStateProperties.WATERLOGGED, false) : st;
        }
        if (st.is(Blocks.ICE) || st.is(Blocks.FROSTED_ICE) || st.is(Blocks.PACKED_ICE)) {
            return Blocks.PACKED_ICE.defaultBlockState();
        }
        if (st.is(Blocks.OBSIDIAN)) {
            return st;
        }
        if (st.is(Blocks.BLUE_ICE) || st.is(Blocks.COBWEB) || st.is(Blocks.POWDER_SNOW) || st.is(Blocks.SOUL_SOIL)) {
            return st;
        }
        if (!st.getFluidState().isEmpty() && !st.hasProperty(BlockStateProperties.WATERLOGGED)) {
            return faint(st);
        }
        VoxelShape sh;
        try {
            sh = st.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (RuntimeException e) {
            return null;
        }
        if (sh.isEmpty()) {
            return st.isAir() ? null : faint(st);
        }
        if (st.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
            return Blocks.BARRIER.defaultBlockState();
        }
        if (b instanceof SlabBlock || b instanceof StairBlock || b instanceof FenceBlock || b instanceof WallBlock || b instanceof IronBarsBlock || b instanceof CarpetBlock || inert(st)) {
            return st.hasProperty(BlockStateProperties.WATERLOGGED) ? st.setValue(BlockStateProperties.WATERLOGGED, false) : st;
        }
        AABB bb = sh.bounds();
        boolean wide = bb.maxX - bb.minX > 0.8 && bb.maxZ - bb.minZ > 0.8;
        if (bb.maxY <= 0.2) {
            return faint(st);
        }
        if (wide && bb.minY < 0.01 && bb.maxY < 0.99) {
            int layers = Math.min(8, (int) Math.floor(bb.maxY * 8 + 1e-6) + 1);
            return layers <= 1 ? FAINT : Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, layers);
        }
        if (wide && bb.minY >= 0.4) {
            return Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        }
        double vol = 0;
        for (AABB a : sh.toAabbs()) {
            vol += (a.maxX - a.minX) * (a.maxY - a.minY) * (a.maxZ - a.minZ);
        }
        return vol >= 0.35 ? Blocks.BARRIER.defaultBlockState() : faint(st);
    }

    private static boolean inert(BlockState st) {
        return !st.hasBlockEntity() && !st.isRandomlyTicking() && !st.isSignalSource() && !BlockRules.usable(st) && !(st.getBlock() instanceof Fallable);
    }

    private static BlockState faint(BlockState st) {
        int lv = st.getLightEmission();
        return lv <= 0 ? FAINT : FAINT.setValue(LightBlock.LEVEL, lv);
    }

    public BlockState stateAt(World w, long pos) {
        Long2ObjectOpenHashMap<BlockState> m = everywhere.get(w);
        return m == null ? null : m.get(pos);
    }

    public void lift(World w, long pos) {
        Long2ObjectOpenHashMap<BlockState> m = everywhere.get(w);
        if (m == null) {
            return;
        }
        BlockState st = m.remove(pos);
        if (st == null) {
            return;
        }
        untrue(w, pos);
        ServerLevel wl = ((CraftWorld) w).getHandle();
        for (Long2ObjectOpenHashMap<BlockState> c : cast.values()) {
            c.remove(pos);
        }
        if (plugin.engine.blocks.take(wl, pos, WorldBlocks.Owner.SHADOW, Blocks.AIR.defaultBlockState(), SET | Block.UPDATE_SUPPRESS_DROPS)) {
            vacate(w, BlockPos.of(pos));
        }
        changed = true;
    }

    private void vacate(World w, BlockPos bp) {
        plugin.engine.cuts.add(w, List.of(bp), true);
    }

    private void untrue(World w, long pos) {
        Long2ObjectOpenHashMap<ShadowView.Cell> m = truth.get(w);
        if (m != null) {
            m.remove(pos);
        }
    }

    private void publish() {
        Map<ServerLevel, Long2ObjectOpenHashMap<ShadowView.Cell>> out = new IdentityHashMap<>();
        for (Map.Entry<World, Long2ObjectOpenHashMap<ShadowView.Cell>> en : truth.entrySet()) {
            if (!en.getValue().isEmpty()) {
                out.put(((CraftWorld) en.getKey()).getHandle(), en.getValue());
            }
        }
        ShadowView.publish(out);
    }

    public boolean casts(int id, long k) {
        Long2ObjectOpenHashMap<BlockState> m = cast.get(id);
        return m != null && m.containsKey(k);
    }

    public void invalidate(int id) {
        basis.remove(id);
    }

    public void forget(World w, long pos) {
        Long2ObjectOpenHashMap<BlockState> m = everywhere.get(w);
        if (m == null || m.remove(pos) == null) {
            return;
        }
        untrue(w, pos);
        plugin.engine.blocks.forget(((CraftWorld) w).getHandle(), pos, WorldBlocks.Owner.SHADOW);
        for (Long2ObjectOpenHashMap<BlockState> c : cast.values()) {
            c.remove(pos);
        }
        changed = true;
    }

    public void tick(Map<World, SimWorld> worlds, Predicate<World> yard) {
        if (!enabled) {
            return;
        }
        if (++ticks % 10 == 0) {
            for (Pending pd : new ArrayList<>(partial.values())) {
                retry(pd);
            }
        }
        Set<Integer> alive = new HashSet<>();
        List<Object[]> todo = new ArrayList<>();
        for (SimWorld sw : worlds.values()) {
            if (yard.test(sw.world)) {
                continue;
            }
            for (Structure s : sw.bodies.values()) {
                if (!s.solid || s.solidPos.length == 0) {
                    continue;
                }
                alive.add(s.id);
                if (basis.get(s.id) != s.solidPos) {
                    todo.add(new Object[] {sw, s});
                }
            }
        }
        for (Integer id : new ArrayList<>(cast.keySet())) {
            if (!alive.contains(id)) {
                clear(id);
            }
        }
        for (Object[] t : todo) {
            apply((SimWorld) t[0], (Structure) t[1]);
        }
        persist();
    }

    private void apply(SimWorld sw, Structure s) {
        ServerLevel wl = sw.level;
        Long2ObjectOpenHashMap<BlockState> have = cast.computeIfAbsent(s.id, k -> new Long2ObjectOpenHashMap<>());
        Long2ObjectOpenHashMap<BlockState> all = everywhere.computeIfAbsent(sw.world, k -> new Long2ObjectOpenHashMap<>());
        Long2ObjectOpenHashMap<BlockState> want = new Long2ObjectOpenHashMap<>();
        Long2IntOpenHashMap real = new Long2IntOpenHashMap();
        for (int k = 0; k < s.solidPos.length && k < s.solidStates.length; k++) {
            BlockState sh = shadowOf(s.solidStates[k]);
            if (sh != null) {
                want.put(s.solidPos[k], sh);
                real.put(s.solidPos[k], k);
            }
        }
        Long2ObjectOpenHashMap<ShadowView.Cell> seen = truth.computeIfAbsent(sw.world, x -> new Long2ObjectOpenHashMap<>());
        for (long k : new ArrayList<>(have.keySet())) {
            if (want.get(k) != have.get(k)) {
                if (plugin.engine.blocks.take(wl, k, WorldBlocks.Owner.SHADOW, Blocks.AIR.defaultBlockState(), SET | Block.UPDATE_SUPPRESS_DROPS)) {
                    vacate(sw.world, BlockPos.of(k));
                }
                have.remove(k);
                all.remove(k);
                seen.remove(k);
                changed = true;
            }
        }
        Long2IntOpenHashMap skipped = new Long2IntOpenHashMap();
        for (Long2ObjectOpenHashMap.Entry<BlockState> en : want.long2ObjectEntrySet()) {
            long k = en.getLongKey();
            if (have.containsKey(k)) {
                seen.put(k, new ShadowView.Cell(en.getValue(), s.solidStates, real.get(k)));
                continue;
            }
            if (!place(sw, s, k, en.getValue(), real.get(k))) {
                skipped.put(k, real.get(k));
            }
        }
        basis.put(s.id, s.solidPos);
        worldOf.put(s.id, sw);
        if (skipped.isEmpty()) {
            partial.remove(s.id);
        } else {
            partial.put(s.id, new Pending(sw, s, skipped));
        }
    }

    private boolean place(SimWorld sw, Structure s, long k, BlockState shadow, int index) {
        ServerLevel wl = sw.level;
        Long2ObjectOpenHashMap<BlockState> all = everywhere.computeIfAbsent(sw.world, x -> new Long2ObjectOpenHashMap<>());
        BlockPos bp = BlockPos.of(k);
        BlockState cur = wl.getBlockStateIfLoaded(bp);
        if (cur == null || !(cur.isAir() || cur.is(Blocks.LIGHT)) || all.containsKey(k)) {
            return false;
        }
        if (!plugin.engine.blocks.put(wl, k, WorldBlocks.Owner.SHADOW, shadow, SET)) {
            return false;
        }
        cast.computeIfAbsent(s.id, x -> new Long2ObjectOpenHashMap<>()).put(k, shadow);
        all.put(k, shadow);
        truth.computeIfAbsent(sw.world, x -> new Long2ObjectOpenHashMap<>()).put(k, new ShadowView.Cell(shadow, s.solidStates, index));
        changed = true;
        return true;
    }

    private void retry(Pending pd) {
        if (basis.get(pd.s.id) != pd.s.solidPos) {
            partial.remove(pd.s.id);
            return;
        }
        LongIterator it = pd.cells.keySet().iterator();
        while (it.hasNext()) {
            long k = it.nextLong();
            int index = pd.cells.get(k);
            BlockState shadow = index < pd.s.solidStates.length ? shadowOf(pd.s.solidStates[index]) : null;
            if (shadow == null || place(pd.sw, pd.s, k, shadow, index)) {
                it.remove();
            }
        }
        if (pd.cells.isEmpty()) {
            partial.remove(pd.s.id);
        }
    }

    private void clear(int id) {
        clear(id, true);
    }

    private void clear(int id, boolean live) {
        partial.remove(id);
        Long2ObjectOpenHashMap<BlockState> have = cast.remove(id);
        basis.remove(id);
        SimWorld sw = worldOf.remove(id);
        if (have == null || sw == null) {
            return;
        }
        ServerLevel wl = sw.level;
        Long2ObjectOpenHashMap<BlockState> all = everywhere.get(sw.world);
        for (Long2ObjectOpenHashMap.Entry<BlockState> en : have.long2ObjectEntrySet()) {
            if (plugin.engine.blocks.take(wl, en.getLongKey(), WorldBlocks.Owner.SHADOW, Blocks.AIR.defaultBlockState(), CLEAR) && live) {
                vacate(sw.world, BlockPos.of(en.getLongKey()));
            }
            if (all != null) {
                all.remove(en.getLongKey());
            }
            untrue(sw.world, en.getLongKey());
        }
        changed = true;
    }

    public void clearAll() {
        for (Integer id : new ArrayList<>(cast.keySet())) {
            clear(id, false);
        }
        persist();
    }

    public int count() {
        int n = 0;
        for (Long2ObjectOpenHashMap<BlockState> m : cast.values()) {
            n += m.size();
        }
        return n;
    }

    private File file() {
        return new File(plugin.getDataFolder(), "ombres.txt");
    }

    private void persist() {
        if (!changed) {
            return;
        }
        changed = false;
        publish();
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<World, Long2ObjectOpenHashMap<BlockState>> en : everywhere.entrySet()) {
            for (Long2ObjectOpenHashMap.Entry<BlockState> e : en.getValue().long2ObjectEntrySet()) {
                BlockPos bp = BlockPos.of(e.getLongKey());
                sb.append(en.getKey().getName()).append(' ').append(en.getKey().getUID()).append(' ').append(bp.getX()).append(' ').append(bp.getY()).append(' ').append(bp.getZ()).append(' ').append(Block.getId(e.getValue())).append('\n');
            }
        }
        try {
            plugin.getDataFolder().mkdirs();
            if (sb.length() == 0) {
                file().delete();
            } else {
                Files.writeString(file().toPath(), sb.toString(), StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {
        }
    }

    public void recover() {
        File f = file();
        if (!f.exists()) {
            return;
        }
        int n = 0;
        try {
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                String[] p = line.trim().split(" ");
                if (p.length == 6) {
                    World u = Bukkit.getWorld(p[0]);
                    if (u == null || !u.getUID().toString().equals(p[1])) {
                        continue;
                    }
                    p = new String[] {p[0], p[2], p[3], p[4], p[5]};
                }
                if (p.length != 5) {
                    continue;
                }
                World w = Bukkit.getWorld(p[0]);
                if (w == null) {
                    continue;
                }
                ServerLevel wl = ((CraftWorld) w).getHandle();
                BlockPos bp = new BlockPos(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
                if (Block.getId(wl.getBlockState(bp)) == Integer.parseInt(p[4])) {
                    wl.setBlock(bp, Blocks.AIR.defaultBlockState(), CLEAR);
                    n++;
                }
            }
        } catch (Exception ignored) {
        }
        f.delete();
        if (n > 0) {
            plugin.getLogger().info(Lang.t("engine.shadows.ombre_collision_orpheline_retiree", n));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent ev) {
        ShadowView.watch(ev.getPlayer());
    }

    public void watchAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            ShadowView.watch(p);
        }
    }

    public void unwatchAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            ShadowView.unwatch(p);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFade(BlockFadeEvent ev) {
        org.bukkit.block.Block b = ev.getBlock();
        if (plugin.engine.cells.shadow(b)) {
            ev.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPhysics(BlockPhysicsEvent ev) {
        org.bukkit.block.Block b = ev.getBlock();
        if (plugin.engine.cells.shadow(b)) {
            ev.setCancelled(true);
        }
    }
}
