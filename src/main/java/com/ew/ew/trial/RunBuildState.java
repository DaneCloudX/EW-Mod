package com.ew.ew.trial;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * S29 四流派构筑状态机（100% 纯 Java，零 Minecraft / 客户端依赖）。
 *
 * <p>本类只读 {@link TrialRun.Gift} 做映射，不写 {@link TrialRun} 的 room / history / 奖励池，
 * 也不触碰 RunProfile / Overview / 网络包。所有倍率都是纯函数，可在 JUnit 中逐级断言。
 */
public final class RunBuildState {

    /** 四条构筑流派；id 用于调试命令与稳定展示，title 用于玩家摘要。 */
    public enum Archetype {
        COUNTER_MELEE("melee", "近战反制"),
        SPELL_CYCLE("spell", "施法循环"),
        LOW_SANITY("sanity", "低理智收益"),
        SUSTAIN_GUARD("sustain", "生存续航");

        private final String id;
        private final String title;

        Archetype(String id, String title) {
            this.id = id;
            this.title = title;
        }

        public String id() {
            return id;
        }

        public String title() {
            return title;
        }

        public static Archetype byId(String raw) {
            if (raw == null) {
                return null;
            }
            for (Archetype archetype : values()) {
                if (archetype.id.equals(raw)) {
                    return archetype;
                }
            }
            return null;
        }
    }

    public static final int MAX_RANK = 3;
    private static final float[] MELEE_PUNISH_MULT = {1.0F, 1.20F, 1.32F, 1.45F};
    private static final float[] SPELL_REFUND = {0.0F, 4.0F, 7.0F, 10.0F};
    private static final int[] SPELL_REGEN = {0, 1, 2, 3};
    private static final float[] LOW_SANITY_LIGHT = {0.0F, 0.15F, 0.25F, 0.35F};
    private static final float[] LOW_SANITY_DEEP = {0.0F, 0.15F, 0.22F, 0.30F};
    private static final float[] INCOMING = {1.0F, 0.90F, 0.82F, 0.75F};
    private static final float[] CLEAR_HEALTH = {0.0F, 3.0F, 5.0F, 8.0F};
    private static final double[] CLEAR_SANITY = {0.0D, 8.0D, 14.0D, 20.0D};

    private final Map<Archetype, Integer> ranks = new EnumMap<>(Archetype.class);

    public RunBuildState() {
        reset();
    }

    public int rank(Archetype archetype) {
        if (archetype == null) {
            return 0;
        }
        return ranks.getOrDefault(archetype, 0);
    }

    public int totalRanks() {
        int total = 0;
        for (int rank : ranks.values()) {
            total += rank;
        }
        return total;
    }

    /** 加一级并封顶 MAX_RANK=3；返回加完后的等级。null 流派是稳定 no-op。 */
    public int addRank(Archetype archetype) {
        if (archetype == null) {
            return 0;
        }
        int next = Math.min(MAX_RANK, rank(archetype) + 1);
        ranks.put(archetype, next);
        return next;
    }

    /**
     * 祝福 → 流派映射并加一级。EDGE→近战反制，PACT→低理智收益，
     * SURGE/FOCUS→施法循环，SHELL/SPRING/MEND→生存续航。
     */
    public Archetype applyGift(TrialRun.Gift gift) {
        if (gift == null) {
            return null;
        }
        Archetype archetype = switch (gift) {
            case EDGE -> Archetype.COUNTER_MELEE;
            case PACT -> Archetype.LOW_SANITY;
            case SURGE, FOCUS -> Archetype.SPELL_CYCLE;
            case SHELL, SPRING, MEND -> Archetype.SUSTAIN_GUARD;
        };
        addRank(archetype);
        return archetype;
    }

    /**
     * 临时资源 / 强化 M11 的额外 +1 级：只在未满级流派里选；优先当前等级最高的流派，
     * 同分用 seed 做确定性选择（不依赖 JVM 的哈希 / 遍历顺序）。
     */
    public Archetype grantBonusUpgrade(long seed) {
        List<Archetype> candidates = new ArrayList<>();
        for (Archetype archetype : Archetype.values()) {
            if (rank(archetype) < MAX_RANK) {
                candidates.add(archetype);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        int highest = -1;
        for (Archetype archetype : candidates) {
            highest = Math.max(highest, rank(archetype));
        }
        List<Archetype> top = new ArrayList<>();
        for (Archetype archetype : candidates) {
            if (rank(archetype) == highest) {
                top.add(archetype);
            }
        }
        long mixed = mix(seed ^ 0x6C8E9CF570932BD5L);
        Archetype chosen = top.get((int) Math.floorMod(mixed, top.size()));
        addRank(chosen);
        return chosen;
    }

    /** 失败 / 撤离 / 新开局：四流派全部归零。 */
    public void reset() {
        for (Archetype archetype : Archetype.values()) {
            ranks.put(archetype, 0);
        }
    }

    public String summary() {
        StringBuilder out = new StringBuilder();
        for (Archetype archetype : Archetype.values()) {
            if (out.length() > 0) {
                out.append(" · ");
            }
            out.append(archetype.title).append(" Lv.").append(rank(archetype));
        }
        return out.toString();
    }

    // ------------------------------------------------------------ 纯数值公式

    /**
     * 每级近战基础 +0.08（1 + 0.08×等级）；目标处于前摇 / 硬直破绽时，
     * 再按 COUNTER_MELEE 等级乘 1.20 / 1.32 / 1.45（0 级无额外奖励）。
     */
    public float meleeDamageMultiplier(boolean targetPunishable) {
        int rank = rank(Archetype.COUNTER_MELEE);
        float multiplier = 1.0F + 0.08F * rank;
        if (targetPunishable) {
            multiplier *= MELEE_PUNISH_MULT[rank];
        }
        return multiplier;
    }

    public float spellHitManaRefund() {
        return SPELL_REFUND[rank(Archetype.SPELL_CYCLE)];
    }

    public int extraManaRegenPerSecond() {
        return SPELL_REGEN[rank(Archetype.SPELL_CYCLE)];
    }

    /**
     * 低理智双档：理智比例 <0.70 加第一档，<0.40 再叠加第二档；
     * 恰好 70% / 40% 不触发下一档，NaN 安全返回 1.0。
     */
    public float lowSanityDamageMultiplier(double sanityRatio) {
        if (!Double.isFinite(sanityRatio) || sanityRatio >= 0.70D) {
            return 1.0F;
        }
        int rank = rank(Archetype.LOW_SANITY);
        float multiplier = 1.0F + LOW_SANITY_LIGHT[rank];
        if (sanityRatio < 0.40D) {
            multiplier += LOW_SANITY_DEEP[rank];
        }
        return multiplier;
    }

    public float incomingDamageMultiplier() {
        return INCOMING[rank(Archetype.SUSTAIN_GUARD)];
    }

    public float clearBonusHealth() {
        return CLEAR_HEALTH[rank(Archetype.SUSTAIN_GUARD)];
    }

    public double clearBonusSanity() {
        return CLEAR_SANITY[rank(Archetype.SUSTAIN_GUARD)];
    }

    private static long mix(long z) {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
