package com.parallaxmc.engine;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import com.parallaxmc.api.ParallaxMC;
import com.parallaxmc.engine.nms.MobPaths;
import com.parallaxmc.engine.api.Api;
import com.parallaxmc.engine.diag.DiagLog;
import com.parallaxmc.engine.machines.Catalysts;
import com.parallaxmc.engine.machines.CommandRelay;
import com.parallaxmc.engine.machines.Glow;
import com.parallaxmc.engine.machines.Glue;
import com.parallaxmc.engine.machines.Shadows;
import com.parallaxmc.engine.machines.Support;
import com.parallaxmc.engine.machines.Yard;
import com.parallaxmc.engine.model.Models;
import com.parallaxmc.engine.physics.Forces;
import com.parallaxmc.engine.physics.Joints;
import com.parallaxmc.engine.physics.NativeLib;
import com.parallaxmc.engine.physics.SimWorld;
import com.parallaxmc.engine.player.Remote;
import com.parallaxmc.engine.player.Session;
import com.parallaxmc.engine.player.Staff;
import com.parallaxmc.engine.ui.Catalog;
import com.parallaxmc.engine.ui.Commands;
import com.parallaxmc.engine.ui.Interact;
import com.parallaxmc.engine.ui.LangScope;
import com.parallaxmc.engine.ui.MenuKit;
import com.parallaxmc.engine.ui.Mining;
import com.parallaxmc.engine.ui.Tools;
import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.logging.Level;
import net.minecraft.core.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Piston;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

public class EnginePlugin extends Host implements Listener {
    protected void modules() {
    }

    protected Plugin nativeSource() {
        Plugin vertex = getServer().getPluginManager().getPlugin("ParallaxMC-Vertex");
        return vertex != null ? vertex : this;
    }

    private void checkPaperConfig() {
        File f = new File("config", "paper-global.yml");
        if (!f.isFile()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        for (String key : new String[] {"disable-tripwire-updates", "disable-noteblock-updates", "disable-chorus-plant-updates"}) {
            if (y.getBoolean("block-updates." + key, false)) {
                getLogger().warning(Lang.t("engine.engineplugin.block_updates_disabled", key));
            }
        }
    }

    @Override
    public void onEnable() {
        DiagLog.init(getDataFolder());
        getServer().getMessenger().registerOutgoingPluginChannel(this, "rustengine:diag_ctl");
        getServer().getMessenger().registerOutgoingPluginChannel(this, "rustengine:pilot");
        getServer().getMessenger().registerIncomingPluginChannel(this, "rustengine:diag", (channel, player, message) -> {
            SimWorld sw = engine == null ? null : engine.worlds.get(player.getWorld());
            DiagLog.client(player.getName(), sw == null ? -1 : sw.tick, message);
        });
        Lang.init(getDataFolder(), Lang.DEFAULT, getLogger());
        Lang.module(getClassLoader(), "engine");
        Migration.run(this);
        saveDefaultConfig();
        reloadConfig();
        if (ConfigKeys.migrate(getConfig())) {
            saveConfig();
        }
        Lang.init(getDataFolder(), getConfig().getString("language", Lang.DEFAULT), getConfig().getBoolean("language-per-player", true), getLogger());
        Lang.module(getClassLoader(), "engine");
        NativeLib lib;
        Plugin source = nativeSource();
        if (source != this) {
            getLogger().info(Lang.t("engine.engineplugin.moteur_natif_fourni_par", source.getName()));
        }
        try {
            lib = NativeLib.load(this, source);
        } catch (Throwable t) {
            getLogger().log(Level.SEVERE, Lang.raw("engine.engineplugin.chargement_moteur_natif_impossible_plugin"), t);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getLogger().info(Lang.t("engine.engineplugin.moteur_natif_charge_abi", lib.file.getFileName(), lib.abi()));
        checkPaperConfig();
        Models.load(new File(getDataFolder(), "models"));
        engine = new Engine(this, lib);
        engine.load(getConfig());
        Api.install(engine, getDescription().getVersion());
        commands = new Commands(this);
        getCommand("parallax").setExecutor(commands);
        getCommand("parallax").setTabCompleter(commands);
        engine.assembler = commands.assembling::assembleBlocks;
        engine.remote = new Remote(commands::byId);
        getServer().getMessenger().registerIncomingPluginChannel(this, Remote.CHANNEL, (channel, player, message) -> engine.remote.input(player, message));
        engine.staff = new Staff(this);
        getServer().getPluginManager().registerEvents(engine.staff, this);
        getServer().getPluginManager().registerEvents(this, this);
        LangScope.register(this);
        menuKit = new MenuKit(this);
        getServer().getPluginManager().registerEvents(menuKit, this);
        catalog = new Catalog(this);
        getServer().getPluginManager().registerEvents(catalog, this);
        interact = new Interact(this);
        mining = new Mining(this);
        getServer().getPluginManager().registerEvents(mining, this);
        getServer().getPluginManager().registerEvents(interact, this);
        forces = new Forces(this);
        getServer().getPluginManager().registerEvents(forces, this);
        glue = new Glue(this);
        glue.load();
        getServer().getPluginManager().registerEvents(glue, this);
        modules();
        Bukkit.getScheduler().runTask(this, () -> {
            Shadows sh = new Shadows(this);
            sh.recover();
            getServer().getPluginManager().registerEvents(sh, this);
            sh.watchAll();
            engine.shadows = sh;
            Glow gl = new Glow(this);
            gl.recover();
            engine.glow = gl;
            engine.support = new Support(this);
            MobPaths.install(engine.support.footprint::occupied);
            try {
                Yard y = new Yard(this);
                y.start();
                getServer().getPluginManager().registerEvents(y.events, this);
                getServer().getPluginManager().registerEvents(y.bridge, this);
                getServer().getPluginManager().registerEvents(y.carts, this);
                getServer().getPluginManager().registerEvents(y.links, this);
                getServer().getPluginManager().registerEvents(new CommandRelay(y), this);
                getServer().getPluginManager().registerEvents(new Catalysts(y), this);
                engine.yard = y;
            } catch (RuntimeException ex) {
                getLogger().warning(Lang.t("engine.engineplugin.chantier_indisponible", ex));
            }
            int n = Store.load(this);
            if (n > 0) {
                getLogger().info(Lang.t("engine.engineplugin.structure_rechargee", n));
            }
            getServer().getPluginManager().registerEvents(new WorldWatch(this), this);
            for (Runnable r : engine.registry.loaded) {
                r.run();
            }
        });
    }

    @Override
    public void onDisable() {
        ParallaxMC.provide(null);
        if (engine != null && engine.staff != null) {
            engine.staff.clearAll();
        }
        if (engine != null && engine.yard != null) {
            engine.yard.stop();
        }
        if (engine != null && engine.shadows != null) {
            engine.shadows.clearAll();
            engine.shadows.unwatchAll();
        }
        if (engine != null && engine.glow != null) {
            engine.glow.clearAll();
        }
        if (engine != null) {
            for (Runnable r : engine.registry.shutdown) {
                r.run();
            }
        }
        if (engine != null) {
            int n = Store.save(this);
            getLogger().info(Lang.t("engine.engineplugin.structure_sauvegardee", n));
            engine.shutdown();
        }
        DiagLog.close();
    }

    @EventHandler
    public void onTick(ServerTickEndEvent e) {
        Lang.clear();
        int t = e.getTickNumber();
        engine.tick();
        long q0 = Prof.t();
        mining.tick();
        Lang.clear();
        menuKit.tick(t);
        for (IntConsumer c : engine.registry.ticks) {
            c.accept(t);
        }
        engine.render.tick(t);
        engine.vertex.tick(t);
        engine.remote.tick(t);
        engine.staff.tick(t);
        engine.cleanup.tick(t);
        Prof.add("modules", q0);
        if (t % 2400 == 1200 && engine.yard != null) {
            long q = Prof.t();
            Store.autosave(this);
            Prof.add("save", q);
        }
        DiagLog.poll(t);
        diagCtl(t);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Session v = engine.sessions.get(e.getPlayer());
        if (v != null) {
            v.moves++;
            if (e.getPlayer().isOnGround()) {
                v.grounded = Bukkit.getCurrentTick();
            }
        }
        if (DiagLog.on()) {
            Location a = e.getFrom();
            Location b = e.getTo();
            DiagLog.line("IN tick=%d ms=%d p=%s from=(%.4f,%.4f,%.4f) to=(%.4f,%.4f,%.4f) d=(%.4f,%.4f,%.4f) ground=%b", Bukkit.getCurrentTick(), System.currentTimeMillis(), e.getPlayer().getName(), a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ(), b.getX() - a.getX(), b.getY() - a.getY(), b.getZ() - a.getZ(), e.getPlayer().isOnGround());
        }
    }

    private boolean ctlState;
    private int ctlTick = -1000;

    private void diagCtl(int tick) {
        boolean now = DiagLog.on();
        if (now == ctlState && tick - ctlTick < 200 && tick >= ctlTick) {
            return;
        }
        ctlState = now;
        ctlTick = tick;
        for (Player p : getServer().getOnlinePlayers()) {
            p.sendPluginMessage(this, "rustengine:diag_ctl", new byte[] {(byte) (now ? 1 : 0)});
        }
    }

    @EventHandler
    public void onJoinDiag(PlayerJoinEvent e) {
        ctlTick = -1000;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onVelocityDiag(PlayerVelocityEvent e) {
        if (DiagLog.on()) {
            Vector w = e.getVelocity();
            DiagLog.line("VEL tick=%d ms=%d p=%s v=(%.4f,%.4f,%.4f) cancelled=%b", Bukkit.getCurrentTick(), System.currentTimeMillis(), e.getPlayer().getName(), w.getX(), w.getY(), w.getZ(), e.isCancelled());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTeleportDiag(PlayerTeleportEvent e) {
        if (DiagLog.on()) {
            Location a = e.getFrom();
            Location b = e.getTo();
            DiagLog.line("TP tick=%d ms=%d p=%s cause=%s from=(%.3f,%.3f,%.3f) to=(%.3f,%.3f,%.3f) cancelled=%b", Bukkit.getCurrentTick(), System.currentTimeMillis(), e.getPlayer().getName(), e.getCause(), a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ(), e.isCancelled());
        }
    }

    @EventHandler
    public void onChunk(PlayerChunkLoadEvent e) {
        engine.render.chunkLoaded(e.getPlayer(), e.getChunk().getX(), e.getChunk().getZ());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        engine.vertex.join(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Session v = engine.sessions.get(e.getPlayer());
        engine.vertex.quit(e.getPlayer(), v);
        engine.render.quit(e.getPlayer(), v);
        v = engine.sessions.remove(e.getPlayer().getUniqueId());
        if (v != null) {
            v.forget();
        }
        pos1.remove(e.getPlayer().getUniqueId());
        pos2.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) {
        forget(e.getPlayer(), true);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Bukkit.getScheduler().runTask(this, () -> {
            forget(e.getPlayer(), false);
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onLinkTool(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !Joints.isTool(e.getItem())) {
            return;
        }
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        e.setCancelled(true);
        engine.joints.click(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onWand(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getClickedBlock() == null) {
            return;
        }
        ItemStack it = e.getItem();
        if (!Tools.is(it, Tools.WAND)) {
            return;
        }
        if (!Perms.tools(e.getPlayer())) {
            return;
        }
        e.setCancelled(true);
        Location l = e.getClickedBlock().getLocation();
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && e.getPlayer().isSneaking()) {
            pos1.remove(e.getPlayer().getUniqueId());
            pos2.remove(e.getPlayer().getUniqueId());
            commands.assembling.preview(e.getPlayer(), e.getClickedBlock());
            return;
        }
        if (e.getAction() == Action.LEFT_CLICK_BLOCK) {
            pos1.put(e.getPlayer().getUniqueId(), l);
            e.getPlayer().sendMessage(Lang.t("engine.engineplugin.coin", l.getBlockX(), l.getBlockY(), l.getBlockZ()));
        } else if (e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            pos2.put(e.getPlayer().getUniqueId(), l);
            e.getPlayer().sendMessage(Lang.t("engine.engineplugin.coin_2", l.getBlockX(), l.getBlockY(), l.getBlockZ()));
        }
    }

    public void forget(Player p, boolean clientCleared) {
        Session v = engine.sessions.get(p);
        engine.vertex.forget(p, v, clientCleared);
        engine.render.forget(p, v, clientCleared);
        if (v != null) {
            v.forget();
        }
    }

    private void dirty(Block b) {
        engine.markDirty(b.getWorld(), b.getX(), b.getY(), b.getZ());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        dirty(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        dirty(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent e) {
        e.blockList().forEach(this::dirty);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        e.blockList().forEach(this::dirty);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        dirty(e.getToBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonOut(BlockPistonExtendEvent e) {
        SimWorld sw = engine.worlds.get(e.getBlock().getWorld());
        if (sw != null) {
            BlockFace f = e.getDirection();
            List<Block> ahead = new ArrayList<>();
            ahead.add(e.getBlock().getRelative(f));
            for (Block b : e.getBlocks()) {
                ahead.add(b.getRelative(f));
            }
            Set<Structure> hit = new HashSet<>();
            for (Block b : ahead) {
                Structure s = engine.occupant(sw, b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5, f.getModX(), f.getModY(), f.getModZ(), null);
                if (s != null && hit.add(s)) {
                    engine.kick(sw, b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5, f.getModX(), f.getModY(), f.getModZ(), null);
                }
            }
        }
        dirty(e.getBlock());
        for (Block b : e.getBlocks()) {
            dirty(b);
            dirty(b.getRelative(e.getDirection()));
        }
    }

    private final Set<Long> pistonLatch = new HashSet<>();
    private final Set<Long> pistonPending = new HashSet<>();

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonPhysics(BlockPhysicsEvent e) {
        Block b = e.getBlock();
        Material m = b.getType();
        if (m != Material.PISTON && m != Material.STICKY_PISTON) {
            return;
        }
        long k = BlockPos.asLong(b.getX(), b.getY(), b.getZ());
        if (pistonPending.add(k)) {
            Bukkit.getScheduler().runTask(this, () -> {
                pistonPending.remove(k);
                pistonBlocked(b, k);
            });
        }
    }

    private void pistonBlocked(Block b, long k) {
        if (!(b.getBlockData() instanceof Piston pd) || pd.isExtended()) {
            pistonLatch.remove(k);
            return;
        }
        if (!b.isBlockIndirectlyPowered() && !b.getRelative(BlockFace.UP).isBlockIndirectlyPowered()) {
            pistonLatch.remove(k);
            return;
        }
        if (pistonLatch.contains(k) || engine.shadows == null) {
            return;
        }
        BlockFace f = pd.getFacing();
        Block front = b.getRelative(f);
        if (!engine.cells.shadow(front)) {
            return;
        }
        SimWorld sw = engine.worlds.get(b.getWorld());
        if (sw != null && engine.kick(sw, front.getX() + 0.5, front.getY() + 0.5, front.getZ() + 0.5, f.getModX(), f.getModY(), f.getModZ(), null) != null) {
            pistonLatch.add(k);
            b.getWorld().playSound(b.getLocation().add(0.5, 0.5, 0.5), Sound.BLOCK_PISTON_EXTEND, 0.5f, 0.9f);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonIn(BlockPistonRetractEvent e) {
        dirty(e.getBlock());
        for (Block b : e.getBlocks()) {
            dirty(b);
            dirty(b.getRelative(e.getDirection()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        dirty(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFade(BlockFadeEvent e) {
        dirty(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onForm(BlockFormEvent e) {
        dirty(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent e) {
        dirty(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent e) {
        dirty(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChange(EntityChangeBlockEvent e) {
        dirty(e.getBlock());
    }
}
