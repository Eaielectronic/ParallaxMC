package com.parallaxmc.engine.nms;

import java.lang.reflect.Field;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Entity;

public final class MobPaths {
    public interface Solid {
        boolean at(ServerLevel level, int x, int y, int z);
    }

    private static Solid solid;
    private static Field finder;
    private static Field evaluator;
    private static boolean broken;

    private MobPaths() {
    }

    public static void install(Solid s) {
        solid = s;
    }

    public static void adopt(Entity e) {
        if (broken || solid == null || !(((CraftEntity) e).getHandle() instanceof Mob m)) {
            return;
        }
        PathNavigation nav = m.getNavigation();
        NodeEvaluator old = nav.getNodeEvaluator();
        if (old == null || old.getClass() != WalkNodeEvaluator.class) {
            return;
        }
        try {
            if (finder == null) {
                finder = field(PathFinder.class);
                evaluator = field(NodeEvaluator.class);
            }
            Walk walk = new Walk();
            walk.setCanPassDoors(old.canPassDoors());
            walk.setCanOpenDoors(old.canOpenDoors());
            walk.setCanFloat(old.canFloat());
            walk.setCanWalkOverFences(old.canWalkOverFences());
            nav.stop();
            evaluator.set(nav, walk);
            finder.set(nav, new PathFinder(walk, visits(nav.pathFinder)));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            broken = true;
        }
    }

    private static Field visits;

    private static int visits(PathFinder f) throws ReflectiveOperationException {
        if (visits == null) {
            for (Field c : PathFinder.class.getDeclaredFields()) {
                if (c.getType() == int.class && !java.lang.reflect.Modifier.isStatic(c.getModifiers())) {
                    c.setAccessible(true);
                    visits = c;
                }
            }
        }
        return visits.getInt(f);
    }

    private static Field field(Class<?> type) throws NoSuchFieldException {
        for (Field f : PathNavigation.class.getDeclaredFields()) {
            if (f.getType() == type) {
                f.setAccessible(true);
                return f;
            }
        }
        throw new NoSuchFieldException(type.getSimpleName());
    }

    static final class Walk extends WalkNodeEvaluator {
        @Override
        public PathType getPathType(PathfindingContext context, int x, int y, int z) {
            if (mob != null && mob.level() instanceof ServerLevel level && solid.at(level, x, y, z)) {
                return PathType.BLOCKED;
            }
            return super.getPathType(context, x, y, z);
        }
    }
}
