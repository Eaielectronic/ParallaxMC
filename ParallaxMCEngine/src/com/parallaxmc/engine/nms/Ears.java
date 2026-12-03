package com.parallaxmc.engine.nms;

import com.mojang.authlib.GameProfile;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.machines.Plots;
import com.parallaxmc.engine.machines.Yard;
import io.netty.channel.ChannelFutureListener;
import io.papermc.paper.connection.DisconnectionReason;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.RandomAccess;
import java.util.Set;
import java.util.Spliterator;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Ears {
    public static final int MAX = 10;
    public static final double HEAR = 56;

    private final Yard yard;
    private final Host plugin;
    private PlayerList list;
    private Field field;
    private List<ServerPlayer> base;
    private final List<ServerPlayer> ears = new ArrayList<>();
    private final Map<Integer, List<ServerPlayer>> byPlot = new HashMap<>();
    private final List<ServerPlayer> spare = new ArrayList<>();
    private final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    private int seenTick = -1;
    private boolean broken;
    public ServerPlayer actor;
    public Structure actorOn;
    public int relayed;
    private ServerGamePacketListenerImpl realConn;
    private Vec3 realPos;
    private BlockPos realBlock;
    private static Field POS;
    private static Field BLOCK;
    private static List<Field> CONN_FIELDS;
    private static sun.misc.Unsafe UNSAFE;
    private final Map<UUID, Proxy> proxies = new HashMap<>();
    private boolean proxyBroken;

    public void begin(ServerPlayer sp, Structure s, double px, double py, double pz) {
        actor = sp;
        actorOn = s;
        if (proxyBroken) {
            return;
        }
        try {
            if (POS == null) {
                POS = Entity.class.getDeclaredField("position");
                POS.setAccessible(true);
                BLOCK = Entity.class.getDeclaredField("blockPosition");
                BLOCK.setAccessible(true);
                Field u = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
                u.setAccessible(true);
                UNSAFE = (sun.misc.Unsafe) u.get(null);
                List<Field> fs = new ArrayList<>();
                for (Class<?> c = ServerGamePacketListenerImpl.class; c != null && c != Object.class; c = c.getSuperclass()) {
                    for (Field f : c.getDeclaredFields()) {
                        if (!Modifier.isStatic(f.getModifiers())) {
                            f.setAccessible(true);
                            fs.add(f);
                        }
                    }
                }
                CONN_FIELDS = fs;
            }
            Proxy px2 = proxies.get(sp.getUUID());
            if (px2 == null) {
                px2 = (Proxy) UNSAFE.allocateInstance(Proxy.class);
                proxies.put(sp.getUUID(), px2);
            }
            ServerGamePacketListenerImpl real = sp.connection;
            for (Field f : CONN_FIELDS) {
                f.set(px2, f.get(real));
            }
            px2.ears = this;
            px2.real = real;
            realConn = real;
            sp.connection = px2;
            realPos = sp.position();
            realBlock = sp.blockPosition();
            POS.set(sp, new Vec3(px, py, pz));
            BLOCK.set(sp, BlockPos.containing(px, py, pz));
        } catch (Throwable t) {
            proxyBroken = true;
            end();
            plugin.getLogger().warning(Lang.t("engine.ears.chantier_relais_joueur_actif_indisponible", t));
        }
    }

    public void end() {
        ServerPlayer sp = actor;
        if (sp != null && realConn != null) {
            sp.connection = realConn;
        }
        if (sp != null && realPos != null) {
            try {
                POS.set(sp, realPos);
                BLOCK.set(sp, realBlock);
            } catch (Throwable ignored) {
            }
        }
        realConn = null;
        realPos = null;
        realBlock = null;
        actor = null;
        actorOn = null;
    }

    private void heardByActor(Proxy px, Packet<?> p) {
        if (p instanceof ClientboundOpenSignEditorPacket se && actor != null) {
            if (yard.openSign(actor, actorOn, se.pos(), se.slot(), px.real)) {
                return;
            }
        }
        if (p instanceof ClientboundSoundPacket || p instanceof ClientboundLevelEventPacket || p instanceof ClientboundLevelParticlesPacket || p instanceof ClientboundBlockEventPacket) {
            Structure s = actorOn;
            ServerPlayer to = actor;
            if (s != null && to != null) {
                try {
                    only = to;
                    relay(p);
                } catch (Throwable ignored) {
                } finally {
                    only = null;
                }
            }
            return;
        }
        px.real.send(p);
    }

    private ServerPlayer only;

    static final class Proxy extends ServerGamePacketListenerImpl {
        Ears ears;
        ServerGamePacketListenerImpl real;

        private Proxy() {
            super(null, null, null, null);
        }

        @Override
        public void send(Packet<?> packet) {
            if (ears == null) {
                real.send(packet);
                return;
            }
            ears.heardByActor(this, packet);
        }

        @Override
        public void send(Packet<?> packet, ChannelFutureListener l) {
            if (ears == null || l != null) {
                real.send(packet, l);
                return;
            }
            ears.heardByActor(this, packet);
        }
    }

    public Ears(Yard yard, Host plugin) {
        this.yard = yard;
        this.plugin = plugin;
    }

    public boolean active() {
        return field != null && !ears.isEmpty();
    }

    public boolean installed() {
        return field != null;
    }

    public int count() {
        return ears.size();
    }

    private boolean install() {
        if (field != null) {
            return true;
        }
        if (broken) {
            return false;
        }
        try {
            MinecraftServer server = MinecraftServer.getServer();
            list = server.getPlayerList();
            Field f = PlayerList.class.getDeclaredField("players");
            f.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<ServerPlayer> b = (List<ServerPlayer>) f.get(list);
            base = b;
            f.set(list, new Shadow(b, ears));
            field = f;
            return true;
        } catch (Throwable t) {
            broken = true;
            plugin.getLogger().warning(Lang.t("engine.ears.chantier_auditeur_indisponible_sons_relayes", t));
            return false;
        }
    }

    private Field levelField;
    private final Map<ServerLevel, List<ServerPlayer>> levelBases = new IdentityHashMap<>();

    private void installLevel(ServerLevel level) {
        if (level == null || levelBases.containsKey(level)) {
            return;
        }
        try {
            if (levelField == null) {
                Field f = ServerLevel.class.getDeclaredField("players");
                f.setAccessible(true);
                levelField = f;
            }
            @SuppressWarnings("unchecked")
            List<ServerPlayer> b = (List<ServerPlayer>) levelField.get(level);
            levelField.set(level, new Shadow(b, ears));
            levelBases.put(level, b);
        } catch (Throwable t) {
            plugin.getLogger().warning(Lang.t("engine.ears.chantier_particules_chantier_non_relayees", t));
        }
    }

    public void uninstall() {
        if (levelField != null) {
            for (Map.Entry<ServerLevel, List<ServerPlayer>> en : levelBases.entrySet()) {
                try {
                    levelField.set(en.getKey(), en.getValue());
                } catch (Throwable ignored) {
                }
            }
            levelBases.clear();
        }
        for (List<ServerPlayer> l : byPlot.values()) {
            ears.removeAll(l);
        }
        byPlot.clear();
        ears.clear();
        if (field != null) {
            try {
                field.set(list, base);
            } catch (Throwable ignored) {
            }
            field = null;
        }
    }

    private ServerPlayer make(ServerLevel level, int n) {
        MinecraftServer server = MinecraftServer.getServer();
        UUID id = UUID.nameUUIDFromBytes(("rustengine-oreille-" + n).getBytes(StandardCharsets.UTF_8));
        GameProfile gp = new GameProfile(id, "chantier" + n);
        ServerPlayer sp = new ServerPlayer(server, level, gp, ClientInformation.createDefault());
        new Sink(server, new Connection(PacketFlow.SERVERBOUND), sp, CommonListenerCookie.createInitial(gp, false));
        try {
            sp.getBukkitEntity().setVisibleByDefault(false);
        } catch (Throwable ignored) {
        }
        return sp;
    }

    private int serial;

    private ServerPlayer obtain(ServerLevel level) {
        for (int i = 0; i < spare.size(); i++) {
            ServerPlayer sp = spare.get(i);
            if (sp.level() == level) {
                spare.remove(i);
                return sp;
            }
        }
        return make(level, serial++);
    }

    public void tick(Collection<Structure> owners) {
        if (broken) {
            return;
        }
        Map<Integer, double[][]> want = new HashMap<>();
        int budget = MAX;
        int room = Bukkit.getMaxPlayers() - Bukkit.getOnlinePlayers().size() - 1;
        budget = Math.max(0, Math.min(budget, room));
        List<Structure> near = new ArrayList<>();
        for (Structure s : owners) {
            if (s.plot <= 0 || !s.hasInfo) {
                continue;
            }
            double best = Double.MAX_VALUE;
            for (Player p : s.world.world.getPlayers()) {
                Location l = p.getLocation();
                double dx = l.getX() - s.px, dy = l.getY() - s.py, dz = l.getZ() - s.pz;
                best = Math.min(best, Math.sqrt(dx * dx + dy * dy + dz * dz) - s.radius);
            }
            if (best < HEAR) {
                near.add(s);
                s.earDistance = best;
            }
        }
        near.sort(Comparator.comparingDouble(s -> s.earDistance));
        for (Structure s : near) {
            if (budget <= 0) {
                break;
            }
            double[][] pts = points(s, budget);
            budget -= pts.length;
            want.put(s.plot, pts);
        }
        if (!want.isEmpty() && !install()) {
            return;
        }
        Map<Integer, ServerLevel> levels = new HashMap<>();
        for (Structure s : near) {
            if (want.containsKey(s.plot)) {
                ServerLevel lv = yard.level(s);
                levels.put(s.plot, lv);
                installLevel(lv);
            }
        }
        for (Iterator<Map.Entry<Integer, List<ServerPlayer>>> it = byPlot.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, List<ServerPlayer>> en = it.next();
            double[][] pts = want.get(en.getKey());
            List<ServerPlayer> have = en.getValue();
            ServerLevel lv = levels.get(en.getKey());
            for (int k = have.size() - 1; k >= 0 && lv != null; k--) {
                if (have.get(k).level() != lv) {
                    ServerPlayer sp = have.remove(k);
                    ears.remove(sp);
                    spare.add(sp);
                }
            }
            while (have.size() > (pts == null ? 0 : pts.length)) {
                ServerPlayer sp = have.remove(have.size() - 1);
                ears.remove(sp);
                spare.add(sp);
            }
            if (have.isEmpty()) {
                it.remove();
            }
        }
        for (Map.Entry<Integer, double[][]> en : want.entrySet()) {
            List<ServerPlayer> have = byPlot.computeIfAbsent(en.getKey(), k -> new ArrayList<>());
            double[][] pts = en.getValue();
            while (have.size() < pts.length) {
                ServerPlayer sp = obtain(levels.get(en.getKey()));
                have.add(sp);
                ears.add(sp);
            }
            for (int k = 0; k < pts.length; k++) {
                have.get(k).setPosRaw(pts[k][0], pts[k][1], pts[k][2]);
            }
        }
        if (ears.isEmpty() && field != null && spare.size() > MAX) {
            spare.subList(MAX, spare.size()).clear();
        }
    }

    private static double[][] points(Structure s, int budget) {
        int[] b = s.bounds();
        double ox = Plots.originX(s.plot);
        int sx = b[3] - b[0] + 1, sy = b[4] - b[1] + 1, sz = b[5] - b[2] + 1;
        int nx = Math.max(1, (int) Math.ceil(sx / 22.0)), ny = Math.max(1, (int) Math.ceil(sy / 22.0)), nz = Math.max(1, (int) Math.ceil(sz / 22.0));
        while (nx * ny * nz > Math.min(4, budget) && (nx > 1 || ny > 1 || nz > 1)) {
            if (nx >= ny && nx >= nz) {
                nx--;
            } else if (nz >= ny) {
                nz--;
            } else {
                ny--;
            }
        }
        double[][] out = new double[nx * ny * nz][];
        int k = 0;
        for (int i = 0; i < nx; i++) {
            for (int j = 0; j < ny; j++) {
                for (int l = 0; l < nz; l++) {
                    out[k++] = new double[] {ox + b[0] + sx * (i + 0.5) / nx, Plots.BASE_Y + b[1] + sy * (j + 0.5) / ny, b[2] + sz * (l + 0.5) / nz};
                }
            }
        }
        return out;
    }

    private boolean fresh(Object p) {
        int t = Bukkit.getCurrentTick();
        if (t != seenTick) {
            seen.clear();
            seenTick = t;
        }
        return seen.add(p);
    }

    private Structure owner(double x, double y, double z) {
        return yard.ownerAt((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    private void toWorld(Structure s, double x, double y, double z, double[] out) {
        s.worldOfLocalGrid((float) (x - Plots.originX(s.plot)), (float) (y - Plots.BASE_Y), (float) z, out);
    }

    private void hear(Packet<?> p) {
        if (!(p instanceof ClientboundSoundPacket || p instanceof ClientboundLevelEventPacket || p instanceof ClientboundLevelParticlesPacket || p instanceof ClientboundBlockEventPacket)) {
            return;
        }
        if (!fresh(p)) {
            return;
        }
        if (Yard.debug && !(p instanceof ClientboundLevelParticlesPacket)) {
            plugin.getLogger().info(Lang.t("engine.ears.oreille", p.getClass().getSimpleName(), (p instanceof ClientboundLevelEventPacket le ? " " + le.getType() : "")));
        }
        try {
            relay(p);
        } catch (Throwable t) {
            if (Yard.debug) {
                plugin.getLogger().warning(Lang.t("engine.ears.oreille_2", t));
            }
        }
    }

    private void relay(Packet<?> p) {
        double[] c = new double[3];
        if (p instanceof ClientboundSoundPacket sp) {
            Structure s = owner(sp.getX(), sp.getY(), sp.getZ());
            if (s == null || !s.hasInfo) {
                return;
            }
            toWorld(s, sp.getX(), sp.getY(), sp.getZ(), c);
            float range = sp.getSound().value().getRange(sp.getVolume());
            send(s, c, range, new ClientboundSoundPacket(sp.getSound(), sp.getSource(), c[0], c[1], c[2], sp.getVolume(), sp.getPitch(), sp.getSeed()), true);
            return;
        }
        if (p instanceof ClientboundLevelEventPacket le) {
            BlockPos at = le.getPos();
            Structure s = owner(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
            if (s == null || !s.hasInfo) {
                return;
            }
            toWorld(s, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, c);
            ClientboundLevelEventPacket out = new ClientboundLevelEventPacket(le.getType(), BlockPos.containing(c[0], c[1], c[2]), le.getData(), le.isGlobalEvent());
            send(s, c, le.isGlobalEvent() ? Double.MAX_VALUE : 64, out, true);
            return;
        }
        if (p instanceof ClientboundLevelParticlesPacket lp) {
            Structure s = owner(lp.x(), lp.y(), lp.z());
            if (s == null || !s.hasInfo) {
                return;
            }
            toWorld(s, lp.x(), lp.y(), lp.z(), c);
            float dx = lp.xDist(), dy = lp.yDist(), dz = lp.zDist();
            float mx = lp.xMaxSpeed(), my = lp.yMaxSpeed(), mz = lp.zMaxSpeed();
            Quaternionf q = new Quaternionf(s.qx, s.qy, s.qz, s.qw);
            if (lp.count() == 0) {
                Vector3f d = q.transform(new Vector3f(dx, dy, dz));
                dx = d.x;
                dy = d.y;
                dz = d.z;
            }
            Vector3f m = q.transform(new Vector3f(mx, my, mz));
            ClientboundLevelParticlesPacket out = new ClientboundLevelParticlesPacket(lp.particle(), lp.overrideLimiter(), lp.alwaysShow(), c[0], c[1], c[2], dx, dy, dz, m.x, m.y, m.z, lp.count(), lp.randomizationType());
            send(s, c, lp.overrideLimiter() ? 512 : 32, out, false);
            return;
        }
        if (p instanceof ClientboundBlockEventPacket be) {
            BlockPos at = be.getPos();
            Structure s = owner(at.getX(), at.getY(), at.getZ());
            if (s == null || !s.solid) {
                return;
            }
            int vi = s.cells().get(Structure.key(at.getX() - Plots.originX(s.plot), at.getY() - Plots.BASE_Y, at.getZ()));
            if (vi < 0) {
                return;
            }
            for (int j = 0; j < s.solidVoxel.length; j++) {
                if (s.solidVoxel[j] == vi && j < s.solidPos.length && j < s.solidStates.length) {
                    BlockPos wp = BlockPos.of(s.solidPos[j]);
                    c[0] = wp.getX() + 0.5;
                    c[1] = wp.getY() + 0.5;
                    c[2] = wp.getZ() + 0.5;
                    send(s, c, 64, new ClientboundBlockEventPacket(wp, s.solidStates[j].getBlock(), be.getB0(), be.getB1()), true);
                    return;
                }
            }
        }
    }

    private void send(Structure s, double[] c, double range, Packet<? super ClientGamePacketListener> out, boolean viaBroadcast) {
        if (only != null) {
            ServerGamePacketListenerImpl conn = realConn != null ? realConn : only.connection;
            conn.send(out);
            relayed++;
            return;
        }
        double r2 = range * range;
        for (Player pl : s.world.world.getPlayers()) {
            ServerPlayer h = ((CraftPlayer) pl).getHandle();
            if (viaBroadcast && h == actor && realConn != null) {
                continue;
            }
            double dx = h.getX() - c[0], dy = h.getY() - c[1], dz = h.getZ() - c[2];
            if (dx * dx + dy * dy + dz * dz <= r2) {
                h.connection.send(out);
                relayed++;
            }
        }
    }

    public boolean isEar(Object handle) {
        return handle instanceof ServerPlayer sp && sp.connection instanceof Sink;
    }

    private final class Sink extends ServerGamePacketListenerImpl {
        Sink(MinecraftServer server, Connection c, ServerPlayer p, CommonListenerCookie cookie) {
            super(server, c, p, cookie);
        }

        @Override
        public void send(Packet<?> packet) {
            hear(packet);
        }

        @Override
        public void send(Packet<?> packet, ChannelFutureListener l) {
            hear(packet);
        }

        @Override
        public void disconnect(Component reason) {
        }

        @Override
        public void disconnect(DisconnectionDetails details) {
        }

        @Override
        public void disconnect(Component reason, DisconnectionReason why) {
        }
    }

    private static final class Shadow extends AbstractList<ServerPlayer> implements RandomAccess {
        private final List<ServerPlayer> base;
        private final List<ServerPlayer> ears;

        Shadow(List<ServerPlayer> base, List<ServerPlayer> ears) {
            this.base = base;
            this.ears = ears;
        }

        @Override
        public int size() {
            return base.size() + ears.size();
        }

        @Override
        public ServerPlayer get(int i) {
            int n = base.size();
            return i < n ? base.get(i) : ears.get(i - n);
        }

        @Override
        public boolean isEmpty() {
            return base.isEmpty();
        }

        @Override
        public Iterator<ServerPlayer> iterator() {
            return base.iterator();
        }

        @Override
        public ListIterator<ServerPlayer> listIterator() {
            return base.listIterator();
        }

        @Override
        public ListIterator<ServerPlayer> listIterator(int i) {
            return base.listIterator(i);
        }

        @Override
        public Spliterator<ServerPlayer> spliterator() {
            return base.spliterator();
        }

        @Override
        public Stream<ServerPlayer> stream() {
            return base.stream();
        }

        @Override
        public Stream<ServerPlayer> parallelStream() {
            return base.parallelStream();
        }

        @Override
        public void forEach(Consumer<? super ServerPlayer> action) {
            base.forEach(action);
        }

        @Override
        public Object[] toArray() {
            return base.toArray();
        }

        @Override
        public <T> T[] toArray(T[] a) {
            return base.toArray(a);
        }

        @Override
        public boolean contains(Object o) {
            return base.contains(o);
        }

        @Override
        public int indexOf(Object o) {
            return base.indexOf(o);
        }

        @Override
        public int lastIndexOf(Object o) {
            return base.lastIndexOf(o);
        }

        @Override
        public boolean containsAll(Collection<?> c) {
            return base.containsAll(c);
        }

        @Override
        public boolean add(ServerPlayer e) {
            return base.add(e);
        }

        @Override
        public void add(int i, ServerPlayer e) {
            base.add(i, e);
        }

        @Override
        public boolean addAll(Collection<? extends ServerPlayer> c) {
            return base.addAll(c);
        }

        @Override
        public ServerPlayer set(int i, ServerPlayer e) {
            return base.set(i, e);
        }

        @Override
        public ServerPlayer remove(int i) {
            return base.remove(i);
        }

        @Override
        public boolean remove(Object o) {
            return base.remove(o);
        }

        @Override
        public boolean removeAll(Collection<?> c) {
            return base.removeAll(c);
        }

        @Override
        public boolean retainAll(Collection<?> c) {
            return base.retainAll(c);
        }

        @Override
        public boolean removeIf(Predicate<? super ServerPlayer> f) {
            return base.removeIf(f);
        }

        @Override
        public void replaceAll(UnaryOperator<ServerPlayer> op) {
            base.replaceAll(op);
        }

        @Override
        public void sort(Comparator<? super ServerPlayer> c) {
            base.sort(c);
        }

        @Override
        public void clear() {
            base.clear();
        }

        @Override
        public List<ServerPlayer> subList(int from, int to) {
            return base.subList(from, to);
        }

        @Override
        public boolean equals(Object o) {
            return o == this || base.equals(o);
        }

        @Override
        public int hashCode() {
            return base.hashCode();
        }
    }
}
