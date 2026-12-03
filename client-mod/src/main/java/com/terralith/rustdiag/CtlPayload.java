package com.terralith.rustdiag;

import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record CtlPayload(boolean on) implements CustomPacketPayload {
    public static final Type<CtlPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("rustengine", "diag_ctl"));
    public static final StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, CtlPayload> CODEC = StreamCodec.of((buf, v) -> buf.writeBoolean(v.on()), buf -> new CtlPayload(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
