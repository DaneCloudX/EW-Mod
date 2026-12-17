package com.ew.ew.net;

import com.ew.ew.EWMod;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomPlan;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * S26.3 服务端 → 客户端：当前房间类型 + 全部装置只读快照。
 *
 * <p>只读：{@link RoomDevices.DeviceView} 里没有任何内部真伪（{@code mimic}）字段——
 * 拟态只通过公开的 {@code FLAG_ANOMALY_CUE} 视觉破绽位露出。空列表 + {@code LEGACY}
 * 表示「本房间没有装置 / 已清空」。
 */
public record RoomDevicesPayload(RoomPlan.RoomKind roomKind, List<RoomDevices.DeviceView> devices)
        implements CustomPacketPayload {

    /** 防御性上限：实际房间最多 4 台装置。 */
    public static final int MAX_DEVICES = 32;

    public static final Type<RoomDevicesPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EWMod.MODID, "room_devices"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RoomDevicesPayload> STREAM_CODEC =
            StreamCodec.of(RoomDevicesPayload::encode, RoomDevicesPayload::decode);

    public RoomDevicesPayload {
        roomKind = roomKind == null ? RoomPlan.RoomKind.LEGACY : roomKind;
        devices = devices == null ? List.of() : List.copyOf(devices);
    }

    /** 清空客户端缓存的快照（房间结束 / 调试清理 / 离开）。 */
    public static RoomDevicesPayload cleared() {
        return new RoomDevicesPayload(RoomPlan.RoomKind.LEGACY, List.of());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    // ------------------------------------------------------------ codec

    private static void encode(RegistryFriendlyByteBuf buf, RoomDevicesPayload payload) {
        buf.writeVarInt(payload.roomKind().ordinal());
        buf.writeVarInt(payload.devices().size());
        for (RoomDevices.DeviceView d : payload.devices()) {
            buf.writeVarInt(d.id());
            buf.writeVarInt(d.type().ordinal());
            buf.writeVarInt(d.x());
            buf.writeVarInt(d.y());
            buf.writeVarInt(d.z());
            buf.writeVarInt(d.facingOrdinal());
            buf.writeVarInt(d.state().ordinal());
            buf.writeLong(d.stateStartTick());
            buf.writeVarInt(d.interactionTicks());
            buf.writeVarInt(d.durationTicks());
            buf.writeVarInt(d.targetEntityId());
            buf.writeVarInt(d.visualFlags());
            buf.writeFloat(d.energyRatio());
        }
    }

    private static RoomDevicesPayload decode(RegistryFriendlyByteBuf buf) {
        RoomPlan.RoomKind kind = byOrdinal(RoomPlan.RoomKind.values(), buf.readVarInt(), RoomPlan.RoomKind.LEGACY);
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_DEVICES) {
            throw new IllegalArgumentException("RoomDevicesPayload device count out of range: " + count);
        }
        List<RoomDevices.DeviceView> devices = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int id = buf.readVarInt();
            RoomDevices.DeviceType type = byOrdinal(RoomDevices.DeviceType.values(), buf.readVarInt(),
                    RoomDevices.DeviceType.R1_OBSERVATION);
            int x = buf.readVarInt();
            int y = buf.readVarInt();
            int z = buf.readVarInt();
            int facing = buf.readVarInt();
            RoomDevices.DeviceState state = byOrdinal(RoomDevices.DeviceState.values(), buf.readVarInt(),
                    RoomDevices.DeviceState.ACTIVE);
            long stateStartTick = buf.readLong();
            int interactionTicks = buf.readVarInt();
            int durationTicks = buf.readVarInt();
            int targetEntityId = buf.readVarInt();
            int visualFlags = buf.readVarInt();
            float energyRatio = buf.readFloat();
            devices.add(new RoomDevices.DeviceView(id, type, x, y, z, facing, state, stateStartTick,
                    interactionTicks, durationTicks, targetEntityId, visualFlags, energyRatio));
        }
        return new RoomDevicesPayload(kind, devices);
    }

    private static <E extends Enum<E>> E byOrdinal(E[] values, int ordinal, E fallback) {
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : fallback;
    }
}
