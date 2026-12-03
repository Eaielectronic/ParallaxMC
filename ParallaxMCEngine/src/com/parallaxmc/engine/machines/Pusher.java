package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.Cmd;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class Pusher {
    final Yard yard;

    Pusher(Yard yard) {
        this.yard = yard;
    }

    static final int PUSH_LIMIT = 12;

    double[] shove(Structure s, Long2IntOpenHashMap cells, Map<Long, BlockState> put, Map<Long, Byte> putOrient) {
        Direction face = null;
        List<long[]> fresh = new ArrayList<>();
        for (Map.Entry<Long, BlockState> en : put.entrySet()) {
            long key = en.getKey();
            if (cells.get(key) >= 0 || putOrient.containsKey(key)) {
                continue;
            }
            BlockState st = en.getValue();
            if (st.is(Blocks.PISTON_HEAD) && st.hasProperty(BlockStateProperties.FACING)) {
                face = st.getValue(BlockStateProperties.FACING);
            }
            fresh.add(new long[] {key});
        }
        if (face == null || fresh.isEmpty()) {
            return null;
        }
        ServerLevel world = s.world.level;
        Vector3f wd = s.quat().transform(new Vector3f(face.getStepX(), face.getStepY(), face.getStepZ()));
        float ax = Math.abs(wd.x), ay = Math.abs(wd.y), az = Math.abs(wd.z);
        int dx = ax >= ay && ax >= az ? (int) Math.signum(wd.x) : 0;
        int dy = dx == 0 && ay >= az ? (int) Math.signum(wd.y) : 0;
        int dz = dx == 0 && dy == 0 ? (int) Math.signum(wd.z) : 0;
        double[] c = new double[3];
        List<BlockPos> hit = new ArrayList<>();
        Set<Structure> kicked = new HashSet<>();
        for (long[] f : fresh) {
            long key = f[0];
            Structure.localToWorld(Structure.kx(key) + 0.5f - s.comX, Structure.ky(key) + 0.5f - s.comY, Structure.kz(key) + 0.5f - s.comZ, s.px, s.py, s.pz, s.qx, s.qy, s.qz, s.qw, c);
            BlockPos bp = BlockPos.containing(c[0], c[1], c[2]);
            if (blocking(world, bp)) {
                hit.add(bp);
            } else {
                Structure o = yard.plugin.engine.occupant(s.world, c[0], c[1], c[2], wd.x, wd.y, wd.z, s);
                if (o != null && kicked.add(o)) {
                    yard.plugin.engine.kick(s.world, c[0], c[1], c[2], wd.x, wd.y, wd.z, s);
                }
            }
        }
        if (hit.isEmpty()) {
            return null;
        }
        boolean square = Math.max(Math.max(ax, ay), az) > 0.999f;
        if (square && pushWorld(s, world, hit, dx, dy, dz)) {
            return new double[0];
        }
        return new double[] {-dx, -dy, -dz};
    }

    boolean blocking(ServerLevel world, BlockPos bp) {
        BlockState st = world.getBlockStateIfLoaded(bp);
        if (st == null || st.isAir() || st.canBeReplaced()) {
            return false;
        }
        if (yard.plugin.engine.cells.phantom(world.getWorld(), bp.asLong())) {
            return false;
        }
        return !st.getCollisionShape(world, bp).isEmpty();
    }

    boolean pushWorld(Structure s, ServerLevel world, List<BlockPos> hit, int dx, int dy, int dz) {
        LongOpenHashSet moving = new LongOpenHashSet();
        List<BlockPos> order = new ArrayList<>();
        List<BlockPos> broken = new ArrayList<>();
        for (BlockPos start : hit) {
            BlockPos at = start;
            while (true) {
                BlockState st = world.getBlockStateIfLoaded(at);
                if (st == null) {
                    return false;
                }
                if (st.isAir() || yard.plugin.engine.cells.phantom(world.getWorld(), at.asLong())) {
                    break;
                }
                Enum<?> r = st.getPistonPushReaction();
                if (st.canBeReplaced() || "DESTROY".equals(r.name())) {
                    broken.add(at);
                    break;
                }
                if ("BLOCK".equals(r.name()) || st.getDestroySpeed(world, at) < 0 || st.hasBlockEntity() || st.is(Blocks.OBSIDIAN) || st.is(Blocks.CRYING_OBSIDIAN)) {
                    return false;
                }
                if (yard.plugin.engine.cells.solid(world.getWorld(), at.asLong()) != null) {
                    return false;
                }
                if (moving.add(at.asLong())) {
                    order.add(at);
                }
                if (moving.size() > PUSH_LIMIT) {
                    return false;
                }
                at = at.offset(dx, dy, dz);
            }
        }
        order.sort((a, b) -> Integer.compare(b.getX() * dx + b.getY() * dy + b.getZ() * dz, a.getX() * dx + a.getY() * dy + a.getZ() * dz));
        for (BlockPos bp : broken) {
            world.destroyBlock(bp, true);
        }
        for (BlockPos from : order) {
            BlockState st = world.getBlockState(from);
            BlockPos to = from.offset(dx, dy, dz);
            world.setBlock(to, st, 3);
            if (!moving.contains(from.offset(-dx, -dy, -dz).asLong())) {
                world.setBlock(from, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        for (BlockPos from : order) {
            yard.plugin.engine.markDirty(world.getWorld(), from.getX(), from.getY(), from.getZ());
            BlockPos to = from.offset(dx, dy, dz);
            yard.plugin.engine.markDirty(world.getWorld(), to.getX(), to.getY(), to.getZ());
        }
        world.playSound(null, order.isEmpty() ? hit.get(0) : order.get(0), SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.5f, 0.7f);
        return true;
    }

    void recoil(Structure s, double[] back) {
        Structure m = s.current();
        Structure t = m.world.bodies.containsKey(m.id) ? m : null;
        if (t == null) {
            return;
        }
        double[] o = new double[3];
        Structure.localToWorld(-s.comX, -s.comY, -s.comZ, s.px, s.py, s.pz, s.qx, s.qy, s.qz, s.qw, o);
        Quaternionf q = s.quat();
        t.world.cmd().body(Cmd.BODY_TELEPORT, t.id).f64(o[0] + back[0]).f64(o[1] + back[1]).f64(o[2] + back[2]).f32(q.x).f32(q.y).f32(q.z).f32(q.w);
        t.world.world.playSound(new Location(t.world.world, o[0], o[1], o[2]), Sound.BLOCK_PISTON_EXTEND, 0.6f, 0.6f);
    }

}
