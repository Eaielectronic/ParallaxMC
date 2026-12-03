package com.parallaxmc.vertex;

import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.diag.DiagLog;
import com.parallaxmc.engine.machines.Yard;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.vertex.Seats;
import com.parallaxmc.vertex.nms.Bunk;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.joml.Vector3f;

public final class Bunks {
    private static final class Bunk {
        final Structure s;
        int head;
        BlockPos at;
        BlockState real;
        BlockState bed;
        double[] spot;
        final Set<UUID> seen = new HashSet<>();
        int ticks;
        double health;

        Bunk(Structure s, int head) {
            this.s = s;
            this.head = head;
        }
    }

    private final Map<UUID, Bunk> bunks = new HashMap<>();
    private final Set<UUID> leaving = ConcurrentHashMap.newKeySet();
    public int slept;
    public int nights;

    private static final int RISE = 6;
    private final Map<UUID, Integer> rising = new HashMap<>();

    public boolean sleeping(UUID id) {
        return bunks.containsKey(id);
    }

    public boolean rising(UUID id) {
        return rising.containsKey(id);
    }

    public int count() {
        return bunks.size();
    }

    public boolean start(Player p, Structure s, int head, Seats seats) {
        if (p.isSleeping() || head < 0 || head >= s.n || !(s.states[head].getBlock() instanceof AbstractBedBlock)) {
            return false;
        }
        Bunk stale = bunks.remove(p.getUniqueId());
        if (stale != null) {
            wake(p, stale);
        }
        for (Entity en : p.getNearbyEntities(8, 5, 8)) {
            if (en instanceof Monster) {
                p.sendActionBar(Component.translatable("block.minecraft.bed.not_safe"));
                return true;
            }
        }
        if (seats.seated(p.getUniqueId())) {
            seats.stand(p, false);
        }
        Bunk b = new Bunk(s, head);
        b.health = p.getHealth();
        bunks.put(p.getUniqueId(), b);
        p.setSleepingIgnored(true);
        com.parallaxmc.vertex.nms.Bunk.listen(p, pl -> leaving.add(pl.getUniqueId()));
        com.parallaxmc.vertex.nms.Bunk.lying(p, true);
        for (Player o : p.getWorld().getPlayers()) {
            com.parallaxmc.vertex.nms.Bunk.guard(o);
        }
        follow(p, b);
        com.parallaxmc.vertex.nms.Bunk.show(p, p.getWorld().getPlayers(), true);
        slept++;
        return true;
    }

    private static final double LIE = 0.6875;
    private static final double STAND = 0.6;
    private static final double MOVED = 0.003;
    private static final int FAR = 80;
    private static final double SEEN = 96;

    private static BlockState shown(Structure s, int head) {
        BlockState st = s.states[head];
        Direction local = st.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ? st.getValue(BlockStateProperties.HORIZONTAL_FACING) : Direction.NORTH;
        Vector3f w = s.rot(head, s.quat()).transform(new Vector3f(local.getStepX(), local.getStepY(), local.getStepZ()));
        Direction d = Direction.getApproximateNearest(w.x, 0, w.z);
        if (d.getAxis().isVertical()) {
            d = Direction.NORTH;
        }
        return st.setValue(BlockStateProperties.HORIZONTAL_FACING, d).setValue(AbstractBedBlock.PART, BedPart.HEAD).setValue(AbstractBedBlock.OCCUPIED, true);
    }

    private static double[] spot(Structure s, int head, double up) {
        double[] out = new double[3];
        Structure.localToWorld(s.vx[head] + 0.5f - s.comX, (float) (s.vy[head] + up - s.comY), s.vz[head] + 0.5f - s.comZ, s.px, s.py, s.pz, s.qx, s.qy, s.qz, s.qw, out);
        return out;
    }

    private static BlockPos hidden(ServerLevel level, double[] t) {
        int low = level.getMinY();
        int high = level.getMaxY();
        int y = t[1] - low > FAR || t[1] - low > high - t[1] ? low : high;
        return new BlockPos((int) Math.floor(t[0]), y, (int) Math.floor(t[2]));
    }

    private void follow(Player p, Bunk b) {
        double[] t = spot(b.s, b.head, LIE);
        BlockPos at = hidden(b.s.world.level, t);
        BlockState bed = shown(b.s, b.head);
        List<Player> viewers = new ArrayList<>();
        for (Player v : b.s.world.world.getPlayers()) {
            Location vl = v.getLocation();
            double dx = vl.getX() - t[0];
            double dz = vl.getZ() - t[2];
            if (v == p || dx * dx + dz * dz < SEEN * SEEN) {
                viewers.add(v);
            }
        }
        if (!at.equals(b.at) || bed != b.bed) {
            BlockPos old = b.at;
            BlockState oldReal = b.real;
            b.real = b.s.world.level.getBlockState(at);
            b.at = at;
            b.bed = bed;
            b.spot = t;
            b.seen.clear();
            for (Player v : viewers) {
                com.parallaxmc.vertex.nms.Bunk.lie(p, v, at, bed, old, oldReal, t[0], t[1], t[2]);
                b.seen.add(v.getUniqueId());
            }
        } else {
            for (Player v : viewers) {
                if (b.seen.add(v.getUniqueId())) {
                    com.parallaxmc.vertex.nms.Bunk.lie(p, v, at, bed, null, null, t[0], t[1], t[2]);
                }
            }
            double dx = t[0] - b.spot[0];
            double dy = t[1] - b.spot[1];
            double dz = t[2] - b.spot[2];
            if (dx * dx + dy * dy + dz * dz > MOVED * MOVED) {
                b.spot = t;
                com.parallaxmc.vertex.nms.Bunk.glide(p, t[0], t[1], t[2]);
            }
        }
        com.parallaxmc.vertex.nms.Bunk.place(p, t[0], t[1], t[2]);
    }

    private int headOf(Bunk b) {
        Structure s = b.s;
        if (b.head < s.n && s.states[b.head].getBlock() instanceof AbstractBedBlock) {
            return b.head;
        }
        return -1;
    }

    public void tick(SimWorld sw, Seats seats) {
        if (!rising.isEmpty()) {
            rising.replaceAll((k, v) -> v - 1);
            rising.values().removeIf(v -> v <= 0);
        }
        if (bunks.isEmpty()) {
            return;
        }
        World w = sw.world;
        for (Iterator<Map.Entry<UUID, Bunk>> it = bunks.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Bunk> en = it.next();
            Bunk b = en.getValue();
            if (b.s.world != sw) {
                continue;
            }
            Player p = Bukkit.getPlayer(en.getKey());
            boolean gone = p == null || !p.isOnline() || p.getWorld() != w || !sw.bodies.containsKey(b.s.id) || headOf(b) < 0 || p.isDead() || p.getGameMode() == GameMode.SPECTATOR;
            boolean hurt = p != null && p.getHealth() < b.health - 0.01;
            boolean leave = leaving.remove(en.getKey());
            if (gone || hurt || leave || !Yard.night(w)) {
                DiagLog.line("BUNK reveil p=%s parti=%d blesse=%d quitte=%d nuit=%d heure=%d orage=%d", en.getKey(), gone ? 1 : 0, hurt ? 1 : 0, leave ? 1 : 0, Yard.night(w) ? 1 : 0, w.getTime(), w.isThundering() ? 1 : 0);
                it.remove();
                if (p != null) {
                    wake(p, b);
                }
                continue;
            }
            b.health = p.getHealth();
            b.ticks++;
            follow(p, b);
            if (b.ticks % 20 == 0) {
                for (Player o : w.getPlayers()) {
                    com.parallaxmc.vertex.nms.Bunk.guard(o);
                }
                com.parallaxmc.vertex.nms.Bunk.show(p, w.getPlayers(), true);
            }
        }
        skip(w);
    }

    private void skip(World w) {
        int fake = 0;
        int fakeReady = 0;
        for (Map.Entry<UUID, Bunk> en : bunks.entrySet()) {
            Player p = Bukkit.getPlayer(en.getKey());
            if (p != null && p.getWorld() == w) {
                fake++;
                if (en.getValue().ticks >= 100) {
                    fakeReady++;
                }
            }
        }
        if (fakeReady == 0) {
            return;
        }
        int total = fake;
        int ready = fakeReady;
        for (Player p : w.getPlayers()) {
            if (bunks.containsKey(p.getUniqueId()) || p.getGameMode() == GameMode.SPECTATOR || p.isSleepingIgnored()) {
                continue;
            }
            total++;
            if (p.isSleeping() && p.getSleepTicks() >= 100) {
                ready++;
            }
        }
        int pct = 100;
        try {
            Integer v = w.getGameRuleValue(GameRule.PLAYERS_SLEEPING_PERCENTAGE);
            if (v != null) {
                pct = v;
            }
        } catch (Throwable ignored) {
        }
        int needed = Math.max(1, (int) Math.ceil(total * pct / 100.0));
        if (ready < needed) {
            return;
        }
        long full = w.getFullTime();
        w.setFullTime(full + (24000 - Math.floorMod(w.getTime(), 24000)));
        if (w.hasStorm() || w.isThundering()) {
            w.setStorm(false);
            w.setThundering(false);
        }
        nights++;
    }

    private void wake(Player p, Bunk b) {
        com.parallaxmc.vertex.nms.Bunk.lying(p, false);
        com.parallaxmc.vertex.nms.Bunk.unlisten(p);
        BlockState real = b.real == null ? Blocks.AIR.defaultBlockState() : b.real;
        for (Player v : p.getWorld().getPlayers()) {
            if (v == p || b.seen.contains(v.getUniqueId())) {
                com.parallaxmc.vertex.nms.Bunk.rise(p, v, b.at, real);
            }
        }
        com.parallaxmc.vertex.nms.Bunk.show(p, p.getWorld().getPlayers(), false);
        p.setSleepingIgnored(false);
        if (b.s.world.bodies.containsKey(b.s.id) && headOf(b) >= 0) {
            double[] c = spot(b.s, b.head, STAND);
            Location l = p.getLocation();
            p.teleport(new Location(p.getWorld(), c[0], c[1], c[2], l.getYaw(), l.getPitch()));
            rising.put(p.getUniqueId(), RISE + Math.min(20, p.getPing() / 50));
        }
    }

    public void quit(Player p) {
        Bunk b = bunks.remove(p.getUniqueId());
        leaving.remove(p.getUniqueId());
        com.parallaxmc.vertex.nms.Bunk.lying(p, false);
        if (b != null) {
            p.setSleepingIgnored(false);
            for (Player v : p.getWorld().getPlayers()) {
                if (v != p && b.seen.contains(v.getUniqueId())) {
                    com.parallaxmc.vertex.nms.Bunk.rise(p, v, b.at, b.real == null ? Blocks.AIR.defaultBlockState() : b.real);
                }
            }
        }
    }

    public void removed(Structure s) {
        List<UUID> ids = new ArrayList<>();
        for (Map.Entry<UUID, Bunk> en : bunks.entrySet()) {
            if (en.getValue().s == s) {
                ids.add(en.getKey());
            }
        }
        for (UUID id : ids) {
            Bunk b = bunks.remove(id);
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                wake(p, b);
            }
        }
    }
}
