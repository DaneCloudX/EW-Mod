package com.ew.ew.player;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/**
 * 一件物品的品质判定结果。
 *
 * <p>**先分类，再评分**——这是评审里最关键的一道门控。原来的实现对所有手持物都算武器分，
 * 于是泥土也能拿 0 分「普通级」。现在分成三类：
 * <ul>
 *   <li><b>武器</b>：有主手攻击伤害修饰符 → 走 {@link QualityScore}（已验证的那条路，不动）</li>
 *   <li><b>法器</b>：{@code SpellStaffItem} → 走 {@link StaffQuality}（先定落档再算分）</li>
 *   <li><b>无</b>：都不满足 → 不参与品质</li>
 * </ul>
 */
public record ItemQuality(Kind kind, QualityTier tier, int score,
                          QualityScore weapon, StaffQuality staff) {

    public enum Kind {
        /** 有战斗属性的装备。 */
        WEAPON,
        /** 法杖一类。 */
        STAFF,
        /** 不参与品质（方块、食物、纯材料）。 */
        NONE
    }

    public static ItemQuality of(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new ItemQuality(Kind.NONE, QualityTier.COMMON, 0, null, null);
        }
        // 灵魂级特殊：不参与评分，对外一律「传说级 · 最高分」。
        // 封印与解封**都一样**——资料里灵魂级的强度由解封进度表达，不由分数表达。
        if (stack.has(com.ew.ew.registry.EWDataComponents.SOUL_SEALED.get())) {
            QualityScore weapon = QualityScore.of(stack);
            // 灵魂级各自占住一档的端点：Cloud = 传说最高分，Zero = 稀有最低分。
            // 两端都是「不参与评分」，所以解封改属性也不会让读数变化。
            if (stack.getItem() instanceof com.ew.ew.item.ZeroDagger) {
                return new ItemQuality(Kind.WEAPON, QualityTier.RARE,
                        QualityTier.RARE.min(), weapon, null);
            }
            return new ItemQuality(Kind.WEAPON, QualityTier.LEGENDARY,
                    QualityTier.LEGENDARY.max(), weapon, null);
        }

        // 法器优先：法杖可能也带攻击修饰符，但它的价值不在打人
        StaffQuality staff = StaffQuality.of(stack);
        if (stack.getItem() instanceof com.ew.ew.item.SpellStaffItem) {
            return new ItemQuality(Kind.STAFF, staff.tier(), staff.score(), null, staff);
        }
        if (hasCombatModifiers(stack)) {
            QualityScore weapon = QualityScore.of(stack);
            return new ItemQuality(Kind.WEAPON, weapon.tier(), weapon.total(), weapon, null);
        }
        return new ItemQuality(Kind.NONE, QualityTier.COMMON, 0, null, null);
    }

    /**
     * 是否带主手攻击伤害修饰符。
     *
     * <p>用 base = 0 去 compute：只有真的挂了修饰符才会得到非零值，
     * 所以泥土、食物、纯材料都会落到 {@link Kind#NONE}。
     */
    private static boolean hasCombatModifiers(ItemStack stack) {
        ItemAttributeModifiers mods = stack.getOrDefault(
                DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        double damage = mods.compute(Attributes.ATTACK_DAMAGE, 0.0D, EquipmentSlot.MAINHAND);
        return damage > 1.0E-6D;
    }
}
