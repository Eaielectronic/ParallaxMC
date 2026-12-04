package com.parallaxmc.render;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Prof;
import com.parallaxmc.engine.RenderHooks;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.Target;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.nms.Terrain;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.Shapes;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.player.Session;
import java.io.File;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class RenderModule implements RenderHooks {
    public interface Extra {
        default void tick(int tick) {
        }

        default void blockChanged(World w, int x, int y, int z) {
        }

        default void forget(UUID player) {
        }

        default void shutdown() {
        }
    }

    public final Engine e;
    public final Host host;
    public final Plugin owner;
    public final Renderer renderer;
    public final Effects effects;
    public final JointsView joints;
    public final GlueView glue;
    public final Handles handles;
    public final Ambience ambience;
    public final Goggles goggles;
    public final List<Extra> extras = new CopyOnWriteArrayList<>();
    public Editor editor;
    private final Cracks cracks;
    private boolean displayMeasured;

    public RenderModule(Engine e, Plugin owner) {
        this.e = e;
        this.host = e.plugin;
        this.owner = owner;
        effects = new Effects(e);
        cracks = new Cracks(e);
        renderer = new Renderer(e);
        Net.phantom = (lv, k) -> e.cells.phantom(lv.getWorld(), k);
        joints = new JointsView(e);
        glue = new GlueView(host);
        handles = new Handles(e);
        ambience = new Ambience(e);
        goggles = new Goggles(host);
        e.render = this;
    }

    public static RenderModule start(Host host, Plugin owner) {
        Lang.module(RenderModule.class.getClassLoader(), "render");
        RenderModule m = new RenderModule(host.engine, owner);
        m.load(host.getConfig());
        Editor.load(new File(host.getDataFolder(), "construction.txt"));
        m.editor = new Editor(host, host.interact);
        PluginManager pm = owner.getServer().getPluginManager();
        pm.registerEvents(new Turning(host, host.interact), owner);
        pm.registerEvents(m.goggles, owner);
        new RenderCommands(host.engine, m, host.commands, owner).register(host.engine.registry);
        host.engine.registry.entry("tools", m.goggles::item, p -> p.getInventory().addItem(m.goggles.item()));
        return m;
    }

    public static RenderModule of(Engine e) {
        return e.render instanceof RenderModule r ? r : null;
    }

    public void load(FileConfiguration c) {
        Effects.enabled = c.getBoolean("effects.enabled", true);
        Effects.fragile = c.getBoolean("effects.fragile-glass", true);
        Effects.burning = c.getBoolean("effects.lava-burning", true);
    }

    @Override
    public void tick(int tick) {
        if (editor != null) {
            editor.tick(tick);
        }
        for (Extra x : extras) {
            x.tick(tick);
        }
        handles.tick(tick);
        ambience.tick(tick);
        glue.tick(tick);
        Scene.tick();
    }

    @Override
    public void worldCreated(SimWorld sw) {
        if (!displayMeasured) {
            measureDisplay(sw);
        }
        warmup(sw);
    }

    @Override
    public void prepare(SimWorld sw) {
        renderer.prepare(sw);
    }

    @Override
    public void player(SimWorld sw, Session v, Player p) {
        renderer.player(sw, v, p);
        long q = Prof.t();
        joints.render(sw, v);
        Prof.add("render.links", q);
    }

    @Override
    public void housekeeping(SimWorld sw) {
        long q = Prof.t();
        renderer.janitor(sw);
        Prof.add("cleanup.displays", q);
        q = Prof.t();
        joints.sweep();
        Prof.add("cleanup.links", q);
        q = Prof.t();
        effects.tick(sw);
        Prof.add("cleanup.effects", q);
        q = Prof.t();
        goggles.tick(sw);
        Prof.add("cleanup.goggles", q);
    }

    @Override
    public void blockChanged(World w, int x, int y, int z) {
        for (Extra ex : extras) {
            ex.blockChanged(w, x, y, z);
        }
    }

    @Override
    public void removed(Structure s) {
        renderer.removed(s);
    }

    @Override
    public void landed(Structure s, int light) {
        renderer.landed(s, light);
    }

    @Override
    public void voxelChanged(Structure s, int idx) {
        renderer.voxel(s, idx);
    }

    @Override
    public void lid(Structure s, int idx, boolean open) {
        renderer.lid(s, idx, open);
    }

    @Override
    public void rebuilt(Structure old, Structure main, BitSet gone, short[] addAt, BlockState addState, double[] origin) {
        renderer.rebuilt(old, main, gone, addAt, addState, origin);
    }

    @Override
    public void crack(Structure s, int voxel, int face, int stage) {
        cracks.set(s, voxel, face, stage);
    }

    @Override
    public void restyled(Structure s) {
        renderer.restyle(s);
    }

    @Override
    public void chunkLoaded(Player p, int cx, int cz) {
        renderer.chunkLoaded(p, cx, cz);
    }

    @Override
    public Target handleTarget(Player p, int entityId) {
        return handles.target(p, entityId);
    }

    @Override
    public int quality(Player p) {
        return Watch.of(e.sessions.of(p)).quality(p);
    }

    @Override
    public void setQuality(Player p, int level) {
        int q = Math.max(0, Math.min(2, level));
        p.getPersistentDataContainer().set(Watch.QUALITY, PersistentDataType.INTEGER, q);
        Session v = e.sessions.of(p);
        Watch w = Watch.of(v);
        if (w.quality == q) {
            return;
        }
        w.quality = q;
        Frame out = new Frame();
        for (Structure s : new ArrayList<>(v.spawned)) {
            if (!s.solid) {
                out.add(Net.remove(s.allIds));
                v.spawned.remove(s);
                s.viewers.remove(v);
                w.lods.remove(s);
            }
        }
        Net.send(Net.handle(p), out);
    }

    @Override
    public int turn(Player p) {
        return Turning.rotation(p);
    }

    @Override
    public boolean building(Player p) {
        return Editor.building.contains(p.getUniqueId());
    }

    @Override
    public void preview(Player p, List<Block> blocks, String summary) {
        if (editor != null) {
            editor.preview(p, blocks, summary);
        }
    }

    @Override
    public void clearPreview(Player p) {
        if (editor != null) {
            editor.clearPreview(p);
        }
    }

    @Override
    public void flash(World w, List<int[]> cells, int color) {
        if (editor != null) {
            editor.flash(w, cells, color);
        }
    }

    @Override
    public void forget(Player p, Session v, boolean clientCleared) {
        if (v != null) {
            joints.forgetViewer(v);
            renderer.forgetViewer(v);
        }
        Scene.forget(p.getUniqueId());
        for (Extra x : extras) {
            x.forget(p.getUniqueId());
        }
    }

    @Override
    public void quit(Player p, Session v) {
        if (v != null) {
            renderer.forgetViewer(v);
        }
        Scene.forget(p.getUniqueId());
        for (Extra x : extras) {
            x.forget(p.getUniqueId());
        }
    }

    @Override
    public void shutdown() {
        for (Extra x : extras) {
            x.shutdown();
        }
        Scene.shutdown();
    }

    public void warmup(SimWorld sw) {
        long t0 = System.nanoTime();
        Cmd scratch = new Cmd(1 << 16);
        Location sp = sw.world.getSpawnLocation();
        int cx = sp.getBlockX() >> 4;
        int cy = sp.getBlockY() >> 4;
        int cz = sp.getBlockZ() >> 4;
        for (int round = 0; round < 6; round++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        scratch.reset();
                        Terrain.encode(sw.level, cx + dx, cy + dy, cz + dz, scratch);
                    }
                }
            }
        }
        Quaternionf q = new Quaternionf().rotateY(0.3f);
        for (int i = 0; i < 2000; i++) {
            Net.spawn(1, EntityTypes.BLOCK_DISPLAY, i, 0, 0);
            Net.data(1, Net.blockDisplay(Shapes.state(Material.STONE), q.transform(new Vector3f(1, 2, 3)), q, 1, 2f));
            Net.teleport(1, i, 0, 0);
            Net.data(1, Net.rotation(new Vector3f(), q));
        }
        Net.passengers(1, 2, 3);
        host.getLogger().info(Lang.f("render.rendermodule.echauffement", sw.world.getName(), (System.nanoTime() - t0) / 1e6));
    }

    public void measureDisplay(SimWorld sw) {
        displayMeasured = true;
        try {
            Display.ItemDisplay veh = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, sw.level);
            veh.setPos(0.5, 100.0, 0.5);
            Display.BlockDisplay bd = new Display.BlockDisplay(EntityTypes.BLOCK_DISPLAY, sw.level);
            bd.setPos(0.5, 100.0, 0.5);
            bd.startRiding(veh, true, false);
            veh.positionRider(bd);
            e.displayRiderOffset = bd.getY() - veh.getY();
            bd.stopRiding();
            host.getLogger().info(Lang.f("render.rendermodule.display_monte_decalage", e.displayRiderOffset));
        } catch (Throwable t) {
            host.getLogger().log(Level.WARNING, Lang.raw("render.rendermodule.mesure_decalage_display_impossible"), t);
        }
    }
}
