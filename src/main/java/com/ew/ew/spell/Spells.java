package com.ew.ew.spell;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * 阶段 1 内置的构式表。
 *
 * <p>五个构式覆盖四种形态，并且刻意分成「四种完全不同的用法」而不是五个伤害不同的火球：
 * <table border="1">
 *   <tr><th>槽</th><th>构式</th><th>形态</th><th>用途</th></tr>
 *   <tr><td>0</td><td>雷鸣冲击</td><td>波（射线穿透）</td><td>被围时推开一条线</td></tr>
 *   <tr><td>1</td><td>奥术飞弹</td><td>弹丸</td><td>平A，最便宜的远程</td></tr>
 *   <tr><td>2</td><td>火焰连弹</td><td>弹丸（连发）</td><td>贴脸爆发 + 点燃</td></tr>
 *   <tr><td>3</td><td>冰霜领域</td><td>阵法（以自身为圆心）</td><td>控场</td></tr>
 *   <tr><td>4</td><td>圣光护盾</td><td>自身</td><td>用蓝换血</td></tr>
 * </table>
 *
 * <p>蓝耗都能用公式验算，例如火焰连弹白档：
 * <pre>
 * 6.0（伤害） x 1.05（火） x 1.00（弹丸） x (1 + 0.30 连发) = 8.19 -> 9
 * </pre>
 */
public final class Spells {

    /** 槽 0：雷鸣冲击 —— 波形态，线上所有目标吃伤害 + 击退。 */
    public static final SpellDef THUNDER_CLAP = new SpellDef(
            "ew:thunder_clap",
            SpellDef.Intent.DAMAGE,
            SpellDef.Element.THUNDER,
            SpellDef.Form.WAVE,
            List.of(SpellDef.Modifier.KNOCKBACK),
            1, 2,
            3.0F,       // baseDamage
            4,          // castTimeKicks
            30,         // cooldown
            24.0D,      // range
            0.55D,      // knockback（直接写进 deltaMovement）
            0.0D,       // radius（0 = 单点/线段）
            0);         // durationTicks（0 = 瞬发）

    /** 槽 1：奥术飞弹 —— 无元素无修正，用来标定蓝耗公式。 */
    public static final SpellDef ARC_BOLT = new SpellDef(
            "ew:arc_bolt",
            SpellDef.Intent.DAMAGE,
            SpellDef.Element.NONE,
            SpellDef.Form.PROJECTILE,
            List.of(),
            0, 1,
            4.0F,
            3,
            16,
            26.0D,
            0.25D,
            0.0D,
            0);

    /** 槽 2：火焰连弹 —— 三发齐射，命中点燃。 */
    public static final SpellDef FLAME_BARRAGE = new SpellDef(
            "ew:flame_barrage",
            SpellDef.Intent.DAMAGE,
            SpellDef.Element.FIRE,
            SpellDef.Form.PROJECTILE,
            List.of(SpellDef.Modifier.RAPID),
            0, 2,
            3.5F,
            4,
            24,
            20.0D,
            0.30D,
            0.0D,
            60);        // 点燃 3 秒

    /** 槽 3：冰霜领域 —— 以自身为圆心，伤害 + 减速，持续 8 秒的效果直接挂在目标身上。 */
    public static final SpellDef FROST_FIELD = new SpellDef(
            "ew:frost_field",
            SpellDef.Intent.CONTROL,
            SpellDef.Element.ICE,
            SpellDef.Form.ARRAY,
            List.of(SpellDef.Modifier.PERSIST),
            1, 2,
            2.4F,
            6,
            40,
            0.0D,
            0.0D,
            6.0D,       // radius
            160);       // 减速 8 秒

    /** 槽 4：圣光护盾 —— 自身形态，给吸收生命。 */
    public static final SpellDef AEGIS = new SpellDef(
            "ew:aegis",
            SpellDef.Intent.BUFF,
            SpellDef.Element.HOLY,
            SpellDef.Form.SELF,
            List.of(SpellDef.Modifier.PERSIST),
            0, 2,
            4.0F,       // 这里当「护盾强度」用：4.0 x 倍率 点吸收
            3,
            30,
            0.0D,
            0.0D,
            0.0D,
            160);       // 护盾持续 8 秒


    /**
     * 测试构式：专门用来看七档法阵。
     *
     * <p>无伤害、无冷却、蓝耗极低，tier 0~6 全开。
     * 配合 debug 的 castTimeScale 可以在几秒内看完 60 秒的黑档法阵。
     */
    public static final SpellDef TEST_RUNE = new SpellDef(
            "ew:test_rune",
            SpellDef.Intent.BUFF,
            SpellDef.Element.NONE,
            SpellDef.Form.SELF,
            List.of(),
            0, 6,
            0.0F,
            0,
            0,
            0.0D,
            0.0D,
            0.0D,
            0);

    public static final List<SpellDef> ALL = List.of(
            TEST_RUNE, THUNDER_CLAP, ARC_BOLT, FLAME_BARRAGE, FROST_FIELD, AEGIS);

    /** 按法术槽取构式；槽位越界返回 null（客户端发来的槽位不可信）。 */
    public static @Nullable SpellDef bySlot(int slot) {
        return slot >= 0 && slot < ALL.size() ? ALL.get(slot) : null;
    }

    /** 按 id 取构式。客户端发来的是 id，服务端必须当作不可信输入校验。 */
    public static @Nullable SpellDef byId(String id) {
        if (id == null) {
            return null;
        }
        for (SpellDef def : ALL) {
            if (def.id().equals(id)) {
                return def;
            }
        }
        return null;
    }

    public static int slotOf(SpellDef def) {
        return ALL.indexOf(def);
    }

    private Spells() {
    }
}
