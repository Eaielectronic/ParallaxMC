package com.parallaxmc.engine.nms;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;

public final class Echo {
    public static final int UNKNOWN = 255;
    private static final String HANDLER = "parallaxmc_echo";
    private static final int TAG = 0x52450000;
    private static final int SEQUENCE = 0xFFFF;
    private static final int KEPT = 12;
    private static final int OLDEST = 24;

    private record Beat(short answered, int count, double x, double y, double z, double climb) {
        boolean at(ServerPlayer sp) {
            return x == sp.getX() && y == sp.getY() && z == sp.getZ();
        }
    }

    public record Delay(int ticks, int beats, float climb) {
    }

    private volatile Beat[] beats = {};
    private Channel channel;
    private boolean live;
    private short sent;
    private short from;
    private short placed;
    private boolean placing;
    private int told;

    public void next(ServerPlayer sp, Frame out) {
        listen(sp);
        sent++;
        if (!live) {
            live = true;
            from = sent;
        }
        out.add(new ClientboundPingPacket(TAG | sent & SEQUENCE));
    }

    public void rest() {
        live = false;
        placing = false;
    }

    public void placed() {
        placing = live;
        placed = (short) (sent + 1);
    }

    public Delay read(ServerPlayer sp) {
        Beat b = live ? latest(sp) : null;
        if (b == null) {
            return null;
        }
        int passed = Math.max(0, Math.min(UNKNOWN - 1, b.count - told));
        told = b.count;
        int late = (short) (sent - b.answered) + 1;
        return late > OLDEST ? null : new Delay(late, passed, (float) b.climb);
    }

    public boolean waiting(ServerPlayer sp) {
        if (!placing) {
            return false;
        }
        Beat b = latest(sp);
        placing = b == null || (short) (b.answered - placed) < 0 || !b.at(sp) && (short) (sent - placed) < OLDEST;
        return placing;
    }

    private Beat latest(ServerPlayer sp) {
        Beat[] all = beats;
        Beat last = null;
        for (int i = all.length - 1; i >= 0 && (short) (all[i].answered - from) >= 0; i--) {
            if (all[i].at(sp)) {
                return all[i];
            }
            if (last == null) {
                last = all[i];
            }
        }
        return last;
    }

    private void listen(ServerPlayer sp) {
        Channel ch = sp.connection.connection.channel;
        if (ch == null || ch == channel) {
            return;
        }
        channel = ch;
        ch.eventLoop().execute(() -> {
            if (ch.pipeline().get(HANDLER) != null) {
                ch.pipeline().remove(HANDLER);
            }
            if (ch.pipeline().get("packet_handler") != null) {
                ch.pipeline().addBefore("packet_handler", HANDLER, new Ear());
            }
        });
    }

    public void close() {
        Channel ch = channel;
        channel = null;
        rest();
        if (ch != null) {
            ch.eventLoop().execute(() -> {
                if (ch.pipeline().get(HANDLER) != null) {
                    ch.pipeline().remove(HANDLER);
                }
            });
        }
    }

    private final class Ear extends ChannelInboundHandlerAdapter {
        private boolean heard;
        private short answered;
        private int count;
        private double x = Double.NaN;
        private double y = Double.NaN;
        private double z = Double.NaN;
        private double from = Double.NaN;

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (msg instanceof ServerboundPongPacket pong && (pong.getId() & ~SEQUENCE) == TAG) {
                heard = true;
                answered = (short) pong.getId();
            } else if (msg instanceof ServerboundMovePlayerPacket move && move.hasPosition()) {
                x = move.getX(x);
                y = move.getY(y);
                z = move.getZ(z);
            } else if (msg instanceof ServerboundClientTickEndPacket && heard) {
                note(new Beat(answered, ++count, x, y, z, y - from));
                from = y;
            }
            super.channelRead(ctx, msg);
        }

        private void note(Beat b) {
            Beat[] old = beats;
            int keep = Math.min(old.length, KEPT - 1);
            Beat[] now = new Beat[keep + 1];
            System.arraycopy(old, old.length - keep, now, 0, keep);
            now[keep] = b;
            beats = now;
        }
    }
}
