package com.ew.ew.player;

import net.minecraft.network.chat.Component;

/**
 * 装备品质的六个档位 —— 区间取自 `魔法系统设计文档` §九 的原文表格，不是随手定的。
 *
 * <p>为什么不用「白蓝紫橙红金黑」：那七个字是**法术阶级**（{@code SpellTier}）的名字，
 * 已经被 {@code tierCap} 的语义占用。品质如果也叫「紫」，会出现同一个字指两个值
 * （品质紫 / 法杖能放到紫档）。所以这里用资料里的原词：普通 / 稀有 / 罕见 / 史诗 / 传说 / 超传说。
 *
 * <p>灵魂级不在这张表里：它不参与评分，走独立的解封进度。
 */
public enum QualityTier {

    COMMON("common", 0, 34, 0),
    RARE("rare", 35, 69, 0),
    UNCOMMON("uncommon", 70, 124, 0),
    EPIC("epic", 125, 199, 30),
    LEGENDARY("legendary", 200, 299, 60),
    MYTHIC("mythic", 300, 999, 100);

    private final String id;
    private final int min;
    private final int max;
    /** 判定/技能出现概率（百分比）。阶段 3 才会用到，这里只是把资料的值摆好。 */
    private final int skillChance;

    QualityTier(String id, int min, int max, int skillChance) {
        this.id = id;
        this.min = min;
        this.max = max;
        this.skillChance = skillChance;
    }

    public String id() {
        return id;
    }

    public int min() {
        return min;
    }

    public int max() {
        return max;
    }

    public int skillChance() {
        return skillChance;
    }

    public Component displayName() {
        return Component.translatable("ew.quality." + id);
    }

    public static QualityTier byScore(int score) {
        for (QualityTier tier : values()) {
            if (score >= tier.min && score <= tier.max) {
                return tier;
            }
        }
        return score < 0 ? COMMON : MYTHIC;
    }
}
