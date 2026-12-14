package com.ew.ew.net;

import java.util.List;
import java.util.Map;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * 判定表下发（S2C）。
 *
 * <p>为什么要下发：检测台的评分在**客户端**算，客户端必须知道「这件物品带哪些判定」
 * 才能显示第三行。数据包方案里客户端根本不加载服务端的数据包，所以只能整表推过去。
 *
 * <p>只发显示需要的东西：id、触发器、两段文案、绑定表。
 * 条件和效果是**执行**用的，客户端不需要，也就不发——表越小越不容易被动。
 */
public record JudgeSyncPayload(List<Entry> entries, Map<String, List<String>> bindings, int version)
        implements CustomPacketPayload {

    /** 一条判定的展示信息。 */
    public record Entry(String id, String trigger, String hint, String text) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Entry> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.STRING_UTF8, Entry::id,
                        ByteBufCodecs.STRING_UTF8, Entry::trigger,
                        ByteBufCodecs.STRING_UTF8, Entry::hint,
                        ByteBufCodecs.STRING_UTF8, Entry::text,
                        Entry::new);
    }

    public static final Identifier ID = Identifier.fromNamespaceAndPath("ew", "judge_sync");

    /** 注册用的类型句柄。 */
    public static final Type<JudgeSyncPayload> TYPE = new Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, JudgeSyncPayload> STREAM_CODEC =
            StreamCodec.composite(
                    Entry.STREAM_CODEC.apply(ByteBufCodecs.list()), JudgeSyncPayload::entries,
                    ByteBufCodecs.map(java.util.HashMap::new, ByteBufCodecs.STRING_UTF8,
                            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list())),
                    JudgeSyncPayload::bindings,
                    ByteBufCodecs.VAR_INT, JudgeSyncPayload::version,
                    JudgeSyncPayload::new);

    @Override
    public Type<JudgeSyncPayload> type() {
        return TYPE;
    }
}
