package com.parallaxmc.vertex.nms;

import com.parallaxmc.engine.nms.Net;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.entity.Player;

public final class Bunk {
    private static final String HANDLER = "rustengine_bunk";
    private static final String GUARD = "rustengine_pose";
    private static final Set<Integer> LYING = ConcurrentHashMap.newKeySet();
    private static final EntityDataAccessor<Pose> POSE = Net.field(Entity.class, "DATA_POSE");
    private static final EntityDataAccessor<Optional<BlockPos>> SLEEPING_POS = Net.field(LivingEntity.class, "SLEEPING_POS_ID");

    private Bunk() {
    }

    public static void lie(Player self, Player viewer, BlockPos at, BlockState bed, BlockPos old, BlockState oldReal, double x, double y, double z) {
        ServerPlayer sp = Net.handle(self);
        ServerPlayer vp = Net.handle(viewer);
        if (old != null && !old.equals(at)) {
            vp.connection.send(new ClientboundBlockUpdatePacket(old, oldReal));
        }
        vp.connection.send(new ClientboundBlockUpdatePacket(at, bed));
        vp.connection.send(new ClientboundSetEntityDataPacket(sp.getId(), List.of(DataValue.create(POSE, Pose.SLEEPING), DataValue.create(SLEEPING_POS, Optional.of(at)))));
        vp.connection.send(self == viewer ? Net.placeAt(x, y, z) : Net.sync(sp.getId(), x, y, z));
    }

    public static void show(Player self, Collection<? extends Player> viewers, boolean lying) {
        ServerPlayer sp = Net.handle(self);
        ClientboundSetEntityDataPacket pk = new ClientboundSetEntityDataPacket(sp.getId(), List.of(DataValue.create(POSE, lying ? Pose.SLEEPING : sp.getPose())));
        for (Player v : viewers) {
            if (v != self) {
                Net.handle(v).connection.send(pk);
            }
        }
    }

    public static void rise(Player self, Player viewer, BlockPos at, BlockState real) {
        ServerPlayer sp = Net.handle(self);
        ServerPlayer vp = Net.handle(viewer);
        if (at != null) {
            vp.connection.send(new ClientboundBlockUpdatePacket(at, real));
        }
        vp.connection.send(new ClientboundSetEntityDataPacket(sp.getId(), List.of(DataValue.create(SLEEPING_POS, Optional.empty()), DataValue.create(POSE, sp.getPose()))));
    }

    public static void place(Player p, double x, double y, double z) {
        ServerPlayer sp = Net.handle(p);
        sp.setPos(x, y, z);
        sp.setDeltaMovement(Vec3.ZERO);
        sp.fallDistance = 0;
    }

    public static void glide(Player self, double x, double y, double z) {
        Net.handle(self).connection.send(Net.placeAt(x, y, z));
    }

    private static Channel channel(Player p) {
        return Net.handle(p).connection.connection.channel;
    }

    public static void listen(Player p, Consumer<Player> onLeave) {
        Channel ch = channel(p);
        ch.eventLoop().execute(() -> {
            if (ch.pipeline().get(HANDLER) != null || ch.pipeline().get("packet_handler") == null) {
                return;
            }
            ch.pipeline().addBefore("packet_handler", HANDLER, new ChannelDuplexHandler() {
                @Override
                public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
                    if (msg instanceof ServerboundPlayerCommandPacket pk && pk.getAction() == ServerboundPlayerCommandPacket.Action.STOP_SLEEPING) {
                        onLeave.accept(p);
                    }
                    super.channelRead(ctx, msg);
                }
            });
        });
    }

    public static void lying(Player p, boolean on) {
        if (on) {
            LYING.add(p.getEntityId());
        } else {
            LYING.remove(p.getEntityId());
        }
    }

    public static boolean anyLying() {
        return !LYING.isEmpty();
    }

    private static Object rewrite(Object msg) {
        if (LYING.isEmpty()) {
            return msg;
        }
        if (msg instanceof ClientboundSetEntityDataPacket pk && LYING.contains(pk.id())) {
            boolean hit = false;
            List<DataValue<?>> out = new ArrayList<>(pk.packedItems().size());
            for (DataValue<?> v : pk.packedItems()) {
                if (v.id() == POSE.id()) {
                    out.add(DataValue.create(POSE, Pose.SLEEPING));
                    hit = true;
                } else {
                    out.add(v);
                }
            }
            return hit ? new ClientboundSetEntityDataPacket(pk.id(), out) : msg;
        }
        if (msg instanceof ClientboundBundlePacket b) {
            boolean changed = false;
            List<Packet<? super ClientGamePacketListener>> out = new ArrayList<>();
            for (Packet<? super ClientGamePacketListener> sub : b.subPackets()) {
                Object r = rewrite(sub);
                changed |= r != sub;
                @SuppressWarnings("unchecked")
                Packet<? super ClientGamePacketListener> cast = (Packet<? super ClientGamePacketListener>) r;
                out.add(cast);
            }
            return changed ? new ClientboundBundlePacket(out) : msg;
        }
        return msg;
    }

    public static void guard(Player p) {
        Channel ch = channel(p);
        ch.eventLoop().execute(() -> {
            if (ch.pipeline().get(GUARD) != null || ch.pipeline().get("packet_handler") == null) {
                return;
            }
            ch.pipeline().addBefore("packet_handler", GUARD, new ChannelOutboundHandlerAdapter() {
                @Override
                public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
                    super.write(ctx, rewrite(msg), promise);
                }
            });
        });
    }

    public static void unlisten(Player p) {
        Channel ch = channel(p);
        ch.eventLoop().execute(() -> {
            if (ch.pipeline().get(HANDLER) != null) {
                ch.pipeline().remove(HANDLER);
            }
        });
    }
}
