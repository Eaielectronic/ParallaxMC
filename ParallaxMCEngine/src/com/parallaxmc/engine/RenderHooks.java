package com.parallaxmc.engine;

import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.player.Session;
import java.util.BitSet;
import java.util.List;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

public interface RenderHooks {
    RenderHooks NONE = new RenderHooks() {
    };

    default void worldCreated(SimWorld sw) {
    }

    default void prepare(SimWorld sw) {
    }

    default void player(SimWorld sw, Session v, Player p) {
    }

    default void housekeeping(SimWorld sw) {
    }

    default void blockChanged(World w, int x, int y, int z) {
    }

    default void removed(Structure s) {
    }

    default void landed(Structure s, int light) {
    }

    default void voxelChanged(Structure s, int idx) {
    }

    default void lid(Structure s, int idx, boolean open) {
    }

    default void rebuilt(Structure old, Structure main, BitSet gone, short[] addAt, BlockState addState, double[] origin) {
    }

    default void restyled(Structure s) {
    }

    default void crack(Structure s, int voxel, int face, int stage) {
    }

    default void chunkLoaded(Player p, int cx, int cz) {
    }

    default Target handleTarget(Player p, int entityId) {
        return null;
    }

    default int quality(Player p) {
        return 1;
    }

    default void setQuality(Player p, int level) {
    }

    default int turn(Player p) {
        return 0;
    }

    default boolean building(Player p) {
        return false;
    }

    default void preview(Player p, List<Block> blocks, String summary) {
    }

    default void clearPreview(Player p) {
    }

    default void flash(World w, List<int[]> cells, int color) {
    }

    default void forget(Player p, Session v, boolean clientCleared) {
    }

    default void quit(Player p, Session v) {
    }

    default void tick(int tick) {
    }

    default void shutdown() {
    }
}
