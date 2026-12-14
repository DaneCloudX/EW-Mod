package com.ew.ew.player;

import java.util.Map;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/**
 * 品质评分 —— **纯函数**。
 *
 * <p>同一件装备算多少次都是同一个分数。设计文档 §7.2 的原话：
 * 「同名武器品质永远一致，玩家是造出传说级而不是刷出传说级」。
 *
 * <p>公式照抄 `魔法系统设计文档` §7.2（含最后那行灵魂因子，系数 0.0 表示灵魂级不参与计算）：
 * <pre>
 *   score = 12.0 × 攻击伤害
 *         +  8.0 × 攻击速度
 *         +  0.5 × (耐久 / 100)
 *         + 25.0 × 特性数量
 *         + 10.0 × 材质稀有度(0~5)
 * </pre>
 *
 * @param attackDamage 主手攻击伤害（含基础值）
 * @param attackSpeed  主手攻击速度（含基础值）
 * @param durability   最大耐久，0 表示不可损坏
 * @param traits       特性数量（判定系统上线前恒为 0）
 * @param material     材质稀有度 0~5
 */
public record QualityScore(double attackDamage, double attackSpeed, int durability,
                           int traits, int material) {

    /** 各项系数，集中在这里方便校准。 */
    public static final double W_DAMAGE = 12.0D;
    public static final double W_SPEED = 8.0D;
    public static final double W_DURABILITY = 0.5D;
    public static final double W_TRAIT = 25.0D;
    public static final double W_MATERIAL = 10.0D;

    /**
     * 玩家空手的基准分：12 × 1.0（拳头伤害）+ 8 × 4.0（基础攻速）= 44。
     *
     * <p>这 44 分不属于物品，每件装备都会被它虚增。不扣掉的话「木剑 61 分」里
     * 有三分之二其实来自玩家自己，品质区间就没法和物品强度对上。
     */
    public static final double BASELINE = W_DAMAGE * 1.0D + W_SPEED * 4.0D;

    /**
     * 材质稀有度表（0~5）。
     *
     * <p>这是本阶段**唯一需要校准的东西**——区间和系数都来自资料原文，只有这张表是判断。
     * 校准方法见文档 §四。
     */
    private static final Map<String, Integer> MATERIAL_RARITY = Map.ofEntries(
            Map.entry("minecraft:wooden_sword", 0),
            Map.entry("minecraft:wooden_axe", 0),
            Map.entry("minecraft:wooden_shovel", 0),
            Map.entry("minecraft:wooden_pickaxe", 0),
            Map.entry("minecraft:wooden_hoe", 0),
            Map.entry("minecraft:stone_sword", 1),
            Map.entry("minecraft:stone_axe", 1),
            Map.entry("minecraft:stone_shovel", 1),
            Map.entry("minecraft:stone_pickaxe", 1),
            Map.entry("minecraft:iron_sword", 2),
            Map.entry("minecraft:iron_axe", 2),
            Map.entry("minecraft:iron_shovel", 2),
            Map.entry("minecraft:iron_pickaxe", 2),
            Map.entry("minecraft:golden_sword", 3),
            Map.entry("minecraft:golden_axe", 3),
            Map.entry("minecraft:diamond_sword", 4),
            Map.entry("minecraft:diamond_axe", 4),
            Map.entry("minecraft:diamond_shovel", 4),
            Map.entry("minecraft:diamond_pickaxe", 4),
            Map.entry("minecraft:netherite_sword", 5),
            Map.entry("minecraft:netherite_axe", 5),
            Map.entry("minecraft:netherite_shovel", 5),
            Map.entry("minecraft:netherite_pickaxe", 5));

    /** 从一件物品读出全部评分输入。 */
    public static QualityScore of(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new QualityScore(0.0D, 0.0D, 0, 0, 0);
        }
        ItemAttributeModifiers mods = stack.getOrDefault(
                DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        // 基准值：玩家空手是 1 点伤害、4 点攻速，装备的修饰符叠在这上面
        double damage = mods.compute(Attributes.ATTACK_DAMAGE, 1.0D, EquipmentSlot.MAINHAND);
        double speed = mods.compute(Attributes.ATTACK_SPEED, 4.0D, EquipmentSlot.MAINHAND);

        int maxDamage = stack.getMaxDamage();
        // 不可损坏的物品（法杖、工具类）耐久项记 0，不参与加分
        int durability = Math.max(0, maxDamage);

        // 特性：判定系统（阶段 3）上线前恒为 0
        int traits = 0;

        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        int material = MATERIAL_RARITY.getOrDefault(id, 0);

        return new QualityScore(damage, speed, durability, traits, material);
    }

    public double damageScore() {
        return W_DAMAGE * attackDamage;
    }

    public double speedScore() {
        return W_SPEED * attackSpeed;
    }

    public double durabilityScore() {
        return W_DURABILITY * (durability / 100.0D);
    }

    public double traitScore() {
        return W_TRAIT * traits;
    }

    public double materialScore() {
        return W_MATERIAL * material;
    }

    public double rawTotal() {
        return damageScore() + speedScore() + durabilityScore() + traitScore() + materialScore();
    }

    /** 扣掉空手基准后的分数，这才是物品本身的价值。 */
    public int total() {
        return (int) Math.round(Math.max(0.0D, rawTotal() - BASELINE));
    }

    public QualityTier tier() {
        return QualityTier.byScore(total());
    }
}
