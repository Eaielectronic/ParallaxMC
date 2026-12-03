package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.BigDripleafBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BubbleColumnBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.MagmaBlock;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.SoulFireBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.WitherRoseBlock;
import net.minecraft.world.level.block.entity.SculkShriekerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Tilt;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Axolotl;
import org.bukkit.entity.Bee;
import org.bukkit.entity.Drowned;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Fox;
import org.bukkit.entity.Guardian;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.Tadpole;
import org.bukkit.entity.Turtle;
import org.bukkit.entity.WaterMob;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

final class Contacts {
    private final Yard yard;
    private final Map<UUID, double[]> last = new HashMap<>();
    private final Map<UUID, double[]> airborne = new HashMap<>();
    public int applied;

    private final Feel feel;
    private final Map<Structure, int[]> felt = new WeakHashMap<>();

    Contacts(Yard yard) {
        this.yard = yard;
        this.feel = new Feel(yard);
    }

    private int[] felt(Structure s) {
        int[] f = felt.get(s);
        if (f == null || f.length == 0 || f[0] != s.n) {
            IntArrayList l = new IntArrayList();
            l.add(s.n);
            for (int i = 0; i < s.n; i++) {
                if (Feel.feels(s.states[i])) {
                    l.add(i);
                }
            }
            f = l.toIntArray();
            felt.put(s, f);
        }
        return f;
    }

    private static boolean touchy(BlockState st) {
        var b = st.getBlock();
        return b instanceof CactusBlock || b instanceof SweetBerryBushBlock || b instanceof MagmaBlock || b instanceof CampfireBlock || b instanceof WitherRoseBlock
            || b instanceof FireBlock || b instanceof SoulFireBlock || st.is(Blocks.LAVA) || b instanceof PowderSnowBlock || b instanceof BubbleColumnBlock
            || b instanceof FarmlandBlock || b instanceof TurtleEggBlock || wet(st) || Climb.handles(st) || Feel.feels(st) || b instanceof BigDripleafBlock || b instanceof SculkShriekerBlock;
    }

    private static boolean wet(BlockState st) {
        return st.getFluidState().is(FluidTags.WATER);
    }

    private final Map<Structure, int[]> any = new WeakHashMap<>();

    private boolean has(Structure s) {
        int[] c = any.get(s);
        if (c == null || c[0] != s.n) {
            int f = 0;
            for (BlockState st : s.states) {
                if (touchy(st)) {
                    f = 1;
                    break;
                }
            }
            c = new int[] {s.n, f};
            any.put(s, c);
        }
        return c[1] != 0;
    }

    void tick(int t) {
        double[] lp = new double[3];
        for (Structure s : yard.owners.values()) {
            if (yard.chunks.asleep(s)) {
                continue;
            }
            if (!s.hasInfo || s.plot <= 0 || !has(s)) {
                continue;
            }
            World w = s.world.world;
            double r = s.radius + 2;
            for (Entity en : w.getNearbyEntities(new Location(w, s.px, s.py, s.pz), r, r, r)) {
                if (!(en instanceof LivingEntity le) || en instanceof ArmorStand || en instanceof Shulker || en.isInsideVehicle()) {
                    continue;
                }
                if (en instanceof Player p && p.getGameMode() == GameMode.SPECTATOR) {
                    continue;
                }
                touch(s, le, t);
                if (le instanceof Player p && Feel.turn(s) != null) {
                    int[] f = felt(s);
                    for (int k = 1; k < f.length; k++) {
                        if (f[k] < s.n) {
                            feel.offer(s, f[k], p, lp);
                        }
                    }
                }
            }
        }
        feel.flush(Bukkit.getOnlinePlayers());
        if (t % 200 == 0) {
            last.keySet().removeIf(id -> Bukkit.getEntity(id) == null);
            airborne.keySet().removeIf(id -> Bukkit.getEntity(id) == null);
        }
    }

    private boolean real(Structure s, int i) {
        if (yard.plugin.engine.shadows == null) {
            return false;
        }
        double[] c = new double[3];
        s.center(i, c);
        BlockState sh = yard.plugin.engine.shadows.stateAt(s.world.world, BlockPos.asLong((int) Math.floor(c[0]), (int) Math.floor(c[1]), (int) Math.floor(c[2])));
        return sh != null && sh.getBlock() == s.states[i].getBlock();
    }

    private void touch(Structure s, LivingEntity le, int t) {
        BoundingBox bx = le.getBoundingBox();
        double[] lb = s.localBox(bx.getMinX(), bx.getMinY(), bx.getMinZ(), bx.getMaxX(), bx.getMaxY(), bx.getMaxZ());
        double nx = lb[0], ny = lb[1], nz = lb[2], mx = lb[3], my = lb[4], mz = lb[5];
        double inset = 0.1;
        nx += inset;
        nz += inset;
        mx -= inset;
        mz -= inset;
        Long2IntOpenHashMap cells = s.cells();
        UUID id = le.getUniqueId();
        Location now = le.getLocation();
        double[] prev = last.put(id, new double[] {now.getX(), now.getY(), now.getZ()});
        boolean moved = prev != null && (Math.abs(prev[0] - now.getX()) > 0.003 || Math.abs(prev[2] - now.getZ()) > 0.003);
        double feet = ny;
        double[] air = airborne.computeIfAbsent(id, k -> new double[] {feet, 0, feet});
        double drop = 0;
        double py = air[2];
        air[2] = ny;
        if (ny < py - 0.001) {
            air[1] = 1;
        } else if (ny > py + 0.001) {
            air[0] = Math.max(air[0], ny);
            air[1] = 0;
        } else if (air[1] == 1) {
            drop = air[0] - ny;
            air[1] = 0;
        }
        if (air[1] == 0 && Math.abs(ny - py) <= 0.001) {
            air[0] = ny;
        }
        boolean landed = drop > 0.5;
        if (Yard.debug && landed) {
            yard.plugin.getLogger().info(Lang.t("engine.yard.contact", le.getName(), s.id, "landed", drop, ny));
        }
        int fx = (int) Math.floor((nx + mx) / 2), fz = (int) Math.floor((nz + mz) / 2), fy = (int) Math.floor(ny - 0.05);
        int below = cells.get(Structure.key(fx, fy, fz));
        if (Yard.debug && t % 20 == 0) {
            yard.plugin.getLogger().info(Lang.t("engine.yard.contact", le.getName(), s.id, String.format(Locale.ROOT, "%.2f %.2f %.2f / %.2f %.2f %.2f", nx, ny, nz, mx, my, mz), below < 0 ? "-" : s.states[below], drop));
        }
        if (below >= 0 && !real(s, below)) {
            BlockState st = s.states[below];
            if (st.getBlock() instanceof MagmaBlock && !le.isSneaking() && ny - fy - 1 < 0.05 && t % 10 == 0) {
                hurt(le, DamageType.HOT_FLOOR, 1);
            } else if (st.getBlock() instanceof FarmlandBlock && landed && ThreadLocalRandom.current().nextDouble() < drop - 0.5) {
                change(s, below, Blocks.DIRT.defaultBlockState());
            } else if (st.getBlock() instanceof TurtleEggBlock && (landed && ThreadLocalRandom.current().nextInt(3) == 0 || moved && ThreadLocalRandom.current().nextInt(100) == 0)) {
                crack(s, below, st);
            }
            if (st.getBlock() instanceof BigDripleafBlock && ny - fy - 1 < 0.2 && st.getValue(BlockStateProperties.TILT) == Tilt.NONE) {
                tilt(s, below, st);
            }
            if (st.getBlock() instanceof SculkShriekerBlock && le instanceof Player p && !p.isSneaking() && ny - fy - 1 < 0.2 && !st.getValue(BlockStateProperties.SHRIEKING)) {
                shriek(s, below, st, p);
            }
        }
        for (int x = (int) Math.floor(nx); x <= (int) Math.floor(mx); x++) {
            for (int y = (int) Math.floor(ny); y <= (int) Math.floor(my); y++) {
                for (int z = (int) Math.floor(nz); z <= (int) Math.floor(mz); z++) {
                    int i = cells.get(Structure.key(x, y, z));
                    if (i < 0 || real(s, i)) {
                        continue;
                    }
                    inside(s, i, s.states[i], le, moved, t);
                }
            }
        }
    }

    private void inside(Structure s, int i, BlockState st, LivingEntity le, boolean moved, int t) {
        var b = st.getBlock();
        if (b instanceof CactusBlock) {
            hurt(le, DamageType.CACTUS, 1);
        } else if (b instanceof SweetBerryBushBlock && st.getValue(BlockStateProperties.AGE_3) > 0 && moved && !(le instanceof Fox) && !(le instanceof Bee)) {
            hurt(le, DamageType.SWEET_BERRY_BUSH, 1);
        } else if (b instanceof WitherRoseBlock) {
            le.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 40, 0));
        } else if (b instanceof CampfireBlock && st.getValue(BlockStateProperties.LIT)) {
            hurt(le, DamageType.CAMPFIRE, st.is(Blocks.SOUL_CAMPFIRE) ? 2 : 1);
        } else if (b instanceof FireBlock || b instanceof SoulFireBlock) {
            if (le.getFireTicks() < 160) {
                le.setFireTicks(160);
            }
            hurt(le, DamageType.IN_FIRE, b instanceof SoulFireBlock ? 2 : 1);
        } else if (st.is(Blocks.LAVA)) {
            if (le.getFireTicks() < 300) {
                le.setFireTicks(300);
            }
            hurt(le, DamageType.LAVA, 4);
        } else if (b instanceof PowderSnowBlock) {
            le.setFreezeTicks(Math.min(le.getMaxFreezeTicks() + 2, le.getFreezeTicks() + 2));
        } else if (b instanceof BubbleColumnBlock) {
            Vector v = le.getVelocity();
            boolean down = st.getValue(BlockStateProperties.DRAG);
            v.setY(down ? Math.max(-0.9, v.getY() - 0.03) : Math.min(0.7, v.getY() + 0.06));
            le.setVelocity(v);
            soak(le);
        } else if (Climb.handles(st)) {
            if (le instanceof Player && Feel.turn(s) != null || !Climb.apply(st, le, moved, yard.plugin.engine.vertex)) {
                return;
            }
        } else if (wet(st)) {
            soak(le);
        } else {
            return;
        }
        applied++;
    }

    private void soak(LivingEntity le) {
        if (le.getFireTicks() > 0) {
            le.setFireTicks(0);
        }
        if (le instanceof Player) {
            return;
        }
        if (le instanceof WaterMob || le instanceof Axolotl || le instanceof Tadpole || le instanceof Turtle || le instanceof Drowned || le instanceof Guardian) {
            le.setRemainingAir(le.getMaximumAir());
        }
        Vector v = le.getVelocity();
        v.setX(v.getX() * 0.8).setZ(v.getZ() * 0.8).setY(Math.min(0.1, v.getY() * 0.8 + 0.04));
        le.setVelocity(v);
    }

    private void hurt(LivingEntity le, DamageType type, double amount) {
        if (le.getNoDamageTicks() > le.getMaximumNoDamageTicks() / 2) {
            return;
        }
        le.damage(amount, DamageSource.builder(type).build());
    }

    private void change(Structure s, int i, BlockState to) {
        BlockPos at = yard.pos(s, i);
        yard.level(s).setBlock(at, to, 3);
        yard.dirty.add(s.plot);
        applied++;
    }

    private void shriek(Structure s, int i, BlockState st, Player p) {
        BlockPos at = yard.pos(s, i);
        if (!(yard.level(s).getBlockEntity(at) instanceof SculkShriekerBlockEntity be)) {
            return;
        }
        be.tryShriek(yard.level(s), ((CraftPlayer) p).getHandle());
        BlockState now = yard.level(s).getBlockState(at);
        if (!now.hasProperty(BlockStateProperties.SHRIEKING) || !now.getValue(BlockStateProperties.SHRIEKING)) {
            return;
        }
        double[] c = new double[3];
        s.center(i, c);
        Location l = new Location(s.world.world, c[0], c[1], c[2]);
        s.world.world.playSound(l, Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, 2f, 0.6f + ThreadLocalRandom.current().nextFloat() * 0.4f);
        if (st.getValue(BlockStateProperties.CAN_SUMMON)) {
            for (Player near : s.world.world.getPlayers()) {
                if (near.getLocation().distanceSquared(l) < 40 * 40) {
                    near.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 260, 0, false, false));
                }
            }
        }
        yard.dirty.add(s.plot);
        applied++;
    }

    private void tilt(Structure s, int i, BlockState st) {
        BlockPos at = yard.pos(s, i);
        yard.level(s).setBlock(at, st.setValue(BlockStateProperties.TILT, Tilt.UNSTABLE), 2);
        yard.level(s).scheduleTick(at, st.getBlock(), 10);
        double[] c = new double[3];
        s.center(i, c);
        s.world.world.playSound(new Location(s.world.world, c[0], c[1], c[2]), Sound.BLOCK_BIG_DRIPLEAF_TILT_DOWN, 1f, 0.8f + ThreadLocalRandom.current().nextFloat() * 0.4f);
        yard.dirty.add(s.plot);
        applied++;
    }

    private void crack(Structure s, int i, BlockState st) {
        int eggs = st.getValue(BlockStateProperties.EGGS);
        BlockPos at = yard.pos(s, i);
        double[] c = new double[3];
        s.center(i, c);
        s.world.world.playSound(new Location(s.world.world, c[0], c[1], c[2]), Sound.ENTITY_TURTLE_EGG_BREAK, 0.7f, 0.9f + ThreadLocalRandom.current().nextFloat() * 0.2f);
        if (eggs <= 1) {
            yard.level(s).destroyBlock(at, false);
        } else {
            yard.level(s).setBlock(at, st.setValue(BlockStateProperties.EGGS, eggs - 1), 3);
        }
        yard.dirty.add(s.plot);
        applied++;
    }
}
