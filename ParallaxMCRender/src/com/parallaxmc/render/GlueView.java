package com.parallaxmc.render;

import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.machines.Glue;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Meta;
import com.parallaxmc.engine.nms.Net;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class GlueView {
    private static final class View {
        int[] ids = new int[0];
        int version = -1;
        World world;
        final SelectionBox sel = new SelectionBox(SelectionBox.GLUE);
    }

    private final Host plugin;
    private final Map<UUID, View> views = new HashMap<>();

    public GlueView(Host plugin) {
        this.plugin = plugin;
    }

    public void tick(int tick) {
        Glue glue = plugin.glue;
        if (glue == null) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            View v = views.computeIfAbsent(p.getUniqueId(), k -> new View());
            boolean holding = glue.isGlue(p.getInventory().getItemInMainHand());
            Frame out = new Frame();
            if (v.world != p.getWorld()) {
                v.world = p.getWorld();
                v.ids = new int[0];
                v.version = -1;
                v.sel.forget();
            }
            if (holding) {
                aim(p, glue, v.sel, out);
            } else {
                v.sel.hide(out);
            }
            if (!holding) {
                if (v.ids.length > 0) {
                    out.add(Net.remove(v.ids));
                    v.ids = new int[0];
                    v.version = -1;
                }
            } else if (v.version != glue.version || tick % 100 == 0) {
                if (v.ids.length > 0) {
                    out.add(Net.remove(v.ids));
                }
                List<Integer> ids = new ArrayList<>();
                BlockState st = ((CraftBlockData) Material.LIME_CONCRETE.createBlockData()).getState();
                Location l = p.getLocation();
                int shown = 0;
                for (Glue.Region r : glue.regions) {
                    if (!r.world().equals(p.getWorld().getUID()) || shown >= 16) {
                        continue;
                    }
                    double cx = (r.x0() + r.x1() + 1) / 2.0, cy = (r.y0() + r.y1() + 1) / 2.0, cz = (r.z0() + r.z1() + 1) / 2.0;
                    if (l.distanceSquared(new Location(p.getWorld(), cx, cy, cz)) > 64 * 64) {
                        continue;
                    }
                    shown++;
                    edges(p.getWorld(), r, st, ids, out);
                }
                v.ids = ids.stream().mapToInt(Integer::intValue).toArray();
                v.version = glue.version;
            }
            if (!out.isEmpty()) {
                Net.send(Net.handle(p), out);
            }
        }
        if (tick % 200 == 0) {
            views.keySet().removeIf(u -> Bukkit.getPlayer(u) == null);
        }
    }

    private static void aim(Player p, Glue glue, SelectionBox sel, Frame out) {
        Block one = glue.pending(p.getUniqueId());
        Block t = p.getTargetBlockExact(48);
        if (one != null && one.getWorld() == p.getWorld()) {
            Block two = t != null ? t : one;
            if (sel.same(one.getX(), one.getY(), one.getZ(), two.getX(), two.getY(), two.getZ(), false)) {
                return;
            }
            int c = SelectionBox.count(p.getWorld(), one.getX(), one.getY(), one.getZ(), two.getX(), two.getY(), two.getZ());
            String text = SelectionBox.dims(one.getX(), one.getY(), one.getZ(), two.getX(), two.getY(), two.getZ()) + "\n§f" + (c < 0 ? "trop grand" : c + Lang.raw("render.glueview.bloc_coller")) + "\n§aclic droit : coller cette zone";
            sel.show(p, one.getX(), one.getY(), one.getZ(), two.getX(), two.getY(), two.getZ(), false, text, out);
            return;
        }
        if (t == null) {
            sel.hide(out);
            return;
        }
        Glue.Region r = glue.regionAt(t);
        if (r != null) {
            if (sel.same(r.x0(), r.y0(), r.z0(), r.x1(), r.y1(), r.z1(), true)) {
                return;
            }
            int c = SelectionBox.count(p.getWorld(), r.x0(), r.y0(), r.z0(), r.x1(), r.y1(), r.z1());
            String text = SelectionBox.dims(r.x0(), r.y0(), r.z0(), r.x1(), r.y1(), r.z1()) + Lang.raw("render.glueview.zone_collee") + (c < 0 ? "?" : String.valueOf(c)) + Lang.raw("render.glueview.bloc_shift_clic_droit_physique");
            sel.show(p, r.x0(), r.y0(), r.z0(), r.x1(), r.y1(), r.z1(), true, text, out);
            return;
        }
        if (sel.same(t.getX(), t.getY(), t.getZ(), t.getX(), t.getY(), t.getZ(), false)) {
            return;
        }
        sel.show(p, t.getX(), t.getY(), t.getZ(), t.getX(), t.getY(), t.getZ(), false, "§fColle\n§7clic gauche : 1er coin", out);
    }

    private static void edges(World w, Glue.Region r, BlockState st, List<Integer> ids, Frame out) {
        float dx = r.x1() - r.x0() + 1, dy = r.y1() - r.y0() + 1, dz = r.z1() - r.z0() + 1;
        float wd = 0.05f;
        float[][] e = {
            {0, 0, 0, dx, 0, 0}, {0, dy, 0, dx, 0, 0}, {0, 0, dz, dx, 0, 0}, {0, dy, dz, dx, 0, 0},
            {0, 0, 0, 0, dy, 0}, {dx, 0, 0, 0, dy, 0}, {0, 0, dz, 0, dy, 0}, {dx, 0, dz, 0, dy, 0},
            {0, 0, 0, 0, 0, dz}, {dx, 0, 0, 0, 0, dz}, {0, dy, 0, 0, 0, dz}, {dx, dy, 0, 0, 0, dz},
        };
        for (float[] k : e) {
            int id = Bukkit.getUnsafe().nextEntityId(w);
            ids.add(id);
            out.add(Net.spawn(id, EntityTypes.BLOCK_DISPLAY, r.x0(), r.y0(), r.z0()));
            Meta v = new Meta();
            v.put(Net.BLOCK, st);
            v.put(Net.FLAGS, (byte) 0x40);
            v.put(Net.GLOW, Editor.GREEN);
            v.put(Net.BRIGHTNESS, Editor.FULL_LIGHT);
            v.put(Net.VIEW_RANGE, 4f);
            v.put(Net.TRANSLATION, new Vector3f(k[0] - wd / 2, k[1] - wd / 2, k[2] - wd / 2));
            v.put(Net.LEFT_ROT, new Quaternionf());
            v.put(Net.SCALE, new Vector3f(k[3] + wd, k[4] + wd, k[5] + wd));
            out.add(Net.data(id, v));
        }
    }
}
