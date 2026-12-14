package com.ew.ew.system;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.ew.ew.EWMod;
import com.ew.ew.config.EWConfig;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/**
 * 怪物态的 AI（服务端部分）：换武器 + 索敌 + 出手。
 *
 * <p>移动不在这里做 —— 位移由客户端用合成输入驱动（原生物理、真实皮肤），
 * 服务端只负责「拿什么打、打谁、什么时候打」，这样既省事又不会被客户端瞎跑影响伤害结算。
 *
 * <p>出手走原版 {@link net.minecraft.world.entity.player.Player#attack}，所以附魔、暴击、
 * 横扫、击退、**耐久消耗**全部和玩家自己打一模一样；攻速也不再是固定节拍，
 * 而是等武器「蓄力满」才出手（{@code getAttackStrengthScale}），
 * 客户端准星上的攻击指示条因此会真的动起来。
 */
public final class MonsterAi {

    /** 正在由 AI 发起攻击的玩家：用来绕过 {@link MonsterGuards} 的取消。 */
    private static final Set<UUID> AI_ATTACKING = new HashSet<>();
    private static final Map<UUID, Integer> COOLDOWN = new HashMap<>();

    public static void tick(ServerPlayer player) {
        if (!MonsterSystem.isMonster(player)) {
            return;
        }

        // 定期检查背包里有没有更好的武器（刚捡到剑、盾牌换成斧头之类）
        if (player.tickCount % 20 == 0) {
            equipBestWeapon(player);
        }

        int cooldown = COOLDOWN.getOrDefault(player.getUUID(), 0);
        if (cooldown > 0) {
            COOLDOWN.put(player.getUUID(), cooldown - 1);
            return;
        }

        LivingEntity target = MonsterTargets.find(
                player.level(), player, EWConfig.MONSTER_TARGET_RANGE.get());
        if (target == null) {
            debug(player, "无目标");
            return;
        }

        double reach = EWConfig.MONSTER_ATTACK_RANGE.get();
        double distSq = player.distanceToSqr(target);
        if (distSq > reach * reach) {
            debug(player, "追 " + target.getName().getString() + " dist=" + String.format("%.2f", Math.sqrt(distSq)));
            return;
        }

        // 等武器蓄力满：攻速快的武器就打得快，指示条也跟着走
        float charge = player.getAttackStrengthScale(0.5F);
        if (charge < 0.95F) {
            debug(player, "蓄力中 " + String.format("%.2f", charge));
            return;
        }

        attack(player, target);
        COOLDOWN.put(player.getUUID(), EWConfig.MONSTER_ATTACK_INTERVAL.get());
    }

    /**
     * 一件物品的**攻击伤害**（不含玩家自带的 1 点基础值加成之外的东西）。
     *
     * <p>从 {@code ATTRIBUTE_MODIFIERS} 里把 ATTACK_DAMAGE 加起来 + 玩家基础 1.0，
     * 和 {@code Player#getAttributeValue(ATTACK_DAMAGE)} 持有它时的读数是同一套数。
     * 石头、方块这类没有武器修饰符的物品返回 1.0（空手伤害）。
     */
    public static float attackDamage(ItemStack stack) {
        double damage = 1.0D;
        ItemAttributeModifiers modifiers = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (modifiers != null) {
            for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
                if (entry.attribute().is(Attributes.ATTACK_DAMAGE)) {
                    damage += entry.modifier().amount();
                }
            }
        }
        return (float) damage;
    }

    /**
     * 把背包里**伤害最高**的武器换到当前选中的快捷栏格子里。
     *
     * <p>为什么是「交换」而不是「把 selected 改过去」：26.x 没有服务端→客户端的
     * 切换快捷栏包，服务端单方面改 {@code Inventory.selected} 客户端根本不知道，
     * 两边手持物会不一致。交换物品则会通过容器同步包自然生效。
     *
     * <p>空手（没有任何武器）时不换，让 AI 用拳头打。
     */
    public static void equipBestWeapon(ServerPlayer player) {
        Inventory inventory = player.getInventory();

        int bestSlot = -1;
        float bestDamage = -1.0F;
        for (int slot = 0; slot < 36; slot++) { // 0~8 快捷栏，9~35 背包
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            float damage = attackDamage(stack);
            if (damage > bestDamage) {
                bestDamage = damage;
                bestSlot = slot;
            }
        }

        int selected = inventory.getSelectedSlot();
        if (bestSlot < 0 || bestSlot == selected) {
            return;
        }

        ItemStack best = inventory.getItem(bestSlot);
        ItemStack current = inventory.getItem(selected);
        inventory.setItem(selected, best);
        inventory.setItem(bestSlot, current);
        player.inventoryMenu.broadcastChanges();

        if (EWConfig.safe(EWConfig.DEBUG_LOG)) {
            EWMod.LOGGER.info("[EW] {} 换上武器 {}（伤害 {}）",
                    player.getScoreboardName(), best.getHoverName().getString(), bestDamage);
        }
    }

    private static void debug(ServerPlayer player, String message) {
        if (EWConfig.DEBUG_LOG.get() && player.tickCount % 20 == 0) {
            EWMod.LOGGER.info("[EW] AI {}: {}", player.getScoreboardName(), message);
        }
    }

    /**
     * 由 AI 发起的攻击：走原版 {@code Player#attack}，吃满附魔/暴击/击退/耐久。
     *
     * <p>打完补一个 {@code swing}：挥手动画必须由**服务端**广播。
     * 之前是客户端自己在挥，但 {@code LocalPlayer#swing} 会发包，服务端收到后
     * 把攻击蓄力清零 —— 于是客户端每 tick 挥一次，服务端的蓄力永远满不了，
     * AI 一辈子出不了手。
     */
    public static void attack(ServerPlayer player, LivingEntity target) {
        AI_ATTACKING.add(player.getUUID());
        try {
            player.attack(target);
            player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        } finally {
            AI_ATTACKING.remove(player.getUUID());
        }
    }

    public static boolean isAiAttacking(ServerPlayer player) {
        return AI_ATTACKING.contains(player.getUUID());
    }

    public static void clear(ServerPlayer player) {
        COOLDOWN.remove(player.getUUID());
        AI_ATTACKING.remove(player.getUUID());
    }

    private MonsterAi() {
    }
}
