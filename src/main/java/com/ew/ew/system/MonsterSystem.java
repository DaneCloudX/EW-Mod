package com.ew.ew.system;

import java.util.List;

import com.ew.ew.EWMod;
import com.ew.ew.config.EWConfig;
import com.ew.ew.config.EWTextConfig;
import com.ew.ew.player.PlayerStats;
import com.ew.ew.registry.EWAttachments;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

/**
 * 怪物化：理智归零之后的「被占据」状态。
 *
 * <p>两段式：
 * <ol>
 *   <li><b>转化中（pending）</b>——理智归零的瞬间，输入立刻冻结、画面开始变暗，
 *       持续 {@code monster.freezeTicks}；</li>
 *   <li><b>怪物态（monster）</b>——转化结束后正式接管，属性倍率生效并广播。</li>
 * </ol>
 *
 * <p>如果玩家刚被救赎过、还在冷却里，则跳过第 1 段直接进入第 2 段（「没有缓冲」的惩罚），
 * 这样「理智归零 = 怪物化」这条规则永远不会被冷却破坏。
 */
public final class MonsterSystem {

    public enum RecoveryPath {
        /** 被其他玩家击杀。 */
        DEATH,
        /** 古职业救赎。 */
        RESCUE,
        /** 醒神之泪。 */
        ITEM,
        /** 调试命令。 */
        DEBUG,
        /** 解封的 Zero 把人拉回来——理智不回升，仍是 0。 */
        ZERO
    }

    private static final Identifier ATTACK_MODIFIER = Identifier.parse("ew:monster_attack");
    private static final Identifier SPEED_MODIFIER = Identifier.parse("ew:monster_speed");


    // ------------------------------------------------------------ 状态查询

    public static boolean isMonster(ServerPlayer player) {
        return player.getData(EWAttachments.MONSTER);
    }

    /** 转化中：已经冻结输入，但还没变成怪物。 */
    public static boolean isPending(ServerPlayer player) {
        return player.getData(EWAttachments.MONSTER_PENDING);
    }

    /** 输入应当被冻结（转化中或已是怪物）。 */
    public static boolean isLocked(ServerPlayer player) {
        return isMonster(player) || isPending(player);
    }

    public static boolean isOnCooldown(ServerPlayer player) {
        return player.level().getGameTime() < player.getData(EWAttachments.MONSTER_COOLDOWN_UNTIL);
    }

    // ------------------------------------------------------------ 桥接：理智 → 怪物化

    /**
     * 理智归零时的入口。
     *
     * @return 是否真的进入了转化/怪物态
     */
    public static boolean tryTrigger(ServerPlayer player) {
        if (!EWConfig.MONSTER_ENABLED.get()) {
            return false;
        }
        // 判定 ew:calm：包里带着**已解封**的 Zero 就不会被拖下去。
        // 理智仍然是 0，但精神错乱、低语、转化这些一律不再发生。
        if (com.ew.ew.item.ZeroDagger.hasAwakened(player)) {
            return false;
        }
        if (isLocked(player)) {
            return false;
        }

        long now = player.level().getGameTime();
        PlayerStats.setSanityRaw(player, 0.0D);

        if (com.ew.ew.player.Destiny.resist(player)) return false;
        if (com.ew.ew.item.MindRemedy.rescue(player,player,player.getOffhandItem(),true)) return false;
        if (isOnCooldown(player)) {
            // 冷却中：不给缓冲，直接接管
            enterMonster(player);
            return true;
        }

        int freezeTicks = Math.max(0, EWConfig.MONSTER_FREEZE_TICKS.get());
        player.setData(EWAttachments.MONSTER_PENDING, true);
        player.setData(EWAttachments.MONSTER_PENDING_UNTIL, now + freezeTicks);
        player.syncData(EWAttachments.MONSTER_PENDING);
        lockAnchor(player);

        Component pendingMessage = EWTextConfig.text(EWTextConfig.MONSTER_PENDING);
        if (pendingMessage != null) {
            player.sendSystemMessage(pendingMessage);
        }
        if (EWConfig.DEBUG_LOG.get()) {
            EWMod.LOGGER.info("[EW] {} 理智归零，开始转化（{} tick）",
                    player.getScoreboardName(), freezeTicks);
        }
        return true;
    }

    private static void enterMonster(ServerPlayer player) {
        long now = player.level().getGameTime();
        player.setData(EWAttachments.MONSTER_PENDING, false);
        player.setData(EWAttachments.MONSTER, true);
        player.setData(EWAttachments.MONSTER_SINCE, now);
        player.syncData(EWAttachments.MONSTER_PENDING);
        player.syncData(EWAttachments.MONSTER);
        PlayerStats.setSanityRaw(player, 0.0D);
        applyModifiers(player);
        Component triggered = EWTextConfig.text(EWTextConfig.MONSTER_TRIGGERED, player.getScoreboardName());
        if (triggered != null) {
            broadcast(player, triggered);
        }
        if (EWConfig.DEBUG_LOG.get()) {
            EWMod.LOGGER.info("[EW] {} 进入怪物态", player.getScoreboardName());
        }
    }

    /** 强制进入怪物态（不看冷却、跳过转化），调试命令用。 */
    public static void trigger(ServerPlayer player) {
        if (!isPending(player) && !isMonster(player)) {
            lockAnchor(player);
        }
        enterMonster(player);
    }

    // ------------------------------------------------------------ 每 tick

    public static void tick(ServerPlayer player) {
        if (isPending(player)) {
            long until = player.getData(EWAttachments.MONSTER_PENDING_UNTIL);
            if (player.level().getGameTime() >= until) {
                enterMonster(player);
            }
            // 转化中：原地钉住
            freeze(player);
            return;
        }
        if (isMonster(player)) {
            // 怪物态不该自然恢复，把理智钉在 0
            if (PlayerStats.sanity(player) > 0.0D) {
                PlayerStats.setSanityRaw(player, 0.0D);
            }
            // 位移由客户端合成输入驱动，这里只负责索敌与出手
            MonsterAi.tick(player);
            if (player.tickCount%8==0) player.level().sendParticles(net.minecraft.core.particles.ParticleTypes.SOUL,
                    player.getX(),player.getY()+1,player.getZ(),3,0.32,0.45,0.32,0.018);
        }
    }

    /** 服务端兜底的位移冻结：客户端被替换掉输入后基本不会触发，主要防作弊客户端。 */
    private static void freeze(ServerPlayer player) {
        double ax = player.getData(EWAttachments.LOCK_ANCHOR_X);
        double az = player.getData(EWAttachments.LOCK_ANCHOR_Z);
        double dx = player.getX() - ax;
        double dz = player.getZ() - az;
        double tolerance = EWConfig.safe(EWConfig.MONSTER_ANCHOR_TOLERANCE);
        if (dx * dx + dz * dz > tolerance * tolerance) {
            player.teleportTo(ax, player.getY(), az);
        }
    }

    private static void lockAnchor(ServerPlayer player) {
        Vec3 pos = player.position();
        player.setData(EWAttachments.LOCK_ANCHOR_X, pos.x);
        player.setData(EWAttachments.LOCK_ANCHOR_Y, pos.y);
        player.setData(EWAttachments.LOCK_ANCHOR_Z, pos.z);
    }

    // ------------------------------------------------------------ 救赎

    /** 解除怪物态（含转化中）。死亡路径由 {@link PlayerStats#onDeath} 调用。 */
    public static void recover(ServerPlayer player, RecoveryPath path) {
        if ((path==RecoveryPath.RESCUE || path==RecoveryPath.ITEM)
                && !com.ew.ew.player.Destiny.of(player).canRescue()) return;
        if (!isLocked(player)) {
            return;
        }
        long now = player.level().getGameTime();
        removeModifiers(player);
        MonsterAi.clear(player);
        player.setData(EWAttachments.MONSTER_PENDING, false);
        player.setData(EWAttachments.MONSTER, false);
        player.setData(EWAttachments.MONSTER_SINCE, 0L);
        player.setData(EWAttachments.MONSTER_COOLDOWN_UNTIL,
                now + EWConfig.MONSTER_RECOVERY_COOLDOWN_TICKS.get());
        player.syncData(EWAttachments.MONSTER_PENDING);
        player.syncData(EWAttachments.MONSTER);
        player.syncData(EWAttachments.MONSTER_COOLDOWN_UNTIL);

        PlayerStats.setSanityRaw(player, EWConfig.MONSTER_RECOVERY_SANITY.get());
        PlayerStats.setManaRaw(player,
                PlayerStats.maxMana(player) * EWConfig.MONSTER_RECOVERY_MANA_PERCENT.get() / 100.0D);

        // 死亡复活的路径上，重生逻辑不应该再把蓝重置成 20%
        if (path == RecoveryPath.DEATH) PlayerStats.markRecoveredOnDeath(player);

        Component recovered = EWTextConfig.text(EWTextConfig.MONSTER_RECOVERED, player.getScoreboardName());
        if (recovered != null) {
            broadcast(player, recovered);
        }
        if (EWConfig.DEBUG_LOG.get()) {
            EWMod.LOGGER.info("[EW] {} 解除怪物化（{}）", player.getScoreboardName(), path);
        }
    }

    // ------------------------------------------------------------ 内部
    private static void applyModifiers(ServerPlayer player) {
        AttributeInstance attack = player.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attack != null) {
            attack.addOrUpdateTransientModifier(new AttributeModifier(
                    ATTACK_MODIFIER,
                    EWConfig.MONSTER_ATTACK_MULTIPLIER.get() - 1.0D,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.addOrUpdateTransientModifier(new AttributeModifier(
                    SPEED_MODIFIER,
                    EWConfig.MONSTER_SPEED_MULTIPLIER.get() - 1.0D,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    private static void removeModifiers(ServerPlayer player) {
        AttributeInstance attack = player.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attack != null) {
            attack.removeModifier(ATTACK_MODIFIER);
        }
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.removeModifier(SPEED_MODIFIER);
        }
    }

    private static void broadcast(ServerPlayer source, Component message) {
        int range = EWConfig.MONSTER_BROADCAST_RANGE.get();
        List<ServerPlayer> online = source.level().getServer() == null
                ? List.of(source)
                : source.level().getServer().getPlayerList().getPlayers();
        double limit = (double) range * range;
        for (ServerPlayer other : online) {
            if (other.level() != source.level()) {
                continue;
            }
            if (other.distanceToSqr(source) <= limit) {
                other.sendSystemMessage(message);
            }
        }
    }

    private MonsterSystem() {
    }
}
