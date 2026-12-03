package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.WorldBlocks;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.LongPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CopperBulbBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.RedstoneWireBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Bridge implements Listener {
    private static final Direction[] DIRS = Direction.values();
    private static final int WORLD_SET = Block.UPDATE_NEIGHBORS | Block.UPDATE_SKIP_ON_PLACE;
    private static final int PLOT_SET = Block.UPDATE_ALL | Block.UPDATE_SKIP_ON_PLACE;

    private final Yard yard;
    private final Host plugin;
    private final Map<Structure, int[]> faces = new WeakHashMap<>();
    private final Map<Integer, Long2ObjectOpenHashMap<BlockState>> plotProxies = new HashMap<>();
    private final Map<Integer, Long2ObjectOpenHashMap<BlockState>> worldProxies = new HashMap<>();
    private final Map<Integer, World> worldOf = new HashMap<>();
    private boolean changed;
    public int links;

    public Bridge(Yard yard, Host plugin) {
        this.yard = yard;
        this.plugin = plugin;
    }

    private File file() {
        return new File(plugin.getDataFolder(), "relais.txt");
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
                if (p.length != 4) {
                    continue;
                }
                World w = Bukkit.getWorld(p[0]);
                if (w == null) {
                    continue;
                }
                ServerLevel lv = ((CraftWorld) w).getHandle();
                BlockPos bp = new BlockPos(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
                if (lv.getBlockState(bp).is(Blocks.LIGHT_WEIGHTED_PRESSURE_PLATE) || lv.getBlockState(bp).is(Blocks.TARGET)) {
                    lv.setBlock(bp, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
                    n++;
                }
            }
        } catch (Exception ignored) {
        }
        f.delete();
        if (n > 0) {
            plugin.getLogger().info(Lang.t("engine.bridge.chantier_relais_redstone_orphelin_retire", n));
        }
    }

    private void persist() {
        if (!changed) {
            return;
        }
        changed = false;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, Long2ObjectOpenHashMap<BlockState>> en : worldProxies.entrySet()) {
            World w = worldOf.get(en.getKey());
            if (w == null) {
                continue;
            }
            for (long k : en.getValue().keySet()) {
                BlockPos bp = BlockPos.of(k);
                sb.append(w.getName()).append(' ').append(bp.getX()).append(' ').append(bp.getY()).append(' ').append(bp.getZ()).append('\n');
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

    private final Map<Integer, Integer> grace = new HashMap<>();

    public static boolean settled(Structure s) {
        float sp = Math.abs(s.lx) + Math.abs(s.ly) + Math.abs(s.lz);
        float spin = Math.abs(s.ax) + Math.abs(s.ay) + Math.abs(s.az);
        if (sp > 0.6f || spin > 0.15f) {
            return false;
        }
        double yaw = Math.atan2(2.0 * (s.qw * s.qy + s.qx * s.qz), 1.0 - 2.0 * (s.qy * s.qy + s.qx * s.qx));
        int q = (int) Math.round(yaw / (Math.PI / 2));
        Quaternionf snap = new Quaternionf().rotateY((float) (q * Math.PI / 2));
        float dot = Math.abs(snap.x * s.qx + snap.y * s.qy + snap.z * s.qz + snap.w * s.qw);
        return dot >= (float) Math.cos(Math.toRadians(12) / 2);
    }

    public boolean isProxy(int plot, long localKey) {
        Long2ObjectOpenHashMap<BlockState> m = plotProxies.get(plot);
        return m != null && m.containsKey(localKey);
    }

    public boolean isWorldProxy(World w, int x, int y, int z) {
        return plugin.engine.cells.proxy(w, BlockPos.asLong(x, y, z));
    }

    private int[] faces(Structure s) {
        int[] f = faces.get(s);
        if (f != null) {
            return f;
        }
        Long2IntOpenHashMap cells = s.cells();
        IntArrayList out = new IntArrayList();
        for (int i = 0; i < s.n; i++) {
            for (int d = 0; d < 6; d++) {
                Direction dir = DIRS[d];
                if (cells.get(Structure.key(s.vx[i] + dir.getStepX(), s.vy[i] + dir.getStepY(), s.vz[i] + dir.getStepZ())) < 0) {
                    out.add(i << 3 | d);
                }
            }
        }
        f = out.toIntArray();
        faces.put(s, f);
        return f;
    }

    private static int intrinsic(ServerLevel lv, BlockPos pos, Direction toward, LongPredicate ours) {
        BlockState st = lv.getBlockState(pos);
        int raw = lv.getSignal(pos, toward);
        if (!(st.getBlock() instanceof RedstoneWireBlock) || raw <= 0) {
            return raw;
        }
        int best = 0;
        for (Direction dd : DIRS) {
            BlockPos nb = pos.relative(dd);
            if (ours.test(nb.asLong())) {
                continue;
            }
            BlockState ns = lv.getBlockState(nb);
            if (ns.getBlock() instanceof RedstoneWireBlock) {
                best = Math.max(best, ns.getValue(BlockStateProperties.POWER) - 1);
            } else {
                best = Math.max(best, lv.getSignal(nb, dd));
            }
            if (dd.getAxis().isHorizontal()) {
                for (BlockPos diag : new BlockPos[] {nb.above(), nb.below()}) {
                    BlockState ds = lv.getBlockState(diag);
                    if (ds.getBlock() instanceof RedstoneWireBlock && !ours.test(diag.asLong())) {
                        best = Math.max(best, ds.getValue(BlockStateProperties.POWER) - 1);
                    }
                }
            }
        }
        return Math.min(best, st.getValue(BlockStateProperties.POWER));
    }

    private static boolean receiver(BlockState st) {
        net.minecraft.world.level.block.Block b = st.getBlock();
        if (st.isSignalSource() || st.hasProperty(BlockStateProperties.POWERED) || st.hasProperty(BlockStateProperties.POWER) || st.hasProperty(BlockStateProperties.ENABLED) || st.hasProperty(BlockStateProperties.TRIGGERED)) {
            return true;
        }
        return b instanceof RedstoneLampBlock || b instanceof TntBlock || b instanceof NoteBlock
            || b instanceof PistonBaseBlock || b instanceof BaseRailBlock || b instanceof CopperBulbBlock;
    }

    private static boolean emitter(BlockState st) {
        return st.isSignalSource() || st.hasProperty(BlockStateProperties.POWERED) || st.hasProperty(BlockStateProperties.POWER) || st.isRedstoneConductor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    public void tick(Structure s) {
        if (s.plot <= 0) {
            return;
        }
        if (!s.hasInfo || !(s.solid || settled(s))) {
            int left = grace.getOrDefault(s.plot, 0);
            if (left > 0 && s.hasInfo) {
                grace.put(s.plot, left - 1);
            } else {
                grace.remove(s.plot);
                drop(s.plot, true);
                return;
            }
        } else {
            grace.put(s.plot, 5);
        }
        ServerLevel plot = yard.level(s);
        ServerLevel wl = s.world.level;
        int[] fs = faces(s);
        Quaternionf q = new Quaternionf(s.qx, s.qy, s.qz, s.qw);
        Direction[] worldDir = new Direction[6];
        for (int d = 0; d < 6; d++) {
            Vector3f v = q.transform(new Vector3f(DIRS[d].getStepX(), DIRS[d].getStepY(), DIRS[d].getStepZ()));
            worldDir[d] = Direction.getApproximateNearest(v.x, v.y, v.z);
        }
        double[] c = new double[3];
        Long2IntOpenHashMap intoShip = new Long2IntOpenHashMap();
        Long2IntOpenHashMap intoWorld = new Long2IntOpenHashMap();
        int ox = Plots.originX(s.plot);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int code : fs) {
            int i = code >>> 3, d = code & 7;
            if (i >= s.n) {
                continue;
            }
            Direction dir = DIRS[d];
            int nx = s.vx[i] + dir.getStepX(), ny = s.vy[i] + dir.getStepY(), nz = s.vz[i] + dir.getStepZ();
            s.worldOfLocalGrid(nx + 0.5f, ny + 0.5f, nz + 0.5f, c);
            BlockPos wn = BlockPos.containing(c[0], c[1], c[2]);
            BlockState there = wl.getBlockStateIfLoaded(wn);
            if (there == null || there.isAir()) {
                continue;
            }
            long wk = wn.asLong();
            if (isWorldProxy(s.world.world, wn.getX(), wn.getY(), wn.getZ())) {
                continue;
            }
            BlockState mine = s.states[i];
            boolean wireHere = mine.getBlock() instanceof RedstoneWireBlock;
            boolean wireThere = there.getBlock() instanceof RedstoneWireBlock;
            boolean pair = wireHere && wireThere;
            s.worldOfLocalGrid(s.vx[i] + 0.5f, s.vy[i] + 0.5f, s.vz[i] + 0.5f, c);
            long vk = BlockPos.containing(c[0], c[1], c[2]).asLong();
            final World ww = s.world.world;
            int in = intrinsic(wl, wn, worldDir[d], k2 -> isWorldProxy(ww, BlockPos.getX(k2), BlockPos.getY(k2), BlockPos.getZ(k2)));
            if (in > 0 && pair) {
                in--;
            }
            long pk = Structure.key(nx, ny, nz);
            if (in > 0 || pair) {
                intoShip.put(pk, Math.max(intoShip.getOrDefault(pk, 0), in));
            }
            if (emitter(mine) && receiver(there)) {
                m.set(ox + s.vx[i], Plots.BASE_Y + s.vy[i], s.vz[i]);
                final int plotNo = s.plot;
                final int fox = ox;
                int out = intrinsic(plot, m.immutable(), dir.getOpposite(), k2 -> isProxy(plotNo, Structure.key(BlockPos.getX(k2) - fox, BlockPos.getY(k2) - Plots.BASE_Y, BlockPos.getZ(k2))));
                if (out > 0 && pair) {
                    out--;
                }
                if (out > 0 || pair) {
                    intoWorld.put(vk, Math.max(intoWorld.getOrDefault(vk, 0), out));
                }
            }
        }
        Long2ObjectOpenHashMap<BlockState> pp = plotProxies.computeIfAbsent(s.plot, k -> new Long2ObjectOpenHashMap<>());
        for (long k : new ArrayList<>(pp.keySet())) {
            if (!intoShip.containsKey(k)) {
                BlockPos at = yard.pos(s, Structure.kx(k), Structure.ky(k), Structure.kz(k));
                if (plot.getBlockState(at) == pp.get(k)) {
                    plot.setBlock(at, Blocks.AIR.defaultBlockState(), PLOT_SET);
                }
                pp.remove(k);
            }
        }
        for (Long2IntOpenHashMap.Entry en : intoShip.long2IntEntrySet()) {
            long k = en.getLongKey();
            BlockState want = Blocks.TARGET.defaultBlockState().setValue(BlockStateProperties.POWER, Math.min(15, en.getIntValue()));
            BlockPos at = yard.pos(s, Structure.kx(k), Structure.ky(k), Structure.kz(k));
            BlockState cur = plot.getBlockState(at);
            if (cur == want) {
                pp.put(k, want);
                continue;
            }
            if (cur.isAir() || cur == pp.get(k)) {
                plot.setBlock(at, want, PLOT_SET);
                pp.put(k, want);
                links++;
            }
        }
        if (pp.isEmpty()) {
            plotProxies.remove(s.plot);
        }
        if (Yard.debug && Bukkit.getCurrentTick() % 40 == 0) {
            plugin.getLogger().info(Lang.t("engine.bridge.relais_faces_vers_coque_vers", s.id, fs.length, intoShip.size(), intoWorld.size(), s.solid));
        }
        Long2ObjectOpenHashMap<BlockState> wp = worldProxies.computeIfAbsent(s.plot, k -> new Long2ObjectOpenHashMap<>());
        worldOf.put(s.plot, s.world.world);
        for (long k : new ArrayList<>(wp.keySet())) {
            if (!intoWorld.containsKey(k)) {
                plugin.engine.blocks.take(wl, k, WorldBlocks.Owner.PROXY, Blocks.AIR.defaultBlockState(), WORLD_SET | Block.UPDATE_SUPPRESS_DROPS);
                wp.remove(k);
                changed = true;
                if (plugin.engine.shadows != null) {
                    plugin.engine.shadows.invalidate(s.id);
                }
            }
        }
        for (Long2IntOpenHashMap.Entry en : intoWorld.long2IntEntrySet()) {
            long k = en.getLongKey();
            BlockState under = plugin.engine.shadows == null ? null : plugin.engine.shadows.stateAt(s.world.world, k);
            BlockState had = wp.get(k);
            boolean full = had != null ? had.is(Blocks.TARGET) : under != null && under.is(Blocks.BARRIER);
            BlockState want = (full ? Blocks.TARGET : Blocks.LIGHT_WEIGHTED_PRESSURE_PLATE).defaultBlockState().setValue(BlockStateProperties.POWER, Math.min(15, en.getIntValue()));
            BlockPos at = BlockPos.of(k);
            BlockState cur = wl.getBlockStateIfLoaded(at);
            if (cur == null) {
                continue;
            }
            if (cur == want) {
                wp.put(k, want);
                continue;
            }
            if (!plugin.engine.blocks.evict(wl, k, WorldBlocks.Owner.PROXY)) {
                continue;
            }
            cur = wl.getBlockState(at);
            if ((cur.isAir() || cur == wp.get(k)) && plugin.engine.blocks.put(wl, k, WorldBlocks.Owner.PROXY, want, WORLD_SET)) {
                wp.put(k, want);
                changed = true;
                links++;
            }
        }
        if (wp.isEmpty()) {
            worldProxies.remove(s.plot);
        }
        persist();
    }

    public void drop(int plot, boolean tellClients) {
        Long2ObjectOpenHashMap<BlockState> pp = plotProxies.remove(plot);
        Structure s = yard.owners().get(plot);
        if (pp != null && s != null) {
            ServerLevel lv = yard.level(s);
            for (Long2ObjectOpenHashMap.Entry<BlockState> en : pp.long2ObjectEntrySet()) {
                long k = en.getLongKey();
                BlockPos at = yard.pos(s, Structure.kx(k), Structure.ky(k), Structure.kz(k));
                if (lv.getBlockState(at) == en.getValue()) {
                    lv.setBlock(at, Blocks.AIR.defaultBlockState(), PLOT_SET);
                }
            }
        }
        Long2ObjectOpenHashMap<BlockState> wp = worldProxies.remove(plot);
        World w = worldOf.remove(plot);
        if (wp != null && w != null) {
            ServerLevel wl = ((CraftWorld) w).getHandle();
            for (Long2ObjectOpenHashMap.Entry<BlockState> en : wp.long2ObjectEntrySet()) {
                plugin.engine.blocks.take(wl, en.getLongKey(), WorldBlocks.Owner.PROXY, Blocks.AIR.defaultBlockState(), WORLD_SET | Block.UPDATE_SUPPRESS_DROPS);
            }
            changed = true;
            persist();
        }
    }

    public void dropAll() {
        for (Integer p : new ArrayList<>(worldOf.keySet())) {
            drop(p, true);
        }
        for (Integer p : new ArrayList<>(plotProxies.keySet())) {
            drop(p, true);
        }
        changed = true;
        persist();
    }

    public int count() {
        int n = 0;
        for (Long2ObjectOpenHashMap<BlockState> m : worldProxies.values()) {
            n += m.size();
        }
        for (Long2ObjectOpenHashMap<BlockState> m : plotProxies.values()) {
            n += m.size();
        }
        return n;
    }

    public List<String> describe() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<Integer, Long2ObjectOpenHashMap<BlockState>> en : worldProxies.entrySet()) {
            out.add("parcelle " + en.getKey() + " → monde : " + en.getValue().size());
        }
        for (Map.Entry<Integer, Long2ObjectOpenHashMap<BlockState>> en : plotProxies.entrySet()) {
            out.add("parcelle " + en.getKey() + " ← monde : " + en.getValue().size());
        }
        return out;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPhysics(BlockPhysicsEvent ev) {
        org.bukkit.block.Block b = ev.getBlock();
        if (isWorldProxy(b.getWorld(), b.getX(), b.getY(), b.getZ())) {
            ev.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(ItemSpawnEvent ev) {
        Location l = ev.getLocation();
        if (isWorldProxy(l.getWorld(), l.getBlockX(), l.getBlockY(), l.getBlockZ()) && ev.getEntity().getItemStack().getType() == Material.LIGHT_WEIGHTED_PRESSURE_PLATE) {
            ev.setCancelled(true);
        }
    }
}
