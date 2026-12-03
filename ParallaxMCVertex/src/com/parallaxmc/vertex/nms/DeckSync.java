package com.parallaxmc.vertex.nms;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.phys.Vec3;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

public final class DeckSync {
    private static final String HANDLER = "parallaxmc_deck_sync";
    private static final Set<Integer> WALKING = ConcurrentHashMap.newKeySet();
    private static final Set<Object> OURS = ConcurrentHashMap.newKeySet();
    private static final Field MOVE_ID = field(ClientboundMoveEntityPacket.class, "entityId");
    private static final Field MOVE_YROT = field(ClientboundMoveEntityPacket.class, "yRot");
    private static final Field MOVE_XROT = field(ClientboundMoveEntityPacket.class, "xRot");
    private static final Field CODEC = field(ServerEntity.class, "positionCodec");

    private DeckSync() {
    }

    private static Field field(Class<?> owner, String name) {
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (Throwable e) {
            return null;
        }
    }

    public static boolean available() {
        return MOVE_ID != null && MOVE_YROT != null && MOVE_XROT != null && CODEC != null;
    }

    private static ServerPlayer handle(Player p) {
        return ((CraftPlayer) p).getHandle();
    }

    public static void watch(Player viewer) {
        Channel ch = handle(viewer).connection.connection.channel;
        if (ch == null || ch.pipeline().get(HANDLER) != null) {
            return;
        }
        ch.eventLoop().execute(() -> {
            if (ch.pipeline().get(HANDLER) != null || ch.pipeline().get("packet_handler") == null) {
                return;
            }
            ch.pipeline().addBefore("packet_handler", HANDLER, new ChannelOutboundHandlerAdapter() {
                @Override
                public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
                    Object r = WALKING.isEmpty() && OURS.isEmpty() ? msg : rewrite(msg);
                    if (r == null) {
                        promise.setSuccess();
                        return;
                    }
                    super.write(ctx, r, promise);
                }
            });
        });
    }

    public static void start(Player p) {
        WALKING.add(p.getEntityId());
    }

    public static boolean walking(Player p) {
        return WALKING.contains(p.getEntityId());
    }

    public static void launch(Player p, double vx, double vy, double vz) {
        ServerPlayer sp = handle(p);
        Vec3 v = new Vec3(vx, vy, vz);
        sp.setDeltaMovement(v);
        sp.connection.send(new ClientboundSetEntityMotionPacket(sp.getId(), v));
    }

    public static List<Player> viewers(Player p) {
        ChunkMap.TrackedEntity te = handle(p).moonrise$getTrackedEntity();
        List<Player> out = new ArrayList<>();
        if (te != null) {
            for (ServerPlayerConnection c : te.seenBy) {
                out.add(c.getPlayer().getBukkitEntity());
            }
        }
        return out;
    }

    public static Packet<ClientGamePacketListener> position(Player p, double x, double y, double z, boolean onGround) {
        ServerPlayer sp = handle(p);
        ClientboundEntityPositionSyncPacket pk = new ClientboundEntityPositionSyncPacket(sp.getId(), PositionPath.of(new Vec3(x, y, z)), sp.getYRot(), sp.getXRot(), onGround);
        if (OURS.size() > 4096) {
            OURS.clear();
        }
        OURS.add(new Mark(pk));
        return pk;
    }

    public static void stop(Player p) {
        if (!WALKING.remove(p.getEntityId())) {
            return;
        }
        ServerPlayer sp = handle(p);
        ChunkMap.TrackedEntity te = sp.moonrise$getTrackedEntity();
        Vec3 at = sp.position();
        if (te == null) {
            return;
        }
        try {
            if (CODEC != null) {
                ((VecDeltaCodec) CODEC.get(te.serverEntity)).setBase(at);
            }
        } catch (Throwable ignored) {
        }
        for (ServerPlayerConnection c : te.seenBy) {
            c.send(new ClientboundEntityPositionSyncPacket(sp.getId(), PositionPath.of(at), sp.getYRot(), sp.getXRot(), sp.onGround()));
        }
    }

    private record Mark(Object packet) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Mark m && m.packet == packet;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(packet);
        }
    }

    private static Object rewrite(Object msg) {
        if (msg instanceof ClientboundEntityPositionSyncPacket pk) {
            if (OURS.remove(new Mark(pk))) {
                return msg;
            }
            return WALKING.contains(pk.id()) ? null : msg;
        }
        if (msg instanceof ClientboundMoveEntityPacket pk && pk.hasPosition()) {
            try {
                int id = MOVE_ID.getInt(pk);
                if (!WALKING.contains(id)) {
                    return msg;
                }
                if (!pk.hasRotation()) {
                    return null;
                }
                return new ClientboundMoveEntityPacket.Rot(id, MOVE_YROT.getByte(pk), MOVE_XROT.getByte(pk), pk.isOnGround());
            } catch (Throwable e) {
                return msg;
            }
        }
        if (msg instanceof ClientboundBundlePacket b) {
            boolean changed = false;
            List<Packet<? super ClientGamePacketListener>> out = new ArrayList<>();
            for (Packet<? super ClientGamePacketListener> sub : b.subPackets()) {
                Object r = rewrite(sub);
                if (r != sub) {
                    changed = true;
                }
                if (r != null) {
                    @SuppressWarnings("unchecked")
                    Packet<? super ClientGamePacketListener> cast = (Packet<? super ClientGamePacketListener>) r;
                    out.add(cast);
                }
            }
            return changed ? new ClientboundBundlePacket(out) : msg;
        }
        return msg;
    }
}
