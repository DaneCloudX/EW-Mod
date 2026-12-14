package com.ew.ew.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record RoleMenu(String id,int index) implements CustomPacketPayload {
    public static final Type<RoleMenu> TYPE = new Type<>(Identifier.fromNamespaceAndPath("ew","role_menu"));
    public static final StreamCodec<RegistryFriendlyByteBuf,RoleMenu> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(64), RoleMenu::id, ByteBufCodecs.VAR_INT, RoleMenu::index, RoleMenu::new);
    public Type<RoleMenu> type() { return TYPE; }
}
