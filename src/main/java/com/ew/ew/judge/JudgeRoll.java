package com.ew.ew.judge;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.ew.ew.player.ItemQuality;
import com.ew.ew.player.QualityTier;
import com.ew.ew.registry.EWDataComponents;

import net.minecraft.world.item.ItemStack;

/**
 * 判定掷骰。
 *
 * <h2>两条轴，别混</h2>
 * <ul>
 *   <li><b>品质</b>：纯函数，由物品基础数据算出，同名同分（资料：品质算出来，不要随机出来）</li>
 *   <li><b>判定</b>：按品质给的**概率**掷一次，掷中才挂上（资料：史诗以上有几率拥有判定）</li>
 * </ul>
 *
 * <p>概率来自资料原文：史诗 30% / 传说 60% / 超传说 100%，其余 0%。
 *
 * <p>掷骰发生在**物品造出来的时候**（合成、战利品），结果写进组件，
 * 之后这件物品带着它走一辈子。所以同名武器可能一个带判定一个不带——这是设计，不是 bug。
 */
public final class JudgeRoll {

    private static final Random RANDOM = new Random();

    private JudgeRoll() {
    }

    /** 这件物品身上已掷出的判定。没有组件就是空列表。 */
    public static List<String> get(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return List.of();
        }
        return stack.getOrDefault(EWDataComponents.JUDGES.get(), List.of());
    }

    /** 该品质的判定概率（百分比）。 */
    public static int chanceFor(QualityTier tier) {
        return switch (tier) {
            case EPIC -> 30;
            case LEGENDARY -> 60;
            case MYTHIC -> 100;
            default -> 0;
        };
    }

    /**
     * 给一件刚造出来的物品掷判定。
     *
     * <p>已经有判定的不重复掷（重铸、修复都不会刷新）——
     * 判定的价值就在于它是**一次性**的，能重掷就等于能刷。
     *
     * @return 这次有没有掷中
     */
    public static boolean rollInto(ItemStack stack, com.ew.ew.player.Fate fate) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        // 掷过就再也不掷：掷空也算掷过，否则「多拿几次必中」会把概率变成免费
        if (isRolled(stack) || !get(stack).isEmpty()) {
            return false;
        }

        // ⚠ 先判品质，**确定能带判定之后才写组件**。
        // 组件是物品数据的一部分：给腐肉写一个 judges_rolled，它就和别的腐肉不是同一种东西了，
        // 永远合并不了堆。所以这里必须"没有资格就一个字节都不碰"。
        ItemQuality quality = ItemQuality.of(stack);
        int chance = fate.chance(chanceFor(quality.tier()));
        if (chance <= 0) {
            return false;
        }

        // 有资格（史诗以上）：先盖"已掷过"，再决定中没中。
        // 这类物品都有耐久、本来就不能堆叠，写组件不影响任何东西。
        stack.set(EWDataComponents.JUDGES_ROLLED.get(), true);
        if (RANDOM.nextInt(100) >= chance) {
            return false;
        }

        // 从池子里挑一条：池子 = 判定表里所有条目
        List<JudgeDefinition> pool = new ArrayList<>(JudgeRegistry.all().values());
        if (pool.isEmpty()) {
            return false;
        }
        JudgeDefinition picked = pool.get(RANDOM.nextInt(pool.size()));
        stack.set(EWDataComponents.JUDGES.get(), List.of(picked.id()));
        return true;
    }

    public static boolean isRolled(ItemStack stack) {
        return !stack.isEmpty() && stack.getOrDefault(
                EWDataComponents.JUDGES_ROLLED.get(), false);
    }

    /** 判定是否已被检测台揭示。 */
    public static boolean isRevealed(ItemStack stack) {
        return !stack.isEmpty() && stack.getOrDefault(
                EWDataComponents.JUDGES_REVEALED.get(), false);
    }

    /** 揭示判定（检测台扫完之后调用，永久生效）。 */
    public static void reveal(ItemStack stack) {
        if (!stack.isEmpty() && !isRevealed(stack)) {
            stack.set(EWDataComponents.JUDGES_REVEALED.get(), true);
        }
    }

    /** 调试用：清掉判定与揭示状态。 */
    public static void clear(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        stack.remove(EWDataComponents.JUDGES.get());
        stack.remove(EWDataComponents.JUDGES_REVEALED.get());
        stack.remove(EWDataComponents.JUDGES_ROLLED.get());
    }

    /** 调试用：强行给一件物品挂上指定判定（不掷骰，但算已掷过）。 */
    public static void force(ItemStack stack, String judgeId) {
        List<String> current = new ArrayList<>(get(stack));
        if (!current.contains(judgeId)) {
            current.add(judgeId);
        }
        stack.set(EWDataComponents.JUDGES.get(), List.copyOf(current));
        stack.set(EWDataComponents.JUDGES_ROLLED.get(), true);
    }
}
