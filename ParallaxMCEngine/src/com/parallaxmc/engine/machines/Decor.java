package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.model.Models;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.ShelfBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ShelfBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.HashSet;
import java.util.Set;
import org.bukkit.Bukkit;

final class Decor implements Structure.Decor {
    private static final float SLOT = 0.25f;
    private static final float DEPTH = 0.55f;
    private static final float STAND_Y = 0.68f;
    private static final float WALL_Y = -0.27f;
    private static final float WALL_DEPTH = 0.4f;
    private static final float FLAG_DEPTH = 0.02f;

    private final Yard yard;

    Decor(Yard yard) {
        this.yard = yard;
    }

    @Override
    public boolean wants(BlockState st) {
        return st.getBlock() instanceof AbstractBannerBlock || st.getBlock() instanceof ShelfBlock;
    }

    @Override
    public boolean hides(BlockState st) {
        return st.getBlock() instanceof AbstractBannerBlock;
    }

    @Override
    public List<Models.PartDef> parts(Structure s, int i) {
        if (s.plot <= 0 || yard.mainWorld == null) {
            return null;
        }
        BlockEntity be = yard.level(s).getBlockEntity(yard.pos(s, i));
        BlockState st = s.states[i];
        if (be instanceof BannerBlockEntity b && !b.getPatterns().layers().isEmpty()) {
            return banner(st, b.getItem());
        }
        if (be instanceof ShelfBlockEntity sh) {
            return shelf(st, sh.getItems());
        }
        return null;
    }

    private static List<Models.PartDef> banner(BlockState st, ItemStack item) {
        if (!(st.getBlock() instanceof BannerBlock)) {
            float yaw = 180f - st.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot();
            return List.of(flag(item, yaw, WALL_Y, WALL_DEPTH));
        }
        float yaw = -st.getValue(BannerBlock.ROTATION) * 22.5f;
        return List.of(flag(item, yaw, STAND_Y, -FLAG_DEPTH), flag(item, yaw + 180f, STAND_Y, -FLAG_DEPTH));
    }

    private static Models.PartDef flag(ItemStack item, float yaw, float y, float depth) {
        Models.PartDef d = new Models.PartDef();
        d.item = item.copyWithCount(1);
        d.rot = new Quaternionf().rotateY((float) Math.toRadians(yaw));
        d.from = new Vector3f(0, y - 0.5f, 0.5f + depth - 0.5f);
        d.to = new Vector3f(1, y + 0.5f, 0.5f + depth + 0.5f);
        return d;
    }

    private static List<Models.PartDef> shelf(BlockState st, List<ItemStack> items) {
        List<Models.PartDef> out = new ArrayList<>();
        Direction f = st.getValue(BlockStateProperties.HORIZONTAL_FACING);
        Quaternionf rot = new Quaternionf().rotateY((float) Math.toRadians(-f.toYRot() + 180f));
        for (int k = 0; k < items.size(); k++) {
            ItemStack it = items.get(k);
            if (it.isEmpty()) {
                continue;
            }
            float x = (13 - 5 * k) / 16f;
            Models.PartDef d = new Models.PartDef();
            d.item = it.copyWithCount(1);
            d.rot = new Quaternionf(rot);
            d.from = new Vector3f(x - SLOT / 2, 0.5f - SLOT / 2, DEPTH - SLOT / 2);
            d.to = new Vector3f(x + SLOT / 2, 0.5f + SLOT / 2, DEPTH + SLOT / 2);
            out.add(d);
        }
        return out;
    }

    final Set<Structure> restyle = new HashSet<>();

    void redecorate(Structure s) {
        if (restyle.isEmpty()) {
            Bukkit.getScheduler().runTaskLater(yard.plugin, () -> {
                for (Structure t : new ArrayList<>(restyle)) {
                    if (t.plot > 0 && t.world.bodies.containsKey(t.id)) {
                        yard.plugin.engine.render.restyled(t);
                    }
                }
                restyle.clear();
            }, 2L);
        }
        restyle.add(s);
    }

    void redecorateIfAny(Structure s) {
        for (int i = 0; i < s.n; i++) {
            if (yard.decor.wants(s.states[i])) {
                redecorate(s);
                return;
            }
        }
    }
}
