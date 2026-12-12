package com.parallaxmc.render;

import com.parallaxmc.engine.nms.Kinds;
import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Orient;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.machines.BlockRules;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Meta;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.physics.Aero;
import com.parallaxmc.engine.physics.Pick;
import com.parallaxmc.engine.physics.Shapes;
import com.parallaxmc.engine.ui.Commands;
import com.parallaxmc.engine.ui.Interact;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Editor {
    public static final int GREEN = 0x55FF55;
    public static final int RED = 0xFF5555;
    public static final int WHITE = 0xFFFFFF;
    public static final int ORANGE = 0xFFAA00;
    public static final int CYAN = 0x55FFFF;
    public static final int YELLOW = 0xFFFF55;
    public static final int BLUE = 0x5599FF;
    public static final int PINK = 0xFF99DD;
    public static final int PURPLE = 0xBB66FF;
    public static final int FLAME = 0xFF6A1A;
    public static final int LIME = 0x77FF99;
    public static final int FULL_LIGHT = (15 << 4) | (15 << 20);
    static final Material[] AXIS_BLOCKS = {Material.LIGHT_BLUE_CONCRETE, Material.RED_CONCRETE, Material.LIME_CONCRETE, Material.BLUE_CONCRETE};
    static final int[] AXIS_GLOW = {0x55CCFF, 0xFF5555, 0x55FF55, 0x5577FF};
    public static final int MAX_ROLES = 160;
    public static final int MAX_PREVIEW = 700;
    public static final int MAX_FLASH = 500;


    public record Shape(BlockState state, int glow, Vector3f at, Vector3f size, Quaternionf rot) {
    }

    public static final class Overlay {
        public int structure = -1;
        public int n = -1;
        public boolean full;
        public int[] ids = new int[0];
        public List<Shape> shapes = List.of();
        public int label = -1;
        public String text = "";
        public float top;
        public int seen;
        public double px;
        public double py;
        public double pz;
        public Quaternionf q = new Quaternionf();
    }

    public static final class Ghost {
        public int id = -1;
        public boolean shown;
        public int id2 = -1;
        public boolean shown2;
        public int id3 = -1;
        public boolean shown3;
        public int pick3 = -1;
        public BlockState state2;
        public BlockState state;
        public int color;
        public World world;
        public final Overlay ov = new Overlay();
        public final SelectionBox sel = new SelectionBox(SelectionBox.WAND);
        public int previewGen;
        public int[] preview = new int[0];
    }

    private final Host plugin;
    private final Interact interact;
    private final Map<UUID, Ghost> ghosts = new HashMap<>();
    public static final Set<UUID> building = new HashSet<>();
    private static File store;

    public static void load(File f) {
        store = f;
        building.clear();
        try {
            if (f.exists()) {
                for (String l : Files.readAllLines(f.toPath())) {
                    if (!l.isBlank()) {
                        building.add(UUID.fromString(l.trim()));
                    }
                }
            }
        } catch (IOException | IllegalArgumentException e) {
        }
    }

    public static void setBuilding(UUID id, boolean on) {
        if (on ? building.add(id) : building.remove(id)) {
            if (store != null) {
                try {
                    Files.write(store.toPath(), building.stream().map(UUID::toString).toList());
                } catch (IOException e) {
                }
            }
        }
    }

    public Editor(Host plugin, Interact interact) {
        this.plugin = plugin;
        this.interact = interact;
    }

    static BlockState mat(Material m) {
        return ((CraftBlockData) m.createBlockData()).getState();
    }

    private static int nextId(World w) {
        return Kinds.nextId(w);
    }

    public void tick(int tick) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Lang.set(p);
            Ghost g = ghosts.computeIfAbsent(p.getUniqueId(), k -> new Ghost());
            if (g.world != p.getWorld()) {
                forget(g);
                g.world = p.getWorld();
            }
            Frame out = new Frame();
            target(p, g, out, tick);
            selection(p, g, out);
            if (!out.isEmpty()) {
                Net.send(Net.handle(p), out);
            }
        }
        if (tick % 200 == 0) {
            ghosts.keySet().removeIf(u -> Bukkit.getPlayer(u) == null);
        }
    }

    private static void forget(Ghost g) {
        g.shown = false;
        g.ov.structure = -1;
        g.ov.ids = new int[0];
        g.ov.label = -1;
        g.sel.forget();
        g.preview = new int[0];
        g.previewGen++;
    }

    public static int role(BlockState st) {
        if (Aero.levitite(st)) {
            return PURPLE;
        }
        if (st.is(Blocks.OBSERVER) || st.is(Blocks.BLAST_FURNACE) || st.is(Blocks.DISPENSER)) {
            return CYAN;
        }
        if (st.getBlock() instanceof TrapDoorBlock) {
            return YELLOW;
        }
        if (st.getBlock() instanceof SlabBlock) {
            return BLUE;
        }
        if (BlockShapes.isSeat(st)) {
            return GREEN;
        }
        if (Aero.burnerOutput(st) >= 0) {
            return FLAME;
        }
        if (Aero.gyro(st)) {
            return WHITE;
        }
        if (st.is(BlockTags.WOOL)) {
            return PINK;
        }
        return -1;
    }

    private void target(Player p, Ghost g, Frame out, int tick) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        boolean tool = hand.hasItemMeta() && hand.getItemMeta().hasDisplayName();
        Pick.Hit h = !building.contains(p.getUniqueId()) || p.getGameMode() == GameMode.SPECTATOR || plugin.engine.vertex.sitting(p) || tool ? null : interact.aim(p);
        if (h == null || !h.s.hasInfo) {
            hide(g, out);
            if (tick - g.ov.seen > 10) {
                hideOverlay(g.ov, out);
            }
            return;
        }
        Structure s = h.s;
        BlockState state;
        int color;
        int ghostOrient = 0;
        BlockState second = null;
        int sx = 0, sy = 0, sz = 0;
        float lx, ly, lz, scale;
        boolean building = BlockRules.placed(hand.getType()) != null;
        boolean seat = Interact.sitsInstead(p, h);
        if (building && !seat) {
            int gx = s.vx[h.voxel] + Math.round(h.normal[0]);
            int gy = s.vy[h.voxel] + Math.round(h.normal[1]);
            int gz = s.vz[h.voxel] + Math.round(h.normal[2]);
            int[] at = new int[4];
            BlockState predicted = plugin.engine.yard == null ? null : plugin.engine.yard.placement.predict(p, s, h.voxel, h.world, new float[] {(float) h.normal[0], (float) h.normal[1], (float) h.normal[2]}, at);
            if (predicted != null) {
                gx = at[0];
                gy = at[1];
                gz = at[2];
                ghostOrient = at[3];
                if (plugin.engine.yard.placement.second != null) {
                    second = plugin.engine.yard.placement.second;
                    sx = plugin.engine.yard.placement.secondCell[0];
                    sy = plugin.engine.yard.placement.secondCell[1];
                    sz = plugin.engine.yard.placement.secondCell[2];
                }
            }
            if (predicted == null) {
                ghostOrient = Orient.mul(Orient.upright(s.quat()), Turning.rotation(p));
            }
            boolean free = predicted != null || (!BlockRules.shaped(hand.getType()) && s.cells().get(Structure.key(gx, gy, gz)) < 0) || plugin.engine.yard != null && plugin.engine.yard.placement.ground(p, s, h.world, new float[] {(float) h.normal[0], (float) h.normal[1], (float) h.normal[2]}, false);
            state = predicted != null ? predicted : BlockRules.placed(hand.getType()).defaultBlockState();
            color = free ? GREEN : RED;
            if (second == null && BlockShapes.ghost(state)) {
                second = Blocks.GLASS.defaultBlockState();
                sx = gx;
                sy = gy;
                sz = gz;
            }
            scale = second != null ? 1.0f : 0.9f;
            lx = gx;
            ly = gy;
            lz = gz;
        } else {
            state = Blocks.GLASS.defaultBlockState();
            color = seat ? GREEN : p.isSneaking() ? ORANGE : (s.aero != null && Aero.burnerOutput(s.states[h.voxel]) >= 0 ? CYAN : WHITE);
            scale = 1.02f;
            lx = s.vx[h.voxel];
            ly = s.vy[h.voxel];
            lz = s.vz[h.voxel];
        }
        Quaternionf q0 = s.quat();
        Quaternionf q = Orient.rot(q0, ghostOrient);
        Vector3f t = q0.transform(new Vector3f(lx + 0.5f - s.comX, ly + 0.5f - s.comY, lz + 0.5f - s.comZ)).sub(q.transform(new Vector3f(scale / 2f)));
        if (g.id < 0) {
            g.id = nextId(p.getWorld());
        }
        if (!g.shown) {
            out.add(Net.spawn(g.id, Kinds.BLOCK_DISPLAY, s.px, s.py, s.pz));
            g.shown = true;
            g.state = null;
        } else {
            out.add(Net.teleport(g.id, s.px, s.py, s.pz));
        }
        Meta v = new Meta();
        if (g.state != state || g.color != color) {
            v.put(Net.BLOCK, state);
            v.put(Net.FLAGS, (byte) 0x40);
            v.put(Net.GLOW, color);
            v.put(Net.BRIGHTNESS, FULL_LIGHT);
            v.put(Net.VIEW_RANGE, 2f);
        }
        Turning.Turn turn = Turning.of(p);
        int since = turn == null ? 1000 : tick - turn.changed;
        v.put(Net.TRANSLATION, t);
        v.put(Net.LEFT_ROT, new Quaternionf(q));
        v.put(Net.SCALE, new Vector3f(scale));
        v.put(Net.INTERP_DURATION, since < 2 ? 4 : 1);
        v.put(Net.INTERP_START, 0);
        v.put(Net.POS_INTERP, 1);
        out.add(Net.data(g.id, v));
        g.state = state;
        g.color = color;
        if (second != null) {
            if (g.id2 < 0) {
                g.id2 = nextId(p.getWorld());
            }
            if (!g.shown2) {
                out.add(Net.spawn(g.id2, Kinds.BLOCK_DISPLAY, s.px, s.py, s.pz));
                g.shown2 = true;
                g.state2 = null;
            } else {
                out.add(Net.teleport(g.id2, s.px, s.py, s.pz));
            }
            Vector3f t2 = q0.transform(new Vector3f(sx + 0.5f - s.comX, sy + 0.5f - s.comY, sz + 0.5f - s.comZ)).sub(q.transform(new Vector3f(scale / 2f)));
            Meta v2 = new Meta();
            if (g.state2 != second) {
                v2.put(Net.BLOCK, second);
                v2.put(Net.FLAGS, (byte) 0x40);
                v2.put(Net.GLOW, color);
                v2.put(Net.BRIGHTNESS, FULL_LIGHT);
                v2.put(Net.VIEW_RANGE, 2f);
            }
            v2.put(Net.TRANSLATION, t2);
            v2.put(Net.LEFT_ROT, new Quaternionf(q));
            v2.put(Net.SCALE, new Vector3f(scale));
            v2.put(Net.INTERP_DURATION, 1);
            v2.put(Net.INTERP_START, 0);
            v2.put(Net.POS_INTERP, 1);
            out.add(Net.data(g.id2, v2));
            g.state2 = second;
        } else if (g.shown2) {
            out.add(Net.remove(new int[] {g.id2}));
            g.shown2 = false;
        }
        if (building && turn != null && since < 20) {
            if (g.id3 < 0) {
                g.id3 = nextId(p.getWorld());
            }
            boolean fresh = !g.shown3;
            if (fresh) {
                out.add(Net.spawn(g.id3, Kinds.BLOCK_DISPLAY, s.px, s.py, s.pz));
                g.shown3 = true;
            } else {
                out.add(Net.teleport(g.id3, s.px, s.py, s.pz));
            }
            Vector3f ax = new Vector3f(turn.axis).normalize();
            Quaternionf bar = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), ax);
            float len = 1.8f, th = 0.045f;
            Vector3f center = q0.transform(new Vector3f(lx + 0.5f - s.comX, ly + 0.5f - s.comY, lz + 0.5f - s.comZ));
            Meta v3 = new Meta();
            if (fresh || g.pick3 != turn.pick) {
                v3.put(Net.BLOCK, Shapes.state(AXIS_BLOCKS[turn.pick]));
                v3.put(Net.FLAGS, (byte) 0x40);
                v3.put(Net.GLOW, AXIS_GLOW[turn.pick]);
                v3.put(Net.BRIGHTNESS, FULL_LIGHT);
                v3.put(Net.VIEW_RANGE, 2f);
                g.pick3 = turn.pick;
            }
            float grow = Math.min(1f, (since + 1) / 4f) * (since > 14 ? Math.max(0.05f, (20 - since) / 6f) : 1f);
            v3.put(Net.TRANSLATION, new Vector3f(center).sub(bar.transform(new Vector3f(th / 2f, len * grow / 2f, th / 2f))));
            v3.put(Net.LEFT_ROT, bar);
            v3.put(Net.SCALE, new Vector3f(th, len * grow, th));
            v3.put(Net.INTERP_DURATION, 2);
            v3.put(Net.INTERP_START, 0);
            out.add(Net.data(g.id3, v3));
        } else if (g.shown3) {
            out.add(Net.remove(new int[] {g.id3}));
            g.shown3 = false;
        }
        g.ov.seen = tick;
        boolean info = Goggles.worn(p);
        boolean full = (building || p.isSneaking()) && speed(s) < 1.5f;
        if (info) {
            overlay(p, g.ov, s, full, out, tick);
        } else {
            hideOverlay(g.ov, out);
        }
        if (seat && tick % 10 == 0) {
            p.sendActionBar(Component.text(building ? Lang.t("render.editor.siege_clic_droit_asseoir_shift") : Lang.t("render.editor.siege_clic_droit_asseoir"), NamedTextColor.GREEN));
        } else if (info && tick % 10 == 0) {
            StringBuilder sb = new StringBuilder(Lang.f("render.editor.summary", s.id, s.name, s.n, s.mass / 1000f));
            if (s.vehicle != null) {
                sb.append(" · ").append(Lang.f("render.editor.count_engines", s.vehicle.props.length));
            }
            if (s.aero != null) {
                sb.append(" · ").append(s.aero.builder(s));
            }
            int seatsN = s.seatCount();
            if (seatsN > 0) {
                sb.append(" · ").append(seatsN).append(Lang.raw("render.editor.siege"));
            }
            p.sendActionBar(Component.text(sb.toString(), NamedTextColor.YELLOW));
        }
    }

    private static float speed(Structure s) {
        return (float) Math.sqrt(s.lx * s.lx + s.ly * s.ly + s.lz * s.lz);
    }

    private static void hide(Ghost g, Frame out) {
        if (g.shown) {
            out.add(Net.remove(new int[] {g.id}));
            g.shown = false;
        }
        if (g.shown2) {
            out.add(Net.remove(new int[] {g.id2}));
            g.shown2 = false;
        }
        if (g.shown3) {
            out.add(Net.remove(new int[] {g.id3}));
            g.shown3 = false;
        }
    }

    private void overlay(Player p, Overlay ov, Structure s, boolean full, Frame out, int tick) {
        if (ov.structure != s.id || ov.full != full || ov.n != s.n || ov.label < 0) {
            hideOverlay(ov, out);
            ov.structure = s.id;
            ov.full = full;
            ov.n = s.n;
            ov.shapes = full ? EditorShapes.shapes(s) : List.of();
            ov.ids = new int[ov.shapes.size()];
            ov.q = s.quat();
            ov.px = s.px;
            ov.py = s.py;
            ov.pz = s.pz;
            ov.top = EditorShapes.top(s);
            for (int i = 0; i < ov.ids.length; i++) {
                ov.ids[i] = nextId(p.getWorld());
                out.add(Net.spawn(ov.ids[i], Kinds.BLOCK_DISPLAY, s.px, s.py, s.pz));
                out.add(Net.data(ov.ids[i], EditorShapes.shapeData(ov.shapes.get(i), ov.q, true)));
            }
            ov.label = nextId(p.getWorld());
            ov.text = EditorShapes.label(s, full);
            out.add(Net.spawn(ov.label, Kinds.TEXT_DISPLAY, s.px, s.py + ov.top, s.pz));
            out.add(Net.data(ov.label, EditorShapes.labelData(ov.text, 0.9f)));
            return;
        }
        Quaternionf q = s.quat();
        boolean moved = Math.abs(s.px - ov.px) + Math.abs(s.py - ov.py) + Math.abs(s.pz - ov.pz) > 0.004 || Math.abs(q.dot(ov.q)) < 0.99999f;
        if (moved) {
            for (int i = 0; i < ov.ids.length; i++) {
                out.add(Net.teleport(ov.ids[i], s.px, s.py, s.pz));
                out.add(Net.data(ov.ids[i], EditorShapes.shapeData(ov.shapes.get(i), q, false)));
            }
            out.add(Net.teleport(ov.label, s.px, s.py + ov.top, s.pz));
            ov.px = s.px;
            ov.py = s.py;
            ov.pz = s.pz;
            ov.q = q;
        }
        if (tick % 10 == 0) {
            String text = EditorShapes.label(s, full);
            if (!text.equals(ov.text)) {
                ov.text = text;
                out.add(Net.data(ov.label, new Meta().put(Net.TEXT, Net.text(text))));
            }
        }
    }

    private static void hideOverlay(Overlay ov, Frame out) {
        if (ov.label < 0 && ov.ids.length == 0) {
            ov.structure = -1;
            return;
        }
        int[] all = new int[ov.ids.length + (ov.label >= 0 ? 1 : 0)];
        System.arraycopy(ov.ids, 0, all, 0, ov.ids.length);
        if (ov.label >= 0) {
            all[ov.ids.length] = ov.label;
        }
        out.add(Net.remove(all));
        ov.ids = new int[0];
        ov.label = -1;
        ov.structure = -1;
    }

    private void selection(Player p, Ghost g, Frame out) {
        SelectionBox sl = g.sel;
        Location a = plugin.pos1.get(p.getUniqueId());
        Location b = plugin.pos2.get(p.getUniqueId());
        boolean holding = Commands.isWand(p.getInventory().getItemInMainHand());
        Location one = a != null ? a : b;
        if (!holding || one == null || one.getWorld() != p.getWorld()) {
            sl.hide(out);
            return;
        }
        boolean complete = a != null && b != null && a.getWorld() == b.getWorld();
        int ox = one.getBlockX(), oy = one.getBlockY(), oz = one.getBlockZ();
        int tx = ox, ty = oy, tz = oz;
        if (complete) {
            Location two = one == a ? b : a;
            tx = two.getBlockX();
            ty = two.getBlockY();
            tz = two.getBlockZ();
        } else {
            Block t = p.getTargetBlockExact(48);
            if (t != null) {
                tx = t.getX();
                ty = t.getY();
                tz = t.getZ();
            }
        }
        if (sl.same(ox, oy, oz, tx, ty, tz, complete)) {
            return;
        }
        int c = SelectionBox.count(p.getWorld(), ox, oy, oz, tx, ty, tz);
        String text = SelectionBox.dims(ox, oy, oz, tx, ty, tz) + "\n" + Lang.t("render.editor.selection_blocks", c < 0 ? "?" : String.valueOf(c)) + "\n" + Lang.raw(complete ? "render.editor.selection_ready" : "render.editor.selection_corner");
        sl.show(p, ox, oy, oz, tx, ty, tz, complete, text, out);
    }

    public void preview(Player p, List<Block> blocks, String summary) {
        Ghost g = ghosts.computeIfAbsent(p.getUniqueId(), k -> new Ghost());
        clearPreview(p, g);
        int gen = g.previewGen;
        int step = Math.max(1, (blocks.size() + MAX_PREVIEW - 1) / MAX_PREVIEW);
        List<int[]> cells = new ArrayList<>();
        int maxY = Integer.MIN_VALUE;
        double sx = 0, sz = 0;
        for (int i = 0; i < blocks.size(); i += step) {
            Block b = blocks.get(i);
            int c = role(((CraftBlockData) b.getBlockData()).getState());
            cells.add(new int[] {b.getX(), b.getY(), b.getZ(), c < 0 ? LIME : c});
        }
        for (Block b : blocks) {
            maxY = Math.max(maxY, b.getY());
            sx += b.getX() + 0.5;
            sz += b.getZ() + 0.5;
        }
        int[] ids = new int[cells.size() + 1];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = nextId(p.getWorld());
        }
        g.preview = ids;
        BlockState glass = Blocks.GLASS.defaultBlockState();
        int waves = Math.min(14, Math.max(1, cells.size()));
        int per = (cells.size() + waves - 1) / waves;
        for (int k = 0; k < waves; k++) {
            int from = k * per, to = Math.min(cells.size(), from + per);
            if (from >= to) {
                break;
            }
            later(k, () -> {
                if (g.previewGen != gen || !p.isOnline()) {
                    return;
                }
                Frame out = new Frame();
                for (int i = from; i < to; i++) {
                    int[] c = cells.get(i);
                    out.add(Net.spawn(ids[i], Kinds.BLOCK_DISPLAY, c[0], c[1], c[2]));
                    out.add(Net.data(ids[i], EditorShapes.worldCube(glass, c[3], 0.2f, 0, true)));
                }
                Net.send(Net.handle(p), out);
            });
            later(k + 2, () -> {
                if (g.previewGen != gen || !p.isOnline()) {
                    return;
                }
                Frame out = new Frame();
                for (int i = from; i < to; i++) {
                    out.add(Net.data(ids[i], EditorShapes.worldCube(glass, cells.get(i)[3], 1.02f, 5, false)));
                }
                Net.send(Net.handle(p), out);
            });
        }
        double cx = sx / blocks.size(), cz = sz / blocks.size();
        int label = ids[ids.length - 1];
        Net.send(Net.handle(p), List.of(Net.spawn(label, Kinds.TEXT_DISPLAY, cx, maxY + 1.6, cz), Net.data(label, EditorShapes.labelData(summary + "\n" + Lang.raw("render.editor.legend"), 1f))));
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.4f);
        later(waves + 140, () -> {
            if (g.previewGen != gen || !p.isOnline()) {
                return;
            }
            Frame out = new Frame();
            for (int i = 0; i < cells.size(); i++) {
                out.add(Net.data(ids[i], EditorShapes.worldCube(glass, cells.get(i)[3], 0f, 6, false)));
            }
            Net.send(Net.handle(p), out);
        });
        later(waves + 147, () -> {
            if (g.previewGen == gen && p.isOnline()) {
                clearPreview(p, g);
            }
        });
    }

    public void clearPreview(Player p) {
        Ghost g = ghosts.get(p.getUniqueId());
        if (g != null) {
            clearPreview(p, g);
        }
    }

    private static void clearPreview(Player p, Ghost g) {
        g.previewGen++;
        if (g.preview.length > 0 && p.isOnline()) {
            Net.send(Net.handle(p), List.of(Net.remove(g.preview)));
        }
        g.preview = new int[0];
    }

    public void flash(World w, List<int[]> cells, int glow) {
        if (cells.isEmpty()) {
            return;
        }
        int step = Math.max(1, (cells.size() + MAX_FLASH - 1) / MAX_FLASH);
        List<int[]> shown = new ArrayList<>();
        double sx = 0, sy = 0, sz = 0;
        for (int i = 0; i < cells.size(); i++) {
            int[] c = cells.get(i);
            sx += c[0] + 0.5;
            sy += c[1] + 0.5;
            sz += c[2] + 0.5;
            if (i % step == 0) {
                shown.add(c);
            }
        }
        Location center = new Location(w, sx / cells.size(), sy / cells.size(), sz / cells.size());
        int[] ids = new int[shown.size()];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = nextId(w);
        }
        List<Player> viewers = new ArrayList<>();
        for (Player p : w.getPlayers()) {
            if (p.getLocation().distanceSquared(center) < 96 * 96) {
                viewers.add(p);
            }
        }
        BlockState st = mat(Material.WHITE_STAINED_GLASS);
        Frame spawn = new Frame();
        for (int i = 0; i < ids.length; i++) {
            int[] c = shown.get(i);
            spawn.add(Net.spawn(ids[i], Kinds.BLOCK_DISPLAY, c[0], c[1], c[2]));
            spawn.add(Net.data(ids[i], EditorShapes.worldCube(st, glow, 1.18f, 0, true)));
        }
        for (Player p : viewers) {
            Net.send(Net.handle(p), spawn);
        }
        later(1, () -> {
            Frame out = new Frame();
            for (int id : ids) {
                out.add(Net.data(id, EditorShapes.worldCube(st, glow, 1.0f, 7, false)));
            }
            for (Player p : viewers) {
                if (p.isOnline()) {
                    Net.send(Net.handle(p), out);
                }
            }
        });
        later(11, () -> {
            for (Player p : viewers) {
                if (p.isOnline()) {
                    Net.send(Net.handle(p), List.of(Net.remove(ids)));
                }
            }
        });
        double spread = Math.min(4, Math.sqrt(cells.size()) * 0.25);
        w.spawnParticle(Particle.END_ROD, center, Math.min(60, 10 + cells.size() / 8), spread, spread * 0.6, spread, 0.03);
        w.playSound(center, Sound.BLOCK_BEACON_POWER_SELECT, 0.7f, 1.5f);
        w.playSound(center, Sound.BLOCK_PISTON_EXTEND, 0.6f, 1.2f);
    }

    private void later(int ticks, Runnable r) {
        if (ticks <= 0) {
            r.run();
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, r, ticks);
    }
}
