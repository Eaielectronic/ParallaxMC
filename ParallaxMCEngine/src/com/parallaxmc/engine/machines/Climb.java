package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.VertexHooks;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Input;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

final class Climb {
    private static final double UP = 0.2;
    private static final double DOWN = -0.15;

    private Climb() {
    }

    static boolean handles(BlockState st) {
        return st.is(BlockTags.CLIMBABLE) || st.getBlock() instanceof WebBlock;
    }

    static boolean apply(BlockState st, LivingEntity le, boolean moved, VertexHooks hooks) {
        if (le instanceof Player p && p.isFlying()) {
            return false;
        }
        Vector v = le.getVelocity();
        if (st.getBlock() instanceof WebBlock) {
            le.setVelocity(v.setX(v.getX() * 0.25).setY(v.getY() * 0.05).setZ(v.getZ() * 0.25));
            le.setFallDistance(0f);
            return true;
        }
        Input in = le instanceof Player p ? p.getCurrentInput() : null;
        if (le instanceof Player p && hooks != null) {
            hooks.hold(p, 3);
        }
        boolean push = in != null ? in.isForward() || in.isBackward() || in.isLeft() || in.isRight() : moved;
        boolean jump = in != null && in.isJump();
        boolean sneak = in != null ? in.isSneak() : le.isSneaking();
        double y;
        if (st.getBlock() instanceof ScaffoldingBlock) {
            y = jump ? UP : sneak ? DOWN : 0;
        } else if (push || jump) {
            y = UP;
        } else if (sneak) {
            y = 0;
        } else {
            y = DOWN;
        }
        le.setVelocity(v.setY(y));
        le.setFallDistance(0f);
        return true;
    }
}
