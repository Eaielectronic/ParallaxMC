package com.parallaxmc.engine.machines;

import com.parallaxmc.engine.Structure;
import java.util.Locale;
import org.bukkit.block.Block;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerCommandEvent;

public final class CommandRelay implements Listener {
    private final Yard yard;

    public CommandRelay(Yard yard) {
        this.yard = yard;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(ServerCommandEvent ev) {
        if (!(ev.getSender() instanceof BlockCommandSender bs)) {
            return;
        }
        Block b = bs.getBlock();
        if (!yard.isYard(b.getWorld())) {
            return;
        }
        Structure s = yard.ownerAt(b.getWorld(), b.getX(), b.getY(), b.getZ());
        if (s == null || !s.hasInfo) {
            return;
        }
        double[] lp = Plots.localPoint(s.plot, b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5);
        double[] c = new double[3];
        s.worldOfLocalGrid((float) lp[0], (float) lp[1], (float) lp[2], c);
        String cmd = ev.getCommand().startsWith("/") ? ev.getCommand().substring(1) : ev.getCommand();
        ev.setCommand(String.format(Locale.ROOT, "execute in %s positioned %.4f %.4f %.4f run %s", s.world.world.getKey(), c[0], c[1], c[2], cmd));
    }
}
