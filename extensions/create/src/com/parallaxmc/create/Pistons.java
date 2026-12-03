package com.parallaxmc.create;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Keys;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.machines.BlockRules;
import com.parallaxmc.engine.machines.Glue;
import com.parallaxmc.engine.machines.Yard;
import com.parallaxmc.engine.physics.SimWorld;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Piston;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.joml.Quaternionf;

public final class Pistons implements Listener {
    public static final String NAME = "Mechanical piston";
    public static final int MAX_BLOCKS = 4096;
    public static final int MAX_LEN = 16;
    public static NamespacedKey lenKey;

    public static final class P {
        public UUID world;
        public int x;
        public int y;
        public int z;
        public BlockFace face;
        public int len;
        public int moved;
        public boolean extended;
        public boolean busy;
        public boolean lastPowered;
        public boolean powerKnown;
        public double shown;
        public double target;
        public double rate;
        public boolean show;
        public Structure moving;
        public List<Glue.Region> glued = List.of();
        public int dx;
        public int dy;
        public int dz;
        public int lx;
        public int ly;
        public int lz;
        public double sx;
        public double sy;
        public double sz;
        public boolean started;
        public boolean sticky;
        public List<Block> ghosts = List.of();
    }

    public static boolean isPiston(Material m) {
        return m == Material.PISTON || m == Material.STICKY_PISTON;
    }

    final Host plugin;
    public final Map<String, P> all = new LinkedHashMap<>();
    public final Map<String, String> parts = new HashMap<>();
    final File file;
    public double speed = 4.0;

    final PistonStore store = new PistonStore(this);

    final PistonReach reach = new PistonReach(this);

    public Pistons(Host plugin) {
        this.plugin = plugin;
        lenKey = Keys.of("piston_len");
        this.file = new File(plugin.getDataFolder(), "pistons.yml");
        speed = plugin.getConfig().getDouble("piston.speed", 4.0);
    }

    public static ItemStack item(int len) {
        return item(len, false);
    }

    public static ItemStack item(int len, boolean sticky) {
        ItemStack it = new ItemStack(sticky ? Material.STICKY_PISTON : Material.PISTON);
        ItemMeta m = it.getItemMeta();
        m.setDisplayName(ChatColor.RESET + "" + ChatColor.GOLD + (sticky ? Lang.t("create.pistons.collant", NAME) : NAME));
        m.setLore(List.of(ChatColor.GRAY + Lang.raw("create.pistons.pousse_autant_blocs_que_veux"), ChatColor.GRAY + Lang.raw("create.pistons.entraine_ceux_colles_slime_miel"), sticky ? ChatColor.GREEN + Lang.raw("create.pistons.collant_ramene_les_blocs_rentrant") : ChatColor.GRAY + Lang.raw("create.pistons.normal_rentre_seul_les_blocs"), ChatColor.GRAY + Lang.raw("create.pistons.actionne_redstone"), ChatColor.GRAY + Lang.raw("create.pistons.course_cle_reglage_piston_cle"), ChatColor.YELLOW + Lang.f("create.pistons.stroke", len)));
        m.getPersistentDataContainer().set(lenKey, PersistentDataType.INTEGER, len);
        it.setItemMeta(m);
        return it;
    }

    static String key(World w, int x, int y, int z) {
        return w.getUID() + ":" + x + ":" + y + ":" + z;
    }

    static String key(Block b) {
        return key(b.getWorld(), b.getX(), b.getY(), b.getZ());
    }

    Engine e() {
        return plugin.engine;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent ev) {
        ItemStack it = ev.getItemInHand();
        if (!isPiston(it.getType()) || !it.hasItemMeta()) {
            return;
        }
        Integer len = it.getItemMeta().getPersistentDataContainer().get(lenKey, PersistentDataType.INTEGER);
        if (len == null) {
            return;
        }
        Block b = ev.getBlockPlaced();
        P p = new P();
        p.world = b.getWorld().getUID();
        p.x = b.getX();
        p.y = b.getY();
        p.z = b.getZ();
        p.face = ((Directional) b.getBlockData()).getFacing();
        p.len = Math.max(1, Math.min(MAX_LEN, len));
        p.sticky = b.getType() == Material.STICKY_PISTON;
        p.lastPowered = b.isBlockIndirectlyPowered();
        all.put(key(b), p);
        store.save();
        ev.getPlayer().sendActionBar(Component.text(Lang.t("create.pistons.piston_mecanique_pose_course_bloc", p.len), NamedTextColor.GOLD));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent ev) {
        String k = key(ev.getBlock());
        P p = all.get(k);
        if (p == null) {
            String owner = parts.get(k);
            if (owner != null && all.containsKey(owner)) {
                ev.setCancelled(true);
            }
            return;
        }
        if (p.busy) {
            ev.setCancelled(true);
            return;
        }
        clearParts(p);
        p.show = false;
        all.remove(k);
        store.save();
        if (ev.getPlayer().getGameMode() != GameMode.CREATIVE) {
            ev.setDropItems(false);
            ev.getBlock().getWorld().dropItemNaturally(ev.getBlock().getLocation().add(0.5, 0.5, 0.5), item(p.len, ev.getBlock().getType() == Material.STICKY_PISTON));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onVanillaExtend(BlockPistonExtendEvent ev) {
        if (all.containsKey(key(ev.getBlock()))) {
            ev.setCancelled(true);
            return;
        }
        if (plugin.glue != null && !ev.isCancelled()) {
            Block front = ev.getBlock().getRelative(ev.getDirection());
            boolean glued = plugin.glue.regionAt(front) != null;
            for (Block b : ev.getBlocks()) {
                glued |= plugin.glue.regionAt(b) != null;
            }
            if (glued) {
                ev.setCancelled(true);
                Block b = ev.getBlock();
                P p = new P();
                p.world = b.getWorld().getUID();
                p.x = b.getX();
                p.y = b.getY();
                p.z = b.getZ();
                p.face = ev.getDirection();
                p.len = 1;
                p.sticky = b.getType() == Material.STICKY_PISTON;
                p.lastPowered = true;
                all.put(key(b), p);
                store.save();
                Bukkit.getScheduler().runTask(plugin, () -> extend(p, null));
                return;
            }
        }
        for (Block b : ev.getBlocks()) {
            if (parts.containsKey(key(b))) {
                ev.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onVanillaRetract(BlockPistonRetractEvent ev) {
        if (all.containsKey(key(ev.getBlock()))) {
            ev.setCancelled(true);
            return;
        }
        for (Block b : ev.getBlocks()) {
            if (parts.containsKey(key(b))) {
                ev.setCancelled(true);
                return;
            }
        }
    }

    public static final String KEY_NAME = "Piston stroke key";

    public static ItemStack key() {
        ItemStack it = new ItemStack(Material.TRIPWIRE_HOOK);
        ItemMeta m = it.getItemMeta();
        m.setDisplayName(ChatColor.RESET + "" + ChatColor.AQUA + KEY_NAME);
        m.setLore(List.of(ChatColor.GRAY + Lang.raw("create.pistons.clic_droit_sur_piston_mecanique"), ChatColor.GRAY + Lang.raw("create.pistons.vise_long_son_axe_apercu"), ChatColor.GRAY + Lang.raw("create.pistons.clic_droit_valider_shift_clic")));
        it.setItemMeta(m);
        return it;
    }

    public static boolean isKey(ItemStack it) {
        return it != null && it.getType() == Material.TRIPWIRE_HOOK && it.hasItemMeta() && it.getItemMeta().hasDisplayName() && ChatColor.stripColor(it.getItemMeta().getDisplayName()).equals(KEY_NAME);
    }

    public final Map<UUID, String> selected = new HashMap<>();
    public final Map<UUID, int[]> aimed = new HashMap<>();

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(PlayerInteractEvent ev) {
        if (ev.getHand() != EquipmentSlot.HAND || !isKey(ev.getItem())) {
            return;
        }
        if (ev.getAction() != Action.RIGHT_CLICK_BLOCK && ev.getAction() != Action.RIGHT_CLICK_AIR) {
            return;
        }
        ev.setCancelled(true);
        Player pl = ev.getPlayer();
        if (pl.isSneaking()) {
            selected.remove(pl.getUniqueId());
            pl.sendActionBar(Component.text(Lang.t("create.pistons.reglage_annule"), NamedTextColor.GRAY));
            return;
        }
        Block b = ev.getClickedBlock();
        if (b != null) {
            String k = key(b);
            P hit = all.get(k);
            if (hit == null && parts.containsKey(k)) {
                hit = all.get(parts.get(k));
            }
            if (hit != null) {
                selected.put(pl.getUniqueId(), key(world(hit), hit.x, hit.y, hit.z));
                pl.sendActionBar(Component.text(Lang.t("create.pistons.piston_choisi_course_vise_jusqu", hit.len), NamedTextColor.AQUA));
                pl.playSound(pl.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.7f, 1.6f);
                return;
            }
        }
        String sk = selected.get(pl.getUniqueId());
        P p = sk == null ? null : all.get(sk);
        int[] a = aimed.get(pl.getUniqueId());
        if (p == null || a == null) {
            pl.sendActionBar(Component.text(Lang.t("create.pistons.clic_droit_abord_sur_piston"), NamedTextColor.RED));
            return;
        }
        if (p.busy) {
            pl.sendActionBar(Component.text(Lang.t("create.pistons.piston_bouge_attends_arrete"), NamedTextColor.RED));
            return;
        }
        p.len = a[0];
        store.save();
        selected.remove(pl.getUniqueId());
        pl.sendActionBar(Component.text(Lang.t("create.pistons.course_reglee_bloc", p.len, (p.extended ? Lang.t("create.pistons.prochain_cycle") : "")), NamedTextColor.GREEN));
        pl.playSound(pl.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.8f);
    }

    public P byKey(String k) {
        return k == null ? null : all.get(k);
    }

    public int reach(P p, int len) {
        Block base = base(p);
        if (base == null) {
            return 0;
        }
        List<Block> set = reach.collect(base.getRelative(p.face), p.face, base);
        if (set == null) {
            return 0;
        }
        return reach.travel(set, p.face, len, base, 1);
    }

    public List<Block> pushed(P p) {
        Block base = base(p);
        return base == null ? null : reach.collect(base.getRelative(p.face), p.face, base);
    }

    public void toggle(P p, Player who) {
        if (p.busy) {
            return;
        }
        if (p.extended) {
            retract(p, who);
        } else {
            extend(p, who);
        }
    }

    public World world(P p) {
        return Bukkit.getWorld(p.world);
    }

    public Block base(P p) {
        World w = world(p);
        return w == null ? null : w.getBlockAt(p.x, p.y, p.z);
    }

    public void extend(P p, Player who) {
        Block base = base(p);
        if (base == null || !isPiston(base.getType())) {
            return;
        }
        BlockFace f = p.face;
        List<Block> set = reach.collect(base.getRelative(f), f, base);
        if (set == null) {
            blocked(p, who, Lang.raw("create.pistons.bloque_bloc_immobile_obsidienne_coffre") + Lang.t("create.pistons.blocks", MAX_BLOCKS) + ".");
            return;
        }
        int t = reach.travel(set, f, p.len, base, 1);
        if (t == 0) {
            blocked(p, who, Lang.raw("create.pistons.bloque_pas_place_devant"));
            return;
        }
        p.moved = t;
        p.extended = true;
        start(p, set, f, t, true);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.extended) {
                setExtended(base, true);
            }
        });
        if (who != null) {
            who.sendActionBar(Component.text(Lang.t("create.pistons.piston_bloc_pousse", set.size(), t), NamedTextColor.GOLD));
        }
    }

    public void retract(P p, Player who) {
        Block base = base(p);
        if (base == null) {
            return;
        }
        BlockFace f = p.face;
        clearParts(p);
        p.sticky = base.getType() == Material.STICKY_PISTON;
        Block front = base.getRelative(f.getModX() * (p.moved + 1), f.getModY() * (p.moved + 1), f.getModZ() * (p.moved + 1));
        List<Block> set = p.sticky ? reach.collect(front, f, null) : new ArrayList<>();
        if (set == null) {
            set = new ArrayList<>();
        }
        int t = set.isEmpty() ? p.moved : reach.travel(set, f, p.moved, null, -1);
        if (t < p.moved) {
            set = new ArrayList<>();
            t = p.moved;
        }
        p.extended = false;
        start(p, set, f, t, false);
    }

    private void blocked(P p, Player who, String msg) {
        Block base = base(p);
        if (base != null) {
            base.getWorld().playSound(base.getLocation(), Sound.BLOCK_PISTON_CONTRACT, 0.4f, 0.6f);
        }
        if (who != null) {
            who.sendMessage(ChatColor.RED + msg);
        }
    }

    private void start(P p, List<Block> set, BlockFace f, int t, boolean out) {
        Block base = base(p);
        World w = base.getWorld();
        p.busy = true;
        p.target = out ? t : 0;
        if (!p.show) {
            p.shown = out ? 0 : t;
            p.rate = 0;
            p.show = true;
        }
        w.playSound(base.getLocation(), out ? Sound.BLOCK_PISTON_EXTEND : Sound.BLOCK_PISTON_CONTRACT, 0.8f, 0.8f);
        p.moving = null;
        p.started = false;
        if (set.isEmpty()) {
            if (out) {
                ram(p, base, f, t);
            }
            return;
        }
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        for (Block b : set) {
            minX = Math.min(minX, b.getX());
            minY = Math.min(minY, b.getY());
            minZ = Math.min(minZ, b.getZ());
        }
        List<short[]> vox = new ArrayList<>();
        List<BlockState> states = new ArrayList<>();
        for (Block b : set) {
            vox.add(new short[] {(short) (b.getX() - minX), (short) (b.getY() - minY), (short) (b.getZ() - minZ)});
            states.add(((CraftBlockData) b.getBlockData()).getState());
        }
        p.glued = plugin.glue == null ? List.of() : plugin.glue.within(set);
        Map<Long, org.bukkit.block.BlockState> snaps = e().yard != null ? Yard.snapshot(set) : null;
        if (snaps != null) {
            BlockRules.emptyContainers(set);
        }
        int sgn = out ? 1 : -1;
        p.dx = f.getModX() * t * sgn;
        p.dy = f.getModY() * t * sgn;
        p.dz = f.getModZ() * t * sgn;
        for (Block b : set) {
            b.setType(Material.BARRIER, false);
            e().markDirty(w, b.getX(), b.getY(), b.getZ());
        }
        p.ghosts = new ArrayList<>(set);
        SimWorld sw = e().world(w);
        Structure s = new Structure(e().newId(), sw, "piston", Structure.KINEMATIC, 0, vox, states);
        s.exact = true;
        int sign = out ? 1 : -1;
        int fx = minX, fy = minY, fz = minZ;
        PistonGlide gl = new PistonGlide(f.getModX() * t * sign, f.getModY() * t * sign, f.getModZ() * t * sign, speed, () -> Bukkit.getScheduler().runTask(plugin, () -> land(p, s, fx + f.getModX() * t * sign, fy + f.getModY() * t * sign, fz + f.getModZ() * t * sign)));
        gl.target = new double[] {fx + f.getModX() * t * sign, fy + f.getModY() * t * sign, fz + f.getModZ() * t * sign};
        gl.go = () -> Bukkit.getScheduler().runTask(plugin, () -> unghost(p));
        gl.stall = k -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (out) {
                p.moved = k;
                p.target = k;
                p.extended = k > 0;
            }
            land(p, s, fx + f.getModX() * k * sign, fy + f.getModY() * k * sign, fz + f.getModZ() * k * sign);
        });
        s.behavior = gl;
        e().add(s, minX, minY, minZ, new Quaternionf());
        if (snaps != null) {
            e().yard.adopt(s, snaps, minX, minY, minZ);
        }
        p.moving = s;
        p.lx = fx + f.getModX() * t * sign;
        p.ly = fy + f.getModY() * t * sign;
        p.lz = fz + f.getModZ() * t * sign;
    }

    private void ram(P p, Block base, BlockFace f, int t) {
        SimWorld sw = e().world(base.getWorld());
        List<short[]> vox = new ArrayList<>();
        vox.add(new short[] {0, 0, 0});
        List<BlockState> states = new ArrayList<>();
        states.add(((CraftBlockData) Material.BARRIER.createBlockData()).getState());
        Structure s = new Structure(e().newId(), sw, "piston", Structure.KINEMATIC, 0, vox, states);
        s.exact = true;
        Runnable gone = () -> {
            if (s.world.bodies.containsKey(s.id)) {
                e().remove(s);
            }
            p.moving = null;
        };
        PistonGlide gl = new PistonGlide(f.getModX() * t, f.getModY() * t, f.getModZ() * t, speed, () -> Bukkit.getScheduler().runTask(plugin, () -> {
            gone.run();
            p.shown = p.target;
            p.rate = 0;
            finish(p);
        }));
        gl.target = new double[] {base.getX() + f.getModX() * t, base.getY() + f.getModY() * t, base.getZ() + f.getModZ() * t};
        gl.stall = k -> Bukkit.getScheduler().runTask(plugin, () -> {
            gone.run();
            p.moved = k;
            p.target = k;
            p.extended = k > 0;
            p.shown = k;
            p.rate = 0;
            finish(p);
        });
        s.behavior = gl;
        e().add(s, base.getX(), base.getY(), base.getZ(), new Quaternionf());
        p.moving = s;
    }

    private void unghost(P p) {
        for (Block b : p.ghosts) {
            if (b.getType() == Material.BARRIER) {
                b.setType(Material.AIR, false);
                e().markDirty(b.getWorld(), b.getX(), b.getY(), b.getZ());
            }
        }
        p.ghosts = List.of();
    }

    private void land(P p, Structure s, int ox, int oy, int oz) {
        World w = s.world.world;
        unghost(p);
        int sky = 0, glow = 0;
        int step = Math.max(1, s.n / 64);
        for (int i = 0; i < s.n; i += step) {
            Block b = w.getBlockAt(ox + s.vx[i], oy + s.vy[i], oz + s.vz[i]);
            sky = Math.max(sky, b.getLightFromSky());
            glow = Math.max(glow, b.getLightFromBlocks());
        }
        e().render.landed(s, (glow << 4) | (sky << 20));
        for (int i = 0; i < s.n; i++) {
            Block b = w.getBlockAt(ox + s.vx[i], oy + s.vy[i], oz + s.vz[i]);
            if (e().yard == null || !e().yard.restore(s, i, b, s.states[i])) {
                b.setBlockData(CraftBlockData.createData(s.states[i]), false);
            }
            e().markDirty(w, b.getX(), b.getY(), b.getZ());
        }
        s.behavior = null;
        settle(w, s, ox, oy, oz);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (s.world.bodies.containsKey(s.id)) {
                e().remove(s);
            }
        }, 2);
        p.moving = null;
        p.shown = p.target;
        if (plugin.glue != null && !p.glued.isEmpty()) {
            plugin.glue.translate(p.glued, p.dx, p.dy, p.dz);
            p.glued = List.of();
        }
        finish(p);
    }

    private void settle(World w, Structure s, int ox, int oy, int oz) {
        Set<Long> cells = new HashSet<>();
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, y0 = Integer.MAX_VALUE;
        for (int i = 0; i < s.n; i++) {
            cells.add(Structure.key(s.vx[i], s.vy[i], s.vz[i]));
            x0 = Math.min(x0, ox + s.vx[i]);
            x1 = Math.max(x1, ox + s.vx[i] + 1);
            z0 = Math.min(z0, oz + s.vz[i]);
            z1 = Math.max(z1, oz + s.vz[i] + 1);
            y0 = Math.min(y0, oy + s.vy[i]);
            y1 = Math.max(y1, oy + s.vy[i] + 1);
        }
        for (Player pl : w.getPlayers()) {
            Location l = pl.getLocation();
            if (l.getX() < x0 - 0.3 || l.getX() > x1 + 0.3 || l.getZ() < z0 - 0.3 || l.getZ() > z1 + 0.3 || l.getY() < y0 || l.getY() > y1 + 0.1) {
                continue;
            }
            double want = Double.NaN;
            for (int i = 0; i < s.n; i++) {
                if (cells.contains(Structure.key(s.vx[i], s.vy[i] + 1, s.vz[i]))) {
                    continue;
                }
                double bx = ox + s.vx[i], bz = oz + s.vz[i], top = oy + s.vy[i] + 1;
                if (l.getX() + 0.3 <= bx || l.getX() - 0.3 >= bx + 1 || l.getZ() + 0.3 <= bz || l.getZ() - 0.3 >= bz + 1) {
                    continue;
                }
                if (l.getY() < top + 0.35 && l.getY() > top - 0.3 && (Double.isNaN(want) || top > want)) {
                    want = top;
                }
            }
            if (!Double.isNaN(want)) {
                e().vertex.settle(pl, want + 0.0005);
            }
        }
    }

    private void finish(P p) {
        p.busy = false;
        Block base = base(p);
        if (base == null) {
            return;
        }
        if (p.extended) {
            for (int k = 1; k <= p.moved; k++) {
                Block c = base.getRelative(p.face.getModX() * k, p.face.getModY() * k, p.face.getModZ() * k);
                if (reach.free(c)) {
                    c.setType(Material.BARRIER, false);
                    parts.put(key(c), key(base));
                }
            }
            p.shown = p.moved;
            p.rate = 0;
            p.show = true;
        } else {
            p.shown = 0;
            p.rate = 0;
            p.show = false;
            setExtended(base, false);
            p.moved = 0;
        }
        store.save();
        boolean powered = base.isBlockIndirectlyPowered();
        p.lastPowered = powered;
    }

    private void clearParts(P p) {
        Block base = base(p);
        if (base == null) {
            return;
        }
        String owner = key(base);
        parts.entrySet().removeIf(en -> {
            if (!en.getValue().equals(owner)) {
                return false;
            }
            String[] k = en.getKey().split(":");
            Block b = base.getWorld().getBlockAt(Integer.parseInt(k[1]), Integer.parseInt(k[2]), Integer.parseInt(k[3]));
            if (b.getType() == Material.BARRIER) {
                b.setType(Material.AIR, false);
            }
            return true;
        });
    }

    private static void setExtended(Block base, boolean v) {
        BlockData d = base.getBlockData();
        if (d instanceof Piston pd && pd.isExtended() != v) {
            pd.setExtended(v);
            base.setBlockData(pd, false);
        }
    }

    public static final float POLE = 0.23f;
    public static final float RECESS = 0.75f;

    public void tick(int tick) {
        if (tick % 40 == 0) {
            boolean pruned = all.values().removeIf(p -> {
                World w = world(p);
                if (p.busy || w == null || !w.isChunkLoaded(p.x >> 4, p.z >> 4) || isPiston(w.getBlockAt(p.x, p.y, p.z).getType())) {
                    return false;
                }
                clearParts(p);
                p.show = false;
                return true;
            });
            if (pruned) {
                store.save();
            }
        }
        for (P p : all.values()) {
            World w = world(p);
            if (w == null || !w.isChunkLoaded(p.x >> 4, p.z >> 4)) {
                continue;
            }
            if (p.busy) {
                double ext;
                Structure s = p.moving;
                if (s != null) {
                    if (!s.hasInfo) {
                        continue;
                    }
                    if (!p.started) {
                        p.started = true;
                        p.sx = s.px;
                        p.sy = s.py;
                        p.sz = s.pz;
                    }
                    double d = (s.px - p.sx) * p.face.getModX() + (s.py - p.sy) * p.face.getModY() + (s.pz - p.sz) * p.face.getModZ();
                    ext = p.target > 0 ? Math.abs(d) : p.moved - Math.abs(d);
                } else {
                    double step = speed * 0.05;
                    ext = p.shown + Math.signum(p.target - p.shown) * Math.min(step, Math.abs(p.target - p.shown));
                    if (Math.abs(ext - p.target) < 1e-6) {
                        p.shown = p.target;
                        p.rate = 0;
                        finish(p);
                        continue;
                    }
                }
                p.rate = ext - p.shown;
                p.shown = ext;
                continue;
            }
            if (tick % 2 != 0) {
                continue;
            }
            Block base = w.getBlockAt(p.x, p.y, p.z);
            if (!isPiston(base.getType())) {
                continue;
            }
            p.sticky = base.getType() == Material.STICKY_PISTON;
            boolean powered = base.isBlockIndirectlyPowered();
            if (!p.powerKnown) {
                p.powerKnown = true;
                p.lastPowered = powered;
            }
            if (powered != p.lastPowered) {
                p.lastPowered = powered;
                if (powered != p.extended) {
                    toggle(p, null);
                }
            }
            if (p.extended && !p.show) {
                p.shown = p.moved;
                p.rate = 0;
                p.show = true;
            }
        }
    }

    public P register(Block b, BlockFace face, int len) {
        return register(b, face, len, false);
    }

    public P register(Block b, BlockFace face, int len, boolean sticky) {
        b.setBlockData((sticky ? Material.STICKY_PISTON : Material.PISTON).createBlockData(d -> ((Directional) d).setFacing(face)), false);
        P p = new P();
        p.world = b.getWorld().getUID();
        p.x = b.getX();
        p.y = b.getY();
        p.z = b.getZ();
        p.face = face;
        p.len = Math.max(1, Math.min(MAX_LEN, len));
        p.sticky = sticky;
        p.lastPowered = b.isBlockIndirectlyPowered();
        all.put(key(b), p);
        store.save();
        return p;
    }

    public P nearest(Location l, double max) {
        P best = null;
        double bd = max * max;
        for (P p : all.values()) {
            if (!p.world.equals(l.getWorld().getUID()) || !isPiston(l.getWorld().getBlockAt(p.x, p.y, p.z).getType())) {
                continue;
            }
            double d = l.distanceSquared(new Location(l.getWorld(), p.x + 0.5, p.y + 0.5, p.z + 0.5));
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    public void shutdown() {
        for (P p : all.values()) {
            if (p.busy && p.moving != null) {
                if (p.moving.behavior instanceof PistonGlide g) {
                    g.fired = true;
                }
                land(p, p.moving, p.lx, p.ly, p.lz);
            } else if (p.busy) {
                p.shown = p.target;
                finish(p);
            }
            p.show = false;
        }
        store.save();
    }
}
