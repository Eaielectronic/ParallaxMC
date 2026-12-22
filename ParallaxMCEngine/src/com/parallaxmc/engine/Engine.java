package com.parallaxmc.engine;

import com.parallaxmc.api.TickPhase;
import com.parallaxmc.api.event.StructureRemovedEvent;
import com.parallaxmc.engine.api.Api;
import com.parallaxmc.engine.api.Handle;
import com.parallaxmc.engine.diag.DiagLog;
import com.parallaxmc.engine.machines.BlockRules;
import com.parallaxmc.engine.machines.Cuts;
import com.parallaxmc.engine.machines.Glow;
import com.parallaxmc.engine.machines.Shadows;
import com.parallaxmc.engine.machines.Support;
import com.parallaxmc.engine.machines.Yard;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.nms.Terrain;
import com.parallaxmc.engine.physics.Aero;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.Cruise;
import com.parallaxmc.engine.physics.Forces;
import com.parallaxmc.engine.physics.Joints;
import com.parallaxmc.engine.physics.Mats;
import com.parallaxmc.engine.physics.NativeLib;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.physics.Wind;
import com.parallaxmc.engine.player.Remote;
import com.parallaxmc.engine.player.Session;
import com.parallaxmc.engine.player.Sessions;
import com.parallaxmc.engine.player.Staff;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntCollection;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.joml.Quaternionf;

public final class Engine {
    public final Host plugin;
    public final NativeLib lib;
    public final ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "rphys-sim");
        t.setDaemon(true);
        return t;
    });
    public final Map<World, SimWorld> worlds = new HashMap<>();
    public final Map<UUID, Integer> pilots = new HashMap<>();
    public final Joints joints = new Joints(this);
    public final Cleanup cleanup = new Cleanup(this);
    public Shadows shadows;
    public Glow glow;
    public Support support;
    public final Cuts cuts = new Cuts();
    public Yard yard;
    public RenderHooks render = RenderHooks.NONE;
    public VertexHooks vertex = VertexHooks.NONE;
    public final Sessions sessions = new Sessions();
    public Assembler assembler;
    public final Registry registry = new Registry();
    public Api api;
    public Remote remote;
    public Staff staff;

    public interface Assembler {
        void assemble(Player p, List<Block> blocks, String mode);
    }
    public int nextId = 1;

    public int interp = 1;
    public boolean passengers = true;
    public boolean solidify = true;
    public double displayRiderOffset;
    public float rotationEps = 1.5e-6f;
    public static final int WHEEL_EVERY = 2;
    public static final float WHEEL_MAX_STEP = 0.3f;
    public static final float WHEEL_MIN_SPIN = 1.0f;
    public final long[] phase = new long[6];
    public final long[] phaseTotal = new long[6];
    public long lastSlowLog;
    public String carryMode = "velocity";
    public boolean rotateView = false;
    public boolean slide = true;
    public boolean hold = true;
    public boolean steep = true;
    public boolean guard = true;
    public int slots = 240;
    public float slotRadius = 15f;
    public double viewDistance = 80;
    public float viewRange = 1.25f;
    public boolean lodRender = true;
    public int lodMin = 48;
    public double lodNear = 16;
    public double lodMid = 40;
    public double lodFar = 80;
    public boolean lodBehind = true;
    public int lodMaxTicks = 32;
    public float lodSag = 0.004f;
    public boolean stagger = false;
    public float batchError = 0.05f;
    public float gravity = -19.62f;
    public int substeps = 1;
    public int solver = 8;
    public float fastRadius = 48f;
    public float simRadius = 128f;
    public boolean buoyancy = true;
    public boolean weight = true;
    public float playerMass = 80f;
    public float drag = 900f;
    public int sectionBudget = 24;
    public float punch = 2.5f;
    public float pistonKick = 7f;
    public float pistonLoad = 28800f;
    public float thrust = 5f;
    public double riderOffset;
    public double riderOffsetX;
    public boolean riderMeasured;

    public long mainNanosTotal;
    public long mainNanosMax;
    public long mainTicks;
    public long packetsTotal;
    public long lastPackets;

    public final VarHandle aboveGround;
    public static final double GRAVITY_DEFAULT = 0.08;
    private final double[] tmp = new double[3];

    public final Cells cells = new Cells(this);

    public final WorldBlocks blocks = new WorldBlocks(this);

    public final Rebuilder rebuilder = new Rebuilder(this);

    public Engine(Host plugin, NativeLib lib) {
        this.plugin = plugin;
        this.lib = lib;
        VarHandle vh = null;
        try {
            vh = Net.aboveGroundCounter();
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().warning(Lang.t("engine.engine.compteur_anti_vol_introuvable", e));
        }
        aboveGround = vh;
    }

    public void load(FileConfiguration c) {
        cleanup.load(c);
        interp = c.getInt("render.interpolation", interp);
        com.parallaxmc.engine.player.Cushion.load(c);
        passengers = !"individual".equalsIgnoreCase(c.getString("render.mode", "passengers"));
        solidify = c.getBoolean("render.solidify", solidify);
        viewDistance = c.getDouble("render.view-distance", viewDistance);
        lodRender = c.getBoolean("render.lod.enabled", lodRender);
        lodMin = c.getInt("render.lod.min-displays", lodMin);
        lodNear = c.getDouble("render.lod.near", lodNear);
        lodMid = c.getDouble("render.lod.mid", lodMid);
        lodFar = c.getDouble("render.lod.far", lodFar);
        lodBehind = c.getBoolean("render.lod.behind", lodBehind);
        lodMaxTicks = c.getInt("render.lod.max-ticks", lodMaxTicks);
        lodSag = (float) c.getDouble("render.lod.sag", lodSag);
        stagger = c.getBoolean("render.stagger", stagger);
        batchError = (float) c.getDouble("render.batch-error", batchError);
        carryMode = c.getString("carry.mode", carryMode);
        rotateView = c.getBoolean("carry.rotate-view", rotateView);
        slide = c.getBoolean("carry.slide", slide);
        hold = c.getBoolean("carry.hold", hold);
        steep = c.getBoolean("carry.steep", steep);
        guard = c.getBoolean("carry.guard", guard);
        slots = c.getInt("colliders.per-player", slots);
        slotRadius = (float) c.getDouble("colliders.radius", slotRadius);
        gravity = (float) c.getDouble("physics.gravity", gravity);
        substeps = c.getInt("physics.substeps", substeps);
        solver = c.getInt("physics.solver-iterations", solver);
        fastRadius = (float) c.getDouble("lod.fast-radius", fastRadius);
        simRadius = (float) c.getDouble("lod.sim-radius", simRadius);
        buoyancy = c.getBoolean("physics.buoyancy", buoyancy);
        weight = c.getBoolean("physics.player-weight", weight);
        playerMass = (float) c.getDouble("physics.player-mass", playerMass);
        drag = (float) c.getDouble("physics.water-drag", drag);
        sectionBudget = c.getInt("terrain.sections-per-tick", sectionBudget);
        Wind.speed = (float) c.getDouble("wind.speed", Wind.speed);
        Wind.direction = (float) c.getDouble("wind.direction", Wind.direction);
        Wind.gust = (float) c.getDouble("wind.gusts", Wind.gust);
        Wind.thermal = (float) c.getDouble("wind.thermals", Wind.thermal);
        Aero.wingLift = (float) c.getDouble("aero.wing-lift", Aero.wingLift);
        Forces.explosions = c.getBoolean("effects.explosions", true);
        Forces.debrisLife = c.getInt("effects.debris-ticks", 0);
        Forces.debrisMax = c.getInt("effects.debris-max", 16);
        Forces.currents = c.getBoolean("effects.water-currents", true);
        Forces.currentSpeed = (float) c.getDouble("effects.current-speed", 2.5);
        punch = (float) c.getDouble("interaction.punch", punch);
        thrust = (float) c.getDouble("interaction.thrust", thrust);
        pistonKick = (float) c.getDouble("interaction.piston-kick", pistonKick);
        pistonLoad = (float) c.getDouble("interaction.piston-load", pistonLoad);
    }

    public SimWorld world(World w) {
        SimWorld sw = worlds.get(w);
        if (sw == null) {
            sw = new SimWorld(w, lib);
            worlds.put(w, sw);
            writeConfig(sw.cmd());
            Mats.send(sw.cmd());
            vertex.worldCreated(sw);
            render.worldCreated(sw);
        }
        return sw;
    }

    public void writeWind(Cmd c) {
        c.u8(26).f32(Wind.speed).f32((float) Math.toRadians(Wind.direction)).f32(Wind.gust).f32(Wind.thermal);
    }

    public void windChanged() {
        for (SimWorld sw : worlds.values()) {
            writeWind(sw.cmd());
        }
    }

    public void writeConfig(Cmd c) {
        writeWind(c);
        c.u8(Cmd.CONFIG).f32(gravity).u8(substeps).u8(solver).f32(fastRadius).f32(simRadius).u8(slots).f32(slotRadius).f32(playerMass)
            .u8(buoyancy ? 1 : 0).u8(weight ? 1 : 0).u8(4).u8(48).u16(400).f32(1000f).f32(drag);
    }

    public void configChanged() {
        for (SimWorld sw : worlds.values()) {
            writeConfig(sw.cmd());
        }
        vertex.configChanged();
    }

    public int newId() {
        return nextId++;
    }

    public void add(Structure s, double ox, double oy, double oz, Quaternionf rot) {
        s.world.bodies.put(s.id, s);
        s.spawnPose = new double[] {ox, oy, oz, rot.x, rot.y, rot.z, rot.w};
        s.writeCreate(s.world.cmd(), ox, oy, oz, rot);
        if (s.aero != null) {
            s.aero.send(s, s.world.cmd());
        }
    }

    public void remove(Structure s) {
        if (yard != null) {
            yard.release(s);
        }
        drop(s);
    }

    public void park(Structure s) {
        if (yard != null) {
            yard.park(s);
        }
        drop(s);
    }

    private void drop(Structure s) {
        SimWorld sw = s.world;
        sw.bodies.remove(s.id);
        sw.cmd().body(Cmd.BODY_REMOVE, s.id);
        retire(sw, s.allIds);
        render.removed(s);
        vertex.removed(s);
        if (api != null) {
            Bukkit.getPluginManager().callEvent(new StructureRemovedEvent(Handle.of(s)));
        }
        s.viewers.clear();
        joints.removed(s);
        pilots.values().removeIf(id -> id == s.id);
    }

    public long frame(SimWorld sw) {
        long q = Prof.t();
        vertex.prepare(sw);
        Prof.add("render.vertex", q);
        q = Prof.t();
        render.prepare(sw);
        Prof.add("render.prepare", q);
        long total = 0;
        for (Player p : sw.world.getPlayers()) {
            Session v = sessions.of(p);
            v.out.clear();
            long qv = Prof.t();
            render.player(sw, v, p);
            Prof.add("render.views", qv);
            qv = Prof.t();
            vertex.player(sw, v, p);
            Prof.add("render.player", qv);
            qv = Prof.t();
            total += v.out.size();
            Net.send(Net.handle(p), v.out);
            Prof.add("render.send", qv);
        }
        return total;
    }

    public void players(SimWorld sw) {
        List<Player> ps = sw.world.getPlayers();
        Cmd c = sw.cmd();
        c.u8(Cmd.PLAYERS).u16(ps.size());
        for (Player p : ps) {
            Location l = p.getLocation();
            int flags = vertex.flags(p, sessions.get(p));
            c.i32(p.getEntityId()).f64(l.getX()).f64(l.getY()).f64(l.getZ()).u8(p.isOnGround() ? 1 : 0).u8(flags);
        }
        c.u8(Cmd.SLIDE).u8(slide ? 1 : 0);
        c.u8(Cmd.GUARD).u8(guard ? 1 : 0);
        c.u8(Cmd.HOLD).u8(hold ? 1 : 0);
        c.u8(Cmd.STEEP).u8(steep ? 1 : 0);
        for (Player p : ps) {
            int lag = Math.max(1, Math.min(24, (int) Math.round(p.getPing() / 50.0) + 2));
            c.u8(Cmd.PLAYER_LAG).i32(p.getEntityId()).u8(lag);
            net.minecraft.world.entity.player.Input in = Net.handle(p).getLastClientInput();
            int keys = (in.forward() ? 1 : 0) | (in.backward() ? 2 : 0) | (in.left() ? 4 : 0) | (in.right() ? 8 : 0) | (in.sprint() || p.isSprinting() ? 16 : 0) | (in.shift() ? 32 : 0) | (in.jump() ? 64 : 0);
            c.u8(Cmd.PLAYER_INPUT).i32(p.getEntityId()).f32(p.getLocation().getYaw()).u8(keys);
        }
    }

    public void tick() {
        Prof.tick(Bukkit.getCurrentTick());
        long t0 = System.nanoTime();
        long packets = 0;
        Arrays.fill(phase, 0);
        for (SimWorld sw : worlds.values()) {
            if (sw.failed) {
                continue;
            }
            long a = System.nanoTime();
            boolean ok = sw.join();
            long b = System.nanoTime();
            phase[0] += b - a;
            if (sw.failed) {
                plugin.getLogger().severe(Lang.t("engine.engine.moteur_natif_arrete_pour", sw.world.getName(), sw.error));
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission("parallaxmc.admin")) {
                        p.sendMessage(Lang.t("engine.engine.rustengine_moteur_arrete_dans", sw.world.getName(), sw.error));
                    }
                }
                continue;
            }
            if (api != null) {
                api.fire(TickPhase.AFTER_PHYSICS, sw.world, sw.tick);
            }
            behaviors(sw);
            long c = System.nanoTime();
            Prof.add("behaviors", b);
            phase[1] += c - b;
            if (ok) {
                long q1 = Prof.t();
            packets += frame(sw);
            if (api != null) {
                api.fire(TickPhase.AFTER_RENDER, sw.world, sw.tick);
            }
            Prof.add("render", q1);
            }
            long d = System.nanoTime();
            phase[2] += d - c;
            long q = Prof.t();
            terrain(sw);
            Prof.add("terrain", q);
            q = Prof.t();
            joints.tick(sw);
            Prof.add("joints", q);
            if (plugin.forces != null) {
                q = Prof.t();
                plugin.forces.tick(sw);
                Prof.add("forces", q);
            }
            q = Prof.t();
            vertex.housekeeping(sw);
            render.housekeeping(sw);
            Prof.add("cleanup", q);
            long f = System.nanoTime();
            phase[3] += f - d;
            long q2 = Prof.t();
            players(sw);
            Prof.add("inputs.players", q2);
            if (api != null) {
                api.fire(TickPhase.BEFORE_PHYSICS, sw.world, sw.tick);
            }
            q2 = Prof.t();
            sw.launch(exec);
            Prof.add("inputs.launch", q2);
            phase[4] += System.nanoTime() - f;
        }
        if (yard != null) {
            long y0 = System.nanoTime();
            yard.tick(Bukkit.getCurrentTick());
            phase[1] += System.nanoTime() - y0;
        }
        if (support != null) {
            long q = Prof.t();
            support.tick(worlds, w -> yard != null && yard.isYard(w));
            Prof.add("supports", q);
        }
        if (shadows != null && (Bukkit.getCurrentTick() & 1) == 0) {
            long q = Prof.t();
            shadows.tick(worlds, w -> yard != null && yard.isYard(w));
            Prof.add("shadows", q);
        }
        if (Bukkit.getCurrentTick() % 5 == 2) {
            long q = Prof.t();
            cuts.tick(worlds);
            Prof.add("cuts", q);
        }
        if (glow != null && (Bukkit.getCurrentTick() & 3) == 1) {
            long q = Prof.t();
            glow.tick(worlds, w -> yard != null && yard.isYard(w));
            Prof.add("glow", q);
        }
        long dt = System.nanoTime() - t0;
        for (int i = 0; i < phase.length; i++) {
            phaseTotal[i] += phase[i];
        }
        lastTickNanos = dt;
        mainNanosTotal += dt;
        mainNanosMax = Math.max(mainNanosMax, dt);
        mainTicks++;
        packetsTotal += packets;
        lastPackets = packets;
        boolean diag = DiagLog.on();
        if (dt > (diag ? 8_000_000L : 40_000_000L) && System.currentTimeMillis() - lastSlowLog > (diag ? 1000 : 60_000)) {
            lastSlowLog = System.currentTimeMillis();
            plugin.getLogger().info(Lang.f("engine.engine.tick_lent_attente_natif_comportements", dt / 1e6, phase[0] / 1e6, phase[1] / 1e6, phase[2] / 1e6, packets, phase[3] / 1e6, phase[4] / 1e6));
        }
    }

    private void behaviors(SimWorld sw) {
        Cmd c = sw.cmd();
        for (Structure s : sw.bodies.values()) {
            s.throttle = 0f;
            s.steer = 0f;
            if (s.behavior instanceof Cruise k) {
                k.piloted = pilots.containsValue(s.id);
            }
            if (s.behavior != null) {
                s.behavior.tick(s, c, sw.tick);
            }
            if (s.aero != null) {
                s.aero.tick(s, c);
            }
        }
        for (Iterator<Map.Entry<UUID, Integer>> it = pilots.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Integer> en = it.next();
            Player p = Bukkit.getPlayer(en.getKey());
            Lang.set(p);
            if (p == null) {
                it.remove();
                continue;
            }
            if (p.getWorld() != sw.world) {
                continue;
            }
            Structure s = sw.bodies.get(en.getValue());
            if (s == null) {
                it.remove();
                continue;
            }
            Input in = p.getCurrentInput();
            int f = (in.isForward() ? 1 : 0) - (in.isBackward() ? 1 : 0);
            int turn = (in.isLeft() ? 1 : 0) - (in.isRight() ? 1 : 0);
            int up = (in.isJump() ? 1 : 0) - (in.isSneak() ? 1 : 0);
            s.throttle = f > 0 ? 1f : f < 0 ? -0.5f : 0f;
            s.steer = turn;
            boolean hot = s.aero != null && s.aero.hasHotAir();
            if (s.aero != null) {
                if (hot && up != 0) {
                    s.aero.burner = Math.max(0f, Math.min(1f, s.aero.burner + up * 0.025f));
                }
                s.aero.control(s, c, turn, hot ? 0 : up);
                if (sw.tick % 10 == 0) {
                    Aero.hud(p, s);
                }
            }
            if (hot && s.vehicle == null) {
                if (s.hasInfo && turn != 0) {
                    float m = Math.max(s.mass, 1f);
                    float r = Math.max(s.radius, 1f);
                    c.body(Cmd.BODY_FORCE, s.id).f32(0).f32(0).f32(0).f32(0).f32(turn * 0.15f * m * r * r * 0.25f - s.ay * m * r * r * 0.1f).f32(0);
                }
                continue;
            }
            if (s.vehicle != null && s.hasInfo) {
                float[] fc = s.vehicle.control(s, f, turn, up, thrust, Math.abs(gravity));
                c.body(Cmd.BODY_FORCE, s.id).f32(fc[0]).f32(fc[1]).f32(fc[2]).f32(fc[3]).f32(fc[4]).f32(fc[5]);
                continue;
            }
            double yaw = vertex.yaw(p);
            if (joints.drive(s, f, turn, yaw, c)) {
                continue;
            }
            float m = Math.max(s.mass, 1f);
            float fx = (float) (-Math.sin(yaw) * f * thrust * m);
            float fz = (float) (Math.cos(yaw) * f * thrust * m);
            float fy = up * thrust * m * (s.gravityScale == 0f ? 1f : 0.6f);
            float r = Math.max(s.radius, 1f);
            float ty = turn * 0.8f * m * r * r * 0.25f;
            c.body(Cmd.BODY_FORCE, s.id).f32(fx).f32(fy).f32(fz).f32(0).f32(ty).f32(0);
        }
    }

    public Structure occupant(SimWorld sw, double cx, double cy, double cz, double dx, double dy, double dz, Structure except) {
        double[] g = new double[3];
        for (Structure s : sw.bodies.values()) {
            if (s == except || !s.hasInfo || s.n == 0) {
                continue;
            }
            double ex = cx - s.px, ey = cy - s.py, ez = cz - s.pz;
            double reach = Math.max(s.radius, 1f) + 1.5;
            if (ex * ex + ey * ey + ez * ez > reach * reach) {
                continue;
            }
            Long2IntOpenHashMap cells = s.cells();
            for (double t : new double[] {0.0, -0.35, 0.35}) {
                s.localGridOfWorld(cx + dx * t, cy + dy * t, cz + dz * t, g);
                if (cells.get(Structure.key((int) Math.floor(g[0]), (int) Math.floor(g[1]), (int) Math.floor(g[2]))) >= 0) {
                    return s;
                }
            }
        }
        return null;
    }

    public Structure kick(SimWorld sw, double cx, double cy, double cz, double dx, double dy, double dz, Structure from) {
        Structure s = occupant(sw, cx, cy, cz, dx, dy, dz, from);
        if (s == null || pistonKick <= 0f) {
            return null;
        }
        boolean moves = s.kind == Structure.DYNAMIC;
        boolean back = from != null && from.kind == Structure.DYNAMIC;
        if (!moves && !back) {
            return s;
        }
        float load = Math.max(1f, s.mass);
        if (back) {
            load = moves ? load * Math.max(1f, from.mass) / (load + Math.max(1f, from.mass)) : Math.max(1f, from.mass);
        }
        float j = Math.min(load, pistonLoad) * pistonKick;
        double hx = cx - dx * 0.5, hy = cy - dy * 0.5, hz = cz - dz * 0.5;
        if (moves) {
            sw.cmd().body(Cmd.BODY_IMPULSE, s.id).f32((float) (dx * j)).f32((float) (dy * j)).f32((float) (dz * j)).f64(hx).f64(hy).f64(hz);
        }
        if (back) {
            sw.cmd().body(Cmd.BODY_IMPULSE, from.id).f32((float) (-dx * j)).f32((float) (-dy * j)).f32((float) (-dz * j)).f64(hx).f64(hy).f64(hz);
        }
        return s;
    }

    public int solidVoxel(Structure s, long blockKey) {
        for (int i = 0; i < s.solidPos.length; i++) {
            if (s.solidPos[i] == blockKey) {
                return s.solidVoxel[i];
            }
        }
        return -1;
    }

    public void breakVoxel(Player p, Structure s, int idx) {
        breakVoxel(p, s, idx, p != null && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE));
    }

    public void breakVoxel(Player p, Structure s, int idx, boolean drops) {
        if (idx < 0 || idx >= s.n || !s.hasInfo) {
            return;
        }
        double[] c = new double[3];
        s.center(idx, c);
        World w = s.world.world;
        Location at = new Location(w, c[0], c[1], c[2]);
        String sound = s.states[idx].getSoundType().getBreakSound().location().toString();
        BlockData data = CraftBlockData.createData(s.states[idx]);
        if (p != null && yard != null && s.plot > 0) {
            w.playSound(at, sound, 1f, 1f);
            w.spawnParticle(Particle.BLOCK, c[0], c[1], c[2], 20, 0.25, 0.25, 0.25, data);
            if (yard.placement.destroy(p, s, idx)) {
                return;
            }
        }
        Material drop = s.states[idx].getBukkitMaterial();
        if (drops && drop.isItem()) {
            w.dropItemNaturally(at, new ItemStack(drop));
        }
        w.playSound(at, sound, 1f, 1f);
        w.spawnParticle(Particle.BLOCK, c[0], c[1], c[2], 20, 0.25, 0.25, 0.25, data);
        rebuilder.rebuild(s, idx, null, null);
    }

    public void destroyVoxel(Structure s, int idx, Particle extra) {
        if (idx < 0 || idx >= s.n || !s.hasInfo) {
            return;
        }
        if (s.n <= 1) {
            double[] c1 = new double[3];
            s.center(0, c1);
            s.world.world.spawnParticle(Particle.LARGE_SMOKE, c1[0], c1[1], c1[2], 12, 0.3, 0.3, 0.3, 0.03);
            remove(s);
            return;
        }
        double[] c = new double[3];
        s.center(idx, c);
        World w = s.world.world;
        Location l = new Location(w, c[0], c[1], c[2]);
        w.playSound(l, s.states[idx].getSoundType().getBreakSound().location().toString(), 1f, 0.9f);
        w.spawnParticle(Particle.BLOCK, c[0], c[1], c[2], 24, 0.3, 0.3, 0.3, CraftBlockData.createData(s.states[idx]));
        if (extra != null) {
            w.spawnParticle(extra, l, 8, 0.3, 0.3, 0.3, 0.02);
        }
        rebuilder.rebuild(s, idx, null, null);
    }

    public boolean placeVoxel(Player p, Structure s, int gx, int gy, int gz, BlockState st) {
        if (!s.hasInfo || s.cells().get(Structure.key(gx, gy, gz)) >= 0 || s.n >= 8192) {
            return false;
        }
        double[] c = new double[3];
        s.worldOfLocalGrid(gx + 0.5f, gy + 0.5f, gz + 0.5f, c);
        for (Player o : s.world.world.getPlayers()) {
            BoundingBox bb = o.getBoundingBox();
            if (bb.overlaps(new BoundingBox(c[0] - 0.45, c[1] - 0.45, c[2] - 0.45, c[0] + 0.45, c[1] + 0.45, c[2] + 0.45))) {
                return false;
            }
        }
        p.getWorld().playSound(new Location(p.getWorld(), c[0], c[1], c[2]), st.getSoundType().getPlaceSound().location().toString(), 1f, 1f);
        int o = render.turn(p) == 0 && BlockRules.isotropic(st) ? 0 : Orient.mul(Orient.upright(s.quat()), render.turn(p));
        rebuilder.rebuild(s, -1, o == 0 ? new short[] {(short) gx, (short) gy, (short) gz} : new short[] {(short) gx, (short) gy, (short) gz, (short) o}, st);
        return true;
    }

    public Map<Long, Byte> putOrient;

    public final Int2IntOpenHashMap retired = new Int2IntOpenHashMap();
    public long lastTickNanos;
    public long gcRuns;
    public long gcGhostSlots;

    public void retire(SimWorld sw, int[] ids) {
        for (int id : ids) {
            retired.put(id, sw.tick + 1200);
        }
    }

    public void retire(SimWorld sw, IntCollection ids) {
        IntIterator it = ids.iterator();
        while (it.hasNext()) {
            retired.put(it.nextInt(), sw.tick + 1200);
        }
    }

    public static final float[][] POCKET_PROBES = {{0f, 0f, 0f}, {0.49f, 0.49f, 0.49f}, {0.49f, 0.49f, -0.49f}, {0.49f, -0.49f, 0.49f}, {0.49f, -0.49f, -0.49f}, {-0.49f, 0.49f, 0.49f}, {-0.49f, 0.49f, -0.49f}, {-0.49f, -0.49f, 0.49f}, {-0.49f, -0.49f, -0.49f}};

    private void terrain(SimWorld sw) {
        Cmd c = sw.cmd();
        int budget = sectionBudget;
        LongIterator it = sw.requests.iterator();
        while (it.hasNext() && budget > 0) {
            long k = it.nextLong();
            it.remove();
            if (Terrain.encode(sw.level, SimWorld.keyX(k), SimWorld.keyY(k), SimWorld.keyZ(k), c)) {
                sw.loaded.add(k);
                sw.hashes.put(k, Terrain.hash(sw.level, SimWorld.keyX(k), SimWorld.keyY(k), SimWorld.keyZ(k)));
                budget--;
            }
        }
        if (sw.scan.isEmpty()) {
            sw.scan.addAll(sw.loaded);
        }
        int round = Math.max(2, Math.min(SCAN_MAX, sw.loaded.size() / SCAN_TICKS + 1));
        for (int n = 0; n < round && !sw.scan.isEmpty(); n++) {
            rehash(sw, sw.scan.removeLong(sw.scan.size() - 1));
        }
        int near = 0;
        for (Structure s : sw.bodies.values()) {
            if (near >= SCAN_MAX) {
                break;
            }
            float v = (float) Math.sqrt(s.lx * s.lx + s.ly * s.ly + s.lz * s.lz);
            if (!s.hasInfo || v < 0.5f) {
                continue;
            }
            double r = s.radius + 1 + v * 0.5;
            for (int sx = (int) Math.floor(s.px - r) >> 4; sx <= (int) Math.floor(s.px + r) >> 4 && near < SCAN_MAX; sx++) {
                for (int sy = (int) Math.floor(s.py - r) >> 4; sy <= (int) Math.floor(s.py + r) >> 4 && near < SCAN_MAX; sy++) {
                    for (int sz = (int) Math.floor(s.pz - r) >> 4; sz <= (int) Math.floor(s.pz + r) >> 4 && near < SCAN_MAX; sz++) {
                        long k = SimWorld.sectionKey(sx, sy, sz);
                        if (sw.checked.add(k)) {
                            rehash(sw, k);
                            near++;
                        }
                    }
                }
            }
        }
        sw.checked.clear();
        if (!sw.dirty.isEmpty()) {
            LongIterator d = sw.dirty.iterator();
            while (d.hasNext() && budget > 0) {
                long k = d.nextLong();
                d.remove();
                if (!sw.loaded.contains(k)) {
                    continue;
                }
                int h = Terrain.hash(sw.level, SimWorld.keyX(k), SimWorld.keyY(k), SimWorld.keyZ(k));
                if (h != Integer.MIN_VALUE && sw.hashes.containsKey(k) && h == sw.hashes.get(k)) {
                    continue;
                }
                if (Terrain.encode(sw.level, SimWorld.keyX(k), SimWorld.keyY(k), SimWorld.keyZ(k), c)) {
                    sw.hashes.put(k, h);
                    budget--;
                }
            }
        }
    }

    private static final int SCAN_MAX = 48;
    private static final int SCAN_TICKS = 40;

    private static void rehash(SimWorld sw, long k) {
        if (!sw.loaded.contains(k)) {
            return;
        }
        int h = Terrain.hash(sw.level, SimWorld.keyX(k), SimWorld.keyY(k), SimWorld.keyZ(k));
        if (h != Integer.MIN_VALUE && h != sw.hashes.getOrDefault(k, h)) {
            sw.dirty.add(k);
        }
    }

    public void markDirty(World w, int x, int y, int z) {
        render.blockChanged(w, x, y, z);
        if (joints.watches(x, y, z)) {
            Bukkit.getScheduler().runTask(plugin, () -> joints.blockChanged(w, x, y, z));
        }
        SimWorld sw = worlds.get(w);
        if (sw == null) {
            return;
        }
        long k = SimWorld.sectionKey(x >> 4, y >> 4, z >> 4);
        if (sw.loaded.contains(k)) {
            sw.dirty.add(k);
        }
    }

    public void markDirty(World w, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int sx = Math.min(x0, x1) >> 4; sx <= Math.max(x0, x1) >> 4; sx++) {
            for (int sy = Math.min(y0, y1) >> 4; sy <= Math.max(y0, y1) >> 4; sy++) {
                for (int sz = Math.min(z0, z1) >> 4; sz <= Math.max(z0, z1) >> 4; sz++) {
                    markDirty(w, sx << 4, sy << 4, sz << 4);
                }
            }
        }
    }

    public void close(SimWorld sw) {
        worlds.remove(sw.world);
        try {
            sw.close();
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, Lang.raw("engine.engine.fermeture_monde_natif"), t);
        }
    }

    public void shutdown() {
        render.shutdown();
        vertex.shutdown();
        for (SimWorld sw : worlds.values()) {
            try {
                sw.close();
            } catch (Throwable t) {
                plugin.getLogger().log(Level.WARNING, Lang.raw("engine.engine.fermeture_monde_natif"), t);
            }
        }
        exec.shutdownNow();
    }
}
