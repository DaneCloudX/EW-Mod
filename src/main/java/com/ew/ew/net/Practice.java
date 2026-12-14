package com.ew.ew.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record Practice(String id,int xp) implements CustomPacketPayload {
    public static final Type<Practice> TYPE = new Type<>(Identifier.fromNamespaceAndPath("ew","practice"));
    public static final StreamCodec<RegistryFriendlyByteBuf,Practice> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(64), Practice::id, ByteBufCodecs.VAR_INT, Practice::xp, Practice::new);
    public Type<Practice> type() { return TYPE; }
}
