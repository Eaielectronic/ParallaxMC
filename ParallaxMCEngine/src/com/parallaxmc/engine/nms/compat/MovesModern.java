package com.parallaxmc.engine.nms.compat;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.VecDelta;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.phys.Vec3;

final class MovesModern {
    private MovesModern() {
    }

    static Packet<ClientGamePacketListener> move(VecDeltaCodec codec, int id, Vec3 p) {
        VecDelta d = codec.tryEncode(p);
        return d == null ? null : new ClientboundMoveEntityPacket.Pos(id, d, false);
    }

    static ClientboundEntityPositionSyncPacket sync(int id, Vec3 p, float yaw, float pitch, boolean onGround) {
        return new ClientboundEntityPositionSyncPacket(id, PositionPath.of(p), yaw, pitch, onGround);
    }
}
