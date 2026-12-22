package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Feel {
    private static final double REACH = 1.5;
    private static final float UPRIGHT = (float) Math.cos(Math.toRadians(2));
    private static final double TURN = 2.0;
    private static final double SOLE = 0.05;

    private static Set<UUID> inside = new HashSet<>();
    private Set<UUID> next = new HashSet<>();
    private final Yard yard;
    private final Map<UUID, Long2ObjectOpenHashMap<BlockData>> shown = new HashMap<>();
    private final Map<UUID, Long2ObjectOpenHashMap<BlockData>> want = new HashMap<>();

    Feel(Yard yard) {
        this.yard = yard;
    }

    public static boolean climbing(UUID id) {
        return inside.contains(id);
    }

    static boolean feels(BlockState st) {
        return st.is(BlockTags.CLIMBABLE) || st.getBlock() instanceof WebBlock || st.getBlock() instanceof PowderSnowBlock;
    }

    public static Rotation turn(Structure s) {
        Quaternionf q = s.quat();
        Vector3f up = q.transform(new Vector3f(0, 1, 0));
        if (up.y < UPRIGHT) {
            return null;
        }
        Vector3f f = q.transform(new Vector3f(0, 0, 1));
        double a = Math.toDegrees(Math.atan2(-f.x, f.z));
        long k = Math.round(a / 90.0);
        if (Math.abs(a - k * 90.0) > TURN) {
            return null;
        }
        return switch ((int) Math.floorMod(k, 4)) {
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    boolean offer(Structure s, int i, Player p, double[] c) {
        Rotation r = turn(s);
        if (r == null) {
            return false;
        }
        s.center(i, c);
        BoundingBox b = p.getBoundingBox().expand(REACH);
        if (!b.contains(c[0], c[1], c[2])) {
            return true;
        }
        int x = (int) Math.floor(c[0]), y = (int) Math.floor(c[1]), z = (int) Math.floor(c[2]);
        World w = s.world.world;
        if (!w.getBlockAt(x, y, z).getType().isAir()) {
            return false;
        }
        Long2ObjectOpenHashMap<BlockData> show = want.computeIfAbsent(p.getUniqueId(), k -> new Long2ObjectOpenHashMap<>());
        BlockData look = CraftBlockData.createData(s.states[i].rotate(r));
        show.put(BlockPos.asLong(x, y, z), look);
        Location feet = p.getLocation();
        boolean column = feet.getBlockX() == x && feet.getBlockZ() == z;
        if (column && feet.getBlockY() == y - 1 && feet.getY() >= c[1] - 0.5 - SOLE && w.getBlockAt(x, y - 1, z).getType().isAir()) {
            show.put(BlockPos.asLong(x, y - 1, z), look);
        }
        if (p.getBoundingBox().expand(0.05).overlaps(new BoundingBox(x, y, z, x + 1, y + 1, z + 1))) {
            next.add(p.getUniqueId());
        }
        ServerPlayer sp = ((CraftPlayer) p).getHandle();
        sp.fallDistance = 0;
        if (yard.plugin.engine.aboveGround != null) {
            yard.plugin.engine.aboveGround.set(sp.connection, 0);
        }
        return true;
    }

    void flush(Iterable<? extends Player> players) {
        for (Player p : players) {
            UUID id = p.getUniqueId();
            Long2ObjectOpenHashMap<BlockData> now = want.remove(id);
            Long2ObjectOpenHashMap<BlockData> had = shown.get(id);
            if (now == null && had == null) {
                continue;
            }
            if (now == null) {
                now = new Long2ObjectOpenHashMap<>();
            }
            World w = p.getWorld();
            if (had != null) {
                for (Long2ObjectMap.Entry<BlockData> e : had.long2ObjectEntrySet()) {
                    if (!now.containsKey(e.getLongKey())) {
                        BlockPos bp = BlockPos.of(e.getLongKey());
                        p.sendBlockChange(new Location(w, bp.getX(), bp.getY(), bp.getZ()), w.getBlockAt(bp.getX(), bp.getY(), bp.getZ()).getBlockData());
                    }
                }
            }
            for (Long2ObjectMap.Entry<BlockData> e : now.long2ObjectEntrySet()) {
                BlockData old = had == null ? null : had.get(e.getLongKey());
                if (old == null || !old.equals(e.getValue())) {
                    BlockPos bp = BlockPos.of(e.getLongKey());
                    p.sendBlockChange(new Location(w, bp.getX(), bp.getY(), bp.getZ()), e.getValue());
                }
            }
            if (now.isEmpty()) {
                shown.remove(id);
            } else {
                shown.put(id, now);
            }
        }
        want.clear();
        inside = next;
        next = new HashSet<>();
        shown.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
    }
}
