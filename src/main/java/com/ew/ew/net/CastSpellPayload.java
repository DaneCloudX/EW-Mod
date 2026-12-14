package com.ew.ew.net;

import com.ew.ew.EWMod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * 客户端 → 服务端：我要施法。
 *
 * <p><b>只发意图，不发结果</b>：包里只有「哪个构式、哪一档、要不要透支」，
 * 没有任何伤害数值。蓝耗、命中、伤害全部由服务端自己算 —— 否则就是作弊入口。
 *
 * <p>用 id 而不是槽位，是因为轮盘的布局归客户端管（玩家可以自己排）。
 * 阶段 1 没有「学会法术」的概念，服务端只校验这个 id 是内置构式之一。
 *
 * @param spellId   构式 id，例如 {@code ew:arc_bolt}
 * @param tier      阶级序号（0 = 白）
 * @param overdraft 蓝不够时是否已经过玩家确认（按住 Shift）要透支
 */
public record CastSpellPayload(String spellId, int tier, boolean overdraft) implements CustomPacketPayload {

    /** 上限只是防御：正常 id 都是 {@code ew:xxx}。 */
    public static final int MAX_ID_LENGTH = 64;

    public static final Type<CastSpellPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EWMod.MODID, "cast_spell"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CastSpellPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.stringUtf8(MAX_ID_LENGTH), CastSpellPayload::spellId,
                    ByteBufCodecs.VAR_INT, CastSpellPayload::tier,
                    ByteBufCodecs.BOOL, CastSpellPayload::overdraft,
                    CastSpellPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
