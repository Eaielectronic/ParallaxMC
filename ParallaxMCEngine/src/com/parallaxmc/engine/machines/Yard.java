package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Prof;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.Ears;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Net;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.Container;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class Yard {
    public static final String WORLD = "rustengine_chantier";

    private static final String[] NAMES = {WORLD, WORLD + "_nether", WORLD + "_end"};

    private static final World.Environment[] ENVS = {World.Environment.NORMAL, World.Environment.NETHER, World.Environment.THE_END};

    final World[] sites = new World[3];

    final ServerLevel[] siteLevels = new ServerLevel[3];

    public static final int SCAN_EVERY = 4;

    final Host plugin;

    World mainWorld;

    ServerLevel mainLevel;

    final Map<Integer, Structure> owners = new HashMap<>();

    final BitSet used = new BitSet();

    final Set<Integer> dirty = new HashSet<>();

    final Map<Integer, int[]> tipped = new HashMap<>();

    final Map<Integer, int[]> ticking = new HashMap<>();

    int tick;

    boolean busy;

    public static boolean debug;

    public int scans;

    public int applied;

    public final Ears ears;

    public final Bridge bridge;

    public final YardEvents events;

    final Portals portals;

    final Hives hives;

    final Contacts contacts;

    final Beds beds = new Beds(this);

    final Doubles doubles = new Doubles(this);

    final Springs springs = new Springs(this);

    final Spawners spawners = new Spawners(this);

    final Fires fires = new Fires(this);

    final Signs signs = new Signs(this);

    final Twins twins = new Twins(this);

    final Markers markers = new Markers(this);

    final Relays relays = new Relays(this);

    final Proxies proxies = new Proxies(this);

    final Pusher pusher = new Pusher(this);

    public final Placement placement = new Placement(this);

    final Scanner scanner = new Scanner(this);

    final PlotChunks chunks = new PlotChunks(this);

    public final Handover handover = new Handover(this);

    public Yard(Host plugin) {
        this.plugin = plugin;
        this.ears = new Ears(this, plugin);
        this.bridge = new Bridge(this, plugin);
        this.events = new YardEvents(this);
        this.portals = new Portals(this);
        this.hives = new Hives(this);
        this.contacts = new Contacts(this);
        this.geyser = new Geyser(this);
        this.conduits = new Conduits(this);
        this.falls = new Falls(this);
        this.carts = new Carts(this);
        this.links = new PortalLinks(this);
        this.decor = new Decor(this);
        Structure.decor = decor;
    }

    final Decor decor;
    private final Geyser geyser;
    private final Conduits conduits;
    private final Falls falls;
    public final Carts carts;
    public final PortalLinks links;

    public ServerLevel level() {
        return mainLevel;
    }

    public void stop() {
        carts.clearAll();
        springs.clear();
        doubles.clear();
        for (UUID id : new ArrayList<>(beds.slept.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isSleeping()) {
                p.wakeup(false);
            }
            beds.unsleep(id);
        }
        ears.uninstall();
        bridge.dropAll();
    }

    public void start() {
        open(0);
        mainWorld = sites[0];
        mainLevel = siteLevels[0];
        bridge.recover();
    }

    private World open(int k) {
        if (sites[k] == null) {
            sites[k] = SiteWorlds.open(NAMES[k], ENVS[k], plugin.getLogger());
            siteLevels[k] = ((CraftWorld) sites[k]).getHandle();
        }
        return sites[k];
    }

    public static boolean siteName(String name) {
        for (String n : NAMES) {
            if (n.equals(name)) {
                return true;
            }
        }
        return false;
    }

    public boolean holds(World w) {
        for (int k = 0; k < sites.length; k++) {
            if (sites[k] == w) {
                if (k == 0) {
                    return true;
                }
                for (Structure s : owners.values()) {
                    if (site(s.world.world) == k) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public void closed(World w) {
        for (int k = 1; k < sites.length; k++) {
            if (sites[k] == w) {
                sites[k] = null;
                siteLevels[k] = null;
            }
        }
    }

    public World world() {
        return mainWorld;
    }

    public static int site(World real) {
        if (real == null) {
            return 0;
        }
        return switch (real.getEnvironment()) {
            case NETHER -> 1;
            case THE_END -> 2;
            default -> 0;
        };
    }

    public String siteUid(World real) {
        return mainWorld == null ? null : open(site(real)).getUID().toString();
    }

    public World world(Structure s) {
        return open(site(s.world.world));
    }

    public ServerLevel level(Structure s) {
        int k = site(s.world.world);
        open(k);
        return siteLevels[k];
    }

    ServerLevel levelOf(int plot) {
        Structure s = owners.get(plot);
        return s == null ? mainLevel : level(s);
    }

    public boolean isYard(World w) {
        if (w == null) {
            return false;
        }
        for (World y : sites) {
            if (y == w) {
                return true;
            }
        }
        return false;
    }

    public List<World> sites() {
        List<World> out = new ArrayList<>();
        for (World w : sites) {
            if (w != null) {
                out.add(w);
            }
        }
        return out;
    }

    public boolean busy() {
        return busy;
    }

    public BlockPos pos(Structure s, int i) {
        return Plots.cell(s.plot, s.o(i), s.vx[i], s.vy[i], s.vz[i]);
    }

    void worldOf(Structure s, double x, double y, double z, double[] out) {
        double[] l = Plots.localPoint(s.plot, x, y, z);
        s.worldOfLocalGrid((float) l[0], (float) l[1], (float) l[2], out);
    }

    static int cellIndex(Structure s, int x, int y, int z) {
        int[] l = Plots.local(s.plot, x, y, z);
        int i = s.cells().get(Structure.key(l[0], l[1], l[2]));
        return i >= 0 && s.o(i) == l[3] ? i : -1;
    }

    public BlockPos pos(Structure s, int x, int y, int z) {
        return new BlockPos(Plots.originX(s.plot) + x, Plots.BASE_Y + y, z);
    }

    public Structure ownerAt(int x, int y, int z) {
        return owners.get(Math.floorDiv(x + Plots.SPACING / 2, Plots.SPACING));
    }

    public Structure ownerAt(World w, int x, int y, int z) {
        Structure s = ownerAt(x, y, z);
        return s != null && world(s) == w ? s : null;
    }

    int allocate() {
        int i = used.nextClearBit(1);
        used.set(i);
        return i;
    }

    public void claim(Structure s, int plot) {
        if (mainWorld == null || plot <= 0) {
            return;
        }
        s.plot(plot);
        used.set(plot);
        owners.put(plot, s);
        chunks.force(s);
        dirty.add(plot);
        ticking.remove(plot);
        decor.redecorateIfAny(s);
    }

    public void reclaim(Structure s, int plot) {
        if (mainWorld == null) {
            return;
        }
        if (plot <= 0 || owners.containsKey(plot)) {
            plot = allocate();
        }
        claim(s, plot);
        migrate(s);
        wipe(s, false);
        proxies.restore(s);
        place(s);
        wake(s);
        proxies.refresh(s);
    }

    private void place(Structure s) {
        ServerLevel level = level(s);
        for (int i = 0; i < s.n; i++) {
            BlockPos p = pos(s, i);
            if (level.getBlockState(p) != s.states[i]) {
                level.setBlock(p, s.states[i], 2 | 16);
            }
        }
    }

    private void migrate(Structure s) {
        int k = site(s.world.world);
        if (k == 0 || siteLevels[0] == null || siteLevels[k] == null) {
            return;
        }
        ServerLevel from = siteLevels[0];
        int moved = 0;
        for (int i = 0; i < s.n; i++) {
            BlockPos p = pos(s, i);
            BlockState st = from.getBlockState(p);
            if (st.isAir() || st.getBlock() != s.states[i].getBlock()) {
                continue;
            }
            if (from.getBlockEntity(p) != null) {
                org.bukkit.block.BlockState snap = sites[0].getBlockAt(p.getX(), p.getY(), p.getZ()).getState();
                snap.copy(new Location(sites[k], p.getX(), p.getY(), p.getZ())).update(true, false);
            }
            clearCell(from, p);
            moved++;
        }
        if (moved > 0) {
            plugin.getLogger().info(Lang.t("engine.yard.parcelle_migree", s.id, moved, NAMES[k]));
        }
    }

    void wipe(Structure s, boolean writeOwn) {
        ServerLevel level = level(s);
        LongOpenHashSet own = new LongOpenHashSet();
        BitSet regs = new BitSet();
        regs.set(0);
        for (int i = 0; i < s.n; i++) {
            BlockPos p = pos(s, i);
            own.add(p.asLong());
            regs.set(s.o(i));
            if (writeOwn && level.getBlockState(p) != s.states[i]) {
                level.setBlock(p, s.states[i], 2 | 16);
            }
        }
        int[] b = s.bounds(2);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int o = regs.nextSetBit(0); o >= 0; o = regs.nextSetBit(o + 1)) {
            int[] box = Plots.box(s.plot, o, b);
            int x0 = box[0], y0 = box[1], z0 = box[2], x1 = box[3], y1 = box[4], z1 = box[5];
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        m.set(x, y, z);
                        if (!own.contains(m.asLong())) {
                            clearCell(level, m);
                        }
                    }
                }
            }
        }
    }

    public void adopt(Structure s, Map<Long, org.bukkit.block.BlockState> snaps, int ox, int oy, int oz) {
        if (mainWorld == null || s.plot > 0) {
            return;
        }
        ServerLevel level = level(s);
        claim(s, allocate());
        wipe(s, false);
        for (int i = 0; i < s.n; i++) {
            BlockPos p = pos(s, i);
            org.bukkit.block.BlockState snap = snaps == null ? null : snaps.get(BlockPos.asLong(ox + s.vx[i], oy + s.vy[i], oz + s.vz[i]));
            if (snap != null) {
                org.bukkit.block.BlockState c = snap.copy(new Location(world(s), p.getX(), p.getY(), p.getZ()));
                c.setBlockData(CraftBlockData.createData(s.states[i]));
                c.update(true, false);
            } else {
                level.setBlock(p, s.states[i], 2 | 16);
            }
        }
        wake(s);
        dirty.add(s.plot);
    }

    private void wake(Structure s) {
        ServerLevel level = level(s);
        for (int i = 0; i < s.n; i++) {
            Wake.cell(level, pos(s, i));
        }
    }

    public void ensure(Structure s) {
        if (s.plot <= 0) {
            adopt(s, null, 0, 0, 0);
        } else if (chunks.asleep(s)) {
            chunks.force(s);
        }
    }

    public static Map<Long, org.bukkit.block.BlockState> snapshot(List<Block> blocks) {
        Map<Long, org.bukkit.block.BlockState> out = new HashMap<>();
        boolean any = false;
        for (Block b : blocks) {
            BlockState st = ((CraftBlockData) b.getBlockData()).getState();
            if (BlockRules.worthy(st)) {
                any = true;
                break;
            }
        }
        if (!any) {
            return null;
        }
        for (Block b : blocks) {
            out.put(BlockPos.asLong(b.getX(), b.getY(), b.getZ()), b.getState());
        }
        return out;
    }

    public boolean restore(Structure s, int i, Block target, BlockState rotated) {
        if (s.plot <= 0 || mainWorld == null) {
            return false;
        }
        BlockPos p = pos(s, i);
        if (plugin.engine.shadows != null) {
            plugin.engine.shadows.forget(target.getWorld(), BlockPos.asLong(target.getX(), target.getY(), target.getZ()));
        }
        org.bukkit.block.BlockState snap = world(s).getBlockAt(p.getX(), p.getY(), p.getZ()).getState();
        org.bukkit.block.BlockState c = snap.copy(target.getLocation());
        c.setBlockData(CraftBlockData.createData(rotated));
        c.update(true, false);
        return true;
    }

    public void release(Structure s) {
        if (s.plot <= 0 || mainWorld == null) {
            return;
        }
        ServerLevel level = level(s);
        if (owners.get(s.plot) != s) {
            return;
        }
        bridge.drop(s.plot, true);
        for (int i = 0; i < s.n; i++) {
            if (s.o(i) != 0) {
                clearCell(level, pos(s, i));
            }
        }
        relays.forget(s.plot);
        LongOpenHashSet px = proxies.forget(s.plot);
        if (px != null) {
            for (long k : px) {
                clearCell(level, BlockPos.of(k));
            }
        }
        scanner.pending.remove(s.plot);
        int[] b = s.bounds(1);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = b[0]; x <= b[3]; x++) {
            for (int y = b[1]; y <= b[4]; y++) {
                for (int z = b[2]; z <= b[5]; z++) {
                    m.set(Plots.originX(s.plot) + x, Plots.BASE_Y + y, z);
                    clearCell(level, m);
                }
            }
        }
        forget(s);
        used.clear(s.plot);
        s.plot(-1);
    }

    public void park(Structure s) {
        if (s.plot <= 0 || mainWorld == null || owners.get(s.plot) != s) {
            return;
        }
        bridge.drop(s.plot, false);
        relays.forget(s.plot);
        LongOpenHashSet px = proxies.forget(s.plot);
        if (px != null) {
            for (long k : px) {
                clearCell(level(s), BlockPos.of(k));
            }
        }
        scanner.pending.remove(s.plot);
        forget(s);
        s.plot(-1);
    }

    public void reserve(int plot) {
        if (plot > 0 && !owners.containsKey(plot)) {
            used.set(plot);
        }
    }

    private void forget(Structure s) {
        chunks.release(s.plot, world(s));
        owners.remove(s.plot);
        dirty.remove(s.plot);
        tipped.remove(s.plot);
        ticking.remove(s.plot);
    }

    void clearCell(ServerLevel level, BlockPos p) {
        BlockState st = level.getBlockState(p);
        if (st.isAir()) {
            return;
        }
        BlockEntity be = level.getBlockEntity(p);
        if (be instanceof Container c) {
            c.clearContent();
        }
        level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16);
    }

    public void dropContents(Structure s, int i, double[] at) {
        if (s.plot <= 0) {
            return;
        }
        ServerLevel level = level(s);
        BlockPos p = pos(s, i);
        BlockEntity be = level.getBlockEntity(p);
        if (be instanceof Container c) {
            World w = s.world.world;
            for (int k = 0; k < c.getContainerSize(); k++) {
                net.minecraft.world.item.ItemStack it = c.getItem(k);
                if (!it.isEmpty()) {
                    w.dropItemNaturally(new Location(w, at[0], at[1], at[2]), CraftItemStack.asBukkitCopy(it));
                }
            }
            c.clearContent();
        }
    }

    public void tick(int t) {
        if (mainWorld != null && t % 20 == 5) {
            long p0 = Prof.t();
            fires.tick();
            Prof.add("yard.fires", p0);
        }
        if (mainWorld != null) {
            carts.tick(t);
        }
        if (mainWorld == null || owners.isEmpty()) {
            return;
        }
        tick = t;
        if (t % 20 == 0) {
            syncTime();
        }
        if (t % 100 == 37) {
            chunks.rest();
        }
        long p0 = Prof.t();
        if (t % 80 == 0) {
            markers.auras();
            markers.refresh();
            Prof.add("yard.auras", p0);
        }
        if (t % 10 == 0) {
            p0 = Prof.t();
            spawners.tick();
            Prof.add("yard.generators", p0);
            p0 = Prof.t();
            ears.tick(chunks.awake());
            Prof.add("yard.ears", p0);
            p0 = Prof.t();
            beds.checkSleepers();
            springs.tick();
            signs.expireSigns();
            Prof.add("yard.misc", p0);
        }
        p0 = Prof.t();
        doubles.tick();
        Prof.add("yard.doubles", p0);
        p0 = Prof.t();
        portals.tick(t);
        hives.tick(t);
        contacts.tick(t);
        geyser.tick(t);
        conduits.tick(t);
        falls.tick(t);
        Prof.add("yard.portals", p0);
        List<Structure> list = new ArrayList<>(owners.values());
        for (Structure s : list) {
            if (chunks.asleep(s)) {
                continue;
            }
            if (owners.get(s.plot) != s || !s.world.bodies.containsKey(s.id) || !s.hasInfo) {
                continue;
            }
            if (!nearPlayer(s, LIVE)) {
                if (dirty.contains(s.plot) && t - scanner.lastScan.getOrDefault(s.plot, -10) >= 2) {
                    dirty.remove(s.plot);
                    scanner.lastScan.put(s.plot, t);
                    scanner.scan(s);
                }
                continue;
            }
            p0 = Prof.t();
            Integer speed = s.world.world.getGameRuleValue(GameRule.RANDOM_TICK_SPEED);
            scanner.randomTicks(s, speed == null ? 3 : speed);
            Prof.add("yard.random", p0);
            p0 = Prof.t();
            proxies.layers(s);
            Prof.add("yard.layers", p0);
            p0 = Prof.t();
            scanner.tilt(s);
            Prof.add("yard.tilt", p0);
            if ((t & 1) == 0) {
                p0 = Prof.t();
                bridge.tick(s);
                Prof.add("yard.deck", p0);
            }
            boolean due = (t + s.id) % scanner.period(s) == 0;
            if (!due && dirty.contains(s.plot) && t - scanner.lastScan.getOrDefault(s.plot, -10) >= 2) {
                due = true;
            }
            if (due) {
                dirty.remove(s.plot);
                scanner.lastScan.put(s.plot, t);
                p0 = Prof.t();
                scanner.scan(s);
                Prof.add("yard.scan", p0);
            }
        }
    }

    private static final double LIVE = 96;

    private void syncTime() {
        World[] ref = new World[sites.length];
        for (Structure s : owners.values()) {
            if (chunks.asleep(s)) {
                continue;
            }
            int k = site(s.world.world);
            if (ref[k] == null && !s.world.world.getPlayers().isEmpty()) {
                ref[k] = s.world.world;
            }
        }
        for (int k = 0; k < sites.length; k++) {
            World w = sites[k];
            World r = ref[k] != null ? ref[k] : k == 0 ? Bukkit.getWorlds().get(0) : null;
            if (w == null || r == null) {
                continue;
            }
            if (Math.abs(w.getFullTime() - r.getFullTime()) > 40) {
                w.setFullTime(r.getFullTime());
            }
            if (w.hasStorm() != r.hasStorm()) {
                w.setStorm(r.hasStorm());
            }
            if (w.isThundering() != r.isThundering()) {
                w.setThundering(r.isThundering());
            }
        }
    }

    static final Direction[] DIRS = Direction.values();

    <T> T attribute(Structure s, int idx, EnvironmentAttribute<T> a) {
        double[] c = new double[3];
        s.center(idx, c);
        return s.world.level.environmentAttributes().getValue(a, new Vec3(c[0], c[1], c[2]));
    }

    <T> T attribute(Structure s, double x, double y, double z, EnvironmentAttribute<T> a) {
        double[] c = new double[3];
        s.worldOfLocalGrid((float) x, (float) y, (float) z, c);
        return s.world.level.environmentAttributes().getValue(a, new Vec3(c[0], c[1], c[2]));
    }

    boolean nearPlayer(Structure s, double extra) {
        for (Player p : s.world.world.getPlayers()) {
            double dx = p.getLocation().getX() - s.px, dz = p.getLocation().getZ() - s.pz, r = s.radius + extra;
            if (dx * dx + dz * dz < r * r) {
                return true;
            }
        }
        return false;
    }

    public void entityData(Structure s, Frame out) {
        if (mainWorld == null || s.plot <= 0 || !s.solid) {
            return;
        }
        for (int j = 0; j < s.solidVoxel.length && j < s.solidStates.length && j < s.solidPos.length; j++) {
            int i = s.solidVoxel[j];
            if (i < 0 || i >= s.n || !s.solidStates[j].hasBlockEntity()) {
                continue;
            }
            var pk = dataPacket(s, i, BlockPos.of(s.solidPos[j]), s.solidStates[j]);
            if (pk != null) {
                out.add(pk);
            }
        }
    }

    Packet<? super ClientGamePacketListener> dataPacket(Structure s, int i, BlockPos wp, BlockState st) {
        ServerLevel level = level(s);
        BlockEntity be = level.getBlockEntity(pos(s, i));
        if (be == null) {
            return null;
        }
        try {
            CompoundTag tag = be.getUpdateTag(level.registryAccess());
            if (tag.isEmpty()) {
                return null;
            }
            BlockEntity copy = BlockEntity.loadStatic(wp, st, be.saveWithFullMetadata(level.registryAccess()), level.registryAccess());
            if (copy == null) {
                return null;
            }
            copy.setLevel(s.world.level);
            return Net.blockEntityData(copy, tag);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    public boolean openSign(ServerPlayer sp, Structure s, BlockPos signPos, Object slot, ServerGamePacketListenerImpl real) {
        return signs.openSign(sp, s, signPos, slot, real);
    }

    public static boolean night(World w) {
        long t = w.getTime();
        return t >= 12542 && t <= 23459 || w.isThundering();
    }

    public String describe() {
        return String.format(Locale.ROOT, Lang.raw("engine.yard.chantier_parcelle_analyse_mise_jour"), owners.size(), scans, applied, ears.count(), ears.relayed, bridge.count(), plugin.engine.shadows == null ? -1 : plugin.engine.shadows.count(), markers.heard, markers.struck, spawners.bred, fires.spread, fires.caught);
    }

    public Map<Integer, Structure> owners() {
        return owners;
    }
}
