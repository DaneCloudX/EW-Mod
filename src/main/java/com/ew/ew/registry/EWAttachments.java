package com.ew.ew.registry;

import java.util.function.Supplier;

import com.ew.ew.EWMod;
import com.mojang.serialization.Codec;

import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * 玩家状态用的 Attachment。
 *
 * <p>约定：
 * <ul>
 *   <li>全部 {@code serialize}，跟随存档；</li>
 *   <li>全部 {@code sync}，客户端可以读（HUD 用）；</li>
 *   <li>理智相关全部 {@code copyOnDeath}，死亡不能清债；</li>
 *   <li>精神力 {@code copyOnDeath}，但重生时会被重置到配置的百分比。</li>
 * </ul>
 */
public final class EWAttachments {

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, EWMod.MODID);

    /** 当前精神力。 */
    public static final Supplier<AttachmentType<Double>> MANA = ATTACHMENTS.register(
            "mana",
            () -> AttachmentType.builder(() -> 0.0D)
                    .serialize(Codec.DOUBLE.fieldOf("value"))
                    .sync(ByteBufCodecs.DOUBLE)
                    .copyOnDeath()
                    .build());

    public static final Supplier<AttachmentType<net.minecraft.nbt.CompoundTag>> RUN_BACKUP = ATTACHMENTS.register("run_backup",
            () -> AttachmentType.builder(() -> new net.minecraft.nbt.CompoundTag()).serialize(net.minecraft.nbt.CompoundTag.CODEC.fieldOf("profile")).copyOnDeath().build());
    public static final Supplier<AttachmentType<String>> TRIAL_HOME = ATTACHMENTS.register("trial_home",
            () -> AttachmentType.builder(() -> "").serialize(Codec.STRING.fieldOf("value")).copyOnDeath().build());
    public static final Supplier<AttachmentType<Integer>> TRIAL_WINS = ATTACHMENTS.register("trial_wins",
            () -> AttachmentType.builder(() -> 0).serialize(Codec.INT.fieldOf("value")).copyOnDeath().build());
    public static final Supplier<AttachmentType<String>> PATH = ATTACHMENTS.register("ancient_path",
            () -> AttachmentType.builder(() -> "").serialize(Codec.STRING.fieldOf("value"))
                    .sync(ByteBufCodecs.STRING_UTF8).copyOnDeath().build());
    private static Supplier<AttachmentType<Integer>> memory(String name) {
        return ATTACHMENTS.register("tale_"+name, () -> AttachmentType.builder(() -> 0)
                .serialize(Codec.intRange(0,1000000).fieldOf("value")).sync(ByteBufCodecs.VAR_INT).copyOnDeath().build());
    }
    public static final Supplier<AttachmentType<Integer>> BREAK = memory("break"),
            GUARD = memory("guard"), REVENGE = memory("revenge"), RESCUE = memory("rescue");
    public static final Supplier<AttachmentType<String>> FATE = ATTACHMENTS.register("fate",
            () -> AttachmentType.builder(() -> "").serialize(Codec.STRING.fieldOf("value"))
                    .sync(ByteBufCodecs.STRING_UTF8).copyOnDeath().build());
    public static final Supplier<AttachmentType<Boolean>> FATE_SPENT = ATTACHMENTS.register("fate_spent",
            () -> AttachmentType.builder(() -> false).sync(ByteBufCodecs.BOOL).build());
    public static final Supplier<AttachmentType<Boolean>> FATE_CURSE = ATTACHMENTS.register("fate_curse",
            () -> AttachmentType.builder(() -> false).sync(ByteBufCodecs.BOOL).build());

    public static final Supplier<AttachmentType<Integer>> MIND_STAGE = ATTACHMENTS.register("mind_stage",
            () -> AttachmentType.builder(() -> 0).sync(ByteBufCodecs.VAR_INT).build());

    public static final Supplier<AttachmentType<Double>> SANITY = ATTACHMENTS.register(
            "sanity",
            () -> AttachmentType.builder(() -> 100.0D)
                    .serialize(Codec.DOUBLE.fieldOf("value"))
                    .sync(ByteBufCodecs.DOUBLE)
                    .copyOnDeath()
                    .build());

    /** 理智是否已永久锁定（跌破 lockBelow 后写入，常规手段不可解除）。 */
    public static final Supplier<AttachmentType<Boolean>> SANITY_LOCKED = ATTACHMENTS.register(
            "sanity_locked",
            () -> AttachmentType.builder(() -> false)
                    .serialize(Codec.BOOL.fieldOf("value"))
                    .sync(ByteBufCodecs.BOOL)
                    .copyOnDeath()
                    .build());

    /** 是否处于怪物态。 */
    public static final Supplier<AttachmentType<Boolean>> MONSTER = ATTACHMENTS.register(
            "monster",
            () -> AttachmentType.builder(() -> false)
                    .serialize(Codec.BOOL.fieldOf("value"))
                    .sync(ByteBufCodecs.BOOL)
                    .copyOnDeath()
                    .build());

    /** 进入怪物态的游戏时刻（统计 / 防抖用）。 */
    public static final Supplier<AttachmentType<Long>> MONSTER_SINCE = ATTACHMENTS.register(
            "monster_since",
            () -> AttachmentType.builder(() -> 0L)
                    .serialize(Codec.LONG.fieldOf("value"))
                    .sync(ByteBufCodecs.VAR_LONG)
                    .copyOnDeath()
                    .build());

    /** 免触发冷却到期时刻（救赎后一段时间内不会再次怪物化）。 */
    public static final Supplier<AttachmentType<Long>> MONSTER_COOLDOWN_UNTIL = ATTACHMENTS.register(
            "monster_cooldown_until",
            () -> AttachmentType.builder(() -> 0L)
                    .serialize(Codec.LONG.fieldOf("value"))
                    .sync(ByteBufCodecs.VAR_LONG)
                    .copyOnDeath()
                    .build());

    /** 是否已经初始化过（首次登录给满蓝 + 初始理智）。 */
    public static final Supplier<AttachmentType<Boolean>> INITIALIZED = ATTACHMENTS.register(
            "initialized",
            () -> AttachmentType.builder(() -> false)
                    .serialize(Codec.BOOL.fieldOf("value"))
                    .sync(ByteBufCodecs.BOOL)
                    .copyOnDeath()
                    .build());

    /** 调试用：强制客户端显示压暗层（不需要真的进入怪物态）。 */
    public static final Supplier<AttachmentType<Boolean>> OVERLAY_PREVIEW = ATTACHMENTS.register(
            "overlay_preview",
            () -> AttachmentType.builder(() -> false)
                    .serialize(Codec.BOOL.fieldOf("value"))
                    .sync(ByteBufCodecs.BOOL)
                    .build());

    /** 转化中：理智已归零、但还没完全变成怪物（输入已冻结，画面开始变暗）。 */
    public static final Supplier<AttachmentType<Boolean>> MONSTER_PENDING = ATTACHMENTS.register(
            "monster_pending",
            () -> AttachmentType.builder(() -> false)
                    .serialize(Codec.BOOL.fieldOf("value"))
                    .sync(ByteBufCodecs.BOOL)
                    .copyOnDeath()
                    .build());

    /** 转化结束的游戏时刻。 */
    public static final Supplier<AttachmentType<Long>> MONSTER_PENDING_UNTIL = ATTACHMENTS.register(
            "monster_pending_until",
            () -> AttachmentType.builder(() -> 0L)
                    .serialize(Codec.LONG.fieldOf("value"))
                    .sync(ByteBufCodecs.VAR_LONG)
                    .build());

    /** 位置锚点：被冻结时每 tick 拽回这里（用三个 double 存，避免再引一个类型）。 */
    public static final Supplier<AttachmentType<Double>> LOCK_ANCHOR_X = ATTACHMENTS.register(
            "lock_anchor_x",
            () -> AttachmentType.builder(() -> 0.0D)
                    .serialize(Codec.DOUBLE.fieldOf("value"))
                    .build());

    public static final Supplier<AttachmentType<Double>> LOCK_ANCHOR_Y = ATTACHMENTS.register(
            "lock_anchor_y",
            () -> AttachmentType.builder(() -> 0.0D)
                    .serialize(Codec.DOUBLE.fieldOf("value"))
                    .build());

    public static final Supplier<AttachmentType<Double>> LOCK_ANCHOR_Z = ATTACHMENTS.register(
            "lock_anchor_z",
            () -> AttachmentType.builder(() -> 0.0D)
                    .serialize(Codec.DOUBLE.fieldOf("value"))
                    .build());

    private EWAttachments() {
    }
}
