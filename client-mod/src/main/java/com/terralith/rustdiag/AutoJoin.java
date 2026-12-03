package com.terralith.rustdiag;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

public final class AutoJoin {
    private static final String ADDRESS = System.getProperty("rustdiag.join", "");
    private static final int WAIT = 100;
    private static int idle;

    private AutoJoin() {
    }

    public static void tick(Minecraft mc) {
        if (ADDRESS.isEmpty() || mc.level != null) {
            idle = 0;
            return;
        }
        if (mc.gui.screen() instanceof ConnectScreen || mc.getConnection() != null || mc.gui.overlay() != null) {
            idle = 0;
            return;
        }
        if (++idle < WAIT) {
            return;
        }
        idle = 0;
        System.out.println("rustdiag connexion automatique vers " + ADDRESS + " depuis " + (mc.gui.screen() == null ? "aucun écran" : mc.gui.screen().getClass().getName()));
        ConnectScreen.startConnecting(mc.gui.screen(), mc, ServerAddress.parseString(ADDRESS), new ServerData("rustdiag", ADDRESS, ServerData.Type.OTHER), false, null);
    }
}
