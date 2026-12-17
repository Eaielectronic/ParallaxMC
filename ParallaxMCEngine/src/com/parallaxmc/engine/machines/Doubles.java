package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.TripWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

final class Doubles {
    final Yard yard;

    Doubles(Yard yard) {
        this.yard = yard;
    }

    final Map<UUID, ArmorStand> byPlayer = new HashMap<>();

    public static final String DOUBLE_TAG = "rustengine_double";

    final Map<String, ArmorStand> byRegion = new HashMap<>();

    final Map<Structure, int[]> regionsOf = new WeakHashMap<>();

    int[] regions(Structure s) {
        int[] c = regionsOf.get(s);
        if (c != null && c[0] == s.n) {
            return c;
        }
        BitSet set = new BitSet();
        for (int i = 0; i < s.n; i++) {
            if (s.o(i) != 0) {
                set.set(s.o(i));
            }
        }
        c = new int[set.cardinality() + 1];
        c[0] = s.n;
        int k = 1;
        for (int o = set.nextSetBit(0); o >= 0; o = set.nextSetBit(o + 1)) {
            c[k++] = o;
        }
        regionsOf.put(s, c);
        return c;
    }

    void placeRegion(Structure s, Entity p, int[] b, Set<String> seenRegions) {
        if (!s.anyOrient()) {
            return;
        }
        int[] rs = regions(s);
        if (rs.length <= 1) {
            return;
        }
        BoundingBox bx = p.getBoundingBox();
        double[] ft = new double[3];
        s.localGridOfWorld(bx.getCenterX(), bx.getMinY(), bx.getCenterZ(), ft);
        if (ft[0] < b[0] || ft[0] > b[3] + 1 || ft[1] < b[1] || ft[1] > b[4] + 1 || ft[2] < b[2] || ft[2] > b[5] + 1) {
            return;
        }
        double[] lb = s.localBox(bx.getMinX(), bx.getMinY(), bx.getMinZ(), bx.getMaxX(), bx.getMaxY(), bx.getMaxZ());
        for (int k = 1; k < rs.length; k++) {
            String key = p.getUniqueId() + ":" + rs[k];
            double[] lo = Plots.plotPoint(s.plot, rs[k], lb[0], lb[1], lb[2]);
            double[] hi = Plots.plotPoint(s.plot, rs[k], lb[3], lb[4], lb[5]);
            Location to = new Location(yard.world(s), (lo[0] + hi[0]) / 2, Math.min(lo[1], hi[1]) - 0.02, (lo[2] + hi[2]) / 2);
            seenRegions.add(key);
            place(byRegion, key, to);
        }
    }

    final Map<Structure, int[]> triggersOf = new WeakHashMap<>();

    boolean triggers(Structure s) {
        int[] c = triggersOf.get(s);
        if (c == null || c[0] != s.n) {
            int f = 0;
            for (BlockState st : s.states) {
                if (st.getBlock() instanceof TripWireBlock || st.getBlock() instanceof BasePressurePlateBlock) {
                    f = 1;
                    break;
                }
            }
            c = new int[] {s.n, f};
            triggersOf.put(s, c);
        }
        return c[1] != 0;
    }

    void standIn(Structure s, Entity p, int[] b, Set<UUID> seen, Set<String> seenRegions) {
        placeRegion(s, p, b, seenRegions);
        BoundingBox bx = p.getBoundingBox();
        double[] lb = s.localBox(bx.getMinX(), bx.getMinY(), bx.getMinZ(), bx.getMaxX(), bx.getMaxY(), bx.getMaxZ());
        double nx = lb[0], ny = lb[1], nz = lb[2], mx = lb[3], mz = lb[5];
        double cx = (nx + mx) / 2, cz = (nz + mz) / 2;
        if (cx < b[0] || cx > b[3] + 1 || ny < b[1] || ny > b[4] + 1 || cz < b[2] || cz > b[5] + 1) {
            return;
        }
        seen.add(p.getUniqueId());
        Location to = new Location(yard.world(s), Plots.originX(s.plot) + cx, Plots.BASE_Y + ny - 0.02, cz);
        place(byPlayer, p.getUniqueId(), to);
    }

    void tick() {
        Set<UUID> seen = new HashSet<>();
        Set<String> seenRegions = new HashSet<>();
        for (Structure s : yard.owners.values()) {
            if (yard.chunks.asleep(s)) {
                continue;
            }
            if (!s.hasInfo || s.plot <= 0) {
                continue;
            }
            int[] b = null;
            double r = s.radius + 3;
            for (Player p : s.world.world.getPlayers()) {
                if (p.getGameMode() == GameMode.SPECTATOR || seen.contains(p.getUniqueId())) {
                    continue;
                }
                Location l = p.getLocation();
                double dx = l.getX() - s.px, dy = l.getY() - s.py, dz = l.getZ() - s.pz;
                if (dx * dx + dy * dy + dz * dz > r * r) {
                    continue;
                }
                if (b == null) {
                    b = s.bounds();
                }
                standIn(s, p, b, seen, seenRegions);
            }
            if (!triggers(s)) {
                continue;
            }
            for (Entity en : s.world.world.getNearbyEntities(new Location(s.world.world, s.px, s.py, s.pz), r, r, r)) {
                if (en instanceof Player || seen.contains(en.getUniqueId()) || !(en instanceof Item || en instanceof LivingEntity && !(en instanceof ArmorStand))) {
                    continue;
                }
                if (b == null) {
                    b = s.bounds();
                }
                standIn(s, en, b, seen, seenRegions);
            }
        }
        for (Iterator<Map.Entry<String, ArmorStand>> it = byRegion.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, ArmorStand> en = it.next();
            if (!seenRegions.contains(en.getKey())) {
                en.getValue().remove();
                it.remove();
            }
        }
        for (Iterator<Map.Entry<UUID, ArmorStand>> it = byPlayer.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, ArmorStand> en = it.next();
            if (!seen.contains(en.getKey())) {
                en.getValue().remove();
                it.remove();
            }
        }
    }

    private static <K> void place(Map<K, ArmorStand> stands, K key, Location to) {
        ArmorStand a = stands.get(key);
        if (a != null && a.isValid() && a.getWorld() != to.getWorld()) {
            a.remove();
            a = null;
        }
        if (a == null || !a.isValid()) {
            a = to.getWorld().spawn(to, ArmorStand.class, st -> {
                st.addScoreboardTag(DOUBLE_TAG);
                st.setInvisible(true);
                st.setGravity(true);
                st.setInvulnerable(true);
                st.setSilent(true);
                st.setBasePlate(false);
                st.setPersistent(false);
            });
            stands.put(key, a);
        } else if (a.getLocation().distanceSquared(to) > 1e-4) {
            a.teleport(to);
        }
    }

    void clear() {
        for (ArmorStand a : byPlayer.values()) {
            a.remove();
        }
        byPlayer.clear();
        for (ArmorStand a : byRegion.values()) {
            a.remove();
        }
        byRegion.clear();
    }
}
