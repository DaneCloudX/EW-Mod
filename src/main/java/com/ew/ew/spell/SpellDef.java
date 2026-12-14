package com.ew.ew.spell;

import java.util.List;

/**
 * 一个「构式」：意图 × 元素 × 形态 × 修正，再加上阶级区间和施法参数。
 *
 * <p>蓝色消耗**不是手写的**，而是从轴的取值算出来的（见 {@link #baseCost()}）。
 * 这样加内容不需要重算平衡，只要保证价格公式诚实。
 *
 * <p>「附加效果由元素决定」是这一层的核心简化：
 * 火 → 点燃、冰 → 减速、雷 → 击退、圣 → 护盾、影 → 抽理智、无 → 纯伤害。
 * 所以加一个构式只需要选一个元素，不需要再写一遍效果代码。
 *
 * <p>阶段 1 的构式直接写在 {@link Spells} 里；阶段 3 会搬到 {@code data/ew/spell/*.json}，
 * 这个 record 的结构就是那时候的 JSON 形状。
 */
public record SpellDef(
        String id,
        Intent intent,
        Element element,
        Form form,
        List<Modifier> modifiers,
        int tierMin,
        int tierMax,
        float baseDamage,
        int castTimeTicks,
        int cooldownTicks,
        double range,
        double knockback,
        double radius,
        int durationTicks) {

    /** 意图：这个法术想干什么。数字是基础蓝耗。 */
    public enum Intent {
        DAMAGE(6.0F),
        BUFF(8.0F),
        CONTROL(8.0F),
        DEBUFF(9.0F),
        BLINK(5.0F),
        CLEANSE(11.0F),
        SUMMON(16.0F),
        JUDGE(12.0F),
        REDEEM(24.0F);

        private final float baseCost;

        Intent(float baseCost) {
            this.baseCost = baseCost;
        }

        public float baseCost() {
            return baseCost;
        }
    }

    /** 元素：伤害类型、附加倾向、蓝耗系数。 */
    public enum Element {
        NONE(1.00F),
        FIRE(1.05F),
        ICE(1.10F),
        THUNDER(1.10F),
        SHADOW(1.15F),
        HOLY(1.15F);

        private final float mult;

        Element(float mult) {
            this.mult = mult;
        }

        public float mult() {
            return mult;
        }
    }

    /** 形态：瞄准方式、作用范围、蓝耗系数。 */
    public enum Form {
        PROJECTILE(1.00F),
        WAVE(1.15F),
        ARRAY(1.45F),
        AURA(1.35F),
        SELF(0.85F),
        ENCHANT(1.20F),
        SUMMON(2.00F);

        private final float mult;

        Form(float mult) {
            this.mult = mult;
        }

        public float mult() {
            return mult;
        }
    }

    /** 修正：加价买行为，叠加计算。 */
    /**
     * 修正符文。
     *
     * <h2>为什么有 {@code implemented} 这一列</h2>
     * 这套设计的卖点是「代价可信」。但早期版本的 10 个修正里，
     * 只有 {@link #RAPID} 真的被施法逻辑读取，其余九个**只加价不办事**——
     * 玩家摘掉那张符文会发现「价格降了、手感一样」。
     *
     * <p>所以：**没实现的修正不收钱**。等某个修正在执行层接上，把它标成 {@code true}，
     * 它才重新进入价格公式。这条规则比任何数值调整都重要。
     */
    public enum Modifier {
        //           加价    已实现
        RAPID(0.30F, true),       // 连发：三颗依次射出
        PIERCE(0.35F, true),      // 穿透：弹丸继续飞，最多再穿两个
        LIFESTEAL(0.40F, true),   // 吸血：按伤害比例回血
        KNOCKBACK(0.15F, true),   // 击退：额外推力
        DELAY(0.10F, true),       // 延迟：整发法术晚 20 tick 出手
        SPLIT(0.50F, true),       // 分裂：一次打三发扇形
        HOMING(0.45F, true),      // 追踪：弹丸自己找目标
        AREA(0.35F, true),        // 范围：半径 ×1.6
        PERSIST(0.40F, true),     // 持续：时长 ×2
        CHARGE(0.25F, true);      // 蓄力：前摇 ×2，伤害 ×1.6

        private final float surcharge;
        private final boolean implemented;

        Modifier(float surcharge, boolean implemented) {
            this.surcharge = surcharge;
            this.implemented = implemented;
        }

        public float surcharge() {
            return surcharge;
        }

        /** 执行层是否真的处理了这个修正。没处理的不许收钱。 */
        public boolean implemented() {
            return implemented;
        }
    }

    /**
     * 白档（未乘任何阶级倍率）的蓝耗。
     *
     * <pre>
     * baseCost = intent.baseCost x element.mult x form.mult x (1 + sum(modifier.surcharge))
     * </pre>
     */
    public float baseCost() {
        float mods = 1.0F;
        for (Modifier modifier : modifiers) {
            // 只对**真的会生效**的修正收费
            if (modifier.implemented()) {
                mods += modifier.surcharge();
            }
        }
        return intent.baseCost() * element.mult() * form.mult() * mods;
    }

    /** 声明了但执行层还没接的修正——用于启动时告警。 */
    public List<Modifier> pendingModifiers() {
        return modifiers.stream().filter(m -> !m.implemented()).toList();
    }

    /** 该档位是否在本构式的允许区间内。 */
    public boolean allowsTier(int tier) {
        return tier >= tierMin && tier <= tierMax;
    }

    public boolean has(Modifier modifier) {
        return modifiers.contains(modifier);
    }

    /** 这个构式要打几发（连发 = 3）。 */
    public int bolts() {
        return has(Modifier.RAPID) ? 3 : 1;
    }

    /** 翻译键，例如 {@code ew.spell.thunder_clap}。 */
    public String translationKey() {
        String key = id;
        int colon = key.indexOf(':');
        return "ew.spell." + (colon >= 0 ? key.substring(colon + 1) : key);
    }
}
