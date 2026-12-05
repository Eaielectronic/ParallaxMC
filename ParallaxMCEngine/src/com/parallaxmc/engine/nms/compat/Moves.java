package com.parallaxmc.engine.nms.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.phys.Vec3;

@SuppressWarnings("unchecked")
public final class Moves {
    private static final boolean MODERN = present("net.minecraft.network.protocol.game.VecDelta");
    private static final MethodHandle POS = MODERN ? null : constructor(ClientboundMoveEntityPacket.Pos.class, MethodType.methodType(void.class, int.class, short.class, short.class, short.class, boolean.class));
    private static final MethodHandle SYNC = MODERN ? null : constructor(ClientboundEntityPositionSyncPacket.class, MethodType.methodType(void.class, int.class, PositionMoveRotation.class, boolean.class));
    private static final MethodHandle MOVE_M = modern("MovesModern", "move", Packet.class, VecDeltaCodec.class, int.class, Vec3.class);
    private static final MethodHandle SYNC_M = modern("MovesModern", "sync", ClientboundEntityPositionSyncPacket.class, int.class, Vec3.class, float.class, float.class, boolean.class);

    private Moves() {
    }

    public static Packet<ClientGamePacketListener> move(VecDeltaCodec codec, int id, Vec3 p) {
        if (MODERN) {
            try {
                return (Packet<ClientGamePacketListener>) MOVE_M.invokeExact(codec, id, p);
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        }
        long dx = codec.encodeX(p), dy = codec.encodeY(p), dz = codec.encodeZ(p);
        if (dx < Short.MIN_VALUE || dx > Short.MAX_VALUE || dy < Short.MIN_VALUE || dy > Short.MAX_VALUE || dz < Short.MIN_VALUE || dz > Short.MAX_VALUE) {
            return null;
        }
        try {
            return (Packet<ClientGamePacketListener>) POS.invoke(id, (short) dx, (short) dy, (short) dz, false);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public static ClientboundEntityPositionSyncPacket sync(int id, double x, double y, double z, float yaw, float pitch, boolean onGround) {
        Vec3 p = new Vec3(x, y, z);
        if (MODERN) {
            try {
                return (ClientboundEntityPositionSyncPacket) SYNC_M.invokeExact(id, p, yaw, pitch, onGround);
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        }
        try {
            return (ClientboundEntityPositionSyncPacket) SYNC.invoke(id, new PositionMoveRotation(p, Vec3.ZERO, yaw, pitch), onGround);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    static MethodHandle modern(String cls, String name, Class<?> ret, Class<?>... args) {
        if (!present("net.minecraft.network.protocol.game.VecDelta")) {
            return null;
        }
        try {
            return MethodHandles.lookup().findStatic(Class.forName("com.parallaxmc.engine.nms.compat." + cls), name, MethodType.methodType(ret, args));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean present(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    static MethodHandle constructor(Class<?> owner, MethodType type) {
        try {
            return MethodHandles.publicLookup().findConstructor(owner, type);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
