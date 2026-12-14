package com.ew.ew.net;

import com.ew.ew.spell.SpellRegistry;
import com.google.gson.Gson;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** The validated server list, including overrides. No client config files are rewritten. */
public record SpellSyncPayload(List<String> definitions) implements CustomPacketPayload {
    private static final Gson JSON = new Gson();
    public static final Type<SpellSyncPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("ew", "spell_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SpellSyncPayload> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()),
                    SpellSyncPayload::definitions, SpellSyncPayload::new);

    public static SpellSyncPayload current(net.minecraft.server.level.ServerPlayer player) {
        var entries = new java.util.ArrayList<String>();
        SpellRegistry.all().forEach(d -> entries.add(JSON.toJson(d)));
        com.ew.ew.spell.Grimoire.known(player).forEach((d,name) -> {
            var obj = JSON.toJsonTree(d).getAsJsonObject();
            obj.addProperty("displayName",name);
            obj.addProperty("xp",com.ew.ew.spell.Grimoire.xp(player,d.id()));
            entries.add(obj.toString());
        });
        return new SpellSyncPayload(entries);
    }

    @Override public Type<SpellSyncPayload> type() { return TYPE; }
}
