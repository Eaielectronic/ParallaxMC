package com.parallaxmc.engine;

import com.parallaxmc.engine.nms.Terrain;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class WorldBlocks {
    public enum Owner {
        PROXY,
        SIGN,
        BED,
        SHADOW,
        GLOW
    }

    private record Claim(Owner owner, BlockState state) {
    }

    private static final int EVICT = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private final Engine engine;
    private final Map<ServerLevel, Long2ObjectOpenHashMap<Claim>> claims = new IdentityHashMap<>();

    WorldBlocks(Engine engine) {
        this.engine = engine;
    }

    public Owner owner(ServerLevel wl, long k) {
        Claim c = claim(wl, k);
        return c == null ? null : c.owner;
    }

    public boolean owns(ServerLevel wl, long k, Owner who) {
        return owner(wl, k) == who;
    }

    public boolean evict(ServerLevel wl, long k, Owner who) {
        Claim c = claim(wl, k);
        if (c == null || c.owner == who) {
            return true;
        }
        if (c.owner.ordinal() < who.ordinal()) {
            return false;
        }
        if (c.owner == Owner.SHADOW && engine.shadows != null) {
            engine.shadows.lift(wl.getWorld(), k);
        }
        BlockState cur = wl.getBlockState(BlockPos.of(k));
        boolean wet = cur.hasProperty(BlockStateProperties.WATERLOGGED) && cur.getValue(BlockStateProperties.WATERLOGGED);
        take(wl, k, c.owner, wet ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), EVICT);
        return true;
    }

    public boolean put(ServerLevel wl, long k, Owner who, BlockState st, int flags) {
        if (!evict(wl, k, who)) {
            return false;
        }
        Terrain.ghost(wl, k, true);
        wl.setBlock(BlockPos.of(k), st, flags);
        claims.computeIfAbsent(wl, x -> new Long2ObjectOpenHashMap<>()).put(k, new Claim(who, st));
        return true;
    }

    public boolean take(ServerLevel wl, long k, Owner who, BlockState restore, int flags) {
        return take(wl, k, who, restore, flags, false);
    }

    public boolean take(ServerLevel wl, long k, Owner who, BlockState restore, int flags, boolean anyState) {
        Claim c = claim(wl, k);
        if (c == null || c.owner != who) {
            return false;
        }
        forget(wl, k, who);
        BlockPos bp = BlockPos.of(k);
        BlockState cur = wl.getBlockState(bp);
        if (anyState ? cur.getBlock() != c.state.getBlock() : cur != c.state) {
            return false;
        }
        if (c.state.hasBlockEntity()) {
            wl.removeBlockEntity(bp);
        }
        wl.setBlock(bp, restore, flags);
        return true;
    }

    public void forget(ServerLevel wl, long k, Owner who) {
        Long2ObjectOpenHashMap<Claim> m = claims.get(wl);
        Claim c = m == null ? null : m.get(k);
        if (c == null || c.owner != who) {
            return;
        }
        m.remove(k);
        Terrain.ghost(wl, k, false);
    }

    public void forget(ServerLevel wl) {
        claims.remove(wl);
        Terrain.forget(wl);
    }

    private Claim claim(ServerLevel wl, long k) {
        Long2ObjectOpenHashMap<Claim> m = claims.get(wl);
        return m == null ? null : m.get(k);
    }
}
