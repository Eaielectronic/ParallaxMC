package com.parallaxmc.vertex;

import com.parallaxmc.engine.nms.Net;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.util.Vector;

final class Knock {
    private static final double MOVING = 1e-4;
    private static final double FELT = 1e-3;

    private Knock() {
    }

    static void settle(Rider v, ServerPlayer sp, double[] carry) {
        v.moving = carry != null && Math.abs(carry[1]) + Math.abs(carry[2]) + Math.abs(carry[3]) > MOVING;
        if (!v.moving) {
            v.knocked = false;
            return;
        }
        Vec3 m = sp.getDeltaMovement();
        v.knocked = !v.knocked && (m.y > FELT || m.horizontalDistance() > FELT);
        if (!v.knocked) {
            sp.setDeltaMovement(Vec3.ZERO);
        }
    }

    static void relative(PlayerVelocityEvent ev, Rider v) {
        if (v == null || !v.carrying || !v.moving) {
            return;
        }
        ev.setCancelled(true);
        Player p = ev.getPlayer();
        Vector k = ev.getVelocity();
        double up = Math.max(0, k.getY());
        if (Math.abs(k.getX()) + up + Math.abs(k.getZ()) > FELT) {
            Net.handle(p).connection.send(Net.push(p.getX(), p.getZ(), k.getX(), up, k.getZ()));
        }
    }
}
