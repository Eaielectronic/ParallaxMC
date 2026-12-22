package com.parallaxmc.engine.nms;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

final class StructureWalk extends WalkNodeEvaluator {
    @Override
    public void prepare(PathNavigationRegion region, Mob mob) {
        super.prepare(region, mob);
        if (near(mob)) {
            currentContext = new Context(new View(region, (ServerLevel) mob.level()), mob);
        }
    }

    @Override
    public PathType getPathType(Mob mob, BlockPos pos) {
        if (!near(mob)) {
            return super.getPathType(mob, pos);
        }
        ServerLevel level = (ServerLevel) mob.level();
        return getPathType(new Context(new View(level, level), mob), pos.getX(), pos.getY(), pos.getZ());
    }

    private static boolean near(Mob mob) {
        return MobPaths.ground.near((ServerLevel) mob.level(), mob.getBlockX(), mob.getBlockZ());
    }

    private static PathType typeOf(BlockGetter view, BlockPos pos) {
        return getPathTypeFromState(view, pos);
    }

    private static final class Context extends PathfindingContext {
        private final View view;
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        Context(View view, Mob mob) {
            super(view, mob);
            this.view = view;
        }

        @Override
        public PathType getPathTypeFromState(int x, int y, int z) {
            return view.over(x, y, z) == null ? super.getPathTypeFromState(x, y, z) : typeOf(view, pos.set(x, y, z));
        }
    }

    private static final class View implements CollisionGetter {
        private static final BlockState NONE = Blocks.AIR.defaultBlockState();
        private final CollisionGetter world;
        private final ServerLevel level;
        private final Long2ObjectOpenHashMap<BlockState> seen = new Long2ObjectOpenHashMap<>();

        View(CollisionGetter world, ServerLevel level) {
            this.world = world;
            this.level = level;
        }

        BlockState over(int x, int y, int z) {
            long k = BlockPos.asLong(x, y, z);
            BlockState st = seen.get(k);
            if (st == null) {
                st = MobPaths.ground.at(level, x, y, z);
                seen.put(k, st == null ? NONE : st);
            }
            return st == NONE ? null : st;
        }

        private BlockState over(BlockPos p) {
            return over(p.getX(), p.getY(), p.getZ());
        }

        @Override
        public BlockState getBlockState(BlockPos p) {
            BlockState st = over(p);
            return st == null ? world.getBlockState(p) : st;
        }

        @Override
        public BlockState getBlockStateIfLoaded(BlockPos p) {
            BlockState st = over(p);
            return st == null ? world.getBlockStateIfLoaded(p) : st;
        }

        @Override
        public FluidState getFluidState(BlockPos p) {
            return getBlockState(p).getFluidState();
        }

        @Override
        public FluidState getFluidIfLoaded(BlockPos p) {
            BlockState st = over(p);
            return st == null ? world.getFluidIfLoaded(p) : st.getFluidState();
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos p) {
            return over(p) == null ? world.getBlockEntity(p) : null;
        }

        @Override
        public WorldBorder getWorldBorder() {
            return world.getWorldBorder();
        }

        @Override
        public BlockGetter getChunkForCollisions(int x, int z) {
            return world.getChunkForCollisions(x, z);
        }

        @Override
        public List<VoxelShape> getEntityCollisions(Entity e, AABB box) {
            return world.getEntityCollisions(e, box);
        }

        @Override
        public int getHeight() {
            return world.getHeight();
        }

        @Override
        public int getMinY() {
            return world.getMinY();
        }

        @Override
        public boolean noCollision(Entity e, AABB box) {
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int x = (int) Math.floor(box.minX); x <= (int) Math.floor(box.maxX); x++) {
                for (int y = (int) Math.floor(box.minY) - 1; y <= (int) Math.floor(box.maxY); y++) {
                    for (int z = (int) Math.floor(box.minZ); z <= (int) Math.floor(box.maxZ); z++) {
                        BlockState st = over(x, y, z);
                        if (st == null) {
                            continue;
                        }
                        for (AABB a : st.getCollisionShape(this, p.set(x, y, z)).toAabbs()) {
                            if (a.move(x, y, z).intersects(box)) {
                                return false;
                            }
                        }
                    }
                }
            }
            return world.noCollision(e, box);
        }
    }
}
