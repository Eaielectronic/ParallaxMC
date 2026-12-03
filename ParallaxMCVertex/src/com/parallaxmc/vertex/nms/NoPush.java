package com.parallaxmc.vertex.nms;

import com.parallaxmc.engine.nms.Net;

import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;
import org.bukkit.entity.Player;

public final class NoPush {
    private static final String NAME = "rengine_nopush";
    private static final PlayerTeam TEAM = build();

    private NoPush() {
    }

    private static PlayerTeam build() {
        PlayerTeam t = new PlayerTeam(new Scoreboard(), NAME);
        t.setCollisionRule(Team.CollisionRule.NEVER);
        return t;
    }

    public static void apply(Player p) {
        ServerPlayer sp = Net.handle(p);
        sp.connection.send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(TEAM, true));
        sp.connection.send(ClientboundSetPlayerTeamPacket.createPlayerPacket(TEAM, p.getName(), ClientboundSetPlayerTeamPacket.Action.ADD));
    }

    public static void remove(Player p) {
        ServerPlayer sp = Net.handle(p);
        sp.connection.send(ClientboundSetPlayerTeamPacket.createPlayerPacket(TEAM, p.getName(), ClientboundSetPlayerTeamPacket.Action.REMOVE));
        sp.connection.send(ClientboundSetPlayerTeamPacket.createRemovePacket(TEAM));
    }
}
