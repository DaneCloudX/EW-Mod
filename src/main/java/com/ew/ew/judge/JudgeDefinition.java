package com.ew.ew.judge;

import java.util.List;
import java.util.Map;

/**
 * 一条「判定」的定义。
 *
 * <p>判定 = 触发器 + 条件 + 效果，本质是强化版附魔，但**能读世界状态**——
 * 这是它和附魔唯一的价值差：读理智、读蓝量、读「刚放过法术」这些附魔永远看不到的东西。
 *
 * <p>结构上的硬约定（来自阶段 3 定稿）：
 * <ul>
 *   <li><b>物品上不存任何东西</b>：没有组件、没有 NBT、没有种子。
 *       同名物品的判定必然相同——这是结构保证，不是约定，老存档自动获得</li>
 *   <li><b>判定效果永不写回物品栈组件</b>（属性修饰符 / 最大耐久 / 工具）
 *       一写就会让检测台的读数变化，「同一物品同一分」当场失效</li>
 * </ul>
 *
 * @param id            命名空间 id，永不改名（同时是翻译键和 dump 的键）
 * @param trigger       触发器类型：on_hit / on_crit / on_low_hp / on_cast
 * @param conditions    条件列表，**AND** 关系；空列表 = 无条件
 * @param effects       效果列表，按声明顺序执行
 * @param cooldownTicks 冷却，按（玩家，判定）计，不按物品计
 * @param priority      求值顺序；同值按 id 字典序兜底，保证 dump 可 diff
 * @param cost          代价类型。本批恒 none，字段存在只为将来不破坏旧文件
 * @param hint          模糊文案（物品提示用）
 * @param text          完整条件（检测台用）
 */
public record JudgeDefinition(
        String id,
        Trigger trigger,
        List<Condition> conditions,
        List<Effect> effects,
        int cooldownTicks,
        int priority,
        Cost cost,
        String hint,
        String text) {

    /** 触发器。本批只注册这四个；设计清单里另外三个（on_block / on_tick / on_kill）先不认。 */
    public enum Trigger {
        ON_HIT("on_hit"),
        ON_CRIT("on_crit"),
        ON_LOW_HP("on_low_hp"),
        ON_CAST("on_cast");

        private final String key;

        Trigger(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        public static Trigger byKey(String key) {
            for (Trigger t : values()) {
                if (t.key.equals(key)) {
                    return t;
                }
            }
            return null;
        }
    }

    /** 代价类型。本批只有 none——代价来自条件本身，不靠扣资源。 */
    public enum Cost {
        NONE("none"),
        DURABILITY("durability"),
        SANITY("sanity");

        private final String key;

        Cost(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        public static Cost byKey(String key) {
            for (Cost c : values()) {
                if (c.key.equals(key)) {
                    return c;
                }
            }
            return null;
        }
    }

    /**
     * 一个条件。
     *
     * @param type  条件类型：entity_type / self_hp_ratio / sanity_below / on_cast_window
     * @param params 参数，代码只认类型不认数值，数值全在 JSON 里
     */
    public record Condition(String type, Map<String, Object> params) {
    }

    /**
     * 一个效果。
     *
     * @param type   效果类型：bonus_damage / knockback / absorption / ignite
     * @param params 参数
     */
    public record Effect(String type, Map<String, Object> params) {
    }

    // ---- 参数读取小工具：缺字段一律返回默认值，不抛异常

    public static double num(Map<String, Object> params, String key, double fallback) {
        Object v = params == null ? null : params.get(key);
        return v instanceof Number n ? n.doubleValue() : fallback;
    }

    public static int intNum(Map<String, Object> params, String key, int fallback) {
        Object v = params == null ? null : params.get(key);
        return v instanceof Number n ? n.intValue() : fallback;
    }

    public static String str(Map<String, Object> params, String key, String fallback) {
        Object v = params == null ? null : params.get(key);
        return v instanceof String s ? s : fallback;
    }
}
