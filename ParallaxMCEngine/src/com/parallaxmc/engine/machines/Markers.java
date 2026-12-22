package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightningRodBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Beacon;
import org.bukkit.block.Conduit;
import org.bukkit.craftbukkit.CraftGameEvent;
import org.bukkit.craftbukkit.util.CraftMagicNumbers;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.world.GenericGameEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

final class Markers {
    final Yard yard;

    Markers(Yard yard) {
        this.yard = yard;
    }

    record Marks(Structure s, int n, int[] auras, int[] ears, int[] rods, int[] spawners, int[] fires, int[] tinder, int[] portals) {
        boolean inert() {
            return fires.length + tinder.length == 0;
        }
    }

    final Map<Integer, Marks> byPlot = new HashMap<>();

    final Map<Integer, Marks> loose = new HashMap<>();

    boolean anyEars;

    boolean striking;

    Marks of(Structure s) {
        Map<Integer, Marks> store = s.plot > 0 ? byPlot : loose;
        int key = s.plot > 0 ? s.plot : s.id;
        Marks m = store.get(key);
        if (m != null && m.s == s && m.n == s.n) {
            return m;
        }
        List<Integer> a = new ArrayList<>(), e = new ArrayList<>(), r = new ArrayList<>(), sp = new ArrayList<>(), fi = new ArrayList<>(), ti = new ArrayList<>(), po = new ArrayList<>();
        Long2IntOpenHashMap cells = s.cells();
        for (int i = 0; i < s.n; i++) {
            BlockState st = s.states[i];
            if (st.getBlock() instanceof BaseFireBlock) {
                fi.add(i);
            } else if (CraftMagicNumbers.getMaterial(st.getBlock()).isFlammable()) {
                for (Direction d : Direction.values()) {
                    if (cells.get(Structure.key(s.vx[i] + d.getStepX(), s.vy[i] + d.getStepY(), s.vz[i] + d.getStepZ())) < 0) {
                        ti.add(i);
                        break;
                    }
                }
            }
            if (Portals.portal(st)) {
                po.add(i);
            }
            if (st.is(Blocks.BEACON) || st.is(Blocks.CONDUIT)) {
                a.add(i);
            } else if (st.getBlock() instanceof SculkSensorBlock || st.getBlock() instanceof SculkShriekerBlock) {
                e.add(i);
            } else if (st.getBlock() instanceof LightningRodBlock) {
                r.add(i);
            } else if (st.is(Blocks.SPAWNER)) {
                sp.add(i);
            }
        }
        m = new Marks(s, s.n, a.stream().mapToInt(Integer::intValue).toArray(), e.stream().mapToInt(Integer::intValue).toArray(), r.stream().mapToInt(Integer::intValue).toArray(), sp.stream().mapToInt(Integer::intValue).toArray(), fi.stream().mapToInt(Integer::intValue).toArray(), ti.stream().mapToInt(Integer::intValue).toArray(), po.stream().mapToInt(Integer::intValue).toArray());
        store.put(key, m);
        return m;
    }

    void refresh() {
        byPlot.keySet().retainAll(yard.owners.keySet());
        loose.values().removeIf(m -> m.s.plot > 0 || m.s.world == null || !m.s.world.bodies.containsKey(m.s.id) || m.s.world.bodies.get(m.s.id) != m.s);
        boolean any = false;
        for (Structure s : yard.owners.values()) {
            if (yard.chunks.asleep(s)) {
                continue;
            }
            if (s.hasInfo && s.plot > 0 && of(s).ears.length > 0) {
                any = true;
            }
        }
        anyEars = any;
    }

    void hear(GenericGameEvent ev) {
        if (!anyEars || yard.mainLevel == null) {
            return;
        }
        Entity src = ev.getEntity();
        if (src != null && (src.getScoreboardTags().contains(Doubles.DOUBLE_TAG) || src.getScoreboardTags().contains(yard.twins.TWIN_TAG))) {
            return;
        }
        Location l = ev.getLocation();
        World w = ev.getWorld();
        double[] lp = null;
        for (Structure s : yard.owners.values()) {
            if (yard.chunks.asleep(s)) {
                continue;
            }
            if (!s.hasInfo || s.plot <= 0 || s.world.world != w) {
                continue;
            }
            double dx = l.getX() - s.px, dy = l.getY() - s.py, dz = l.getZ() - s.pz, r = s.radius + 17;
            if (dx * dx + dy * dy + dz * dz > r * r || of(s).ears.length == 0) {
                continue;
            }
            if (lp == null) {
                lp = new double[3];
            }
            s.localGridOfWorld(l.getX(), l.getY(), l.getZ(), lp);
            Vec3 at = new Vec3(Plots.originX(s.plot) + lp[0], Plots.BASE_Y + lp[1], lp[2]);
            yard.level(s).gameEvent(CraftGameEvent.bukkitToMinecraftHolder(ev.getEvent()), at, new GameEvent.Context(null, null));
            heard++;
        }
    }

    public int heard;

    public int struck;

    void auras() {
        for (Structure s : yard.owners.values()) {
            if (yard.chunks.asleep(s)) {
                continue;
            }
            if (!s.hasInfo || s.plot <= 0) {
                continue;
            }
            int[] idx = of(s).auras;
            for (int i : idx) {
                if (i >= s.n) {
                    continue;
                }
                BlockPos at = yard.pos(s, i);
                org.bukkit.block.BlockState bs = yard.world(s).getBlockAt(at.getX(), at.getY(), at.getZ()).getState(false);
                double[] c = new double[3];
                s.center(i, c);
                World w = s.world.world;
                if (Yard.debug && bs instanceof Beacon db) {
                    yard.plugin.getLogger().info(Lang.t("engine.yard.balise_niveau_effet", s.id, db.getTier(), db.getPrimaryEffect(), at));
                }
                if (bs instanceof Beacon b && b.getTier() > 0 && b.getPrimaryEffect() != null) {
                    int tier = b.getTier();
                    double range = tier * 10 + 10;
                    int dur = (9 + tier * 2) * 20;
                    PotionEffect pe = b.getPrimaryEffect();
                    PotionEffect se = b.getSecondaryEffect();
                    for (Player p : w.getPlayers()) {
                        Location l = p.getLocation();
                        if (Math.abs(l.getX() - c[0]) <= range && Math.abs(l.getZ() - c[2]) <= range && l.getY() >= c[1] - range && l.getY() <= c[1] + 384) {
                            boolean same = se != null && se.getType().equals(pe.getType());
                            p.addPotionEffect(new PotionEffect(pe.getType(), dur, same ? 1 : 0, true, true));
                            if (se != null && !same) {
                                p.addPotionEffect(new PotionEffect(se.getType(), dur, 0, true, true));
                            }
                        }
                    }
                } else if (bs instanceof Conduit cd && cd.isActive()) {
                    double range = cd.getRange();
                    for (Player p : w.getPlayers()) {
                        Location l = p.getLocation();
                        if (p.isInWaterOrRain() && l.distanceSquared(new Location(w, c[0], c[1], c[2])) <= range * range) {
                            p.addPotionEffect(new PotionEffect(PotionEffectType.CONDUIT_POWER, 260, 0, true, true));
                        }
                    }
                }
            }
        }
    }

}
