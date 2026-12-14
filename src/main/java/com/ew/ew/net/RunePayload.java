package com.ew.ew.net;

import com.ew.ew.EWMod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/**
 * 服务端 → 客户端：开始画一个法阵。
 *
 * <p>位置和法向都用 {@link Vec3} 打包成「一个组件」——{@code StreamCodec.composite}
 * 在 26.x 只有 12 个重载，把 x/y/z 拆成三个 double 会直接超限编译不过。
 *
 * @param runeId  本次法阵的唯一编号（后续 {@link RuneUpdatePayload} 靠它找到同一个法阵）
 * @param pos     中心点
 * @param normal  法阵平面的法线；(0,1,0) = 平铺在地面，投掷物出手点传弹道方向
 * @param style   形态与修正位图
 * @param radius  半径（格）
 * @param lifeMs  从生成到消失的总时长
 * @param drawMs  用线画完需要的时间
 * @param kind    0 = 地面法阵，1 = 出手点
 * @param tier    档位序号（0 白 … 6 黑），决定法阵复杂度
 * @param element 元素 ordinal，决定中心徽记
 * @param state   初始状态（DRAWING / COMPLETE），常量见本类末尾
 */
public record RunePayload(int runeId, Vec3 pos, Vec3 normal, int style, float radius,
                          int lifeMs, int drawMs, int kind, int tier, int element,
                          int state) implements CustomPacketPayload {

    public static final Type<RunePayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EWMod.MODID, "rune"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RunePayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, RunePayload::runeId,
                    Vec3.STREAM_CODEC, RunePayload::pos,
                    Vec3.STREAM_CODEC, RunePayload::normal,
                    ByteBufCodecs.VAR_INT, RunePayload::style,
                    ByteBufCodecs.FLOAT, RunePayload::radius,
                    ByteBufCodecs.VAR_INT, RunePayload::lifeMs,
                    ByteBufCodecs.VAR_INT, RunePayload::drawMs,
                    ByteBufCodecs.VAR_INT, RunePayload::kind,
                    ByteBufCodecs.VAR_INT, RunePayload::tier,
                    ByteBufCodecs.VAR_INT, RunePayload::element,
                    ByteBufCodecs.VAR_INT, RunePayload::state,
                    RunePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static final int KIND_GROUND = 0;
    public static final int KIND_IMPACT = 1;

    /** 状态常量：客户端与服务端共用同一套数字，避免各写一份漂移。 */
    public static final int STATE_DRAWING = 0;
    public static final int STATE_COMPLETE = 1;
    public static final int STATE_FROZEN = 2;
    /** 蓝量耗尽、法阵崩掉。和「被打断」不同：这是失败，不可返还。 */
    public static final int STATE_SHATTERED = 3;
}
