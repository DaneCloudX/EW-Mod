package com.ew.ew.player;

import com.ew.ew.spell.CastRules;
import com.ew.ew.spell.SpellCost;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import com.ew.ew.EWMod;
import com.ew.ew.config.EWConfig;
import com.ew.ew.config.EWTextConfig;
import com.ew.ew.registry.EWAttachments;
import com.ew.ew.registry.EWAttributes;
import com.ew.ew.system.MonsterSystem;
import com.ew.ew.system.WhisperSystem;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.attachment.AttachmentType;

/**
 * 玩家状态（精神力 / 理智 / 锁定 / 怪物化）的唯一读写入口。
 *
 * <p>所有逻辑都在服务端执行，客户端只读同步过来的值。
 */
public final class PlayerStats {

    /** 这一世是否刚从怪物态复活（决定重生时蓝按哪个百分比给）。 */
    private static final Set<UUID> RECOVERED_ON_DEATH = new HashSet<>();

    // ================================================================ 精神力

    /** 精神力上限 = 基准 × 天命 + 属性修饰，再结算队伍诅咒。 */
    public static double maxMana(ServerPlayer player) {
        return com.ew.ew.player.Destiny.max(player,EWConfig.MANA_BASE_MAX.get());
    }

    public static double mana(ServerPlayer player) {
        return player.getData(EWAttachments.MANA);
    }

    /** 设置精神力（自动 clamp + 立即同步）。 */
    public static void setMana(ServerPlayer player, double value) {
        setManaRaw(player, value);
    }

    public static void setManaRaw(ServerPlayer player, double value) {
        double clamped = clamp(value, 0.0D, maxMana(player));
        writeDouble(player, EWAttachments.MANA, clamped, true);
    }

    public static void addMana(ServerPlayer player, double delta) {
        setMana(player, mana(player) + delta);
    }

    /**
     * 扣除精神力；不足的部分按配置折算成理智损失。
     *
     * @return 实际损失的理智点数（0 表示蓝够用）
     */
    public static double consumeManaOrSanity(ServerPlayer player, double cost) {
        if (cost <= 0.0D) {
            return 0.0D;
        }
        double current = mana(player);
        if (current >= cost) {
            setMana(player, current - cost);
            return 0.0D;
        }

        double loss = SpellCost.overdraft(cost - current, maxMana(player));
        if (!SpellCost.payable(sanity(player), loss)) return Double.NaN;

        setMana(player, 0.0D);
        addSanity(player, -loss);
        return loss;
    }

    // ================================================================ 理智

    public static double sanity(ServerPlayer player) {
        return player.getData(EWAttachments.SANITY);
    }

    public static void setSanity(ServerPlayer player, double value) {
        setSanityRaw(player, value);
    }

    public static void setSanityRaw(ServerPlayer player, double value) {
        double clamped = clamp(value, 0.0D, EWConfig.SANITY_MAX.get());
        writeDouble(player, EWAttachments.SANITY, clamped, true);
        checkLock(player);
    }

    public static void addSanity(ServerPlayer player, double delta) {
        setSanity(player, sanity(player) + delta);
    }

    public static boolean isLocked(ServerPlayer player) {
        return player.getData(EWAttachments.SANITY_LOCKED);
    }

    public static void setLocked(ServerPlayer player, boolean locked) {
        player.setData(EWAttachments.SANITY_LOCKED, locked);
        player.syncData(EWAttachments.SANITY_LOCKED);
        if (locked && EWConfig.DEBUG_LOG.get()) {
            EWMod.LOGGER.info("[EW] {} 理智锁定（sanity={}）", player.getScoreboardName(),
                    String.format("%.2f", sanity(player)));
        }
    }

    private static void checkLock(ServerPlayer player) {
        if (!EWConfig.SANITY_LOCK_ENABLED.get() || isLocked(player)) {
            return;
        }
        if (com.ew.ew.spell.CastRules.belowLock(sanity(player), EWConfig.SANITY_LOCK_BELOW.get())) {
            setLocked(player, true);
            Component locked = EWTextConfig.text(EWTextConfig.SANITY_LOCKED);
            if (locked != null) {
                player.sendSystemMessage(locked);
            }
        }
    }

    // ================================================================ 每 tick

    public static void tick(ServerPlayer player) {
        if (!player.isAlive()) {
            return;
        }

        boolean calm=com.ew.ew.item.ZeroDagger.hasAwakened(player);
        int stage=Mind.stage(sanity(player),isLocked(player),EWConfig.SANITY_LOCK_BELOW.get(),
                EWConfig.SANITY_DECAY_BELOW.get(),calm);
        // 救赎后回到临界值，错乱暂留轻度；继续透支仍会进入重度。
        if(stage==2 && isLocked(player) && MonsterSystem.isOnCooldown(player)
                && sanity(player)==EWConfig.MONSTER_RECOVERY_SANITY.get().doubleValue()) stage=1;
        if (stage!=player.getData(EWAttachments.MIND_STAGE)) {
            player.setData(EWAttachments.MIND_STAGE,stage);
            player.syncData(EWAttachments.MIND_STAGE);
            if(stage==3) player.sendSystemMessage(Component.literal("你听见自己的名字，从很远的地方，被念了一遍。"));
        }
        // 低语：怪物态或极低理智时，自己听得见（只发给当事人）
        WhisperSystem.tick(player);

        if (MonsterSystem.isLocked(player)) {
            MonsterSystem.tick(player);
            maybeActionbar(player);
            return;
        }

        tickMana(player);
        if (!player.isSpectator()) {
            if (stage==2 && player.tickCount%2400==0)
                player.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOWNESS,100,0,false,false,true));
            if (stage==3 && player.tickCount%400==0 && player.getRandom().nextFloat()<0.3F)
                player.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.BLINDNESS,60,0,false,false,true));
        }
        tickSanity(player,calm);
        maybeActionbar(player);
    }

    private static void tickMana(ServerPlayer player) {
        double max = maxMana(player);
        double current = mana(player);

        if (current > max) {
            writeDouble(player, EWAttachments.MANA, max, true);
            current = max;
        }
        if (current >= max) {
            return;
        }

        double perHour = EWConfig.MANA_REGEN_PERCENT_PER_HOUR.get();
        if (perHour <= 0.0D) {
            return;
        }
        if (EWConfig.MANA_REGEN_REQUIRES_IDLE.get() && !isIdle(player)) {
            return;
        }

        // 每 tick 回复 = 上限 × (每游戏小时百分比 / 100) / 1000 tick
        double perTick = max * perHour / 100.0D / 1000.0D;
        writeDouble(player, EWAttachments.MANA, Math.min(max, current + perTick), false);
    }

    private static void tickSanity(ServerPlayer player,boolean calm) {
        double current = sanity(player);
        double max = EWConfig.SANITY_MAX.get();

        // 低理智衰减
        if (current < EWConfig.SANITY_DECAY_BELOW.get() && current > 0.0D) {
            double perTick = Mind.decay(EWConfig.SANITY_DECAY_PER_SECOND.get(),player.level().isDarkOutside(),calm);
            current = Math.max(0.0D, current - perTick);
            writeDouble(player, EWAttachments.SANITY, current, player.tickCount%20==0);
            checkLock(player);
        }

        // 自然回复：只有未锁定、且高于阈值时
        if (!isLocked(player)
                && current > EWConfig.SANITY_REGEN_ABOVE.get()
                && current < max) {
            double perTick = EWConfig.SANITY_REGEN_PER_HOUR.get() / 1000.0D;
            current = Math.min(max, current + perTick);
            writeDouble(player, EWAttachments.SANITY, current, player.tickCount%20==0);
            checkLock(player);
        }

        // 归零 → 怪物化（转化中/已是怪物时不再重复触发）
        if (current <= 0.0D && !MonsterSystem.isLocked(player)) {
            MonsterSystem.tryTrigger(player);
        }
    }

    // ================================================================ 生命周期

    public static void onLogin(ServerPlayer player) {
        if (!player.getData(EWAttachments.INITIALIZED)) {
            player.setData(EWAttachments.INITIALIZED, true);
            setMana(player, maxMana(player));
            setSanity(player, EWConfig.SANITY_START.get());
            return;
        }
        // 配置/装备变化后防止越界
        setMana(player, Math.min(mana(player), maxMana(player)));
        setSanity(player, Math.min(sanity(player), EWConfig.SANITY_MAX.get()));
    }

    public static void onDeath(ServerPlayer player) {
        if (MonsterSystem.isLocked(player)) {
            // 怪物态/转化中死亡：解除怪物化，不再额外扣理智（设定书 4.4 / 4.7）
            MonsterSystem.recover(player, MonsterSystem.RecoveryPath.DEATH);
            return;
        }

        if (EWConfig.SANITY_RESET_ON_DEATH.get()) {
            setSanity(player, EWConfig.SANITY_START.get());
            setMana(player, 0.0D);
            return;
        }

        double current = sanity(player);
        double penalty = EWConfig.SANITY_DEATH_PENALTY.get();
        if (EWConfig.SANITY_DEATH_PENALTY_PERCENT.get()) {
            penalty = current * penalty / 100.0D;
        }
        double floor = EWConfig.SANITY_DEATH_FLOOR.get();
        // 不抬高、也不击穿保底
        double newValue = Math.max(current - penalty, Math.min(floor, current));

        setSanity(player, newValue);
        setMana(player, 0.0D);

        if (EWConfig.DEBUG_LOG.get()) {
            EWMod.LOGGER.info("[EW] {} 死亡：理智 {} → {}（扣 {}）",
                    player.getScoreboardName(), String.format("%.2f", current),
                    String.format("%.2f", newValue), String.format("%.2f", current - newValue));
        }
    }

    public static void onRespawn(ServerPlayer player) {
        double max = maxMana(player);
        if (RECOVERED_ON_DEATH.remove(player.getUUID())) {
            // 怪物态复活：monster.recover 已经设过蓝，这里不覆盖
            return;
        }
        setMana(player, max * EWConfig.MANA_RESPAWN_PERCENT.get() / 100.0D);
    }

    public static void markRecoveredOnDeath(ServerPlayer player) {
        RECOVERED_ON_DEATH.add(player.getUUID());
    }

    public static void clearTransientState(ServerPlayer player) {
        RECOVERED_ON_DEATH.remove(player.getUUID());
    }

    // ================================================================ 工具

    private static boolean isIdle(ServerPlayer player) {
        Vec3 movement = player.getDeltaMovement();
        return movement.horizontalDistanceSqr() < 1.0E-4D && !player.isUsingItem();
    }

    private static void maybeActionbar(ServerPlayer player) {
        if (!EWConfig.DEBUG_ACTIONBAR.get()) {
            return;
        }
        int interval = Math.max(1, EWConfig.DEBUG_ACTIONBAR_INTERVAL.get());
        if (player.tickCount % interval != 0) {
            return;
        }
        player.sendSystemMessage(Component.translatable("ew.debug.actionbar",
                String.format("%.2f", mana(player)),
                String.format("%.2f", maxMana(player)),
                String.format("%.2f", sanity(player)),
                isLocked(player) ? "L" : "-",
                MonsterSystem.isMonster(player) ? "M" : "-"), true);
    }

    private static void writeDouble(ServerPlayer player, Supplier<AttachmentType<Double>> type,
            double value, boolean forceSync) {
        double old = player.getData(type);
        player.setData(type, value);
        // 变化不足 1 点时不发包，避免每 tick 都同步
        if (forceSync || Math.abs(old - value) >= 1.0D) {
            player.syncData(type);
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private PlayerStats() {
    }
}
