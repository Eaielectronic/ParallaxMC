package com.parallaxmc.engine.nms;

import com.parallaxmc.engine.nms.compat.Packets;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

public final class ShadowView {
    private static final String HANDLER = "parallaxmc_ombres";

    public record Cell(BlockState shadow, BlockState[] states, int index) {
        BlockState truth() {
            BlockState[] a = states;
            return index < a.length ? a[index] : null;
        }
    }

    private record Snap(Map<ServerLevel, Long2ObjectOpenHashMap<Cell>> cells, Map<ServerLevel, Long2ObjectOpenHashMap<LongArrayList>> chunks) {
    }

    private static volatile Snap snap = new Snap(Map.of(), Map.of());

    private ShadowView() {
    }

    public static void publish(Map<ServerLevel, Long2ObjectOpenHashMap<Cell>> cells) {
        Map<ServerLevel, Long2ObjectOpenHashMap<Cell>> c = new IdentityHashMap<>();
        Map<ServerLevel, Long2ObjectOpenHashMap<LongArrayList>> k = new IdentityHashMap<>();
        for (Map.Entry<ServerLevel, Long2ObjectOpenHashMap<Cell>> en : cells.entrySet()) {
            Long2ObjectOpenHashMap<Cell> copy = new Long2ObjectOpenHashMap<>(en.getValue());
            Long2ObjectOpenHashMap<LongArrayList> byChunk = new Long2ObjectOpenHashMap<>();
            for (long pos : copy.keySet()) {
                long ck = ChunkPos.pack(BlockPos.getX(pos) >> 4, BlockPos.getZ(pos) >> 4);
                byChunk.computeIfAbsent(ck, x -> new LongArrayList()).add(pos);
            }
            c.put(en.getKey(), copy);
            k.put(en.getKey(), byChunk);
        }
        snap = new Snap(c, k);
    }

    public static void watch(Player viewer) {
        ServerPlayer sp = ((CraftPlayer) viewer).getHandle();
        Channel ch = sp.connection.connection.channel;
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
                    Snap s = snap;
                    if (s.cells.isEmpty() || !(sp.level() instanceof ServerLevel level) || !s.cells.containsKey(level)) {
                        super.write(ctx, msg, promise);
                        return;
                    }
                    super.write(ctx, swap(msg, s.cells.get(level)), promise);
                    for (Object extra : after(msg, s, level)) {
                        ctx.write(extra);
                    }
                }
            });
        });
    }

    public static void unwatch(Player viewer) {
        Channel ch = ((CraftPlayer) viewer).getHandle().connection.connection.channel;
        if (ch != null) {
            ch.eventLoop().execute(() -> {
                if (ch.pipeline().get(HANDLER) != null) {
                    ch.pipeline().remove(HANDLER);
                }
            });
        }
    }

    private static Object swap(Object msg, Long2ObjectOpenHashMap<Cell> cells) {
        if (msg instanceof ClientboundBlockUpdatePacket pk) {
            Cell c = cells.get(pk.getPos().asLong());
            BlockState t = c == null || pk.getBlockState() != c.shadow ? null : c.truth();
            return t != null ? new ClientboundBlockUpdatePacket(pk.getPos(), t) : msg;
        }
        if (msg instanceof ClientboundBundlePacket b) {
            List<Packet<? super ClientGamePacketListener>> out = new ArrayList<>();
            boolean changed = false;
            for (Packet<? super ClientGamePacketListener> sub : b.subPackets()) {
                Object r = swap(sub, cells);
                changed |= r != sub;
                out.add((Packet<? super ClientGamePacketListener>) r);
            }
            return changed ? new ClientboundBundlePacket(out) : msg;
        }
        return msg;
    }

    private static List<Object> after(Object msg, Snap s, ServerLevel level) {
        List<Object> out = new ArrayList<>();
        Long2ObjectOpenHashMap<Cell> cells = s.cells.get(level);
        if (msg instanceof ClientboundSectionBlocksUpdatePacket pk) {
            pk.runUpdates((pos, st) -> {
                Cell c = cells.get(pos.asLong());
                BlockState t = c == null || st != c.shadow ? null : c.truth();
                if (t != null) {
                    out.add(new ClientboundBlockUpdatePacket(pos.immutable(), t));
                }
            });
        } else if (msg instanceof ClientboundLevelChunkWithLightPacket chunk) {
            Long2ObjectOpenHashMap<LongArrayList> byChunk = s.chunks.get(level);
            LongArrayList list = byChunk == null ? null : byChunk.get(ChunkPos.pack(Packets.chunkX(chunk), Packets.chunkZ(chunk)));
            if (list != null) {
                for (int i = 0; i < list.size(); i++) {
                    BlockState t = cells.get(list.getLong(i)).truth();
                    if (t != null) {
                        out.add(new ClientboundBlockUpdatePacket(BlockPos.of(list.getLong(i)), t));
                    }
                }
            }
        }
        return out;
    }
}
