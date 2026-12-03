package com.parallaxmc.engine.api;

import com.parallaxmc.api.BodyType;
import com.parallaxmc.api.ParallaxAPI;
import com.parallaxmc.api.ParallaxMC;
import com.parallaxmc.api.PhysicsStructure;
import com.parallaxmc.api.RayHit;
import com.parallaxmc.api.SubCommand;
import com.parallaxmc.api.Subscription;
import com.parallaxmc.api.TickListener;
import com.parallaxmc.api.TickPhase;
import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Registry;
import com.parallaxmc.engine.RenderHooks;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.VertexHooks;
import com.parallaxmc.engine.physics.Pick;
import com.parallaxmc.engine.physics.SimWorld;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

public final class Api implements ParallaxAPI {
    static Engine engine;
    private final String version;
    private final Map<TickPhase, List<TickListener>> phases = new EnumMap<>(TickPhase.class);

    public Api(Engine e, String version) {
        engine = e;
        this.version = version;
        for (TickPhase t : TickPhase.values()) {
            phases.put(t, new CopyOnWriteArrayList<>());
        }
    }

    public static Api install(Engine e, String version) {
        Api a = new Api(e, version);
        e.api = a;
        ParallaxMC.provide(a);
        return a;
    }

    public void fire(TickPhase phase, World w, int tick) {
        List<TickListener> l = phases.get(phase);
        if (l.isEmpty()) {
            return;
        }
        for (TickListener t : l) {
            try {
                t.tick(w, tick);
            } catch (RuntimeException ex) {
                engine.plugin.getLogger().warning("ParallaxMC API tick listener failed: " + ex);
            }
        }
    }

    @Override
    public int apiVersion() {
        return ParallaxMC.API_VERSION;
    }

    @Override
    public String version() {
        return version;
    }

    @Override
    public boolean rendering() {
        return engine.render != RenderHooks.NONE;
    }

    @Override
    public boolean collisions() {
        return engine.vertex != VertexHooks.NONE;
    }

    @Override
    public Collection<PhysicsStructure> structures() {
        List<PhysicsStructure> out = new ArrayList<>();
        for (SimWorld sw : engine.worlds.values()) {
            for (Structure s : sw.bodies.values()) {
                out.add(Handle.of(s));
            }
        }
        return out;
    }

    @Override
    public Collection<PhysicsStructure> structures(World world) {
        SimWorld sw = engine.worlds.get(world);
        if (sw == null) {
            return List.of();
        }
        List<PhysicsStructure> out = new ArrayList<>(sw.bodies.size());
        for (Structure s : sw.bodies.values()) {
            out.add(Handle.of(s));
        }
        return out;
    }

    @Override
    public Optional<PhysicsStructure> structure(int id) {
        for (SimWorld sw : engine.worlds.values()) {
            Structure s = sw.bodies.get(id);
            if (s != null) {
                return Optional.of(Handle.of(s));
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<PhysicsStructure> nearest(Location at, double maxDistance) {
        SimWorld sw = engine.worlds.get(at.getWorld());
        if (sw == null) {
            return Optional.empty();
        }
        Structure best = null;
        double bd = maxDistance;
        for (Structure s : sw.bodies.values()) {
            double dx = s.px - at.getX();
            double dy = s.py - at.getY();
            double dz = s.pz - at.getZ();
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz) - s.radius;
            if (d < bd) {
                bd = d;
                best = s;
            }
        }
        return best == null ? Optional.empty() : Optional.of(Handle.of(best));
    }

    @Override
    public Optional<PhysicsStructure> standingOn(Player player) {
        int id = engine.vertex.carrier(player);
        return id < 0 ? Optional.empty() : structure(id);
    }

    @Override
    public Optional<RayHit> raycast(Location origin, Vector direction, double maxDistance) {
        SimWorld sw = engine.worlds.get(origin.getWorld());
        if (sw == null || direction.lengthSquared() < 1e-12) {
            return Optional.empty();
        }
        Vector d = direction.clone().normalize();
        Pick.Hit h = Pick.structures(sw, origin.getX(), origin.getY(), origin.getZ(), d.getX(), d.getY(), d.getZ(), maxDistance);
        if (h == null) {
            return Optional.empty();
        }
        Vector3f n = h.s.quat().transform(new Vector3f(h.normal[0], h.normal[1], h.normal[2]));
        return Optional.of(new RayHit(Handle.of(h.s), h.voxel, new Location(origin.getWorld(), h.world[0], h.world[1], h.world[2]), new Vector(n.x, n.y, n.z), h.dist));
    }

    @Override
    public Optional<RayHit> look(Player player, double maxDistance) {
        Location eye = player.getEyeLocation();
        return raycast(eye, eye.getDirection(), maxDistance);
    }

    @Override
    public PhysicsStructure assemble(List<Block> blocks, BodyType type) {
        if (blocks.isEmpty()) {
            throw new IllegalArgumentException("no block to assemble");
        }
        String mode = switch (type) {
            case KINEMATIC -> "kinematic";
            case FIXED -> "fixed";
            default -> "dynamic";
        };
        List<Structure> made = engine.plugin.commands.assembling.assembleQuiet(blocks, mode);
        if (made.isEmpty()) {
            throw new IllegalArgumentException("these blocks cannot be assembled");
        }
        return Handle.of(made.get(0));
    }

    @Override
    public void command(SubCommand handler, String helpLine, String name, String... aliases) {
        String[] names = new String[aliases.length + 1];
        names[0] = name;
        System.arraycopy(aliases, 0, names, 1, aliases.length);
        engine.registry.command(new Registry.Sub() {
            @Override
            public boolean run(CommandSender sender, Player p, String sub, String[] args) {
                return handler.run(sender, p, args);
            }

            @Override
            public List<String> complete(CommandSender sender, String[] args) {
                return handler.complete(sender, args);
            }
        }, helpLine, names);
    }

    @Override
    public void menuCategory(String id, String label, Material icon) {
        engine.registry.category(id, label, icon);
    }

    @Override
    public void menuEntry(String category, Supplier<ItemStack> icon, Consumer<Player> click) {
        engine.registry.entry(category, icon, click);
    }

    @Override
    public Subscription onTick(TickPhase phase, TickListener listener) {
        List<TickListener> l = phases.get(phase);
        l.add(listener);
        return () -> l.remove(listener);
    }

    @Override
    public long nativeWorld(World world) {
        SimWorld sw = engine.worlds.get(world);
        return sw == null || sw.handle == null ? 0L : sw.handle.address();
    }

    @Override
    public Path nativeLibrary() {
        return engine.lib.file;
    }

    @Override
    public int nativeApiVersion() {
        return 1;
    }
}
