package com.ew.ew.net;

import com.ew.ew.EWMod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * 服务端 → 客户端：改一个已有法阵的状态。
 *
 * <p>只发「哪个法阵、变成什么状态」——进度、亮度、旋转全由客户端按本地时钟算，
 * 这样网络包只有两个小整数，前摇长度改了也不用动客户端。
 *
 * @param runeId 目标法阵
 * @param state  {@link RunePayload#STATE_COMPLETE} 或 {@link RunePayload#STATE_FROZEN}
 */
public record RuneUpdatePayload(int runeId, int state) implements CustomPacketPayload {

    public static final Type<RuneUpdatePayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EWMod.MODID, "rune_update"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RuneUpdatePayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, RuneUpdatePayload::runeId,
                    ByteBufCodecs.VAR_INT, RuneUpdatePayload::state,
                    RuneUpdatePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
