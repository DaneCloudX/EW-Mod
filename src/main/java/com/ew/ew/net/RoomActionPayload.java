package com.ew.ew.net;

import com.ew.ew.EWMod;
import com.ew.ew.trial.room.RoomDevices;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S26.3 客户端 → 服务端：对某台装置发一个明确动作（{@link RoomDevices.Action} 序号）。
 *
 * <p>只有意图：设备 id + 动作序号。合法性、距离、状态转移与真实数值结算全部在服务端
 * {@link com.ew.ew.trial.room.RoomRuntime} 里重新校验，客户端结果永远不作数。
 */
public record RoomActionPayload(int deviceId, int actionOrdinal) implements CustomPacketPayload {

    public static final Type<RoomActionPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EWMod.MODID, "room_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RoomActionPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, RoomActionPayload::deviceId,
                    ByteBufCodecs.VAR_INT, RoomActionPayload::actionOrdinal,
                    RoomActionPayload::new);

    /** 序号对应的动作；越界返回 null（运行时直接丢弃）。 */
    public RoomDevices.Action action() {
        return RoomDevices.Action.byOrdinal(actionOrdinal);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
