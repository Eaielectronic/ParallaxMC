package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.CarvedPumpkinBlock;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.MagmaBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.WitherRoseBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.util.CraftMagicNumbers;

public final class BlockRules {
    private BlockRules() {
    }

    public static boolean isotropic(BlockState st) {
        if (st == null || !st.getProperties().isEmpty()) {
            return false;
        }
        try {
            return st.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    public static boolean worthy(BlockState st) {
        if (st.isAir()) {
            return false;
        }
        if (st.hasBlockEntity() || st.isRandomlyTicking() || st.isSignalSource() || !st.getFluidState().isEmpty() || st.getBlock() instanceof Fallable) {
            return true;
        }
        if (st.hasProperty(BlockStateProperties.POWERED) || st.hasProperty(BlockStateProperties.OPEN) || st.hasProperty(BlockStateProperties.LIT) || st.hasProperty(BlockStateProperties.POWER)) {
            return true;
        }
        net.minecraft.world.level.block.Block b = st.getBlock();
        if (b instanceof AbstractBedBlock || b instanceof RespawnAnchorBlock || b instanceof EndPortalFrameBlock
            || b instanceof CakeBlock || b instanceof FlowerPotBlock || b instanceof CarvedPumpkinBlock
            || b instanceof Portal || st.is(Blocks.LODESTONE) || b instanceof CactusBlock
            || b instanceof MagmaBlock || b instanceof WitherRoseBlock || b instanceof PowderSnowBlock
            || st.is(BlockTags.CLIMBABLE) || b instanceof WebBlock) {
            return true;
        }
        String n = st.getBukkitMaterial().name();
        for (String k : new String[] {"CAULDRON", "TABLE", "NOTE_BLOCK", "REDSTONE", "REPEATER", "COMPARATOR", "PISTON", "DISPENSER", "DROPPER", "OBSERVER", "TNT", "ANVIL", "GRINDSTONE", "STONECUTTER", "LOOM", "COMPOSTER", "FARMLAND", "LEVER", "BUTTON", "PRESSURE_PLATE", "LAMP", "BELL", "FIRE", "SPONGE", "HOPPER", "CRAFTER", "JUKEBOX"}) {
            if (n.contains(k)) {
                return true;
            }
        }
        return false;
    }

    public static boolean worthy(Material m) {
        if (m == null || m.isAir()) {
            return false;
        }
        String n = m.name();
        if (n.endsWith("BUCKET") || n.endsWith("SPAWN_EGG") || m == Material.ENDER_EYE || m == Material.COMPASS || m == Material.GLOWSTONE || m == Material.END_CRYSTAL || m == Material.FLINT_AND_STEEL || m == Material.FIRE_CHARGE || m == Material.BONE_MEAL || n.endsWith("_HOE") || n.endsWith("_SEEDS") || m == Material.WHEAT_SEEDS || m == Material.CARROT || m == Material.POTATO || m == Material.SWEET_BERRIES || m == Material.GLASS_BOTTLE || m == Material.POTION) {
            return true;
        }
        return m.isBlock() && worthy(((CraftBlockData) m.createBlockData()).getState());
    }

    public static boolean wants(Structure s) {
        for (BlockState st : s.states) {
            if (worthy(st)) {
                return true;
            }
        }
        return false;
    }

    public static List<Block> pools(List<Block> blocks) {
        if (blocks.isEmpty()) {
            return List.of();
        }
        World w = blocks.get(0).getWorld();
        Set<Long> set = new HashSet<>();
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (Block b : blocks) {
            set.add(BlockPos.asLong(b.getX(), b.getY(), b.getZ()));
            x0 = Math.min(x0, b.getX());
            y0 = Math.min(y0, b.getY());
            z0 = Math.min(z0, b.getZ());
            x1 = Math.max(x1, b.getX());
            y1 = Math.max(y1, b.getY());
            z1 = Math.max(z1, b.getZ());
        }
        Map<Long, Block> cand = new HashMap<>();
        ArrayDeque<Block> queue = new ArrayDeque<>();
        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (Block b : blocks) {
            for (int[] d : dirs) {
                Block n = b.getRelative(d[0], d[1], d[2]);
                long k = BlockPos.asLong(n.getX(), n.getY(), n.getZ());
                if (!set.contains(k) && !cand.containsKey(k) && n.isLiquid() && n.getX() >= x0 && n.getX() <= x1 && n.getY() >= y0 && n.getY() <= y1 && n.getZ() >= z0 && n.getZ() <= z1) {
                    cand.put(k, n);
                    queue.add(n);
                }
            }
        }
        while (!queue.isEmpty() && cand.size() < 4096) {
            Block b = queue.poll();
            for (int[] d : dirs) {
                Block n = b.getRelative(d[0], d[1], d[2]);
                long k = BlockPos.asLong(n.getX(), n.getY(), n.getZ());
                if (!set.contains(k) && !cand.containsKey(k) && n.isLiquid() && n.getX() >= x0 && n.getX() <= x1 && n.getY() >= y0 && n.getY() <= y1 && n.getZ() >= z0 && n.getZ() <= z1) {
                    cand.put(k, n);
                    queue.add(n);
                }
            }
        }
        boolean pruned = true;
        while (pruned) {
            pruned = false;
            for (Iterator<Map.Entry<Long, Block>> it = cand.entrySet().iterator(); it.hasNext(); ) {
                Block b = it.next().getValue();
                for (int[] d : dirs) {
                    if (d[1] > 0) {
                        continue;
                    }
                    long k = BlockPos.asLong(b.getX() + d[0], b.getY() + d[1], b.getZ() + d[2]);
                    if (!set.contains(k) && !cand.containsKey(k)) {
                        it.remove();
                        pruned = true;
                        break;
                    }
                }
            }
        }
        return new ArrayList<>(cand.values());
    }

    public static void emptyContainers(List<Block> blocks) {
        for (Block b : blocks) {
            ServerLevel lv = ((CraftWorld) b.getWorld()).getHandle();
            BlockEntity be = lv.getBlockEntity(new BlockPos(b.getX(), b.getY(), b.getZ()));
            if (be instanceof Container c) {
                c.clearContent();
            }
        }
    }

    static boolean sameShape(BlockState a, BlockState b) {
        EmptyBlockGetter g = EmptyBlockGetter.INSTANCE;
        boolean ea = a.getCollisionShape(g, BlockPos.ZERO).isEmpty();
        boolean eb = b.getCollisionShape(g, BlockPos.ZERO).isEmpty();
        if (ea && eb) {
            return true;
        }
        if (ea != eb) {
            return false;
        }
        return a.getCollisionShape(g, BlockPos.ZERO).toAabbs().equals(b.getCollisionShape(g, BlockPos.ZERO).toAabbs());
    }

    public static net.minecraft.world.level.block.Block placed(Material m) {
        if (m == null || m.isAir()) {
            return null;
        }
        if (m.isBlock()) {
            return ((CraftBlockData) m.createBlockData()).getState().getBlock();
        }
        Item it = CraftMagicNumbers.getItem(m);
        return it instanceof BlockItem bi ? bi.getBlock() : null;
    }

    public static boolean shaped(Material m) {
        net.minecraft.world.level.block.Block b = placed(m);
        return b != null && (!m.isBlock() || !b.defaultBlockState().getProperties().isEmpty());
    }

    static boolean usable(BlockState st) {
        return st.hasBlockEntity() || st.getBlock() instanceof AbstractBedBlock || st.hasProperty(BlockStateProperties.OPEN) || st.hasProperty(BlockStateProperties.POWERED) || st.getBlock() instanceof ButtonBlock || st.getBlock() instanceof LeverBlock || st.getBlock() instanceof RepeaterBlock || st.getBlock() instanceof ComparatorBlock || st.getBlock() instanceof NoteBlock || st.getBlock() instanceof CraftingTableBlock;
    }
}
