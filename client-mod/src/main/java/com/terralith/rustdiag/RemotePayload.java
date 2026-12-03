package com.terralith.rustdiag;

import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record RemotePayload(byte[] data) implements CustomPacketPayload {
    public static final Type<RemotePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("rustengine", "remote"));
    public static final StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, RemotePayload> CODEC = StreamCodec.of((buf, v) -> buf.writeBytes(v.data()), buf -> {
        byte[] b = new byte[buf.readableBytes()];
        buf.readBytes(b);
        return new RemotePayload(b);
    });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
