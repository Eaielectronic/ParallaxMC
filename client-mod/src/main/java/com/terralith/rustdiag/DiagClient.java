package com.terralith.rustdiag;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class DiagClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        PayloadTypeRegistry.serverboundPlay().register(DiagPayload.TYPE, DiagPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(CtlPayload.TYPE, CtlPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(RemotePayload.TYPE, RemotePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PilotPayload.TYPE, PilotPayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(PilotPayload.TYPE, (payload, context) -> Pilot.receive(payload.script()));
        RemoteKeys.register();
        ClientPlayNetworking.registerGlobalReceiver(CtlPayload.TYPE, (payload, context) -> Diag.server(payload.on()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            Diag.server(false);
            Pilot.receive("stop");
        });
        KeyMapping flagKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.rustdiag.flag", InputConstants.KEY_J, KeyMapping.Category.MISC));
        KeyMapping renderKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.rustdiag.render", InputConstants.KEY_G, KeyMapping.Category.MISC));
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            Perf.tickBegin();
            Pilot.tickStart(mc);
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (flagKey.consumeClick()) {
                Diag.flag(mc, "", "touche");
            }
            while (renderKey.consumeClick()) {
                Render.dump(mc);
            }
            long t0 = System.nanoTime();
            Diag.tick(mc);
            Perf.modCost(System.nanoTime() - t0);
            RemoteKeys.tick(mc);
            Pilot.tickEnd(mc);
            AutoJoin.tick(mc);
            Screens.tick(mc);
            Perf.tickEnd();
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> dispatcher.register(ClientCommands.literal("rdiag")
            .then(ClientCommands.literal("on").executes(c -> {
                Diag.local(true);
                c.getSource().sendFeedback(Component.literal("rdiag actif (journal local)"));
                return 1;
            }))
            .then(ClientCommands.literal("off").executes(c -> {
                Diag.local(false);
                c.getSource().sendFeedback(Component.literal("rdiag local arrêté"));
                return 1;
            }))
            .then(ClientCommands.literal("robot").then(ClientCommands.literal("stop").executes(c -> {
                Pilot.receive("stop");
                return 1;
            })).then(ClientCommands.argument("script", StringArgumentType.greedyString()).executes(c -> {
                Pilot.receive(StringArgumentType.getString(c, "script"));
                return 1;
            })))
            .then(ClientCommands.literal("flag").executes(c -> flag(c.getSource(), "")).then(ClientCommands.argument("note", StringArgumentType.greedyString()).executes(c -> flag(c.getSource(), StringArgumentType.getString(c, "note")))))
            .executes(c -> {
                c.getSource().sendFeedback(Component.literal("rdiag " + (Diag.on() ? "actif" : "inactif") + (Diag.path() == null ? "" : " : " + Diag.path())));
                return 1;
            })));
    }

    private static int flag(net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource source, String note) {
        Diag.flag(Minecraft.getInstance(), note, "commande");
        return 1;
    }
}
