package com.parallaxmc.engine.nms.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

@SuppressWarnings("unchecked")
public final class Packets {
    private static final boolean MODERN = Moves.present("net.minecraft.world.level.block.entity.SignTextSlot");
    private static final MethodHandles.Lookup L = MethodHandles.publicLookup();
    private static final MethodHandle EXPLODE = MODERN ? null : ctor(ClientboundExplodePacket.class, Vec3.class, float.class, int.class, Optional.class, ParticleOptions.class, Holder.class, WeightedList.class);
    private static final MethodHandle SIGN = MODERN ? null : ctor(ClientboundOpenSignEditorPacket.class, BlockPos.class, boolean.class);
    private static final MethodHandle SIGN_POS = MODERN ? null : getter(ClientboundOpenSignEditorPacket.class, "getPos", BlockPos.class);
    private static final MethodHandle SIGN_FRONT = MODERN ? null : getter(ClientboundOpenSignEditorPacket.class, "isFrontText", boolean.class);
    private static final MethodHandle CHUNK_X = MODERN ? null : getter(ClientboundLevelChunkWithLightPacket.class, "getX", int.class);
    private static final MethodHandle CHUNK_Z = MODERN ? null : getter(ClientboundLevelChunkWithLightPacket.class, "getZ", int.class);
    private static final Class<?> P = ClientboundLevelParticlesPacket.class;
    private static final MethodHandle PX = MODERN ? null : getter(P, "getX", double.class);
    private static final MethodHandle PY = MODERN ? null : getter(P, "getY", double.class);
    private static final MethodHandle PZ = MODERN ? null : getter(P, "getZ", double.class);
    private static final MethodHandle PDX = MODERN ? null : getter(P, "getXDist", float.class);
    private static final MethodHandle PDY = MODERN ? null : getter(P, "getYDist", float.class);
    private static final MethodHandle PDZ = MODERN ? null : getter(P, "getZDist", float.class);
    private static final MethodHandle PSPEED = MODERN ? null : getter(P, "getMaxSpeed", float.class);
    private static final MethodHandle PCOUNT = MODERN ? null : getter(P, "getCount", int.class);
    private static final MethodHandle PKIND = MODERN ? null : getter(P, "getParticle", ParticleOptions.class);
    private static final MethodHandle PFAR = MODERN ? null : getter(P, "isOverrideLimiter", boolean.class);
    private static final MethodHandle PNEW = MODERN ? null : ctor(P, ParticleOptions.class, boolean.class, boolean.class, double.class, double.class, double.class, float.class, float.class, float.class, float.class, int.class);

    private static final MethodHandle EXPLODE_M = MODERN ? Moves.modern("PacketsModern", "explode", Packet.class, Vec3.class, Vec3.class, ParticleOptions.class, Holder.class) : null;
    private static final MethodHandle SIGN_M = MODERN ? Moves.modern("PacketsModern", "openSign", Packet.class, BlockPos.class, Object.class) : null;
    private static final MethodHandle SIGN_POS_M = MODERN ? Moves.modern("PacketsModern", "signPos", BlockPos.class, ClientboundOpenSignEditorPacket.class) : null;
    private static final MethodHandle SIGN_SLOT_M = MODERN ? Moves.modern("PacketsModern", "signSlot", Object.class, ClientboundOpenSignEditorPacket.class) : null;
    private static final MethodHandle CHUNK_X_M = MODERN ? Moves.modern("PacketsModern", "chunkX", int.class, ClientboundLevelChunkWithLightPacket.class) : null;
    private static final MethodHandle CHUNK_Z_M = MODERN ? Moves.modern("PacketsModern", "chunkZ", int.class, ClientboundLevelChunkWithLightPacket.class) : null;
    private static final MethodHandle AT_M = MODERN ? Moves.modern("PacketsModern", "at", double[].class, ClientboundLevelParticlesPacket.class) : null;
    private static final MethodHandle FAR_M = MODERN ? Moves.modern("PacketsModern", "far", boolean.class, ClientboundLevelParticlesPacket.class) : null;
    private static final MethodHandle MOVED_M = MODERN ? Moves.modern("PacketsModern", "moved", Packet.class, ClientboundLevelParticlesPacket.class, double[].class, Quaternionf.class) : null;

    private Packets() {
    }

    public static Packet<ClientGamePacketListener> explode(Vec3 at, Vec3 push, ParticleOptions particle, Holder<SoundEvent> sound) {
        if (MODERN) {
            return (Packet<ClientGamePacketListener>) call(EXPLODE_M, at, push, particle, sound);
        }
        return (Packet<ClientGamePacketListener>) call(EXPLODE, at, 0.1f, 0, Optional.of(push), particle, sound, WeightedList.of());
    }

    public static Packet<ClientGamePacketListener> openSign(BlockPos pos, Object slot) {
        if (MODERN) {
            return (Packet<ClientGamePacketListener>) call(SIGN_M, pos, slot);
        }
        return (Packet<ClientGamePacketListener>) call(SIGN, pos, !Boolean.FALSE.equals(slot));
    }

    public static BlockPos signPos(ClientboundOpenSignEditorPacket p) {
        return (BlockPos) call(MODERN ? SIGN_POS_M : SIGN_POS, p);
    }

    public static Object signSlot(ClientboundOpenSignEditorPacket p) {
        return call(MODERN ? SIGN_SLOT_M : SIGN_FRONT, p);
    }

    public static int chunkX(ClientboundLevelChunkWithLightPacket p) {
        return (int) call(MODERN ? CHUNK_X_M : CHUNK_X, p);
    }

    public static int chunkZ(ClientboundLevelChunkWithLightPacket p) {
        return (int) call(MODERN ? CHUNK_Z_M : CHUNK_Z, p);
    }

    public static double[] at(ClientboundLevelParticlesPacket p) {
        return MODERN ? (double[]) call(AT_M, p) : new double[] {(double) call(PX, p), (double) call(PY, p), (double) call(PZ, p)};
    }

    public static boolean far(ClientboundLevelParticlesPacket p) {
        return (boolean) call(MODERN ? FAR_M : PFAR, p);
    }

    public static Packet<ClientGamePacketListener> moved(ClientboundLevelParticlesPacket p, double[] c, Quaternionf q) {
        if (MODERN) {
            return (Packet<ClientGamePacketListener>) call(MOVED_M, p, c, q);
        }
        float dx = (float) call(PDX, p), dy = (float) call(PDY, p), dz = (float) call(PDZ, p);
        int count = (int) call(PCOUNT, p);
        if (count == 0) {
            Vector3f d = q.transform(new Vector3f(dx, dy, dz));
            dx = d.x;
            dy = d.y;
            dz = d.z;
        }
        boolean farShow = (boolean) call(PFAR, p);
        return (Packet<ClientGamePacketListener>) call(PNEW, call(PKIND, p), farShow, p.alwaysShow(), c[0], c[1], c[2], dx, dy, dz, (float) call(PSPEED, p), count);
    }

    private static Object call(MethodHandle h, Object... args) {
        try {
            return h.invokeWithArguments(args);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static MethodHandle ctor(Class<?> owner, Class<?>... args) {
        try {
            return L.findConstructor(owner, MethodType.methodType(void.class, args));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static MethodHandle getter(Class<?> owner, String name, Class<?> ret) {
        try {
            return L.findVirtual(owner, name, MethodType.methodType(ret));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
