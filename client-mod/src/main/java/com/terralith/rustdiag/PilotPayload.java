package com.terralith.rustdiag;

import java.nio.charset.StandardCharsets;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record PilotPayload(String script) implements CustomPacketPayload {
    public static final Type<PilotPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("rustengine", "pilot"));
    public static final StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, PilotPayload> CODEC = StreamCodec.of((buf, v) -> buf.writeBytes(v.script().getBytes(StandardCharsets.UTF_8)), buf -> {
        byte[] b = new byte[buf.readableBytes()];
        buf.readBytes(b);
        return new PilotPayload(new String(b, StandardCharsets.UTF_8));
    });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
