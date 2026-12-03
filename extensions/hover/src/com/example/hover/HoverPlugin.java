package com.example.hover;

import com.parallaxmc.api.BodyType;
import com.parallaxmc.api.ParallaxAPI;
import com.parallaxmc.api.ParallaxMC;
import com.parallaxmc.api.PhysicsStructure;
import com.parallaxmc.api.RayHit;
import com.parallaxmc.api.StructureBehavior;
import com.parallaxmc.api.TickPhase;
import com.parallaxmc.api.event.StructureAssembledEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

public final class HoverPlugin extends JavaPlugin implements Listener {
    private long assembled;

    @Override
    public void onEnable() {
        ParallaxAPI api = ParallaxMC.api();
        api.command((sender, player, args) -> {
            Optional<PhysicsStructure> target = args.length > 1
                ? api.structure(Integer.parseInt(args[1]))
                : player == null ? Optional.empty() : api.nearest(player.getLocation(), 16);
            if (target.isEmpty()) {
                sender.sendMessage("No structure found.");
                return true;
            }
            PhysicsStructure s = target.get();
            double height = s.position().getY();
            s.setBehavior(new Hover(height));
            s.data().put("hover", Double.toString(height));
            sender.sendMessage("Structure #" + s.id() + " now hovers.");
            return true;
        }, "&e/parallax hover [id] &7- example extension: make a structure hover", "hover");
        api.command((sender, player, args) -> {
            selfTest(api, sender);
            return true;
        }, "&e/parallax apitest &7- example extension: run the API self-test", "apitest");
        api.menuCategory("hover", "Hover example", Material.FEATHER);
        api.menuEntry("hover", () -> new ItemStack(Material.FEATHER), p -> p.performCommand("parallax hover"));
        api.onTick(TickPhase.AFTER_PHYSICS, (world, tick) -> {
            if (tick % 200 == 0) {
                for (PhysicsStructure s : api.structures(world)) {
                    String height = s.data().get("hover");
                    if (height != null && s.exists() && !"hover".equals(s.behavior())) {
                        s.setBehavior(new Hover(Double.parseDouble(height)));
                    }
                }
            }
        });
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("Hover example ready, ParallaxMC API " + api.apiVersion() + " (" + api.version() + ")");
    }

    private void selfTest(ParallaxAPI api, CommandSender sender) {
        World w = getServer().getWorlds().get(0);
        Location base = w.getSpawnLocation().clone().add(0, 60, 0);
        int x0 = base.getBlockX();
        int y0 = base.getBlockY();
        int z0 = base.getBlockZ();
        List<Block> blocks = new ArrayList<>();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                Block b = w.getBlockAt(x0 + x, y0, z0 + z);
                b.setType(Material.STONE, false);
                blocks.add(b);
            }
        }
        PhysicsStructure s = api.assemble(blocks, BodyType.KINEMATIC);
        StringBuilder out = new StringBuilder("API self-test: assembled #" + s.id() + " (" + s.blockCount() + " blocks)");
        s.data().put("selftest", "yes");
        getServer().getScheduler().runTaskLater(this, () -> sender.sendMessage(probe(api, s, w, x0, y0, z0, blocks, out)), 5L);
    }

    private String probe(ParallaxAPI api, PhysicsStructure s, World w, int x0, int y0, int z0, List<Block> blocks, StringBuilder out) {
        Location eye = new Location(w, x0 + 1.5, y0 + 6, z0 + 1.5);
        Optional<RayHit> hit = api.raycast(eye, new Vector(0, -1, 0), 20);
        if (hit.isEmpty() || !hit.get().structure().equals(s)) {
            s.remove();
            return out.append(", raycast FAILED").toString();
        }
        RayHit h = hit.get();
        out.append(String.format(", ray hit block %d at %.2f normal (%.0f %.0f %.0f)", h.blockIndex(), h.distance(), h.normal().getX(), h.normal().getY(), h.normal().getZ()));
        List<PhysicsStructure> pieces = s.breakBlock(h.blockIndex(), false);
        out.append(", break -> " + pieces.size() + " piece(s), " + (s.exists() ? s.blockCount() : 0) + " blocks, data kept " + "yes".equals(s.data().get("selftest")));
        out.append(", seats " + s.seatCount() + ", ready " + s.ready());
        getServer().getScheduler().runTaskLater(this, () -> {
            int placed = s.disassemble(true);
            out.append(", disassembled " + placed + " blocks, exists " + s.exists());
            for (Block b : blocks) {
                b.setType(Material.AIR, false);
            }
            getLogger().info(out.toString());
        }, 5L);
        return "API self-test running";
    }

    @EventHandler
    public void onAssembled(StructureAssembledEvent e) {
        assembled++;
        if (e.player() != null) {
            e.player().sendMessage("Hover example: structure #" + e.structure().id() + " assembled (" + e.structure().blockCount() + " blocks, " + assembled + " this session).");
        }
    }

    private static final class Hover implements StructureBehavior {
        private final double height;

        Hover(double height) {
            this.height = height;
        }

        @Override
        public void tick(PhysicsStructure s, int tick) {
            double target = height + Math.sin(tick * 0.05) * 0.5;
            double dy = target - s.position().getY();
            Vector v = s.velocity();
            double lift = s.mass() * (9.81 * 2 + dy * 8 - v.getY() * 4);
            s.applyForce(new Vector(-v.getX() * s.mass(), lift, -v.getZ() * s.mass()), new Vector(0, 0, 0));
        }

        @Override
        public String describe() {
            return "hover";
        }
    }
}
