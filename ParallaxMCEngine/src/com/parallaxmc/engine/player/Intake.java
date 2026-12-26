package com.parallaxmc.engine.player;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.nms.Echo;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.physics.Cmd;
import com.parallaxmc.engine.physics.SimWorld;
import java.util.List;
import net.minecraft.world.entity.player.Input;
import org.bukkit.Location;
import org.bukkit.entity.Player;

public final class Intake {
    private static final int MAX_LAG = 24;

    private Intake() {
    }

    public static void send(Engine e, SimWorld sw) {
        List<Player> ps = sw.world.getPlayers();
        Cmd c = sw.cmd();
        for (Player p : ps) {
            delay(c, p, e.sessions.get(p));
        }
        c.u8(Cmd.PLAYERS).u16(ps.size());
        for (Player p : ps) {
            Location l = p.getLocation();
            int flags = e.vertex.flags(p, e.sessions.get(p));
            c.i32(p.getEntityId()).f64(l.getX()).f64(l.getY()).f64(l.getZ()).u8(p.isOnGround() ? 1 : 0).u8(flags);
        }
        c.u8(Cmd.SLIDE).u8(e.slide ? 1 : 0);
        c.u8(Cmd.GUARD).u8(e.guard ? 1 : 0);
        c.u8(Cmd.HOLD).u8(e.hold ? 1 : 0);
        c.u8(Cmd.STEEP).u8(e.steep ? 1 : 0);
        for (Player p : ps) {
            c.u8(Cmd.PLAYER_INPUT).i32(p.getEntityId()).f32(p.getLocation().getYaw()).u8(keys(p));
        }
    }

    private static void delay(Cmd c, Player p, Session s) {
        Echo.Delay d = s == null ? null : s.echo.read(Net.handle(p));
        int lag = d != null ? d.ticks() : (int) Math.round(p.getPing() / 50.0) + 2;
        c.u8(Cmd.PLAYER_LAG).i32(p.getEntityId()).u8(Math.max(1, Math.min(MAX_LAG, lag))).u8(d != null ? d.beats() : Echo.UNKNOWN).f32(d != null ? d.climb() : Float.NaN);
    }

    private static int keys(Player p) {
        Input in = Net.handle(p).getLastClientInput();
        return (in.forward() ? 1 : 0) | (in.backward() ? 2 : 0) | (in.left() ? 4 : 0) | (in.right() ? 8 : 0) | (in.sprint() || p.isSprinting() ? 16 : 0) | (in.shift() ? 32 : 0) | (in.jump() ? 64 : 0);
    }
}
