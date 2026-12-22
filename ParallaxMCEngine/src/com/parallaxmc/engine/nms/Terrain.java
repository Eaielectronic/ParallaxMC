package com.parallaxmc.engine.nms;

import com.parallaxmc.engine.physics.Cmd;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2ByteOpenHashMap;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.BitStorage;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class Terrain {
    public static final byte AIR = 0;
    public static final byte SOLID = 1;
    public static final byte WATER = 2;
    public static final byte SLAB_LOW = 3;
    public static final byte SLAB_HIGH = 4;
    public static final byte LAVA = 5;

    private static final Reference2ByteOpenHashMap<BlockState> CLASSES = new Reference2ByteOpenHashMap<>();
    private static final byte[] BUF = new byte[4096];

    private Terrain() {
    }

    private static final Map<Object, LongOpenHashSet> GHOSTS = new IdentityHashMap<>();
    private static final Map<Object, Long2IntOpenHashMap> GHOST_SECTIONS = new IdentityHashMap<>();

    public static void ghost(ServerLevel level, long pos, boolean add) {
        LongOpenHashSet g = GHOSTS.computeIfAbsent(level, k -> new LongOpenHashSet());
        Long2IntOpenHashMap sec = GHOST_SECTIONS.computeIfAbsent(level, k -> new Long2IntOpenHashMap());
        long sk = SectionPos.asLong(BlockPos.getX(pos) >> 4, BlockPos.getY(pos) >> 4, BlockPos.getZ(pos) >> 4);
        if (add) {
            if (g.add(pos)) {
                sec.addTo(sk, 1);
            }
        } else if (g.remove(pos)) {
            if (sec.addTo(sk, -1) <= 1) {
                sec.remove(sk);
            }
        }
    }

    public static void forget(ServerLevel level) {
        GHOSTS.remove(level);
        GHOST_SECTIONS.remove(level);
    }

    public static boolean ghosted(ServerLevel level, long pos) {
        LongOpenHashSet g = GHOSTS.get(level);
        return g != null && g.contains(pos);
    }

    private static LongOpenHashSet ghostsIn(ServerLevel level, int sx, int sy, int sz) {
        Long2IntOpenHashMap sec = GHOST_SECTIONS.get(level);
        if (sec == null || !sec.containsKey(SectionPos.asLong(sx, sy, sz))) {
            return null;
        }
        return GHOSTS.get(level);
    }

    public static byte classify(BlockState s) {
        byte c = CLASSES.getOrDefault(s, (byte) -1);
        if (c >= 0) {
            return c;
        }
        c = compute(s);
        CLASSES.put(s, c);
        return c;
    }

    private static byte compute(BlockState s) {
        if (s.isAir()) {
            return AIR;
        }
        VoxelShape shape;
        try {
            shape = s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (RuntimeException e) {
            shape = null;
        }
        FluidState f = s.getFluidState();
        byte fluid = AIR;
        if (!f.isEmpty()) {
            fluid = f.getType().isSame(Fluids.WATER) ? WATER : f.getType().isSame(Fluids.LAVA) ? LAVA : AIR;
        }
        if (shape == null || shape.isEmpty()) {
            return fluid;
        }
        if (s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
            return SOLID;
        }
        AABB b = shape.bounds();
        double h = b.maxY - b.minY;
        boolean wide = b.maxX - b.minX > 0.99 && b.maxZ - b.minZ > 0.99;
        if (wide && b.minY < 0.01 && b.maxY <= 0.51) {
            return h < 0.2 ? fluid : SLAB_LOW;
        }
        if (wide && b.minY >= 0.49 && b.maxY > 0.99) {
            return SLAB_HIGH;
        }
        if (h >= 0.5 || b.maxY > 0.9) {
            return SOLID;
        }
        return fluid != AIR ? fluid : (h >= 0.2 ? SLAB_LOW : AIR);
    }

    public static boolean encode(ServerLevel level, int sx, int sy, int sz, Cmd out) {
        int minS = level.getMinSectionY();
        int maxS = level.getMaxSectionY();
        if (sy < minS) {
            out.u8(Cmd.SECTION).i32(sx).i32(sy).i32(sz).u8(0).u8(SOLID);
            return true;
        }
        if (sy > maxS) {
            out.u8(Cmd.SECTION).i32(sx).i32(sy).i32(sz).u8(0).u8(AIR);
            return true;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(sx, sz);
        if (chunk == null) {
            return false;
        }
        LevelChunkSection sec = chunk.getSection(chunk.getSectionIndexFromSectionY(sy));
        LongOpenHashSet ghosts = ghostsIn(level, sx, sy, sz);
        if (sec == null || sec.hasOnlyAir() || !sec.maybeHas(st -> classify(st) != AIR)) {
            out.u8(Cmd.SECTION).i32(sx).i32(sy).i32(sz).u8(0).u8(AIR);
            return true;
        }
        if (ghosts == null && !sec.maybeHas(st -> classify(st) != SOLID)) {
            out.u8(Cmd.SECTION).i32(sx).i32(sy).i32(sz).u8(0).u8(SOLID);
            return true;
        }
        if (ghosts == null && !sec.maybeHas(st -> classify(st) != WATER)) {
            out.u8(Cmd.SECTION).i32(sx).i32(sy).i32(sz).u8(0).u8(WATER);
            return true;
        }
        byte first = -1;
        boolean uniform = true;
        int i = 0;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    byte c = ghosts != null && ghosts.contains(BlockPos.asLong(sx * 16 + x, sy * 16 + y, sz * 16 + z)) ? AIR : classify(sec.getBlockState(x, y, z));
                    BUF[i++] = c;
                    if (first < 0) {
                        first = c;
                    } else if (c != first) {
                        uniform = false;
                    }
                }
            }
        }
        if (uniform) {
            out.u8(Cmd.SECTION).i32(sx).i32(sy).i32(sz).u8(0).u8(first);
        } else {
            out.u8(Cmd.SECTION).i32(sx).i32(sy).i32(sz).u8(1).bytes(BUF);
        }
        return true;
    }

    public static boolean fluidWithin(ServerLevel level, double x, double y, double z, double r) {
        int y0 = Math.max(level.getMinSectionY(), SectionPos.blockToSectionCoord(y - r)), y1 = Math.min(level.getMaxSectionY(), SectionPos.blockToSectionCoord(y + r));
        for (int sx = SectionPos.blockToSectionCoord(x - r); sx <= SectionPos.blockToSectionCoord(x + r); sx++) {
            for (int sz = SectionPos.blockToSectionCoord(z - r); sz <= SectionPos.blockToSectionCoord(z + r); sz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(sx, sz);
                if (chunk == null) {
                    continue;
                }
                for (int sy = y0; sy <= y1; sy++) {
                    if (chunk.getSection(chunk.getSectionIndexFromSectionY(sy)).hasFluid()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static int hash(ServerLevel level, int sx, int sy, int sz) {
        if (sy < level.getMinSectionY() || sy > level.getMaxSectionY()) {
            return 0;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(sx, sz);
        if (chunk == null) {
            return Integer.MIN_VALUE;
        }
        LevelChunkSection sec = chunk.getSection(chunk.getSectionIndexFromSectionY(sy));
        if (sec == null || sec.hasOnlyAir()) {
            return 0;
        }
        LongOpenHashSet ghosts = ghostsIn(level, sx, sy, sz);
        int fast = raw(sec);
        if (fast != Integer.MIN_VALUE) {
            if (ghosts == null) {
                return fast;
            }
            int mixed = fast * 31 + 0x5bd1e995 * (1 + GHOST_SECTIONS.get(level).get(SectionPos.asLong(sx, sy, sz)));
            return mixed == Integer.MIN_VALUE || mixed == 0 ? 3 : mixed;
        }
        int h = 1;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    h = h * 31 + (ghosts != null && ghosts.contains(BlockPos.asLong(sx * 16 + x, sy * 16 + y, sz * 16 + z)) ? AIR : classify(sec.getBlockState(x, y, z)));
                }
            }
        }
        return h == Integer.MIN_VALUE ? 1 : h;
    }

    private static final Field DATA = field(PalettedContainer.class, "data");
    private static Method storageOf;
    private static Method paletteOf;
    private static boolean rawBroken;
    private static final int RAW_PALETTE = 256;

    private static Field field(Class<?> c, String name) {
        try {
            Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static int raw(LevelChunkSection sec) {
        if (rawBroken || DATA == null) {
            return Integer.MIN_VALUE;
        }
        try {
            Object data = DATA.get(sec.getStates());
            if (storageOf == null) {
                storageOf = data.getClass().getDeclaredMethod("storage");
                storageOf.setAccessible(true);
                paletteOf = data.getClass().getDeclaredMethod("palette");
                paletteOf.setAccessible(true);
            }
            BitStorage storage = (BitStorage) storageOf.invoke(data);
            @SuppressWarnings("unchecked")
            Palette<BlockState> palette = (Palette<BlockState>) paletteOf.invoke(data);
            int h = 7 + storage.getBits();
            for (long v : storage.getRaw()) {
                h = h * 31 + Long.hashCode(v);
            }
            int size = palette.getSize();
            for (int i = 0; i < (size > RAW_PALETTE ? 0 : size); i++) {
                h = h * 31 + classify(palette.valueFor(i)) * 131 + System.identityHashCode(palette.valueFor(i));
            }
            return h == Integer.MIN_VALUE || h == 0 ? 2 : h;
        } catch (ReflectiveOperationException | RuntimeException e) {
            rawBroken = true;
            return Integer.MIN_VALUE;
        }
    }

    public static float friction(ServerLevel level, double x, double y, double z) {
        BlockState s = level.getBlockStateIfLoaded(BlockPos.containing(x, y - 0.5000001, z));
        return s == null ? 0.6f : s.getBlock().getFriction();
    }
}
