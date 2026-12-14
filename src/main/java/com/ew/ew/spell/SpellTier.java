package com.ew.ew.spell;

import net.minecraft.util.Mth;

/**
 * 施法阶级：不是法术的固有属性，而是**施法时选择的档位**。
 *
 * <p>每一档给出四个数与一个颜色：
 * <ul>
 *   <li>{@code damageMul} —— 效果倍率；</li>
 *   <li>{@code costMul} —— 蓝耗倍率；</li>
 *   <li>{@code sanityCost} —— 这一档的反噬（理智）；</li>
 *   <li>{@code minHoldTicks} —— <b>不再参与计时</b>。前摇现在由
 *       {@link RuneSchedule} 的法阵绘制时长决定（「法阵画多久，前摇就多久」）。
 *       这个字段留在档位表里作为历史数据，改前摇请改 RuneSchedule；</li>
 *   <li>{@code color} —— 阵法颜色，也是 HUD 上档位文字的颜色。</li>
 * </ul>
 *
 * <p><b>关键约束：{@code damageMul / costMul} 必须单调递减。</b>
 * 也就是「单位蓝效率」随阶级下降 —— 高阶不划算，它买的是范围、控制、穿透这些
 * 「一次解决一个问题」的能力。如果高阶更划算，玩家永远只打最高档，档位选择立刻退化成装饰。
 *
 * <p>阶段 1 只开放到紫（{@code [cast] tierMax = 2}），上面几档的表已经填好，
 * 改一个配置数字就能放开。
 */
public enum SpellTier {

    WHITE("white", 1.00F, 1.0F, 0.0D, 1, 0xF2F2F2),
    BLUE("blue", 1.45F, 1.6F, 0.0D, 5, 0x4A79C8),
    PURPLE("purple", 2.00F, 2.6F, 0.3D, 10, 0x8A5AC8),
    ORANGE("orange", 2.70F, 4.2F, 0.8D, 16, 0xD08A3C),
    RED("red", 3.60F, 6.6F, 2.0D, 24, 0xC43A3A),
    GOLD("gold", 4.80F, 10.5F, 5.0D, 32, 0xD4B24A),
    BLACK("black", 6.40F, 17.0F, 10.0D, 40, 0x101014);

    private final String id;
    private final float damageMul;
    private final float costMul;
    private final double sanityCost;
    private final int minHoldTicks;
    private final int color;

    SpellTier(String id, float damageMul, float costMul, double sanityCost, int minHoldTicks, int color) {
        this.id = id;
        this.damageMul = damageMul;
        this.costMul = costMul;
        this.sanityCost = sanityCost;
        this.minHoldTicks = minHoldTicks;
        this.color = color;
    }

    public String id() {
        return id;
    }

    public float damageMul() {
        return damageMul;
    }

    public float costMul() {
        return costMul;
    }

    public double sanityCost() {
        return sanityCost;
    }

    public int minHoldTicks() {
        return minHoldTicks;
    }

    /** 0xRRGGBB，给阵法粒子和 HUD 文字用。 */
    public int color() {
        return color;
    }

    /** 翻译键，例如 {@code ew.tier.purple}。 */
    public String translationKey() {
        return "ew.tier." + id;
    }

    public static int count() {
        return values().length;
    }

    /** 越界不抛异常，夹到合法区间（网络包来自客户端，必须当作不可信输入）。 */
    public static SpellTier byIndex(int index) {
        return values()[Mth.clamp(index, 0, values().length - 1)];
    }
}
