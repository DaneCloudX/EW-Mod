package com.ew.ew.spell;

import com.ew.ew.config.EWConfig;

/**
 * 代价公式：纯函数，不碰任何状态。
 *
 * <p>抽成纯函数是为了能单独算、单独测 —— 客户端要用它做「本次消耗」预览，
 * 服务端要用它做真实扣费，两边必须是同一套数字，否则 HUD 会骗人。
 */
public final class SpellCost {

    public static double castMana(SpellDef def, SpellTier tier, double maxMana) {
        return tier == SpellTier.BLACK ? maxMana : mana(def, tier);
    }

    public static double castSanity(SpellDef def, SpellTier tier) {
        return tier == SpellTier.BLACK ? 10.0D : sanity(def, tier);
    }

    public static double overdraft(double deficit, double maxMana) {
        return CastRules.loss(deficit, maxMana, EWConfig.safe(EWConfig.OVERDRAFT_SANITY_PER_MANA_PERCENT));
    }

    public static boolean payable(double sanity, double loss) {
        return CastRules.payable(sanity, loss, EWConfig.safe(EWConfig.OVERDRAFT_MIN_SANITY),
                EWConfig.safe(EWConfig.OVERDRAFT_SINGLE_CAST_CAP));
    }

    /** 最终蓝耗（向上取整到整点，避免 13.97 这种数字出现在 HUD 上）。 */
    public static double mana(SpellDef def, SpellTier tier) {
        double cost = def.baseCost() * tier.costMul() * scale(EWConfig.CAST_COST_SCALE);
        return Math.max(0.0D, Math.ceil(cost));
    }

    /** 这一档的理智反噬（不含透支）。 */
    public static double sanity(SpellDef def, SpellTier tier) {
        return Math.max(0.0D, tier.sanityCost() * scale(EWConfig.CAST_SANITY_SCALE));
    }

    /** 蓄力修正的伤害倍率。 */
    public static final float CHARGE_DAMAGE_MUL = 1.6F;
    /** 蓄力修正的前摇倍率。 */
    public static final int CHARGE_TIME_MUL = 2;
    /** 范围修正的半径倍率。 */
    public static final double AREA_RADIUS_MUL = 1.6D;
    /** 持续修正的时长倍率。 */
    public static final int PERSIST_TIME_MUL = 2;
    /** 击退修正额外给的速度。 */
    public static final double KNOCKBACK_BONUS = 0.55D;
    /** 吸血修正按伤害比例回血。 */
    public static final double LIFESTEAL_RATIO = 0.35D;
    /** 延迟修正把整发法术推后多少 tick。 */
    public static final int DELAY_TICKS = 20;
    /** 穿透修正能再穿几个目标。 */
    public static final int PIERCE_COUNT = 2;
    /** 分裂修正一次打几发。 */
    public static final int SPLIT_COUNT = 3;
    /** 分裂的扇形张角（度）。 */
    public static final double SPLIT_SPREAD_DEG = 12.0D;

    /** 这一档的伤害。带蓄力修正时按倍率放大。 */
    public static float damage(SpellDef def, SpellTier tier) {
        float base = (float) (def.baseDamage() * tier.damageMul() * scale(EWConfig.CAST_DAMAGE_SCALE));
        return def.has(SpellDef.Modifier.CHARGE) ? base * CHARGE_DAMAGE_MUL : base;
    }

    /** 击退强度（直接写进 deltaMovement 的初速度）。 */
    public static double knockback(SpellDef def, SpellTier tier) {
        double base = def.knockback() * Math.sqrt(tier.damageMul());
        return def.has(SpellDef.Modifier.KNOCKBACK) ? base + KNOCKBACK_BONUS : base;
    }

    /** 实际生效的半径（范围修正放大）。 */
    public static double radius(SpellDef def) {
        double r = def.radius() > 0 ? def.radius() : switch (def.form()) {
            case ARRAY -> 4.0D;
            case WAVE -> 0.45D;
            default -> 0.0D;
        };
        return def.has(SpellDef.Modifier.AREA) ? r * AREA_RADIUS_MUL : r;
    }

    /** 实际生效的时长（持续修正翻倍）。 */
    public static int duration(SpellDef def) {
        int d = def.durationTicks();
        return def.has(SpellDef.Modifier.PERSIST) ? d * PERSIST_TIME_MUL : d;
    }

    /** 实际前摇（蓄力修正翻倍）。 */
    public static int castTime(SpellDef def, int baseTicks) {
        return def.has(SpellDef.Modifier.CHARGE) ? baseTicks * CHARGE_TIME_MUL : baseTicks;
    }

    private static double scale(net.neoforged.neoforge.common.ModConfigSpec.DoubleValue value) {
        return EWConfig.safe(value);
    }

    private SpellCost() {
    }
}
