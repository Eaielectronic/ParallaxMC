package com.terralith.rustdiag;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

public final class RemoteKeys {
    private static final int[] DEFAULTS = {InputConstants.KEY_UP, InputConstants.KEY_DOWN, InputConstants.KEY_LEFT, InputConstants.KEY_RIGHT, InputConstants.KEY_PAGEUP, InputConstants.KEY_PAGEDOWN, InputConstants.KEY_HOME, InputConstants.KEY_END};
    private static final String[] NAMES = {"forward", "back", "left", "right", "up", "down", "turn_left", "turn_right"};
    private static final KeyMapping[] keys = new KeyMapping[NAMES.length];
    private static int last;

    private RemoteKeys() {
    }

    public static void register() {
        for (int i = 0; i < NAMES.length; i++) {
            keys[i] = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.rustdiag.remote_" + NAMES[i], DEFAULTS[i], KeyMapping.Category.MISC));
        }
    }

    public static void tick(Minecraft mc) {
        if (mc.player == null || mc.getConnection() == null) {
            last = 0;
            return;
        }
        int mask = 0;
        for (int i = 0; i < keys.length; i++) {
            if (keys[i].isDown()) {
                mask |= 1 << i;
            }
        }
        mask |= Pilot.remote();
        if ((mask != 0 || last != 0) && ClientPlayNetworking.canSend(RemotePayload.TYPE)) {
            ClientPlayNetworking.send(new RemotePayload(new byte[] {(byte) mask}));
        }
        last = mask;
    }
}
