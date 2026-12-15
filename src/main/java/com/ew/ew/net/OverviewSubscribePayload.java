package com.ew.ew.net;

import com.ew.ew.EWMod;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * 客户端 -> 服务端的总览订阅动作。
 *
 * <p>订阅永远绑定在当前连接对应的玩家上，包内没有目标 UUID/target 参数；因此客户端无法
 * 通过这个包查询其他玩家的私人构筑。OPEN 会新建或用宽限期内旧会话，RENEW 续租，
 * CLOSE 进入 40 tick 宽限。
 */
public record OverviewSubscribePayload(Action action) implements CustomPacketPayload {

    public enum Action {
        OPEN, RENEW, CLOSE
    }

    public static final Identifier ID = Identifier.fromNamespaceAndPath(EWMod.MODID,
            "overview_subscribe");
    public static final Type<OverviewSubscribePayload> TYPE = new Type<>(ID);

    public OverviewSubscribePayload {
        if (action == null) {
            throw new IllegalArgumentException("action");
        }
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, OverviewSubscribePayload> STREAM_CODEC =
            StreamCodec.of(OverviewSubscribePayload::encode, OverviewSubscribePayload::decode);

    @Override
    public Type<OverviewSubscribePayload> type() {
        return TYPE;
    }

    public static void encode(RegistryFriendlyByteBuf buf, OverviewSubscribePayload payload) {
        if (buf == null || payload == null || payload.action() == null) {
            throw new IllegalArgumentException("null subscribe payload");
        }
        buf.writeVarInt(payload.action().ordinal());
    }

    public static OverviewSubscribePayload decode(RegistryFriendlyByteBuf buf) {
        if (buf == null) {
            throw new DecoderException("null subscribe buffer");
        }
        int id = buf.readVarInt();
        Action[] actions = Action.values();
        if (id < 0 || id >= actions.length) {
            throw new DecoderException("Unknown OverviewSubscribePayload action: " + id);
        }
        return new OverviewSubscribePayload(actions[id]);
    }
}
