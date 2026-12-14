package com.ew.ew.judge;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.ew.ew.EWMod;
import com.ew.ew.player.ItemQuality;
import com.ew.ew.player.PlayerStats;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * 判定引擎：把 JSON 里那三条判定真正跑起来。
 *
 * <h2>口径（阶段 3 定稿写死，不许改）</h2>
 * 加伤走 {@link LivingDamageEvent.Pre} —— 这是**减免之后、扣血之前**。
 * 也就是说「穿钻石甲仍 +3」是设计，不是 bug：判定给的是实打实的额外伤害，
 * 不参与护甲减免，也不吃抗性。
 *
 * <h2>结构保证</h2>
 * 判定挂在**物品类型**上，物品本身不存任何东西。
 * 所以同名物品的判定必然相同，老存档自动获得，不需要迁移。
 */
@EventBusSubscriber(modid = EWMod.MODID)
public final class JudgeEngine {

    /** 冷却：玩家 UUID + 判定 id → 到期 tick。 */
    private static final Map<String, Long> COOLDOWN = new HashMap<>();

    /** 回响窗口：玩家 UUID → 到期 tick。 */
    private static final Map<UUID, Long> ECHO_UNTIL = new HashMap<>();

    /**
     * 正在执行横扫的玩家。
     *
     * <p>横扫用 {@code hurtServer} 打周围的怪，而每一次伤害又会触发
     * {@link #onDamage} —— 不拦的话就是「横扫 → 命中 → 再横扫」的无限递归。
     * 这个标记就是那道刹车。
     */
    private static final java.util.Set<UUID> SWEEPING = new java.util.HashSet<>();

    private static final double SANITY_FRENZY_FLOOR = 50.0D;

    public static void clearEcho(UUID id) { ECHO_UNTIL.remove(id); }

    public static void clearEchoes() {
        ECHO_UNTIL.clear();
        COOLDOWN.clear();
    }

    private JudgeEngine() {
    }

    /** 施法成功时调用（由 SpellCaster 挂钩），给「回响」开窗。 */
    public static void onCast(ServerPlayer player) {
        long now = player.level().getGameTime();
        // 施法时手上是法杖、剑在快捷栏里——必须扫整条快捷栏，
        // 否则「放完法换剑砍一刀」这条永远触发不了。
        for (String id : judgeIdsInHotbar(player)) {
            JudgeDefinition def = JudgeRegistry.byId(id);
            if (def == null || def.trigger() != JudgeDefinition.Trigger.ON_CAST) {
                continue;
            }
            if (!ready(player, def, now)) {
                continue;
            }
            for (JudgeDefinition.Effect effect : def.effects()) {
                if ("empower_next_hit".equals(effect.type())) {
                    int window = JudgeDefinition.intNum(effect.params(), "window_ticks", 60);
                    ECHO_UNTIL.put(player.getUUID(), now + window);
                    feedback(player, def, "法术的回声缠上了刀");
                }
            }
        }
    }

    // ================================================================ on_hit

    @SubscribeEvent
    public static void onDamage(LivingDamageEvent.Pre event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) {
            return;
        }
        // 横扫打出来的伤害不再走判定：既防递归，也防「一刀触发五次判定」
        if (SWEEPING.contains(player.getUUID())) {
            return;
        }
        LivingEntity target = event.getEntity();
        if (target == player) {
            return;
        }
        // 绝大多数玩家的普通武器上没有判定：先做一次组件存在性检查，
        // 没有就立刻返回，不进入条件求值、不查绑定、不算品质。
        if (!player.getMainHandItem().has(com.ew.ew.registry.EWDataComponents.JUDGES.get())) {
            return;
        }
        long now = player.level().getGameTime();
        double bonus = 0.0D;
        JudgeDefinition fired = null;

        for (String id : JudgeRoll.get(player.getMainHandItem())) {
            JudgeDefinition def = JudgeRegistry.byId(id);
            if (def == null || def.trigger() != JudgeDefinition.Trigger.ON_HIT) {
                continue;
            }
            if (!ready(player, def, now) || !conditionsMet(player, def, now)) {
                continue;
            }
            bonus += damageFrom(player, def, now);
            if (bonus > 0.0D) {
                fired = def;
                COOLDOWN.put(key(player, def), now + def.cooldownTicks());
                break;
            }
        }

        // 回响：窗口内额外加伤，用完即止
        Long until = ECHO_UNTIL.get(player.getUUID());
        if (until != null && now <= until) {
            for (String id : JudgeRoll.get(player.getMainHandItem())) {
                JudgeDefinition def = JudgeRegistry.byId(id);
                if (def == null || def.trigger() != JudgeDefinition.Trigger.ON_CAST) {
                    continue;
                }
                for (JudgeDefinition.Effect effect : def.effects()) {
                    if ("empower_next_hit".equals(effect.type())) {
                        bonus += JudgeDefinition.num(effect.params(), "bonus", 3.0D);
                        fired = fired == null ? def : fired;
                    }
                }
            }
            ECHO_UNTIL.remove(player.getUUID());
        }

        if (com.ew.ew.config.EWConfig.safe(com.ew.ew.config.EWConfig.DEBUG_LOG)) {
            EWMod.LOGGER.info("[EWDBG-judge] 命中 {}：理智={} 加成={} 触发={}",
                    player.getName().getString(),
                    String.format("%.1f", PlayerStats.sanity(player)),
                    String.format("%.2f", bonus),
                    fired == null ? "无" : fired.id());
        }
        // 倍率类效果（绝望）：必须先乘，再叠加性加成
        double multiplier = 1.0D;
        double sanityDrain = 0.0D;
        for (String id : JudgeRoll.get(player.getMainHandItem())) {
            JudgeDefinition def = JudgeRegistry.byId(id);
            if (def == null || def.trigger() != JudgeDefinition.Trigger.ON_HIT) {
                continue;
            }
            if (!ready(player, def, now) || !conditionsMet(player, def, now)) {
                continue;
            }
            for (JudgeDefinition.Effect effect : def.effects()) {
                switch (effect.type()) {
                    case "multiply_damage" -> {
                        multiplier *= JudgeDefinition.num(effect.params(), "factor", 2.0D);
                        if (fired == null) {
                            fired = def;
                        }
                    }
                    case "drain_sanity" -> {
                        sanityDrain += JudgeDefinition.num(effect.params(), "amount", 1.0D);
                        if (fired == null) {
                            fired = def;
                        }
                    }
                    case "restore_sanity" -> {
                        sanityDrain -= JudgeDefinition.num(effect.params(), "amount", 1.0D);
                        if (fired == null) {
                            fired = def;
                        }
                    }
                    default -> {
                    }
                }
            }
        }
        if (sanityDrain != 0.0D) {
            // 正数是代价（扣理智），负数是回报（Zero 的「醒过来」）
            PlayerStats.addSanity(player, -sanityDrain);
        }

        if (bonus <= 0.0D && multiplier <= 1.0D && sanityDrain == 0.0D) {
            return;
        }
        event.setNewDamage((float) (event.getNewDamage() * multiplier + bonus));

        // 镰刀横扫：不依赖原版 SweepAttackEvent，命中本身就扫一圈。
        if (player.getMainHandItem().getItem() instanceof com.ew.ew.item.CloudScythe
                && player.onGround() && !player.isSprinting()) {
            sweepAround(player, target);
        }
        if (fired != null) {
            feedback(player, fired, null);
        }
    }

    /** on_hit 类判定的伤害计算。 */
    private static double damageFrom(ServerPlayer player, JudgeDefinition def, long now) {
        double total = 0.0D;
        for (JudgeDefinition.Effect effect : def.effects()) {
            switch (effect.type()) {
                case "bonus_damage" -> {
                    double perTen = JudgeDefinition.num(effect.params(), "per_ten_below", 1.0D);
                    double sanity = PlayerStats.sanity(player);
                    // 狂乱：理智每低于 50 十点，加一层
                    total += perTen * Math.floor(Math.max(0.0D, SANITY_FRENZY_FLOOR - sanity) / 10.0D);
                }
                case "bonus_damage_flat" -> total += JudgeDefinition.num(effect.params(), "amount", 0.0D);
                case "empower_next_hit" -> {
                    // 由调用方处理（需要先判断窗口）
                }
                default -> {
                }
            }
        }
        return total;
    }

    // ================================================================ on_low_hp

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        // Zero 的解封条件：**玩家真的变成了怪物**
        if (player.tickCount % 10 == 0 && com.ew.ew.system.MonsterSystem.isMonster(player)) {
            for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
                if (!stack.isEmpty() && stack.getItem() instanceof com.ew.ew.item.ZeroDagger) {
                    com.ew.ew.item.ZeroDagger.awaken(stack, player);
                }
            }
        }
        // 解封的 Zero 会把人从怪物态里拉回来，但**理智不回升**（仍是 0）。
        // 这是它和「醒神之泪」「救赎」的根本区别：它不是治愈，是把你按在原地。
        if (player.tickCount % 10 == 0
                && com.ew.ew.system.MonsterSystem.isLocked(player)
                && com.ew.ew.item.ZeroDagger.hasAwakened(player)) {
            com.ew.ew.system.MonsterSystem.recover(player,
                    com.ew.ew.system.MonsterSystem.RecoveryPath.ZERO);
            PlayerStats.setSanityRaw(player, 0.0D);
        }

        // Cloud 的解封条件：理智归零
        if (player.tickCount % 10 == 0 && PlayerStats.sanity(player) <= 0.0D) {
            for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
                if (!stack.isEmpty() && stack.getItem() instanceof com.ew.ew.item.CloudScythe) {
                    com.ew.ew.item.CloudScythe.awaken(stack, player);
                }
            }
        }
        if (player.level().isClientSide() || player.tickCount % 10 != 0) {
            return;
        }
        // 每 10 tick 一次，但只有手上真带判定时才往下走
        if (!player.getMainHandItem().has(com.ew.ew.registry.EWDataComponents.JUDGES.get())) {
            return;
        }
        long now = player.level().getGameTime();
        for (String id : JudgeRoll.get(player.getMainHandItem())) {
            JudgeDefinition def = JudgeRegistry.byId(id);
            if (def == null || def.trigger() != JudgeDefinition.Trigger.ON_LOW_HP) {
                continue;
            }
            if (!ready(player, def, now) || !conditionsMet(player, def, now)) {
                continue;
            }
            boolean applied = false;
            for (JudgeDefinition.Effect effect : def.effects()) {
                if ("absorption".equals(effect.type())) {
                    double points = JudgeDefinition.num(effect.params(), "points", 4.0D);
                    int ticks = JudgeDefinition.intNum(effect.params(), "ticks", 200);
                    // 吸收等级 0 = 4 点（2 颗心）。想给 N 点就是 N/4 - 1。
                    // 之前写成 points/2 —— 4 点会变成吸收 II = 8 点，翻倍了。
                    player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, ticks,
                            (int) Math.max(0.0D, Math.round(points / 4.0D) - 1.0D), false, true));
                    applied = true;
                }
            }
            if (applied) {
                COOLDOWN.put(key(player, def), now + def.cooldownTicks());
                feedback(player, def, null);
            }
        }
    }

    // ================================================================ 条件与冷却

    private static boolean ready(ServerPlayer player, JudgeDefinition def, long now) {
        Long until = COOLDOWN.get(key(player, def));
        return until == null || now >= until;
    }

    private static boolean conditionsMet(ServerPlayer player, JudgeDefinition def, long now) {
        for (JudgeDefinition.Condition cond : def.conditions()) {
            boolean ok = switch (cond.type()) {
                case "self_hp_ratio" -> {
                    double below = JudgeDefinition.num(cond.params(), "below", 0.3D);
                    yield player.getHealth() / Math.max(1.0F, player.getMaxHealth()) <= below;
                }
                case "sanity_below" -> {
                    double threshold = JudgeDefinition.num(cond.params(), "value", 50.0D);
                    yield PlayerStats.sanity(player) < threshold;
                }
                case "sanity_is_zero" -> PlayerStats.sanity(player) <= 0.0D;
                case "target_burning" -> {
                    // on_hit 用，由调用方传入目标；这里不适用时视为不满足
                    yield false;
                }
                default -> false;
            };
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static String key(ServerPlayer player, JudgeDefinition def) {
        return player.getUUID() + "|" + def.id();
    }

    // ================================================================ 反馈

    /** 每次触发都要有反馈——纯被动的判定玩家感知不到，等于没做。 */
    private static void feedback(ServerPlayer player, JudgeDefinition def, String override) {
        String hint = override != null ? override : def.hint();
        if (hint != null && !hint.isBlank()) {
            // 26.x 里动作栏消息走 sendSystemMessage(Component, overlay)
            player.sendSystemMessage(Component.literal(hint), true);
        }
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.ENCHANT,
                    player.getX(), player.getY() + 1.2D, player.getZ(),
                    12, 0.4D, 0.5D, 0.4D, 0.02D);
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.5F, 1.4F);
        }
    }

    /**
     * 镰刀的范围横扫。
     *
     * <p>半径 3.0 格（原版横扫约 1.0），伤害取面板的 60%。
     * 不排除主目标以外的所有生物，主目标由本次命中自己结算，避免双倍。
     */
    public static int sweepAround(ServerPlayer player, LivingEntity primary) {
        if (!(player.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return 0;
        }
        var box = player.getBoundingBox().inflate(3.0D, 1.5D, 3.0D);
        var targets = level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e != player && e != primary && e.isAlive());
        if (targets.isEmpty()) {
            return 0;
        }
        float damage = (float) (player.getAttributeValue(
                net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) * 0.6D);
        SWEEPING.add(player.getUUID());
        try {
            for (LivingEntity e : targets) {
                e.hurtServer(level, player.damageSources().playerAttack(player), damage);
            }
        } finally {
            SWEEPING.remove(player.getUUID());
        }
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.SWEEP_ATTACK,
                player.getX(), player.getY() + 1.0D, player.getZ(), 1, 0.0D, 0.0D, 0.0D, 0.0D);
        return targets.size();
    }

    /** 快捷栏里所有物品身上已掷出的判定（去重）。 */
    private static java.util.List<String> judgeIdsInHotbar(ServerPlayer player) {
        java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
        var inventory = player.getInventory();
        for (int slot = 0; slot < 9; slot++) {
            ids.addAll(JudgeRoll.get(inventory.getItem(slot)));
        }
        return java.util.List.copyOf(ids);
    }

    /** 给 dump 用：某件物品当前会不会让判定生效。 */
    public static boolean hasAny(ServerPlayer player) {
        for (String id : JudgeRoll.get(player.getMainHandItem())) {
            if (JudgeRegistry.byId(id) != null) {
                return true;
            }
        }
        return false;
    }
}
