package com.ew.ew.enemy;

/**
 * 敌方资源引擎：精神力 / 理智 / 阶位 / 透支 / 原地异化。
 *
 * <p>纯 Java，不依赖 Minecraft。服务端实体每 tick 用它的接口结算，客户端拿到的只有
 * 两个比例（{@code manaRatio} / {@code sanityRatio}）；任何价格、资格、异化判定都
 * 只在这里发生。
 *
 * <h2>严格透支公式</h2>
 * <pre>
 *   理智消耗 = (精神力缺口 / 精神力上限) × (理智上限 / 10)
 * </pre>
 * 其中「缺口」= 本次施法价格 - 当前精神力。精神力上限为 0（Relc 人造人）时既不能
 * 施法也不能透支。理智不足以一次性付清时拒绝施法，不做任何部分扣除；恰好扣到 0 时
 * 本次施法照常结算，随后才异化。
 */
public final class EnemyVitals {

    /** 施法资格 / 结算结果。 */
    public enum CastOutcome {
        /** 可以施法（包括恰好把理智烧到 0 的「先结算再异化」）。 */
        READY,
        /** 精神力上限为 0：人造人，永不施法。 */
        NO_MANA_STAT,
        /** 阶位高于该个体的阶位上限（禁止透支越阶）。 */
        TIER_EXCEEDED,
        /** 正常施法体精神力不够，且被禁止透支。 */
        INSUFFICIENT_MANA,
        /** 透支所需的完整理智代价付不起。 */
        INSUFFICIENT_SANITY,
        /** 已经是异化体，不能再施法。 */
        ALREADY_MUTATED
    }

    /** 理智的视觉阶段（也给渲染条上色用）。 */
    public enum SanityStage {
        STABLE,
        STRAINED,
        CRITICAL,
        COLLAPSED
    }

    /**
     * 一次施法的报价。
     *
     * @param manaSpent   实际从精神力里扣掉多少
     * @param gap         透支缺口（0 = 纯精神力支付）
     * @param sanityCost  本次应扣的理智
     * @param overdraft   是否属于透支
     * @param mutationDue 本次结算后理智是否正好归零
     */
    public record CastQuote(
            CastOutcome outcome,
            double manaSpent,
            double gap,
            double sanityCost,
            boolean overdraft,
            boolean mutationDue
    ) {
        public boolean allowed() {
            return outcome == CastOutcome.READY;
        }
    }

    /**
     * 原地异化的结果。
     *
     * @param health  异化后的当前生命（保留原来的生命比例）
     * @param ratio   异化前的生命比例
     * @param applied 本次调用是否真的执行了异化（防重复）
     */
    public record Mutation(float health, float ratio, boolean applied) {
    }

    /** 低于 70% 开始画理智条。 */
    public static final double STABLE_RATIO = 0.70D;
    public static final double STRAINED_RATIO = 0.40D;
    private static final double EPS = 1.0E-9D;

    private final double manaMax;
    private final double sanityMax;
    private final int tierCap;

    private double mana;
    private double sanity;
    /** 理智已归零，等待（实体）执行原地切换。 */
    private boolean collapsed;
    /** 原地异化已经执行过——第二次调用直接返回 applied=false。 */
    private boolean mutationApplied;

    public EnemyVitals(double manaMax, double sanityMax, int tierCap, double manaStart) {
        this.manaMax = Math.max(0.0D, manaMax);
        this.sanityMax = Math.max(0.0D, sanityMax);
        this.tierCap = Math.max(0, tierCap);
        this.mana = clamp(manaStart, 0.0D, this.manaMax);
        this.sanity = this.sanityMax;
    }

    public static EnemyVitals forProfile(EnemyProfile.Entry entry) {
        return new EnemyVitals(entry.manaMax(), entry.sanityMax(), entry.tierCap(), entry.manaStart());
    }

    // ---------------------------------------------------------------- 读数

    public double mana() {
        return mana;
    }

    public double manaMax() {
        return manaMax;
    }

    public double sanity() {
        return sanity;
    }

    public double sanityMax() {
        return sanityMax;
    }

    public int tierCap() {
        return tierCap;
    }

    public double manaRatio() {
        return manaMax <= 0.0D ? 0.0D : clamp(mana / manaMax, 0.0D, 1.0D);
    }

    public double sanityRatio() {
        return sanityMax <= 0.0D ? 0.0D : clamp(sanity / sanityMax, 0.0D, 1.0D);
    }

    public boolean isMutated() {
        return collapsed;
    }

    public boolean isMutationApplied() {
        return mutationApplied;
    }

    public SanityStage stage() {
        return stageOf(sanity, sanityMax);
    }

    public static SanityStage stageOf(double sanity, double sanityMax) {
        if (sanityMax <= 0.0D) {
            return SanityStage.COLLAPSED;
        }
        double ratio = clamp(sanity / sanityMax, 0.0D, 1.0D);
        if (ratio <= 0.0D) {
            return SanityStage.COLLAPSED;
        }
        if (ratio >= STABLE_RATIO) {
            return SanityStage.STABLE;
        }
        if (ratio >= STRAINED_RATIO) {
            return SanityStage.STRAINED;
        }
        return SanityStage.CRITICAL;
    }

    // ---------------------------------------------------------------- 公式

    /**
     * 统一透支公式。{@code gap} 是精神力缺口，按原文不做额外折扣。
     *
     * <p>精神力上限为 0 时没有「百分比」可算，返回正无穷：它永远付不起，
     * 同时 {@link #quote} 在更早的一步就会给出 {@link CastOutcome#NO_MANA_STAT}。
     */
    public static double overdraftSanityCost(double gap, double manaMax, double sanityMax) {
        if (manaMax <= 0.0D) {
            return Double.POSITIVE_INFINITY;
        }
        return (Math.max(0.0D, gap) / manaMax) * (Math.max(0.0D, sanityMax) / 10.0D);
    }

    /**
     * 只报价、不扣资源。任何失败都不会改变当前精神力 / 理智。
     */
    public CastQuote quote(double manaCost, int spellTier, boolean allowOverdraft) {
        double price = Math.max(0.0D, manaCost);
        if (collapsed) {
            return fail(CastOutcome.ALREADY_MUTATED);
        }
        if (manaMax <= 0.0D) {
            return fail(CastOutcome.NO_MANA_STAT);
        }
        if (spellTier > tierCap) {
            return fail(CastOutcome.TIER_EXCEEDED);
        }
        if (sanity <= EPS) {
            return fail(CastOutcome.INSUFFICIENT_SANITY);
        }
        if (mana + EPS >= price) {
            return new CastQuote(CastOutcome.READY, Math.min(mana, price), 0.0D, 0.0D,
                    false, false);
        }
        if (!allowOverdraft) {
            return fail(CastOutcome.INSUFFICIENT_MANA);
        }
        double gap = price - mana;
        double cost = overdraftSanityCost(gap, manaMax, sanityMax);
        if (!(cost <= sanity + EPS)) {
            return fail(CastOutcome.INSUFFICIENT_SANITY);
        }
        boolean due = sanity - cost <= EPS;
        return new CastQuote(CastOutcome.READY, mana, gap, cost, true, due);
    }

    /**
     * 给透支施法体（{@code M4_OVERDRAFT}）用的最终绝境施法报价换算：
     * 当常规施法价格对应的理智代价超过剩余理智（比如 M5 补蓝导致尾数无法整除）时，
     * 返回「把剩余精神力 + 剩余全部理智按统一公式折算出的精确魔力价格」，让最后一次施法
     * 仍严格遵守统一公式、恰好将理智烧到 {@code 0.0} 并触发原地异化，绝不卡死在残余理智上。
     */
    public double collapseManaCost(double nominalCost) {
        double price = Math.max(0.0D, nominalCost);
        if (collapsed || manaMax <= 0.0D || sanityMax <= 0.0D || sanity <= EPS) {
            return price;
        }
        if (mana + EPS >= price) {
            return price;
        }
        double gap = price - mana;
        double cost = overdraftSanityCost(gap, manaMax, sanityMax);
        if (cost <= sanity + EPS) {
            return price;
        }
        double payableGap = (sanity / (sanityMax / 10.0D)) * manaMax;
        return Math.min(price, mana + Math.max(0.0D, payableGap));
    }

    /**
     * 结算一次施法。成功则立刻扣资源；若恰好把理智烧到 0，{@link CastQuote#mutationDue()}
     * 为 true 且 {@link #isMutated()} 变为 true——调用方在**放完本次法术之后**再调
     * {@link #applyMutation}。
     */
    public CastQuote cast(double manaCost, int spellTier, boolean allowOverdraft) {
        CastQuote quote = quote(manaCost, spellTier, allowOverdraft);
        if (!quote.allowed()) {
            return quote;
        }
        mana = Math.max(0.0D, mana - quote.manaSpent());
        if (quote.overdraft()) {
            sanity = Math.max(0.0D, sanity - quote.sanityCost());
            if (quote.mutationDue()) {
                sanity = 0.0D;
                collapsed = true;
            }
        }
        return quote;
    }

    /** 正常施法体的自然回蓝（只有 {@code M4_CASTER} 会被调用）。 */
    public void addMana(double delta) {
        if (manaMax <= 0.0D) {
            return;
        }
        mana = clamp(mana + delta, 0.0D, manaMax);
    }

    /**
     * S28 专用于断链反噬：直接向下抽干当前精神力，绝不通过 addMana / 透支公式。
     *
     * @param amount 期望扣除量；负数按 0 处理
     * @return 实际被扣掉的 MP
     */
    public double drainMana(double amount) {
        double wanted = Math.max(0.0D, amount);
        if (Double.isNaN(wanted) || wanted <= 0.0D || mana <= 0.0D) {
            return 0.0D;
        }
        double taken = wanted == Double.POSITIVE_INFINITY ? mana : Math.min(mana, wanted);
        mana = Math.max(0.0D, mana - taken);
        return taken;
    }

    /**
     * S28 断链反噬：未异化且存在理智上限时扣理智。跌到 0 会标记 collapsed=true，
     * 由调用方随后走 {@code mutateToFeralInPlace()}（绝不直接 setKind）。
     *
     * @return true = 本次把理智扣到 0，实体应立即执行原地异化
     */
    public boolean applyBacklashSanityLoss(double loss) {
        if (collapsed || sanityMax <= 0.0D) {
            return false;
        }
        double wanted = Math.max(0.0D, loss);
        if (Double.isNaN(wanted)) {
            return false;
        }
        sanity = wanted == Double.POSITIVE_INFINITY
                ? 0.0D : Math.max(0.0D, sanity - wanted);
        if (sanity <= 0.0D) {
            sanity = 0.0D;
            collapsed = true;
            return true;
        }
        return false;
    }

    /** 存档读回：直接恢复数值与「已经毁坏」标记。 */
    public void restore(double newMana, double newSanity, boolean alreadyMutated) {
        this.mana = clamp(newMana, 0.0D, manaMax);
        this.sanity = clamp(newSanity, 0.0D, sanityMax);
        this.collapsed = alreadyMutated || this.sanity <= EPS;
        this.mutationApplied = alreadyMutated;
    }

    /**
     * 原地异化时的生命换算：保留比例，不直接回满。
     *
     * <p>只有理智已归零（{@link #isMutated()}）才允许执行；执行过一次之后再调
     * 返回 {@code applied=false}，且血量保持传入值不变（防重复异化）。
     *
     * @param health         异化前当前生命
     * @param oldMaxHealth   异化前最大生命
     * @param newMaxHealth   FERAL 的最大生命
     */
    public Mutation applyMutation(float health, float oldMaxHealth, float newMaxHealth) {
        double ratio = oldMaxHealth <= 0.0F ? 0.0D
                : clamp(health / oldMaxHealth, 0.0D, 1.0D);
        if (!collapsed || mutationApplied) {
            return new Mutation(health, (float) ratio, false);
        }
        mutationApplied = true;
        double next = ratio * Math.max(0.0D, newMaxHealth);
        return new Mutation((float) next, (float) ratio, true);
    }

    private static CastQuote fail(CastOutcome outcome) {
        return new CastQuote(outcome, 0.0D, 0.0D, 0.0D, false, false);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
