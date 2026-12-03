package com.parallaxmc.vertex.nms;

import net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

public final class View {
    private View() {
    }

    public static void turn(Player p, float yaw) {
        ((CraftPlayer) p).getHandle().connection.send(new ClientboundPlayerRotationPacket(yaw, true, 0f, true));
    }
}
