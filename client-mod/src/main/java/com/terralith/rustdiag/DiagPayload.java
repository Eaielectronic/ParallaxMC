package com.terralith.rustdiag;

import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record DiagPayload(byte[] data) implements CustomPacketPayload {
    public static final Type<DiagPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("rustengine", "diag"));
    public static final StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, DiagPayload> CODEC = StreamCodec.of((buf, v) -> buf.writeByteArray(v.data()), buf -> new DiagPayload(buf.readByteArray()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
