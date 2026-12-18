package com.ew.ew.enemy;

import java.util.ArrayList;
import java.util.List;

/**
 * S30 M8 解析者的自适应解析护甲（100% 纯 Java，零 Minecraft 依赖）。
 *
 * <p>它采样最近 80t 的三种伤害，按主导占比 >=60% 解析出最多 3 层减伤；
 * 每层 25%，上限 3 层 = 75% 部分减伤（伤害倍率最低 0.25，绝不免疫）。防大团瞬满红线由
 * {@link #GAIN_COOLDOWN_TICKS}=20 守住：无论 1 人还是 64 人同时输出，冷却周期内最多加 1 层。
 */
public final class AdaptiveArmor {

    public enum DamageCategory {
        NONE,
        MELEE,
        RANGED,
        MAGIC
    }

    public static final int WINDOW_TICKS = 80;
    public static final double DOMINANCE_THRESHOLD = 0.60D;
    public static final int GAIN_COOLDOWN_TICKS = 20;
    public static final int DECAY_INTERVAL_TICKS = 60;
    public static final int MAX_STACKS = 3;
    public static final double DR_PER_STACK = 0.25D;
    public static final double MIN_DAMAGE_MULTIPLIER = 0.25D;

    private record Sample(long tick, DamageCategory category, double damage) {
    }

    private final List<Sample> samples = new ArrayList<>();
    private DamageCategory adaptedCategory = DamageCategory.NONE;
    private int stacks;
    private long lastGainTick = Long.MIN_VALUE;
    private int belowThresholdTicks;

    public DamageCategory adaptedCategory() {
        return adaptedCategory;
    }

    public int stacks() {
        return stacks;
    }

    public double damageMultiplier(DamageCategory category) {
        if (category == null || category == DamageCategory.NONE
                || category != adaptedCategory || stacks <= 0) {
            return 1.0D;
        }
        return Math.max(MIN_DAMAGE_MULTIPLIER, 1.0D - stacks * DR_PER_STACK);
    }

    /**
     * 先按当前已生效解析层数折伤，再记录本条原始伤害并尝试解析升层。
     *
     * @return 折后伤害（只有与当前解析类别一致时才受层数影响）
     */
    public double recordAndScaleDamage(long tick, DamageCategory category, double rawDamage) {
        double raw = Double.isFinite(rawDamage) ? Math.max(0.0D, rawDamage) : 0.0D;
        double scaled = raw * damageMultiplier(category);
        if (category == null || category == DamageCategory.NONE) {
            return raw;
        }
        prune(tick);
        this.samples.add(new Sample(tick, category, raw));

        double total = windowTotal();
        DamageCategory dominant = dominantCategory();
        if (total > 0.0D && dominant != null
                && dominantShare(dominant) >= DOMINANCE_THRESHOLD
                && gainReady(tick)
                && (this.adaptedCategory == DamageCategory.NONE
                || this.adaptedCategory == dominant)
                && this.stacks < MAX_STACKS) {
            this.adaptedCategory = dominant;
            this.stacks++;
            this.lastGainTick = tick;
            this.belowThresholdTicks = 0;
        }
        return scaled;
    }

    /** 清理过期采样；当前类别占比持续低于 60% 满 60 tick 后退 1 层，0 层回到 NONE。 */
    public void tick(long tick) {
        prune(tick);
        if (this.adaptedCategory == DamageCategory.NONE) {
            this.belowThresholdTicks = 0;
            return;
        }
        double total = windowTotal();
        double share = total <= 0.0D ? 0.0D : categoryTotal(this.adaptedCategory) / total;
        if (share < DOMINANCE_THRESHOLD) {
            this.belowThresholdTicks++;
            if (this.belowThresholdTicks >= DECAY_INTERVAL_TICKS) {
                this.stacks--;
                this.belowThresholdTicks = 0;
                if (this.stacks <= 0) {
                    this.stacks = 0;
                    this.adaptedCategory = DamageCategory.NONE;
                }
            }
        } else {
            this.belowThresholdTicks = 0;
        }
    }

    public void reset() {
        this.samples.clear();
        this.adaptedCategory = DamageCategory.NONE;
        this.stacks = 0;
        this.lastGainTick = Long.MIN_VALUE;
        this.belowThresholdTicks = 0;
    }

    /** 单字节同步：高 2 bit 是类别 ordinal，低 2 bit 是层数。 */
    public int packSyncCode() {
        return ((this.adaptedCategory.ordinal() & 0x3) << 2) | (this.stacks & 0x3);
    }

    public static DamageCategory unpackCategory(int code) {
        int ordinal = (code >>> 2) & 0x3;
        return DamageCategory.values()[ordinal];
    }

    public static int unpackStacks(int code) {
        return code & 0x3;
    }

    private void prune(long tick) {
        this.samples.removeIf(sample -> tick - sample.tick() > WINDOW_TICKS);
    }

    private boolean gainReady(long tick) {
        return this.lastGainTick == Long.MIN_VALUE
                || tick - this.lastGainTick >= GAIN_COOLDOWN_TICKS;
    }

    private double windowTotal() {
        double total = 0.0D;
        for (Sample sample : this.samples) {
            total += sample.damage();
        }
        return total;
    }

    private double categoryTotal(DamageCategory category) {
        double total = 0.0D;
        for (Sample sample : this.samples) {
            if (sample.category() == category) {
                total += sample.damage();
            }
        }
        return total;
    }

    private double dominantShare(DamageCategory category) {
        double total = windowTotal();
        return total <= 0.0D ? 0.0D : categoryTotal(category) / total;
    }

    private DamageCategory dominantCategory() {
        DamageCategory best = null;
        double bestDamage = 0.0D;
        for (DamageCategory category : List.of(DamageCategory.MELEE,
                DamageCategory.RANGED, DamageCategory.MAGIC)) {
            double damage = categoryTotal(category);
            if (damage > bestDamage) {
                best = category;
                bestDamage = damage;
            }
        }
        return best;
    }
}
