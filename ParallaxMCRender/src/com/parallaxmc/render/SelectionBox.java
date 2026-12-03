package com.parallaxmc.render;

import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Meta;
import com.parallaxmc.engine.nms.Net;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.joml.Vector3f;

public final class SelectionBox {
    public record Style(Material open, int openGlow, Material done, int doneGlow, Material first, int firstGlow, Material second, int secondGlow) {
    }

    public static final Style WAND = new Style(Material.WHITE_CONCRETE, Editor.WHITE, Material.LIGHT_BLUE_CONCRETE, Editor.CYAN, Material.LIME_CONCRETE, Editor.GREEN, Material.RED_CONCRETE, Editor.RED);
    public static final Style GLUE = new Style(Material.LIME_CONCRETE, Editor.LIME, Material.LIME_CONCRETE, Editor.GREEN, Material.SLIME_BLOCK, Editor.GREEN, Material.LIME_CONCRETE, Editor.GREEN);
    public static final int MAX_COUNT = 32768;

    private final Style style;
    private int[] ids = new int[0];
    private int label = -1;
    private boolean shown;
    private int ox;
    private int oy;
    private int oz;
    private long key = Long.MIN_VALUE;
    private int glow;
    private String text = "";

    public SelectionBox(Style style) {
        this.style = style;
    }

    public boolean shown() {
        return shown;
    }

    public void forget() {
        shown = false;
        ids = new int[0];
        label = -1;
        key = Long.MIN_VALUE;
    }

    private static BlockState mat(Material m) {
        return ((CraftBlockData) m.createBlockData()).getState();
    }

    public static Block aim(Player p, int range) {
        return p.getTargetBlockExact(range);
    }

    public static int count(World w, int ax, int ay, int az, int bx, int by, int bz) {
        int x0 = Math.min(ax, bx), y0 = Math.min(ay, by), z0 = Math.min(az, bz);
        int x1 = Math.max(ax, bx), y1 = Math.max(ay, by), z1 = Math.max(az, bz);
        long vol = (long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1);
        if (vol > MAX_COUNT) {
            return -1;
        }
        int c = 0;
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    if (!w.getBlockAt(x, y, z).getType().isAir()) {
                        c++;
                    }
                }
            }
        }
        return c;
    }

    public static String dims(int ax, int ay, int az, int bx, int by, int bz) {
        int dx = Math.abs(bx - ax) + 1, dy = Math.abs(by - ay) + 1, dz = Math.abs(bz - az) + 1;
        return String.format("§b§l%d × %d × %d§r§7  (%d cases)", dx, dy, dz, (long) dx * dy * dz);
    }

    public static long keyOf(int ax, int ay, int az, int bx, int by, int bz, boolean complete) {
        long k = 1469598103934665603L;
        for (int v : new int[] {ax, ay, az, bx, by, bz, complete ? 1 : 0}) {
            k = (k ^ v) * 1099511628211L;
        }
        return k;
    }

    public boolean same(int ax, int ay, int az, int bx, int by, int bz, boolean complete) {
        return shown && key == keyOf(ax, ay, az, bx, by, bz, complete);
    }

    public void show(Player p, int ax, int ay, int az, int bx, int by, int bz, boolean complete, String caption, Frame out) {
        long k = keyOf(ax, ay, az, bx, by, bz, complete);
        boolean respawn = !shown || ox != ax || oy != ay || oz != az;
        if (!respawn && key == k && caption.equals(text)) {
            return;
        }
        if (respawn) {
            hide(out);
            ids = new int[14];
            for (int i = 0; i < ids.length; i++) {
                ids[i] = Bukkit.getUnsafe().nextEntityId(p.getWorld());
                out.add(Net.spawn(ids[i], EntityTypes.BLOCK_DISPLAY, ax, ay, az));
            }
            label = Bukkit.getUnsafe().nextEntityId(p.getWorld());
            ox = ax;
            oy = ay;
            oz = az;
        }
        int x0 = Math.min(ax, bx), y0 = Math.min(ay, by), z0 = Math.min(az, bz);
        int x1 = Math.max(ax, bx) + 1, y1 = Math.max(ay, by) + 1, z1 = Math.max(az, bz) + 1;
        float rx0 = x0 - ax, ry0 = y0 - ay, rz0 = z0 - az, rx1 = x1 - ax, ry1 = y1 - ay, rz1 = z1 - az;
        float w = 0.06f;
        int g = complete ? style.doneGlow() : style.openGlow();
        BlockState edge = mat(complete ? style.done() : style.open());
        boolean look = respawn || glow != g;
        float[][] boxes = {
            {rx0, ry0, rz0, rx1 - rx0, 0, 0}, {rx0, ry1, rz0, rx1 - rx0, 0, 0}, {rx0, ry0, rz1, rx1 - rx0, 0, 0}, {rx0, ry1, rz1, rx1 - rx0, 0, 0},
            {rx0, ry0, rz0, 0, ry1 - ry0, 0}, {rx1, ry0, rz0, 0, ry1 - ry0, 0}, {rx0, ry0, rz1, 0, ry1 - ry0, 0}, {rx1, ry0, rz1, 0, ry1 - ry0, 0},
            {rx0, ry0, rz0, 0, 0, rz1 - rz0}, {rx1, ry0, rz0, 0, 0, rz1 - rz0}, {rx0, ry1, rz0, 0, 0, rz1 - rz0}, {rx1, ry1, rz0, 0, 0, rz1 - rz0},
        };
        for (int i = 0; i < 12; i++) {
            float[] e = boxes[i];
            out.add(Net.data(ids[i], data(edge, g, new Vector3f(e[0] - w / 2, e[1] - w / 2, e[2] - w / 2), new Vector3f(e[3] + w, e[4] + w, e[5] + w), look, respawn)));
        }
        out.add(Net.data(ids[12], data(mat(style.first()), style.firstGlow(), new Vector3f(0.3f), new Vector3f(0.4f), respawn, respawn)));
        Material second = complete ? style.second() : style.open();
        out.add(Net.data(ids[13], data(mat(second), complete ? style.secondGlow() : style.openGlow(), new Vector3f(bx - ax + 0.3f, by - ay + 0.3f, bz - az + 0.3f), new Vector3f(0.4f), true, respawn)));
        double lx = (x0 + x1) / 2.0, ly = y1 + 0.4, lz = (z0 + z1) / 2.0;
        if (respawn) {
            out.add(Net.spawn(label, EntityTypes.TEXT_DISPLAY, lx, ly, lz));
            out.add(Net.data(label, label(caption)));
        } else {
            out.add(Net.teleport(label, lx, ly, lz));
            if (!caption.equals(text)) {
                out.add(Net.data(label, new Meta().put(Net.TEXT, Net.text(caption))));
            }
        }
        shown = true;
        key = k;
        glow = g;
        text = caption;
    }

    private static Meta label(String text) {
        Meta v = new Meta();
        v.put(Net.TEXT, Net.text(text));
        v.put(Net.BILLBOARD, (byte) 3);
        v.put(Net.TEXT_BG, 0x90000000);
        v.put(Net.LINE_WIDTH, 260);
        v.put(Net.BRIGHTNESS, Editor.FULL_LIGHT);
        v.put(Net.VIEW_RANGE, 1f);
        v.put(Net.POS_INTERP, 2);
        return v;
    }

    private static Meta data(BlockState st, int glow, Vector3f at, Vector3f size, boolean look, boolean initial) {
        Meta v = new Meta();
        if (look) {
            v.put(Net.BLOCK, st);
            v.put(Net.FLAGS, (byte) 0x40);
            v.put(Net.GLOW, glow);
            v.put(Net.BRIGHTNESS, Editor.FULL_LIGHT);
            v.put(Net.VIEW_RANGE, 4f);
        }
        v.put(Net.TRANSLATION, at);
        v.put(Net.SCALE, size);
        v.put(Net.INTERP_DURATION, initial ? 0 : 3);
        v.put(Net.INTERP_START, 0);
        return v;
    }

    public void hide(Frame out) {
        if (!shown) {
            return;
        }
        int[] all = new int[ids.length + 1];
        System.arraycopy(ids, 0, all, 0, ids.length);
        all[ids.length] = label;
        out.add(Net.remove(all));
        forget();
    }
}
