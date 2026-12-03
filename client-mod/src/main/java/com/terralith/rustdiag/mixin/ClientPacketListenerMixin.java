package com.terralith.rustdiag.mixin;

import com.terralith.rustdiag.Diag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    private static boolean rustdiag$net() {
        return Diag.on() && !Minecraft.getInstance().isSameThread();
    }

    private static boolean rustdiag$main() {
        return Diag.on() && Minecraft.getInstance().isSameThread();
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void rustdiag$moveHead(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        if (rustdiag$net()) {
            com.terralith.rustdiag.Ride.arrive("pk", packet.id());
        }
        if (!rustdiag$main()) {
            return;
        }
        LocalPlayer p = Minecraft.getInstance().player;
        String now = p == null ? "-" : "pos=" + Diag.v(p.position()) + " vel=" + Diag.v(p.getDeltaMovement()) + " g=" + (p.onGround() ? 1 : 0);
        Diag.line("PK src=" + (packet.id() < 0 ? "carry" : "vanilla") + " id=" + packet.id() + " pos=" + Diag.v(packet.change().position()) + " delta=" + Diag.v(packet.change().deltaMovement()) + " rot=" + Diag.f(packet.change().yRot()) + "," + Diag.f(packet.change().xRot())
            + " rel=" + packet.relatives() + " | before " + now);
    }

    @Inject(method = "handleMovePlayer", at = @At("RETURN"))
    private void rustdiag$moveTail(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        if (!rustdiag$main()) {
            return;
        }
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) {
            Diag.line("PKA id=" + packet.id() + " pos=" + Diag.v(p.position()) + " vel=" + Diag.v(p.getDeltaMovement()));
        }
    }

    @Inject(method = "handleExplosion", at = @At("HEAD"))
    private void rustdiag$explode(ClientboundExplodePacket packet, CallbackInfo ci) {
        if (rustdiag$net()) {
            com.terralith.rustdiag.Ride.arrive("ex", -1);
        }
        if (rustdiag$main()) {
            Diag.line("EX center=" + Diag.v(packet.center()) + " knock=" + packet.playerKnockback().map(Diag::v).orElse("-"));
        }
    }

    @Inject(method = "handleSetEntityMotion", at = @At("HEAD"))
    private void rustdiag$motion(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        if (!rustdiag$main()) {
            return;
        }
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && p.getId() == packet.id()) {
            Diag.line("MO vel=" + Diag.v(packet.movement()));
        }
    }

    @Inject(method = "handleAddEntity", at = @At("HEAD"))
    private void rustdiag$add(ClientboundAddEntityPacket packet, CallbackInfo ci) {
        if (rustdiag$main()) {
            Diag.count(Diag.ADDS);
        }
    }

    @Inject(method = "handleRemoveEntities", at = @At("HEAD"))
    private void rustdiag$remove(ClientboundRemoveEntitiesPacket packet, CallbackInfo ci) {
        if (rustdiag$main()) {
            Diag.count(Diag.REMOVES);
        }
    }

    @Inject(method = "handleTeleportEntity", at = @At("HEAD"))
    private void rustdiag$teleport(ClientboundTeleportEntityPacket packet, CallbackInfo ci) {
        if (rustdiag$net()) {
            com.terralith.rustdiag.Ride.arrive("tp", packet.id());
        }
        if (rustdiag$main()) {
            Diag.count(Diag.TELEPORTS);
        }
    }

    @Inject(method = "handleMoveEntity", at = @At("HEAD"))
    private void rustdiag$moveEntity(ClientboundMoveEntityPacket packet, CallbackInfo ci) {
        if (rustdiag$net()) {
            com.terralith.rustdiag.Ride.arrive("mv", ((MoveEntityAccess) packet).rustdiag$id());
        }
        if (rustdiag$main()) {
            Diag.count(Diag.MOVES);
        }
    }

    @Inject(method = "handleEntityPositionSync", at = @At("HEAD"))
    private void rustdiag$sync(ClientboundEntityPositionSyncPacket packet, CallbackInfo ci) {
        if (rustdiag$net()) {
            com.terralith.rustdiag.Ride.arrive("sync", packet.id());
        }
        if (rustdiag$main()) {
            Diag.count(Diag.SYNCS);
        }
    }

    @Inject(method = "handleSetEntityData", at = @At("HEAD"))
    private void rustdiag$data(ClientboundSetEntityDataPacket packet, CallbackInfo ci) {
        if (rustdiag$main()) {
            Diag.count(Diag.DATAS);
        }
    }
}
