package com.parallaxmc.vertex;

import com.parallaxmc.engine.nms.Kinds;
import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Prof;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.VertexHooks;
import com.parallaxmc.engine.diag.DiagLog;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.physics.Pick;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.player.Session;
import com.parallaxmc.vertex.deck.Deck;
import com.parallaxmc.vertex.nms.NoPush;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.File;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.plugin.Plugin;

public final class VertexModule implements VertexHooks {
    public final Engine e;
    public final Plugin plugin;
    public final Seats seats;
    public final Bunks bunks = new Bunks();
    public final Deck deck;
    public final Colliders colliders;
    public Trace trace;
    private final Int2ObjectOpenHashMap<List<double[]>> slotChanges = new Int2ObjectOpenHashMap<>();

    public VertexModule(Engine e, Plugin plugin) {
        this.e = e;
        this.plugin = plugin;
        seats = new Seats(e);
        deck = new Deck(e);
        colliders = new Colliders(e);
        e.vertex = this;
    }

    public boolean nopushOn = true;

    public static VertexModule start(Host host, Plugin owner) {
        Lang.module(VertexModule.class.getClassLoader(), "vertex");
        VertexModule m = new VertexModule(host.engine, owner);
        m.load(host.getConfig(), host.getDataFolder());
        new VertexCommands(host.engine, m, host.commands, owner).register(host.engine.registry);
        Listener l = new Listener() {
        };
        Bukkit.getPluginManager().registerEvent(PlayerTeleportEvent.class, l, EventPriority.MONITOR, (li, ev) -> {
            if (ev instanceof PlayerTeleportEvent t && !t.isCancelled()) {
                m.seats.stand(t.getPlayer(), false);
                m.rider(t.getPlayer()).arrived = true;
                m.arrival(t.getPlayer(), t.getTo());
            }
        }, owner, true);
        Bukkit.getPluginManager().registerEvent(PlayerVelocityEvent.class, l, EventPriority.HIGHEST, (li, ev) -> {
            if (ev instanceof PlayerVelocityEvent t && !t.isCancelled()) {
                Knock.relative(t, m.peek(t.getPlayer()));
            }
        }, owner, true);
        Bukkit.getPluginManager().registerEvent(PlayerInputEvent.class, l, EventPriority.MONITOR, (li, ev) -> {
            if (ev instanceof PlayerInputEvent t && t.getInput().isJump()) {
                m.seats.latchJump(t.getPlayer());
            }
        }, owner, true);
        return m;
    }

    @Override
    public void tick(int tick) {
        if (tick % 600 == 5 && e.plugin.getConfig().getBoolean("nopush", true) && nopushOn) {
            for (Player pl : Bukkit.getOnlinePlayers()) {
                NoPush.apply(pl);
            }
        }
    }

    public static final int ARRIVE_HOLD = 6;
    public static final int ARRIVE_MAX = 16;
    public static final double ARRIVE_REACH = 16.0;

    public void arrival(Player p, Location to) {
        if (to == null || to.getWorld() == null || seats.seated(p.getUniqueId()) || p.isFlying()) {
            return;
        }
        SimWorld sw = e.worlds.get(to.getWorld());
        if (sw == null) {
            return;
        }
        boolean near = false;
        for (Structure s : sw.bodies.values()) {
            double dx = s.px - to.getX();
            double dy = s.py - to.getY();
            double dz = s.pz - to.getZ();
            double r = s.radius + ARRIVE_REACH;
            if (dx * dx + dy * dy + dz * dz < r * r) {
                near = true;
                break;
            }
        }
        if (!near) {
            return;
        }
        Rider v = rider(p);
        int hold = Math.min(ARRIVE_MAX, ARRIVE_HOLD + p.getPing() / 100);
        v.hoverUntil = Math.max(v.hoverUntil, Bukkit.getCurrentTick() + hold);
        v.gravitySent = 0.0;
        AttributeInstance a = p.getAttribute(Attribute.GRAVITY);
        if (a != null) {
            a.setBaseValue(0.0);
        }
        Net.handle(p).connection.send(Net.gravity(p.getEntityId(), 0.0));
        if (DiagLog.on()) {
            DiagLog.line("ARRIVEE tick=%d p=%s gel=%d", sw.tick, p.getName(), hold);
        }
    }

    public static VertexModule of(Engine e) {
        return e.vertex instanceof VertexModule v ? v : null;
    }

    public void load(FileConfiguration c, File dataFolder) {
        deck.load(c);
        if (c.getBoolean("trace.auto", false)) {
            trace = new Trace(dataFolder.toPath().resolve("traces"));
            trace.all = true;
        }
    }

    public Rider rider(Session s) {
        return Rider.of(s, e.slots);
    }

    public Rider rider(Player p) {
        return Rider.of(e.sessions.of(p), e.slots);
    }

    public Rider peek(Player p) {
        return Rider.peek(e.sessions.get(p));
    }

    @Override
    public void worldCreated(SimWorld sw) {
        if (!e.riderMeasured) {
            measureRider(sw);
        }
    }

    @Override
    public void configChanged() {
        for (Session s : e.sessions.all()) {
            Rider r = Rider.peek(s);
            if (r != null && r.vehicle.length != e.slots) {
                Player p = Bukkit.getPlayer(s.uuid);
                if (p != null) {
                    colliders.despawnAll(p, r);
                }
                r.resize(e.slots);
            }
        }
    }

    @Override
    public void prepare(SimWorld sw) {
        long q = Prof.t();
        deck.tick(sw);
        Prof.add("render.deck", q);
        q = Prof.t();
        seats.update(sw);
        bunks.tick(sw, seats);
        Prof.add("render.seats", q);
        slotChanges.clear();
        for (double[] b : sw.boxes) {
            slotChanges.computeIfAbsent((int) b[0], k -> new ArrayList<>()).add(b);
        }
        q = Prof.t();
        colliders.pocketsWorld(sw);
        Prof.add("render.pockets", q);
    }

    @Override
    public void player(SimWorld sw, Session s, Player p) {
        Rider v = rider(s);
        if (p.getFallDistance() > 0) {
            Location l = p.getLocation();
            Pick.Hit under = Pick.structures(sw, l.getX(), l.getY() + 0.3, l.getZ(), 0, -1, 0, 1.6);
            if (under != null) {
                Net.handle(p).fallDistance = 0;
                colliders.resetFlight(Net.handle(p));
            }
        }
        long q = Prof.t();
        seats.emit(sw, s);
        Prof.add("render.seat_links", q);
        q = Prof.t();
        colliders.colliders(sw, v, p, slotChanges.get(p.getEntityId()));
        Prof.add("render.boxes", q);
        q = Prof.t();
        colliders.pockets(sw, v, p);
        Prof.add("render.player_pockets", q);
        q = Prof.t();
        SimWorld.Setback back = sw.setbacks.get(p.getEntityId());
        boolean handed = back != null && v.handed;
        v.handed &= !handed;
        if (back != null && (handed || !deck.recover(sw, p, back))) {
            Net.setback(Net.handle(p), back.at(), back.speed());
            s.echo.placed();
        }
        colliders.carry(sw, v, p, sw.carry.get(p.getEntityId()), sw.rides.get(p.getEntityId()));
        if (seats.seated(p.getUniqueId()) || Colliders.touching(v)) {
            s.echo.next(Net.handle(p), s.out);
        } else {
            s.echo.rest();
        }
        Prof.add("render.carry", q);
    }

    @Override
    public void housekeeping(SimWorld sw) {
        long q = Prof.t();
        colliders.janitor(sw);
        Prof.add("cleanup.boxes", q);
    }

    @Override
    public int flags(Player p, Session s) {
        Rider r = Rider.peek(s);
        int flags = VertexHooks.baseFlags(p, r != null && r.inPocket);
        if (r != null && r.resetBoxes) {
            DiagLog.line("RB tick=%d p=%s raison=envoye-au-moteur", Bukkit.getCurrentTick(), p.getName());
            flags |= 4;
            r.resetBoxes = false;
        }
        if (Net.awaitingConfirmation(Net.handle(p)) || s != null && s.echo.waiting(Net.handle(p))) {
            flags |= 32;
        }
        if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR || p.isInsideVehicle() || p.isDead()) {
            flags |= 64;
        }
        if (r != null && r.arrived) {
            flags |= 16;
            r.arrived = false;
        }
        if (seats.seated(p.getUniqueId()) || bunks.sleeping(p.getUniqueId())) {
            flags |= 9;
        }
        Seats.Seat seat = seats.of(p);
        if (seat != null && seat.landing > 0) {
            flags |= 128;
        }
        return flags;
    }

    @Override
    public int carrier(Player p) {
        Rider r = peek(p);
        return r == null ? -1 : r.carrier;
    }

    @Override
    public boolean seated(Player p) {
        return seats.seated(p.getUniqueId());
    }

    @Override
    public void hold(Player p, int ticks) {
        Rider v = rider(p);
        if (v != null) {
            v.hoverUntil = Math.max(v.hoverUntil, Bukkit.getCurrentTick() + ticks);
        }
    }

    @Override
    public Structure aboard(UUID id) {
        return seats.aboard(id);
    }

    @Override
    public boolean sitting(Player p) {
        return seats.sitting(p.getUniqueId());
    }

    @Override
    public double yaw(Player p) {
        return seats.yaw(p);
    }

    @Override
    public void settle(Player p, double y) {
        Net.send(Net.handle(p), List.of(Net.placeY(0, y, 0, 0f, 0)));
    }

    @Override
    public boolean sleepAboard(Player p, Structure s, int head) {
        return bunks.start(p, s, head, seats);
    }

    @Override
    public void removed(Structure s) {
        seats.removed(s);
        bunks.removed(s);
    }

    @Override
    public void rebuilt(Structure old, Structure main, BitSet gone, short[] addAt, BlockState addState, double[] origin) {
        seats.moved(old, main);
        seats.removed(old);
    }

    @Override
    public void join(Player p) {
        colliders.resetGravity(p);
        if (e.plugin.getConfig().getBoolean("nopush", true)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    NoPush.apply(p);
                }
            }, 20L);
        }
    }

    @Override
    public void forget(Player p, Session s, boolean clientCleared) {
        seats.stand(p, false);
        colliders.resetGravity(p);
        if (s == null) {
            return;
        }
        seats.forgetViewer(s);
        Rider r = Rider.peek(s);
        if (!clientCleared && r != null) {
            colliders.despawnAll(p, r);
        }
    }

    @Override
    public void quit(Player p, Session s) {
        if (trace != null) {
            trace.stop(p.getUniqueId());
        }
        seats.quit(p);
        bunks.quit(p);
        colliders.resetGravity(p);
    }

    @Override
    public void shutdown() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            colliders.resetGravity(p);
        }
        if (trace != null) {
            trace.close();
        }
    }

    @Override
    public boolean isCollider(Player p, int entityId) {
        Rider v = peek(p);
        if (v == null) {
            return false;
        }
        for (int i = 0; i < v.shulker.length; i++) {
            if (v.shulker[i] == entityId) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean sit(Player p, Structure s, boolean pilot) {
        return seats.sit(p, s, pilot);
    }

    @Override
    public boolean embark(Player p, Structure s) {
        return seats.embark(p, s);
    }

    @Override
    public boolean hasPilot(Structure s) {
        return seats.pilotOf(s) != null;
    }

    public void measureRider(SimWorld sw) {
        e.riderMeasured = true;
        try {
            Display.ItemDisplay veh = new Display.ItemDisplay(Kinds.ITEM_DISPLAY, sw.level);
            Shulker sh = new Shulker(Kinds.SHULKER, sw.level);
            veh.setPos(0.5, 100.0, 0.5);
            sh.setPos(0.5, 100.0, 0.5);
            sh.startRiding(veh, true, false);
            veh.positionRider(sh);
            AABB bb = sh.getBoundingBox();
            e.riderOffset = bb.minY - veh.getY();
            e.riderOffsetX = (bb.minX + bb.maxX) * 0.5 - veh.getX();
            sh.stopRiding();
            plugin.getLogger().info(Lang.f("vertex.vertexmodule.hitbox_shulker_montee_decalage_taille", e.riderOffset, e.riderOffsetX, bb.maxY - bb.minY));
        } catch (Throwable t) {
            e.riderOffset = 0;
            plugin.getLogger().log(Level.WARNING, Lang.raw("vertex.vertexmodule.mesure_decalage_shulker_impossible_utilise"), t);
        }
    }
}
