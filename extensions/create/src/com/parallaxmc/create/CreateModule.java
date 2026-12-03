package com.parallaxmc.create;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Registry;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.ui.MenuKit;
import com.parallaxmc.render.RenderModule;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

public final class CreateModule {
    public static CreateModule current;
    public final Engine e;
    public final Host host;
    public final Plugin owner;
    public final Kinetics kinetics;
    public final Pistons pistons;
    public final Ponder ponder;
    public final KineticsView kineticsView;
    public PistonView pistonView;

    private CreateModule(Host host, Plugin owner) {
        this.host = host;
        this.e = host.engine;
        this.owner = owner;
        current = this;
        kinetics = new Kinetics(host);
        ponder = new Ponder(host);
        pistons = new Pistons(host);
        kineticsView = new KineticsView(host);
    }

    public static CreateModule start(Host host, Plugin owner) {
        Lang.module(CreateModule.class.getClassLoader(), "create");
        if (owner instanceof JavaPlugin jp && Kinetics.nativeLib == null) {
            try {
                Kinetics.nativeLib = CreateNative.load(jp, host.getDataFolder().toPath().resolve("natives"));
            } catch (Exception ex) {
                host.getLogger().severe("ParallaxMC-Create: mechanics solver unavailable: " + ex);
            }
        }
        CreateModule m = new CreateModule(host, owner);
        PluginManager pm = owner.getServer().getPluginManager();
        pm.registerEvents(m.kinetics, owner);
        pm.registerEvents(m.ponder, owner);
        pm.registerEvents(m.pistons, owner);
        m.pistons.store.load();
        Registry r = host.engine.registry;
        new CreateCommands(host.engine, m, host.commands, owner).register(r);
        r.category("mechanics", "Mechanics", Material.DARK_OAK_PLANKS);
        r.menu.add((cat, out) -> {
            if (cat.equals("mechanics")) {
                for (Kinetics.Part kp : Kinetics.Part.values()) {
                    out.add(new Registry.Entry(() -> m.kinetics.item(kp), p -> p.getInventory().addItem(m.kinetics.item(kp))));
                }
                out.add(new Registry.Entry(Kinetics::wrench, p -> p.getInventory().addItem(Kinetics.wrench())));
                for (Ponder.Scene sc : Ponder.SCENES.values()) {
                    out.add(new Registry.Entry(() -> MenuKit.item(Material.KNOWLEDGE_BOOK, Lang.t("create.createmodule.schema", sc.title), Lang.t("create.createmodule.etapes_animees_devant_toi", sc.steps.size()), Lang.t("create.createmodule.shift_etape_suivante"), "", Lang.t("create.createmodule.clic_ouvrir")), p -> {
                        p.closeInventory();
                        p.performCommand("parallax schema " + sc.key);
                    }));
                }
            } else if (cat.equals("blocks")) {
                out.add(new Registry.Entry(() -> Pistons.item(4, false), p -> p.getInventory().addItem(Pistons.item(4, false))));
                out.add(new Registry.Entry(() -> Pistons.item(4, true), p -> p.getInventory().addItem(Pistons.item(4, true))));
                out.add(new Registry.Entry(Pistons::key, p -> p.getInventory().addItem(Pistons.key())));
            }
        });
        r.assembly.add(new Registry.Assembly() {
            @Override
            public String assembled(Structure s, World w, int x0, int y0, int z0) {
                return m.kinetics.carry(s, w, x0, y0, z0) ? Lang.raw("create.createmodule.mecanique_embarquee_sur") + s.id + Lang.raw("create.createmodule.elle_tourne_avec_structure") : null;
            }

            @Override
            public void disassembled(Structure s, int voxel, Block placed, int quarter) {
                m.kinetics.uncarry(s, voxel, placed, quarter);
            }
        });
        r.partAngle = (s, pt) -> {
            Kinetics.Node n = pt.link instanceof Kinetics.Node kn && m.kinetics.byId.get(kn.id) == kn ? kn : null;
            if (n == null) {
                n = m.kinetics.carried(s, pt.voxel);
                pt.link = n;
            }
            if (n == null) {
                return Double.NaN;
            }
            return n.angle + n.speed * Math.PI * 2 / 60.0 * 0.05;
        };
        r.ticks.add(t -> {
            m.pistons.tick(t);
            m.kinetics.tick(t);
            m.ponder.tick(t);
            m.kineticsView.tick(t);
            if (m.pistonView == null) {
                m.pistonView = new PistonView(m.pistons);
            }
            m.pistonView.tick(t);
        });
        r.loaded.add(() -> {
            m.kinetics.store.load();
            if (!m.kinetics.byId.isEmpty()) {
                host.getLogger().info(Lang.t("create.createmodule.piece_mecanique_rechargee", m.kinetics.byId.size()));
            }
        });
        r.shutdown.add(() -> {
            m.pistons.shutdown();
            m.ponder.shutdown();
            m.kinetics.shutdown();
            m.kinetics.freeNative();
            m.kineticsView.shutdown();
            if (m.pistonView != null) {
                m.pistonView.shutdown();
            }
        });
        RenderModule rm = RenderModule.of(host.engine);
        if (rm != null) {
            rm.goggles.layers.add(new KineticLayer(m.kinetics, rm.goggles));
        }
        return m;
    }
}
