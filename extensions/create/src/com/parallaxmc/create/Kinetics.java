package com.parallaxmc.create;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Keys;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.machines.Assembly;
import com.parallaxmc.engine.machines.Plots;
import com.parallaxmc.engine.machines.Yard;
import com.parallaxmc.engine.model.Models;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.Joints;
import com.parallaxmc.engine.physics.Pick;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.physics.Wind;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.File;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Kinetics implements Listener {
    public enum Part {
        SHAFT(1, "Shaft", Material.STRIPPED_DARK_OAK_LOG, false, 0f, 4),
        COG(2, "Cogwheel", Material.SPRUCE_PLANKS, false, 0f, 4),
        LARGE_COG(3, "Large cogwheel", Material.DARK_OAK_PLANKS, false, 0f, 4),
        GEARBOX(4, "Gearbox", Material.POLISHED_ANDESITE, false, 0f, 4),
        MOTOR(5, "Motor", Material.PURPUR_BLOCK, true, 0f, 4),
        CRANK(6, "Hand crank", Material.LEVER, false, 0f, 1),
        WATER_WHEEL(7, "Water wheel", Material.OAK_WOOD, false, 0f, 4),
        ENGINE(8, "Steam engine", Material.IRON_BLOCK, true, 0f, 4),
        BEARING(9, "Mechanical bearing", Material.SMOOTH_STONE, true, 4f, 4),
        FAN(10, "Fan", Material.POLISHED_DEEPSLATE, true, 2f, 4),
        DEPLOYER(11, "Deployer", Material.DROPPER, true, 4f, 4),
        DRILL(12, "Drill", Material.POLISHED_BASALT, true, 4f, 4),
        BOILER(0, "Boiler", Material.WAXED_COPPER_BLOCK, false, 0f, 1);

        public final int kind;
        public final String label;
        public final Material icon;
        public final boolean directional;
        public final float impact;
        public final int symmetry;

        Part(int kind, String label, Material icon, boolean directional, float impact, int symmetry) {
            this.kind = kind;
            this.label = label;
            this.icon = icon;
            this.directional = directional;
            this.impact = impact;
            this.symmetry = symmetry;
        }
    }

    public record Elem(Material mat, Vector3f center, Vector3f size, Quaternionf rot, boolean spin, Vector3f axis, float mul) {
    }

    public static final class Node {
        public int id;
        public Part part;
        public UUID world;
        public int x;
        public int y;
        public int z;
        public int axis;
        public int facing;
        public float source;
        public float cap;
        public float impact;
        public float speed;
        public int net;
        public int state;
        public float factor = 1f;
        public float phase;
        public double angle;
        public int crank;
        public int motorRpm = 32;
        public Material held;
        public int heldCount;
        public double progress;
        public long drillBody = -1;
        public int armTicks;
        public int bearingJoint = -1;
        public int bearingBody = -1;
        public float sentSource = Float.NaN;
        public float sentCap = Float.NaN;
        public final List<Elem> elems = new ArrayList<>();
        public String skin;
        public int symmetry = 1;
    }

    public static BiFunction<Part, String, List<Elem>> skinner;

    public static final String WRENCH = "Wrench";
    public static final float[] MOTOR_SPEEDS = {16, 32, 64, 128, 256};

    final Host plugin;
    private final NamespacedKey partKey;
    private final NamespacedKey skinKey;
    public final Map<String, Node> byPos = new LinkedHashMap<>();
    public final Map<Integer, Node> byId = new HashMap<>();
    private final Map<Integer, float[]> nets = new HashMap<>();
    private final Map<Integer, double[]> phases = new HashMap<>();
    final File file;
    int next = 1;

    final KineticWork work = new KineticWork(this);

    public final Bearings bearings = new Bearings(this);

    final KineticStore store = new KineticStore(this);

    public Kinetics(Host plugin) {
        this.plugin = plugin;
        this.partKey = Keys.of("kpart");
        this.skinKey = Keys.of("kskin");
        this.file = new File(plugin.getDataFolder(), "kinetics.yml");
        Models.dynamic = KineticModels::modelNamed;
    }

    public Node carried(Structure s, int voxel) {
        Yard y = e().yard;
        if (y == null || s.plot <= 0 || voxel < 0 || voxel >= s.n || y.world() == null) {
            return null;
        }
        BlockPos p = y.pos(s, voxel);
        return byPos.get(key(y.world().getUID(), p.getX(), p.getY(), p.getZ()));
    }

    public boolean carry(Structure s, World from, int ox, int oy, int oz) {
        Yard y = e().yard;
        if (y == null || y.world() == null || byId.isEmpty()) {
            return false;
        }
        List<Object[]> found = new ArrayList<>();
        for (int i = 0; i < s.n; i++) {
            Node n = byPos.get(key(from, ox + s.vx[i], oy + s.vy[i], oz + s.vz[i]));
            if (n != null) {
                found.add(new Object[] {n, i});
            }
        }
        if (found.isEmpty()) {
            return false;
        }
        y.ensure(s);
        if (s.plot <= 0) {
            return false;
        }
        for (Object[] f : found) {
            Node n = (Node) f[0];
            int i = (int) f[1];
            unregister(n);
            BlockPos p = y.pos(s, i);
            n.world = y.world().getUID();
            n.x = p.getX();
            n.y = p.getY();
            n.z = p.getZ();
            register(n);
            s.attach.add(new Structure.Attach(i, KineticModels.modelName(n), -1));
        }
        store.save();
        e().render.restyled(s);
        return true;
    }

    public void uncarry(Structure s, int voxel, Block to, int turns) {
        Node n = carried(s, voxel);
        if (Yard.debug && s.states[voxel].getBukkitMaterial() == Material.BARRIER) {
            plugin.getLogger().info(Lang.t("create.kinetics.uncarry_plot_voxel", s.id, s.plot, voxel, (e().yard == null ? null : e().yard.pos(s, voxel)), (n == null ? "rien" : n.part)));
        }
        if (n == null) {
            return;
        }
        unregister(n);
        n.world = to.getWorld().getUID();
        n.x = to.getX();
        n.y = to.getY();
        n.z = to.getZ();
        if (Math.floorMod(turns, 4) != 0) {
            BlockFace f = faceOf(n.facing);
            for (int k = 0; k < Math.floorMod(turns, 4); k++) {
                f = switch (f) {
                    case NORTH -> BlockFace.EAST;
                    case EAST -> BlockFace.SOUTH;
                    case SOUTH -> BlockFace.WEST;
                    case WEST -> BlockFace.NORTH;
                    default -> f;
                };
            }
            n.facing = faceIndex(f);
            n.axis = n.facing / 2;
        }
        register(n);
        store.save();
    }

    Engine e() {
        return plugin.engine;
    }

    public ItemStack item(Part p) {
        ItemStack it = new ItemStack(p.icon);
        ItemMeta m = it.getItemMeta();
        m.setDisplayName(ChatColor.RESET + "" + ChatColor.GOLD + p.label);
        m.setLore(lore(p));
        m.getPersistentDataContainer().set(partKey, PersistentDataType.STRING, p.name());
        it.setItemMeta(m);
        return it;
    }

    public ItemStack item(Part p, String skin) {
        ItemStack it = item(p);
        if (skin == null) {
            return it;
        }
        ItemMeta m = it.getItemMeta();
        m.setDisplayName(ChatColor.RESET + "" + ChatColor.GOLD + p.label + ChatColor.AQUA + " « " + skin + " »");
        List<String> lore = new ArrayList<>(lore(p));
        lore.add(ChatColor.AQUA + "Texture : " + skin);
        m.setLore(lore);
        m.getPersistentDataContainer().set(skinKey, PersistentDataType.STRING, skin);
        it.setItemMeta(m);
        return it;
    }

    public String skinOf(ItemStack it) {
        if (it == null || !it.hasItemMeta()) {
            return null;
        }
        return it.getItemMeta().getPersistentDataContainer().get(skinKey, PersistentDataType.STRING);
    }

    public static ItemStack wrench() {
        ItemStack it = new ItemStack(Material.STICK);
        ItemMeta m = it.getItemMeta();
        m.setDisplayName(ChatColor.RESET + "" + ChatColor.AQUA + WRENCH);
        m.setLore(List.of(ChatColor.GRAY + Lang.raw("create.kinetics.clic_droit_regler_infos"), ChatColor.GRAY + Lang.raw("create.kinetics.wrench_hint"), ChatColor.GRAY + Lang.raw("create.kinetics.shift_clic_droit_demonter_piece")));
        it.setItemMeta(m);
        return it;
    }

    public static boolean isWrench(ItemStack it) {
        return it != null && it.getType() == Material.STICK && it.hasItemMeta() && it.getItemMeta().hasDisplayName() && ChatColor.stripColor(it.getItemMeta().getDisplayName()).equals(WRENCH);
    }

    private static List<String> lore(Part p) {
        String g = ChatColor.GRAY + "";
        return switch (p) {
            case SHAFT -> List.of(g + Lang.raw("create.kinetics.transmet_rotation_dans_son_axe"));
            case COG -> List.of(g + Lang.raw("create.kinetics.transmet_dans_axe_engrene"), g + Lang.raw("create.kinetics.cog_neighbours"));
            case LARGE_COG -> List.of(g + Lang.raw("create.kinetics.engrene_une_petite_roue_diagonale"), g + Lang.raw("create.kinetics.large_cog_ratio"));
            case GEARBOX -> List.of(g + Lang.raw("create.kinetics.renvoie_rotation_angle_droit"));
            case MOTOR -> List.of(g + Lang.raw("create.kinetics.source_reglable_cle_molette"), g + Lang.raw("create.kinetics.min"));
            case CRANK -> List.of(g + Lang.raw("create.kinetics.clic_droit_main_vide_tourner"), g + Lang.raw("create.kinetics.shift_dans_autre_sens"));
            case WATER_WHEEL -> List.of(g + Lang.raw("create.kinetics.tourne_avec_eau_qui_coule"));
            case ENGINE -> List.of(g + Lang.raw("create.kinetics.pose_contre_une_chaudiere_chauffee"), g + Lang.raw("create.kinetics.alimentee_eau"));
            case BOILER -> List.of(g + Lang.raw("create.kinetics.chaleur_dessous_four_allume_charbon"), g + Lang.raw("create.kinetics.feu_camp_magma_lave_eau"), g + Lang.raw("create.kinetics.empile_les_pour_plus_puissance"));
            case BEARING -> List.of(g + Lang.raw("create.kinetics.cle_molette_assemble_qui_est"), g + Lang.raw("create.kinetics.devant_fait_tourner"), g + Lang.raw("create.kinetics.avec_des_voiles_laine_moulin"));
            case FAN -> List.of(g + Lang.raw("create.kinetics.pousse_joueurs_objets_engins"));
            case DEPLOYER -> List.of(g + Lang.raw("create.kinetics.clic_droit_avec_bloc_charger"), g + Lang.raw("create.kinetics.pose_bloc_devant_lui_tournant"));
            case DRILL -> List.of(g + Lang.raw("create.kinetics.casse_bloc_devant_lui"));
        };
    }

    public Part partOf(ItemStack it) {
        if (it == null || !it.hasItemMeta()) {
            return null;
        }
        String n = it.getItemMeta().getPersistentDataContainer().get(partKey, PersistentDataType.STRING);
        if (n == null) {
            return null;
        }
        try {
            return Part.valueOf(n);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    static String key(World w, int x, int y, int z) {
        return w.getUID() + ":" + x + ":" + y + ":" + z;
    }

    static String key(UUID w, int x, int y, int z) {
        return w + ":" + x + ":" + y + ":" + z;
    }

    public float[] net(int id) {
        return nets.get(id);
    }

    public List<Node> near(World w, double x, double y, double z, double r) {
        List<Node> out = new ArrayList<>();
        UUID u = w.getUID();
        for (Node n : byId.values()) {
            if (!n.world.equals(u)) {
                continue;
            }
            double dx = n.x + 0.5 - x, dy = n.y + 0.5 - y, dz = n.z + 0.5 - z;
            if (dx * dx + dy * dy + dz * dz < r * r) {
                out.add(n);
            }
        }
        return out;
    }

    public Node at(Block b) {
        return byPos.get(key(b.getWorld(), b.getX(), b.getY(), b.getZ()));
    }

    private static int faceIndex(BlockFace f) {
        return switch (f) {
            case WEST -> 0;
            case EAST -> 1;
            case DOWN -> 2;
            case UP -> 3;
            case NORTH -> 4;
            default -> 5;
        };
    }

    public static BlockFace faceOf(int i) {
        return switch (i) {
            case 0 -> BlockFace.WEST;
            case 1 -> BlockFace.EAST;
            case 2 -> BlockFace.DOWN;
            case 3 -> BlockFace.UP;
            case 4 -> BlockFace.NORTH;
            default -> BlockFace.SOUTH;
        };
    }

    public static Vector3f dirOf(int f) {
        BlockFace b = faceOf(f);
        return new Vector3f(b.getModX(), b.getModY(), b.getModZ());
    }

    public static Vector3f axisUnit(int a) {
        return a == 0 ? new Vector3f(1, 0, 0) : a == 1 ? new Vector3f(0, 1, 0) : new Vector3f(0, 0, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent ev) {
        Part p = partOf(ev.getItemInHand());
        if (p == null) {
            return;
        }
        Block b = ev.getBlockPlaced();
        BlockFace f = ev.getBlockAgainst().getFace(b);
        if (f == null || f == BlockFace.SELF) {
            f = ev.getPlayer().getFacing().getOppositeFace();
        }
        int face = faceIndex(f);
        Node n = node(p, b, face);
        n.skin = skinOf(ev.getItemInHand());
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p != Part.BOILER) {
                b.setType(p == Part.BEARING ? Material.STRUCTURE_VOID : Material.BARRIER, false);
                e().markDirty(b.getWorld(), b.getX(), b.getY(), b.getZ());
            }
            register(n);
            store.save();
            ev.getPlayer().sendActionBar(Component.text(Lang.t("create.kinetics.pose", p.label, (p.directional ? Lang.t("create.kinetics.vers", faceOf(n.facing).name().toLowerCase(Locale.ROOT)) : Lang.t("create.kinetics.axe", "XYZ".charAt(n.axis)))), NamedTextColor.GOLD));
        });
    }

    private Node node(Part p, Block b, int face) {
        Node n = new Node();
        n.id = next++;
        n.part = p;
        n.world = b.getWorld().getUID();
        n.x = b.getX();
        n.y = b.getY();
        n.z = b.getZ();
        n.axis = face / 2;
        n.facing = face;
        return n;
    }

    public Node place(Part p, Block b, int face, Material held, int count) {
        return place(p, b, face, held, count, null);
    }

    public Node place(Part p, Block b, int face, Material held, int count, String skin) {
        Node old = at(b);
        if (old != null) {
            unregister(old);
        }
        Node n = node(p, b, face);
        n.held = held;
        n.heldCount = held == null ? 0 : count;
        b.setType(p == Part.BOILER ? Material.WAXED_COPPER_BLOCK : p == Part.BEARING ? Material.STRUCTURE_VOID : Material.BARRIER, false);
        e().markDirty(b.getWorld(), b.getX(), b.getY(), b.getZ());
        n.skin = skin;
        register(n);
        store.save();
        return n;
    }

    public void list(Player p, double range) {
        for (Node n : byId.values()) {
            if (!n.world.equals(p.getWorld().getUID()) || p.getLocation().distance(new Location(p.getWorld(), n.x, n.y, n.z)) > range) {
                continue;
            }
            p.sendMessage(Lang.f("create.kinetics.min_reseau_etat_source_progres", n.id, n.part.name(), n.x, n.y, n.z, n.speed, n.net, n.state, n.source, n.progress));
        }
    }

    public void register(Node n) {
        byPos.put(key(n.world, n.x, n.y, n.z), n);
        byId.put(n.id, n);
        n.impact = n.part.impact;
        build(n);
        send(n);
    }

    SimWorld sim(Node n) {
        World w = Bukkit.getWorld(n.world);
        return w == null ? null : e().world(w);
    }

    void send(Node n) {
        if (n.part.kind == 0) {
            return;
        }
        SimWorld sw = sim(n);
        if (sw == null) {
            return;
        }
        kw(sw).cmd.u8(30).i32(n.id).u8(n.part.kind).i32(n.x).i32(n.y).i32(n.z).u8(n.axis).u8(n.facing).f32(n.source).f32(n.cap).f32(n.impact);
        n.sentSource = n.source;
        n.sentCap = n.cap;
    }

    public void unregister(Node n) {
        byPos.remove(key(n.world, n.x, n.y, n.z));
        byId.remove(n.id);
        if (n.part.kind != 0) {
            SimWorld sw = sim(n);
            if (sw != null) {
                kw(sw).cmd.u8(31).i32(n.id);
            }
        }
        if (n.bearingJoint >= 0) {
            Joints.Joint j = e().joints.all.get(n.bearingJoint);
            if (j != null) {
                e().joints.remove(j);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent ev) {
        Node n = at(ev.getBlock());
        if (n == null) {
            return;
        }
        ev.setDropItems(false);
        dismantle(n, ev.getPlayer(), false);
    }

    private void dismantle(Node n, Player p, boolean clearBlock) {
        unregister(n);
        store.save();
        World w = Bukkit.getWorld(n.world);
        if (w == null) {
            return;
        }
        Block b = w.getBlockAt(n.x, n.y, n.z);
        if (clearBlock) {
            b.setType(Material.AIR, false);
            e().markDirty(w, n.x, n.y, n.z);
        }
        if (n.held != null && n.heldCount > 0) {
            w.dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), new ItemStack(n.held, n.heldCount));
        }
        if (p == null || p.getGameMode() != GameMode.CREATIVE) {
            w.dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), item(n.part, n.skin));
        }
        w.playSound(b.getLocation(), Sound.BLOCK_WOOD_BREAK, 0.8f, 1f);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(PlayerInteractEvent ev) {
        if (ev.getAction() != Action.RIGHT_CLICK_BLOCK || ev.getHand() != EquipmentSlot.HAND || ev.getClickedBlock() == null) {
            return;
        }
        Node n = at(ev.getClickedBlock());
        if (n == null) {
            return;
        }
        Player p = ev.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand();
        boolean wrench = isWrench(hand);
        if (wrench) {
            ev.setCancelled(true);
            if (p.isSneaking()) {
                dismantle(n, p, true);
                return;
            }
            switch (n.part) {
                case MOTOR -> {
                    int i = 0;
                    for (int k = 0; k < MOTOR_SPEEDS.length; k++) {
                        if (Math.abs(n.motorRpm) == MOTOR_SPEEDS[k]) {
                            i = k;
                        }
                    }
                    float next = MOTOR_SPEEDS[(i + 1) % MOTOR_SPEEDS.length];
                    n.motorRpm = (int) (n.motorRpm < 0 ? -next : next);
                    store.save();
                }
                case BEARING -> {
                    if (n.bearingJoint >= 0 && e().joints.all.containsKey(n.bearingJoint)) {
                        bearings.release(n, p);
                    } else {
                        bearings.assemble(n, p);
                    }
                }
                default -> {
                }
            }
            info(p, n);
            return;
        }
        if (n.part == Part.CRANK && hand.getType().isAir()) {
            ev.setCancelled(true);
            n.crank = 24;
            n.motorRpm = p.isSneaking() ? -32 : 32;
            info(p, n);
            return;
        }
        if (n.part == Part.MOTOR && hand.getType().isAir()) {
            ev.setCancelled(true);
            n.motorRpm = -n.motorRpm;
            store.save();
            info(p, n);
            return;
        }
        if (n.part == Part.DEPLOYER) {
            ev.setCancelled(true);
            if (hand.getType().isAir()) {
                if (n.held != null && n.heldCount > 0) {
                    p.getInventory().addItem(new ItemStack(n.held, n.heldCount));
                    n.held = null;
                    n.heldCount = 0;
                    store.save();
                }
            } else if (hand.getType().isBlock() && partOf(hand) == null && (n.held == null || n.held == hand.getType())) {
                n.held = hand.getType();
                n.heldCount += hand.getAmount();
                p.getInventory().setItemInMainHand(null);
                store.save();
            }
            info(p, n);
        }
    }

    public void info(Player p, Node n) {
        float[] nw = nets.get(n.net);
        String st = n.state == 1 ? Lang.raw("create.kinetics.surcharge") : n.state == 2 ? Lang.raw("create.kinetics.bloque_sens_contraires") : "";
        StringBuilder sb = new StringBuilder("§6" + n.part.label + " §f" + String.format("%.0f tr/min", n.speed));
        if (nw != null) {
            sb.append(String.format(Lang.raw("create.kinetics.contrainte_pieces"), nw[0], nw[1], (int) nw[3]));
        }
        if (!st.isEmpty()) {
            sb.append(" ").append(st);
        }
        if (n.part == Part.MOTOR) {
            sb.append(Lang.raw("create.kinetics.regle")).append(n.motorRpm).append(" tr/min");
        }
        if (n.part == Part.DEPLOYER) {
            sb.append(n.held == null ? " §7· vide" : " §7· " + n.heldCount + " " + n.held.name().toLowerCase(Locale.ROOT));
        }
        if (n.part == Part.ENGINE) {
            sb.append(String.format(Lang.raw("create.kinetics.chaudiere_niveau"), Math.round(n.cap / 1024f)));
        }
        p.sendActionBar(Component.text(sb.toString()));
    }

    public String describe(Block b) {
        Node n = at(b);
        if (n == null) {
            return null;
        }
        float[] net = nets.get(n.net);
        return String.format("%s · %.0f tr/min%s%s", n.part.label, n.speed, net == null ? "" : String.format(" · %.0f / %.0f SU", net[0], net[1]), n.state == 1 ? Lang.raw("create.kinetics.surcharge_2") : n.state == 2 ? Lang.raw("create.kinetics.bloque") : "");
    }

    public static CreateNative nativeLib;

    public static final class KWorld {
        public final Cmd cmd = new Cmd(4096);
        public final List<float[]> knodes = new ArrayList<>();
        public final Int2ObjectOpenHashMap<float[]> knets = new Int2ObjectOpenHashMap<>();
        MemorySegment handle;
    }

    private final Map<SimWorld, KWorld> kworlds = new IdentityHashMap<>();

    public KWorld kw(SimWorld sw) {
        return kworlds.computeIfAbsent(sw, k -> new KWorld());
    }

    private void solve(KWorld kw) {
        kw.knodes.clear();
        kw.knets.clear();
        if (nativeLib == null) {
            kw.cmd.reset();
            return;
        }
        if (kw.handle == null) {
            kw.handle = nativeLib.create();
        }
        long r = nativeLib.step(kw.handle, kw.cmd.segment(), kw.cmd.size());
        kw.cmd.reset();
        if (r <= 0) {
            if (r < 0) {
                plugin.getLogger().warning("mechanics solver: " + new String(nativeLib.out(kw.handle, -r - 1).toArray(ValueLayout.JAVA_BYTE), StandardCharsets.UTF_8));
            }
            return;
        }
        MemorySegment out = nativeLib.out(kw.handle, r);
        long p = 0;
        while (p + 3 <= r) {
            int kind = out.get(ValueLayout.JAVA_BYTE, p) & 0xFF;
            int size = out.get(ValueLayout.JAVA_SHORT_UNALIGNED, p + 1) & 0xFFFF;
            long q = p + 3;
            if (kind == 11) {
                kw.knodes.add(new float[] {out.get(ValueLayout.JAVA_INT_UNALIGNED, q), out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 4), out.get(ValueLayout.JAVA_INT_UNALIGNED, q + 8), out.get(ValueLayout.JAVA_BYTE, q + 12), out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 13), out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 17)});
            } else if (kind == 12) {
                kw.knets.put(out.get(ValueLayout.JAVA_INT_UNALIGNED, q), new float[] {out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 4), out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, q + 8), out.get(ValueLayout.JAVA_BYTE, q + 12), out.get(ValueLayout.JAVA_SHORT_UNALIGNED, q + 13) & 0xFFFF});
            }
            p += size;
        }
    }

    public void freeNative() {
        for (KWorld kw : kworlds.values()) {
            if (kw.handle != null && nativeLib != null) {
                nativeLib.free(kw.handle);
                kw.handle = null;
            }
        }
        kworlds.clear();
    }

    public void tick(int tick) {
        for (SimWorld sw : e().worlds.values()) {
            KWorld kw = kw(sw);
            solve(kw);
            for (float[] u : kw.knodes) {
                Node n = byId.get((int) u[0]);
                if (n != null) {
                    if (n.net != (int) u[2] && (int) u[2] == n.id && !phases.containsKey(n.id)) {
                        phases.put(n.id, new double[] {n.angle});
                    }
                    n.speed = u[1];
                    n.net = (int) u[2];
                    n.state = (int) u[3];
                    n.factor = u[4];
                    n.phase = u[5];
                }
            }
            for (Map.Entry<Integer, float[]> en : kw.knets.int2ObjectEntrySet()) {
                nets.put(en.getKey(), en.getValue());
            }
        }
        Set<Integer> advanced = new HashSet<>();
        for (Node n : byId.values()) {
            if (Math.abs(n.speed) > 1e-4 && Math.abs(n.factor) > 1e-6 && advanced.add(n.net)) {
                double[] ph = phases.computeIfAbsent(n.net, k -> new double[1]);
                ph[0] = (ph[0] + n.speed / n.factor * Math.PI * 2 / 60.0 * 0.05) % (Math.PI * 2 * 64);
            }
        }
        phases.keySet().removeIf(k -> !byId.containsKey(k));
        for (Node n : byId.values()) {
            World w = Bukkit.getWorld(n.world);
            if (w == null || !w.isChunkLoaded(n.x >> 4, n.z >> 4)) {
                continue;
            }
            double[] ph = phases.get(n.net);
            if (ph != null) {
                n.angle = n.factor * ph[0] + n.phase;
            }
            boolean aboard = e().yard != null && e().yard.isYard(w);
            work.sources(n, w, tick);
            if (n.part.kind != 0 && (n.source != n.sentSource || n.cap != n.sentCap)) {
                SimWorld sw = e().world(w);
                kw(sw).cmd.u8(32).i32(n.id).f32(n.source).f32(n.cap);
                n.sentSource = n.source;
                n.sentCap = n.cap;
            }
            if (!aboard) {
                work.act(n, w, tick);
            } else if (n.part == Part.DRILL || n.part == Part.FAN || n.part == Part.DEPLOYER) {
                work.actAboard(n, tick);
            }
        }
    }

    private void build(Node n) {
        n.elems.clear();
        List<Elem> skinned = n.skin != null && skinner != null ? skinner.apply(n.part, n.skin) : null;
        n.symmetry = skinned != null ? 1 : n.part.symmetry;
        if (n.part != Part.BOILER) {
            n.elems.addAll(KineticModels.elemsFor(n.part, n.facing, skinned != null ? skinned : KineticModels.model(n.part)));
        }
    }

    public void reskin() {
        for (Node n : byId.values()) {
            if (n.skin != null) {
                build(n);
            }
        }
    }

    public void sendAll() {
        for (Node n : byId.values()) {
            send(n);
        }
    }

    public void shutdown() {
        store.save();
    }
}
