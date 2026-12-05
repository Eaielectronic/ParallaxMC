package com.parallaxmc.engine.nms.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.state.BlockState;

final class BedModern {
    private BedModern() {
    }

    static BlockCompat.Rule rule(BlockState st, ServerLevel level, BlockPos pos) {
        BedRule r = ((AbstractBedBlock) st.getBlock()).getBedRule(level, pos);
        return new BlockCompat.Rule(r.destroyOnUse(), r.destroyOnLeave(), r.canSleep(level), r.canSetSpawn(level), r.errorMessage());
    }

    static String strawLeave() {
        return SoundEvents.STRAW_BED_BREAK_LEAVE.location().toString();
    }
}
