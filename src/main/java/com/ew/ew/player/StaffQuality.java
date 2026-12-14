package com.ew.ew.player;

import com.ew.ew.item.SpellStaffItem;

import net.minecraft.world.item.ItemStack;

/**
 * 法器的品质评分。
 *
 * <p>武器那套公式（{@code 12×伤害 + 8×攻速 + …}）对法杖是错的：法杖没有战斗属性，
 * 套进去只剩「攻速 4.00×8 = 32」，扣掉空手基准 44 之后只剩 1 分。
 *
 * <p>所以法器换一条规则：**先定落档，再算分**。
 * <ol>
 *   <li>{@code tierCap} 直接决定落在哪一档（0→普通 … 5→超传说）</li>
 *   <li>工艺品质只能在该档的 {@code [下限, 上限]} 内浮动</li>
 * </ol>
 *
 * <p>这样做的好处是「越档在数学上不可能」——不需要校准，也不会因为调系数而破坏。
 * 这正是评审里那条硬不变量：「档位差必须压过工艺差，而且由构造保证，不靠调参」。
 *
 * @param tierCap 这根杖能承受的最高档位（白 0 … 黑 6）
 * @param craft   工艺浮动 0..1，决定它在本档内的位置
 */
public record StaffQuality(int tierCap, double craft) {

    /** 工艺浮动的三项权重。今天只有槽位有字段，另外两项等实现后接进来。 */
    public static final double W_SLOTS = 0.60D;
    public static final double W_DISCOUNT = 0.25D;
    public static final double W_MATERIAL = 0.15D;

    public static StaffQuality of(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof SpellStaffItem staff)) {
            return new StaffQuality(0, 0.0D);
        }
        // 槽位：1 个槽是基准，每多一个 +0.5，封顶 1.0
        double slotPart = Math.min(1.0D, Math.max(0.0D, (staff.slots() - 1) * 0.5D));
        // 蓝耗折扣与材质还没有字段，先记 0
        double craft = W_SLOTS * slotPart;
        return new StaffQuality(staff.tierCap(), Math.max(0.0D, Math.min(1.0D, craft)));
    }

    /** 落档：tierCap 直接对应品质档，超出六档就压在超传说。 */
    public QualityTier tier() {
        QualityTier[] all = QualityTier.values();
        int index = Math.max(0, Math.min(all.length - 1, tierCap));
        return all[index];
    }

    public int score() {
        QualityTier tier = tier();
        int span = tier.max() - tier.min();
        return tier.min() + (int) Math.round(craft * span);
    }
}
