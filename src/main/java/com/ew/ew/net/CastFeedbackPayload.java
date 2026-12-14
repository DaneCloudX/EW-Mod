package com.ew.ew.net;

import com.ew.ew.EWMod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * 服务端 → 客户端：这次施法的结果。
 *
 * <p>客户端要靠它做两件事：把冷却画出来、把被拒绝的原因说清楚（否则玩家只觉得「没反应」）。
 *
 * @param spellId       构式 id（客户端按 id 记冷却）
 * @param result        {@link Result} 的 id
 * @param cooldownTicks 从现在开始的剩余冷却（tick），0 表示没进冷却
 */
public record CastFeedbackPayload(String spellId, int result, int cooldownTicks) implements CustomPacketPayload {

    public static final Type<CastFeedbackPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EWMod.MODID, "cast_feedback"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CastFeedbackPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.stringUtf8(CastSpellPayload.MAX_ID_LENGTH), CastFeedbackPayload::spellId,
                    ByteBufCodecs.VAR_INT, CastFeedbackPayload::result,
                    ByteBufCodecs.VAR_INT, CastFeedbackPayload::cooldownTicks,
                    CastFeedbackPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** 施法结果。数值会走网络，改动等于改协议（记得加 {@code EWNetwork.VERSION}）。 */
    public enum Result {
        OK(0),
        NO_MANA(1),
        BLOCKED(2),
        COOLDOWN(3),
        INTERRUPTED(4),
        INVALID(5),
        /** 蓝量在前摇中途耗尽，法阵崩碎。 */
        INSUFFICIENT(6),
        /** 上一发还在前摇里。value 是剩余 tick。 */
        BUSY(7);

        private final int id;

        Result(int id) {
            this.id = id;
        }

        public int id() {
            return id;
        }

        public static Result byId(int id) {
            for (Result result : values()) {
                if (result.id == id) {
                    return result;
                }
            }
            return INVALID;
        }
    }
}
