package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.WorldBlocks;
import com.parallaxmc.engine.Cells;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.SimWorld;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;

public final class Glow {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE | Block.UPDATE_SUPPRESS_DROPS;
    private static final int MAX = 4096;
    private static final Map<Block, Boolean> EMITS = new IdentityHashMap<>();

    record Sources(BlockState[] states, int n, int[] idx, int at) {
    }

    private final Host plugin;
    private final Map<World, Long2IntOpenHashMap> placed = new HashMap<>();
    private final Map<Structure, Sources> sources = new WeakHashMap<>();
    private boolean changed;

    public Glow(Host plugin) {
        this.plugin = plugin;
    }

    static boolean emits(Block b) {
        Boolean e = EMITS.get(b);
        if (e == null) {
            e = false;
            for (BlockState st : b.getStateDefinition().getPossibleStates()) {
                if (st.getLightEmission() > 0) {
                    e = true;
                    break;
                }
            }
            EMITS.put(b, e);
        }
        return e;
    }

    private int[] sources(Structure s, int now) {
        Sources c = sources.get(s);
        if (c != null && c.states == s.states && c.n == s.n && now - c.at < 100) {
            return c.idx;
        }
        int[] tmp = new int[s.n];
        int k = 0;
        for (int i = 0; i < s.n; i++) {
            if (emits(s.states[i].getBlock())) {
                tmp[k++] = i;
            }
        }
        int[] idx = Arrays.copyOf(tmp, k);
        sources.put(s, new Sources(s.states, s.n, idx, now));
        return idx;
    }

    public void tick(Map<World, SimWorld> worlds, Predicate<World> yard) {
        int now = Bukkit.getCurrentTick();
        double[] c = new double[3];
        for (SimWorld sw : worlds.values()) {
            if (yard.test(sw.world)) {
                continue;
            }
            Long2IntOpenHashMap want = new Long2IntOpenHashMap();
            for (Structure s : sw.bodies.values()) {
                if (!s.hasInfo || s.solid) {
                    continue;
                }
                for (int i : sources(s, now)) {
                    if (i >= s.n) {
                        continue;
                    }
                    int lv = s.states[i].getLightEmission();
                    if (lv <= 0) {
                        continue;
                    }
                    s.center(i, c);
                    long k = BlockPos.asLong((int) Math.floor(c[0]), (int) Math.floor(c[1]), (int) Math.floor(c[2]));
                    if (want.get(k) < lv) {
                        want.put(k, lv);
                    }
                    if (want.size() >= MAX) {
                        break;
                    }
                }
            }
            apply(sw, sw.world, want);
        }
        for (World w : new ArrayList<>(placed.keySet())) {
            if (!worlds.containsKey(w)) {
                apply(null, w, new Long2IntOpenHashMap());
            }
        }
        if (changed && now % 100 == 0) {
            persist();
        }
    }

    private void apply(SimWorld sw, World w, Long2IntOpenHashMap want) {
        Long2IntOpenHashMap had = placed.computeIfAbsent(w, k -> new Long2IntOpenHashMap());
        if (had.isEmpty() && want.isEmpty()) {
            return;
        }
        ServerLevel wl = ((CraftWorld) w).getHandle();
        for (Long2IntMap.Entry e : new ArrayList<>(had.long2IntEntrySet())) {
            long k = e.getLongKey();
            if (!want.containsKey(k)) {
                if (sw == null || Cells.solid(sw, k) == null) {
                    lift(wl, k);
                } else {
                    plugin.engine.blocks.forget(wl, k, WorldBlocks.Owner.GLOW);
                }
                had.remove(k);
                changed = true;
            }
        }
        for (Long2IntMap.Entry e : want.long2IntEntrySet()) {
            long k = e.getLongKey();
            int lv = e.getIntValue();
            boolean mine = plugin.engine.blocks.owns(wl, k, WorldBlocks.Owner.GLOW);
            if (had.get(k) == lv && had.containsKey(k) && mine) {
                continue;
            }
            BlockPos bp = BlockPos.of(k);
            if (!wl.isLoaded(bp)) {
                continue;
            }
            BlockState cur = wl.getBlockState(bp);
            boolean ours = mine && cur.is(Blocks.LIGHT);
            boolean wet = cur.getFluidState().getType() == Fluids.WATER && (cur.is(Blocks.WATER) || ours && cur.getValue(BlockStateProperties.WATERLOGGED));
            if (!ours && !cur.isAir() && !cur.is(Blocks.WATER)) {
                continue;
            }
            if (cur.is(Blocks.WATER) && !wet) {
                continue;
            }
            if (!plugin.engine.blocks.put(wl, k, WorldBlocks.Owner.GLOW, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, lv).setValue(BlockStateProperties.WATERLOGGED, wet), FLAGS)) {
                continue;
            }
            had.put(k, lv);
            changed = true;
        }
    }

    private void lift(ServerLevel wl, long k) {
        BlockPos bp = BlockPos.of(k);
        if (!wl.isLoaded(bp)) {
            plugin.engine.blocks.forget(wl, k, WorldBlocks.Owner.GLOW);
            return;
        }
        BlockState cur = wl.getBlockState(bp);
        boolean wet = cur.is(Blocks.LIGHT) && cur.getValue(BlockStateProperties.WATERLOGGED);
        plugin.engine.blocks.take(wl, k, WorldBlocks.Owner.GLOW, wet ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), FLAGS);
    }

    public int count() {
        int n = 0;
        for (Long2IntOpenHashMap m : placed.values()) {
            n += m.size();
        }
        return n;
    }

    public void clearAll() {
        for (Map.Entry<World, Long2IntOpenHashMap> e : placed.entrySet()) {
            ServerLevel wl = ((CraftWorld) e.getKey()).getHandle();
            for (long k : e.getValue().keySet()) {
                lift(wl, k);
            }
            e.getValue().clear();
        }
        changed = true;
        persist();
    }

    private File file() {
        return new File(plugin.getDataFolder(), "lueurs.txt");
    }

    private void persist() {
        changed = false;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<World, Long2IntOpenHashMap> e : placed.entrySet()) {
            for (long k : e.getValue().keySet()) {
                BlockPos bp = BlockPos.of(k);
                sb.append(e.getKey().getName()).append(' ').append(e.getKey().getUID()).append(' ').append(bp.getX()).append(' ').append(bp.getY()).append(' ').append(bp.getZ()).append('\n');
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
        try {
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                String[] p = line.trim().split(" ");
                if (p.length == 5) {
                    World u = Bukkit.getWorld(p[0]);
                    if (u == null || !u.getUID().toString().equals(p[1])) {
                        continue;
                    }
                    p = new String[] {p[0], p[2], p[3], p[4]};
                }
                World w = p.length == 4 ? Bukkit.getWorld(p[0]) : null;
                if (w == null) {
                    continue;
                }
                ServerLevel wl = ((CraftWorld) w).getHandle();
                BlockPos bp = new BlockPos(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
                BlockState cur = wl.getBlockState(bp);
                if (cur.is(Blocks.LIGHT)) {
                    wl.setBlock(bp, cur.getValue(BlockStateProperties.WATERLOGGED) ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), FLAGS);
                }
            }
        } catch (Exception ignored) {
        }
        f.delete();
    }
}
