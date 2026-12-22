package com.parallaxmc.engine.nms;

import com.parallaxmc.engine.Structure;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

public final class MobPaths {
    public interface Ground {
        boolean near(ServerLevel level, int x, int z);

        BlockState at(ServerLevel level, int x, int y, int z);
    }

    private record Key(Class<?> owner, Class<?> type) {
    }

    private static final int DROP = 32;
    private static final int STALE = 400;
    private static final Map<Key, List<Field>> FIELDS = new HashMap<>();
    static Ground ground;
    private static boolean broken;

    private MobPaths() {
    }

    public static void install(Ground g) {
        ground = g;
    }

    public static void adopt(Mob m) {
        PathNavigation old = m.getNavigation();
        if (broken || ground == null || old.getClass() != GroundPathNavigation.class || old.getNodeEvaluator().getClass() != WalkNodeEvaluator.class) {
            return;
        }
        try {
            Nav nav = new Nav(m, m.level());
            copy(PathNavigation.class, old, nav);
            copy(GroundPathNavigation.class, old, nav);
            NodeEvaluator from = old.getNodeEvaluator(), to = nav.getNodeEvaluator();
            to.setCanPassDoors(from.canPassDoors());
            to.setCanOpenDoors(from.canOpenDoors());
            to.setCanFloat(from.canFloat());
            to.setCanWalkOverFences(from.canWalkOverFences());
            nav.updatePathfinderMaxVisitedNodes();
            nav.stop();
            swap(m, old, nav);
            for (Field f : fields(m.getClass(), GoalSelector.class)) {
                for (WrappedGoal g : ((GoalSelector) f.get(m)).getAvailableGoals()) {
                    swap(g.getGoal(), old, nav);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            broken = true;
            org.bukkit.Bukkit.getLogger().warning("[ParallaxMC] mobs keep the vanilla navigation: " + ex);
        }
    }

    public static void follow(Mob m, Structure s) {
        if (m.getNavigation() instanceof Nav nav) {
            nav.follow(s);
        }
    }

    private static void copy(Class<?> type, Object from, Object to) throws IllegalAccessException {
        for (Field f : type.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) && !Modifier.isFinal(f.getModifiers()) && !NodeEvaluator.class.isAssignableFrom(f.getType())) {
                f.setAccessible(true);
                f.set(to, f.get(from));
            }
        }
    }

    private static void swap(Object holder, PathNavigation old, PathNavigation nav) throws IllegalAccessException {
        for (Field f : fields(holder.getClass(), PathNavigation.class)) {
            if (f.get(holder) == old) {
                f.set(holder, nav);
            }
        }
    }

    private static List<Field> fields(Class<?> owner, Class<?> type) {
        return FIELDS.computeIfAbsent(new Key(owner, type), k -> {
            List<Field> out = new ArrayList<>(2);
            for (Class<?> c = owner; c != null && c != Object.class && c != Entity.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers()) && type.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        out.add(f);
                    }
                }
            }
            return out;
        });
    }

    static final class Nav extends GroundPathNavigation {
        private final double[] at = new double[3];
        private Path followed;
        private Structure carrier;
        private double[] nodes;
        private int since;

        Nav(Mob mob, Level level) {
            super(mob, level);
        }

        @Override
        protected PathFinder createPathFinder(int maxVisitedNodes) {
            nodeEvaluator = new StructureWalk();
            return new PathFinder(nodeEvaluator, maxVisitedNodes);
        }

        @Override
        public boolean isStableDestination(BlockPos pos) {
            return floor(pos.getX(), pos.getY() - 1, pos.getZ()) || super.isStableDestination(pos);
        }

        @Override
        public Path createPath(BlockPos pos, Entity entity, int reachRange) {
            BlockPos on = onStructure(pos);
            return on == null ? super.createPath(pos, entity, reachRange) : createPath(java.util.Set.of(on), entity, 8, false, reachRange);
        }

        private boolean floor(int x, int y, int z) {
            BlockState st = ground.at((ServerLevel) level, x, y, z);
            return st != null && st.isSolid();
        }

        private BlockPos onStructure(BlockPos pos) {
            if (!ground.near((ServerLevel) level, pos.getX(), pos.getZ())) {
                return null;
            }
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            if (floor(x, y, z)) {
                do {
                    y++;
                } while (floor(x, y, z));
                return new BlockPos(x, y, z);
            }
            BlockPos.MutableBlockPos below = new BlockPos.MutableBlockPos();
            for (int k = 1; k <= DROP; k++) {
                if (floor(x, y - k, z)) {
                    return new BlockPos(x, y - k + 1, z);
                }
                if (!level.getBlockState(below.set(x, y - k, z)).isAir()) {
                    return null;
                }
            }
            return null;
        }

        void follow(Structure s) {
            if (path == null || path.isDone()) {
                followed = null;
                return;
            }
            if (path != followed || s != carrier) {
                followed = path;
                carrier = s;
                since = tick;
                nodes = new double[path.getNodeCount() * 3];
                for (int i = 0; i < path.getNodeCount(); i++) {
                    Node n = path.getNode(i);
                    s.localGridOfWorld(n.x + 0.5, n.y + 0.5, n.z + 0.5, at);
                    System.arraycopy(at, 0, nodes, i * 3, 3);
                }
                return;
            }
            int next = path.getNextNodeIndex();
            place(s, next);
            Node now = path.getNode(next);
            if ((int) Math.floor(at[0]) == now.x && (int) Math.floor(at[1]) == now.y && (int) Math.floor(at[2]) == now.z) {
                return;
            }
            if (tick - since > STALE) {
                stop();
                return;
            }
            for (int i = next; i < path.getNodeCount(); i++) {
                place(s, i);
                path.replaceNode(i, path.getNode(i).cloneAndMove((int) Math.floor(at[0]), (int) Math.floor(at[1]), (int) Math.floor(at[2])));
            }
        }

        private void place(Structure s, int i) {
            s.worldOfLocalGrid((float) nodes[i * 3], (float) nodes[i * 3 + 1], (float) nodes[i * 3 + 2], at);
        }
    }
}
