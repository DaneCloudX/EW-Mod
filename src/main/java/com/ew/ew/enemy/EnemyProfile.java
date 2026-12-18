package com.ew.ew.enemy;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * S26.1 首发试手小怪的数据表。
 *
 * <p>这个类刻意**不引用任何 Minecraft 类**：数值、阶位、动作参数都是纯 Java，
 * 既能被实体 / AI 读取，也能在普通 JUnit 里直接断言。具体怎么把这些数字变成动作，
 * 在 {@link EnemyBrain}（状态机）和 {@link TrialHumanoid}（实体）里。
 */
public final class EnemyProfile {

    /**
     * S26.2 的八只试手小怪（M5 圣典辅策体 / M7 Relc 观测长弓手在本轮实装）。
     *
     * <p>只有 {@link #implemented()} 为 {@code true} 的种类能通过调试命令刷出。
     */
    public enum EnemyKind {
        M1_FERAL("m1_feral", true),
        M1_DISGUISED("m1_disguised", true),
        M2_HEAVY("m2_heavy", true),
        M2_OPPORTUNIST("m2_opportunist", true),
        M4_CASTER("m4_caster", true),
        M4_OVERDRAFT("m4_overdraft", true),
        /** 圣典辅策体：双光丝（金白护盾 / 青蓝回蓝）。 */
        M5_SUPPORT("m5_support", true),
        /** Relc 观测长弓手：纯精神力 0 的物理长弓。 */
        M7_ARCHER("m7_archer", true),
        /** S27 长剑监察体：正面举剑格挡，绕背 / 收招期才有完整输出窗口。 */
        M13_WARDEN("m13_warden", true),
        /** S27 Relc 速袭试验体：0 MP 人造人，侧滑切入后二连短斩。 */
        M3_STRIKER("m3_striker", true),
        /** S27 投机者壳·空弦：M7 的假锁 / 真锁混淆变体，0 MP 人造人。 */
        M7_EMPTY_STRING("m7_empty_string", true),
        /** S27 静默病患：非敌对、绝不主动索敌，误伤由房间结算有限惩罚。 */
        PASSIVE_PATIENT("passive_patient", true),
        /** S28 蚀理信徒：低垂镰刀追击，命中削 8 点理智。 */
        M6_ERODER("m6_eroder", true),
        /** S28 毁灭者壳·虚刃狂信徒：M6 的 10% 混淆变体，16t 广域重斩。 */
        M6_HOLLOW("m6_hollow", true),
        /** S28 信仰者壳·受难者：单束供能施法体，死亡时断链反噬。 */
        M9_SUFFERER("m9_sufferer", true),
        /** S29 毁灭者壳·崩解者：M11 白名单破拆重型精英。 */
        M10_BREAKER("m10_breaker", true),
        /** S29 投机者壳·拾取者：抢夺场地临时资源并限时强化。 */
        M11_SCAVENGER("m11_scavenger", true),
        /** S30 沉思者壳·解析者：紫阶自适应解析护法的 M8 首领前哨。 */
        M8_ANALYZER("m8_analyzer", true),
        /** S31 第一幕压轴 Boss B1：Relc 终端仲裁机（三重模块 + 自适应解析护甲）。 */
        B1_ARBITER("b1_arbiter", true),
        /** S31 第一幕压轴 Boss B2：幻信仰·无声祷告者（断供献祭与双结局）。 */
        B2_PRAYER("b2_prayer", true);

        private final String id;
        private final boolean implemented;

        EnemyKind(String id, boolean implemented) {
            this.id = id;
            this.implemented = implemented;
        }

        /** 命令 / NBT / 同步字符串用的稳定 id（不带 {@code ew:} 前缀）。 */
        public String id() {
            return id;
        }

        public boolean implemented() {
            return implemented;
        }

        public boolean isCaster() {
            return this == M4_CASTER || this == M4_OVERDRAFT;
        }

        public boolean isRelcAutomaton() {
            return this == M2_HEAVY || this == M2_OPPORTUNIST;
        }

        /** 世界观里的 0 MP 人造人；M3 纤瘦，不参与 M2 专属的 1.22x 体型放大。 */
        public boolean isZeroManaAutomaton() {
            return this == M2_HEAVY || this == M2_OPPORTUNIST || this == M3_STRIKER
                    || this == M7_ARCHER || this == M7_EMPTY_STRING || this == B1_ARBITER;
        }

        /** S31 两名第一幕压轴多阶段 Boss。 */
        public boolean isBoss() {
            return this == B1_ARBITER || this == B2_PRAYER;
        }

        /** 非敌对被动人形：不计入敌对存活数，也不主动索敌。 */
        public boolean isPassive() {
            return this == PASSIVE_PATIENT;
        }

        public boolean isFeral() {
            return this == M1_FERAL;
        }

        /** 不认识的名字回退成伪装体；这样坏存档不会在渲染线程炸掉。 */
        public static EnemyKind byId(String raw) {
            if (raw != null) {
                for (EnemyKind kind : values()) {
                    if (kind.id.equals(raw)) {
                        return kind;
                    }
                }
            }
            return M1_DISGUISED;
        }
    }

    /**
     * 同步给客户端的动作姿态。客户端只按这个枚举 + 姿态年龄做插值，不跑 AI。
     */
    public enum CombatPose {
        IDLE,
        FERAL_CHARGE,
        DISGUISED_STALK,
        HEAVY_DRAG,
        HEAVY_WINDUP,
        HEAVY_SLAM,
        OPPORTUNIST_READY,
        OPPORTUNIST_SWEEP,
        CAST_NORMAL,
        CAST_OVERDRAFT,
        /** 圣典辅策体：左手托书、右手引光丝，躯干微仰。 */
        SUPPORT_CHANT,
        /** 观测长弓手：身体后倾、双臂拉弓。 */
        ARCHER_AIM,
        /** 长剑监察体：举剑护住正面。 */
        WARDEN_GUARD,
        /** 长剑监察体：10t 长剑斩前摇。 */
        WARDEN_SLASH,
        /** 速袭试验体：机械侧滑切入。 */
        STRIKER_SIDESTEP,
        /** 速袭试验体：快速二连短斩。 */
        STRIKER_FLURRY,
        /** 空弦：直立拉弓，比真实 M7 的后倾瞄准多 10% 破绽。 */
        ARCHER_AIM_UPRIGHT,
        /** 静默病患：偶发缓慢踱步 / 静止看人的非敌对姿态。 */
        PATIENT_IDLE,
        /** M6 蚀理信徒：低垂镰刀追击。 */
        ERODER_STALK,
        /** M6 蚀理信徒：14t 蚀理镰斩前摇与出招。 */
        ERODER_SLASH,
        /** M6_HOLLOW：高举镰刀扛肩，10% 视觉破绽。 */
        HOLLOW_CARRY,
        /** M6_HOLLOW：16t ±80° 广域重斩前摇与出招。 */
        HOLLOW_CLEAVE,
        /** M9 受难者：蒙眼微弓背单束供能。 */
        SUFFERER_CHANNEL,
        /** M10 崩解者：重步持破拆重斧行进。 */
        BREAKER_STOMP,
        /** M10 崩解者：22t 霸体蓄力重砸。 */
        BREAKER_SLAM,
        /** M11 拾取者：低伏疾奔冲向场地未拾取临时资源点。 */
        SCAVENGER_SPRINT,
        /** M11 拾取者：10t 灵巧突刺斩击。 */
        SCAVENGER_STRIKE,
        /** M8 解析者：紫阶解析施法前摇。 */
        ANALYZER_CAST,
        /** B1 重刃模块：18t 霸体蓄力后的 ±75° 重斩 / P3 砸柱。 */
        ARBITER_HEAVY_SWEEP,
        /** B1 速袭模块：机械双响后的 3 段突进连斩。 */
        ARBITER_STRIKER_DASH,
        /** B1 长弓模块：折叠长弓的双拍锁定。 */
        ARBITER_BOW_LOCK,
        /** B1 P3 假前摇切招（8t，随后至少 12t 真前摇）。 */
        ARBITER_FEINT_SHIFT,
        /** B2 异化后的无差别狂暴冲锋。 */
        PRAYER_FERAL_RAMPAGE,
        /** B2 紫阶颂唱连射。 */
        PRAYER_CHANT,
        /** B2 20t 环形禁区预警。 */
        PRAYER_RING,
        /** B2 断供后的献祭祷告。 */
        PRAYER_SACRIFICE;

        public static CombatPose byName(String raw) {
            if (raw != null) {
                for (CombatPose pose : values()) {
                    if (pose.name().equals(raw)) {
                        return pose;
                    }
                }
            }
            return IDLE;
        }

        public boolean isCast() {
            return this == CAST_NORMAL || this == CAST_OVERDRAFT || this == ANALYZER_CAST
                    || this == PRAYER_CHANT || this == PRAYER_RING
                    || this == PRAYER_SACRIFICE;
        }
    }

    /**
     * 一只怪的全套数值。
     *
     * @param maxHealth          最大生命
     * @param moveSpeed          基础移动速度（原版属性值，约 0.2 = 慢走）
     * @param attackDamage       近战伤害
     * @param spellDamage        弹丸伤害
     * @param manaMax            精神力上限（0 = 人造人，永不施法）
     * @param manaStart          初始精神力
     * @param sanityMax          理智上限
     * @param tierCap            能施放的最高阶位（0 白 / 1 蓝 / 2 紫 …）
     * @param windupTicks        攻击前摇 tick 数
     * @param cooldownTicks      两次出手之间的硬冷却（后摇 + 等待）
     * @param reach              近战判定距离（格）
     * @param triggerRange       进入前摇 / 开始出手的距离（格）
     * @param castManaCost       每次施法的精神力价格
     * @param castRange          开始蓄力的最大距离（格）
     * @param manaRegenPerTick   每 tick 自然回复的精神力（只有正常施法体会回蓝）
     */
    public record Entry(
            EnemyKind kind,
            double maxHealth,
            double moveSpeed,
            double attackDamage,
            double spellDamage,
            double manaMax,
            double manaStart,
            double sanityMax,
            int tierCap,
            int windupTicks,
            int cooldownTicks,
            double reach,
            double triggerRange,
            double castManaCost,
            double castRange,
            double manaRegenPerTick
    ) {
        public boolean zeroMana() {
            return manaMax <= 0.0D;
        }
    }

    private static final Map<EnemyKind, Entry> BY_KIND = new EnumMap<>(EnemyKind.class);

    static {
        // M1_FERAL：快步追击 + 8 tick 直线扑击前摇（带矩形预警与霸体）+ 22 tick 扑空硬直。
        put(new Entry(EnemyKind.M1_FERAL, 32.0D, 0.31D, 5.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0,
                8, 22, 3.2D, 3.6D, 0.0D, 0.0D, 0.0D));
        // M1_DISGUISED：解除伪装有 10 tick 惊醒前摇；暴走后每刀带 7 tick 前摇与短手长 (2.1 格，短于玩家剑)。
        put(new Entry(EnemyKind.M1_DISGUISED, 28.0D, 0.16D, 4.0D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                10, 14, 2.1D, 4.5D, 0.0D, 0.0D, 0.0D));
        // M2_HEAVY：1.22x 重装体型 + 0.85 击退抗性 + 1.0 秒高举霸体前摇 + 1.0 秒砸地硬直。
        put(new Entry(EnemyKind.M2_HEAVY, 60.0D, 0.18D, 14.0D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                20, 34, 3.5D, 3.3D, 0.0D, 0.0D, 0.0D));
        // M2_OPPORTUNIST：同 1.22x 体型保持真假难辨，0.45 抗性，10 tick 扭腰预警 + 第 10 tick 横扫 + 6 tick 后撤。
        put(new Entry(EnemyKind.M2_OPPORTUNIST, 45.0D, 0.26D, 8.0D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                16, 34, 3.2D, 5.0D, 0.0D, 0.0D, 0.0D));
        // M4_CASTER：纯精神力稳健型，拉扯优先于施法、无霸体可贴脸打断、单发 3.0 伤。
        put(new Entry(EnemyKind.M4_CASTER, 32.0D, 0.22D, 0.0D, 3.0D, 100.0D, 100.0D, 100.0D, 1,
                20, 28, 0.0D, 0.0D, 25.0D, 16.0D, 0.5D));
        // M4_OVERDRAFT：高压疯魔型，伤害更高 (4.5) + 命中扣 2% 理智 + 半霸体前摇。
        // 30/100 起手、单次耗蓝 70、2.0 秒节奏（20 前摇 + 20 冷却）：
        // - 无 M5 时：首发缺口 40 → -4.0% 理智；之后每发缺口 70 → -7.0% 理智，第 15 发（约 30 秒）烧干原地异化；
        // - 有 M5 供能时（30 MP/s = 每轮补 60 MP）：缺口压到 10 → 每发仅 -1.0% 理智（延缓约 7 倍），
        //   打掉 M5 后异化速度立刻暴涨 7 倍！
        put(new Entry(EnemyKind.M4_OVERDRAFT, 32.0D, 0.22D, 0.0D, 4.5D, 100.0D, 30.0D, 100.0D, 1,
                20, 20, 0.0D, 0.0D, 70.0D, 16.0D, 0.0D));
        // M5_SUPPORT：圣典辅策体。主手发光圣典，血量 40、移速 0.22；近战打断会断线并 40 tick 恢复。
        put(new Entry(EnemyKind.M5_SUPPORT, 40.0D, 0.22D, 3.0D, 2.0D, 100.0D, 100.0D, 100.0D, 1,
                20, 40, 2.2D, 0.0D, 30.0D, 14.0D, 0.3D));
        // M7_ARCHER：Relc 观测长弓手。世界观硬约束：人造人 0 精神力，manaMax/Start/Regen 全为 0，
        // 不可施法、不可透支、不可被回蓝光丝影响。物理长弓伤害 10.0、射程 22 格。
        put(new Entry(EnemyKind.M7_ARCHER, 28.0D, 0.27D, 10.0D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                15, 24, 2.0D, 0.0D, 0.0D, 22.0D, 0.0D));
        // S27 长剑监察体：36 HP / 0.24 移速 / 5.5 伤害 / 10t 前摇 / 20t 冷却 / 2.9 格剑长 / 2.55 格出剑触发（保证出招时目标在扇形内）。
        put(new Entry(EnemyKind.M13_WARDEN, 36.0D, 0.24D, 5.5D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                10, 20, 2.9D, 2.55D, 0.0D, 0.0D, 0.0D));
        // S27 Relc 速袭试验体：26 HP / 0.33 移速 / 4.5 伤害 / 12t 侧滑前摇 / 15t 喘息 / 2.65 格 / 3.6 格触发。
        put(new Entry(EnemyKind.M3_STRIKER, 26.0D, 0.33D, 4.5D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                12, 15, 2.65D, 3.6D, 0.0D, 0.0D, 0.0D));
        // S27 空弦：与 M7 同血量 / 移速 / 10.0 物理长弓伤害 / 22 格射程，0 MP 硬约束。
        put(new Entry(EnemyKind.M7_EMPTY_STRING, 28.0D, 0.27D, 10.0D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                15, 24, 2.0D, 0.0D, 0.0D, 22.0D, 0.0D));
        // S27 静默病患：24 HP / 0.14 慢步 / 0 伤害 / 0 攻击距离与触发距离，永远不主动出手。
        put(new Entry(EnemyKind.PASSIVE_PATIENT, 24.0D, 0.14D, 0.0D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                20, 40, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D));
        // S28 M6_ERODER：26 HP / 0.26 移速 / 3.0 伤害 / 14t 前摇 / 20t 冷却 / 2.8 格 / 2.45 格触发。
        put(new Entry(EnemyKind.M6_ERODER, 26.0D, 0.26D, 3.0D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                14, 20, 2.8D, 2.45D, 0.0D, 0.0D, 0.0D));
        // S28 M6_HOLLOW：32 HP / 0.28 移速 / 11.0 重斩 / 16t 前摇 / 26t 冷却 / 3.2 格 / 2.75 格触发。
        put(new Entry(EnemyKind.M6_HOLLOW, 32.0D, 0.28D, 11.0D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                16, 26, 3.2D, 2.75D, 0.0D, 0.0D, 0.0D));
        // S28 M9_SUFFERER：34 HP / 0.19 慢步 / 100 MP / 14 格供能；0 直接伤害。
        put(new Entry(EnemyKind.M9_SUFFERER, 34.0D, 0.19D, 0.0D, 0.0D, 100.0D, 100.0D, 100.0D, 1,
                20, 40, 0.0D, 0.0D, 0.0D, 14.0D, 0.5D));
        // S29 M10_BREAKER：68 HP / 0.20 移速 / 13.0 重砸 / 22t 前摇 / 30t 硬直 / 3.6 格剑长 / 3.2 格触发。
        put(new Entry(EnemyKind.M10_BREAKER, 68.0D, 0.20D, 13.0D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                22, 30, 3.6D, 3.2D, 0.0D, 0.0D, 0.0D));
        // S29 M11_SCAVENGER：28 HP / 0.34 移速 / 5.0 伤害 / 10t 前摇 / 16t 冷却 / 2.5 格 / 2.2 格触发。
        put(new Entry(EnemyKind.M11_SCAVENGER, 28.0D, 0.34D, 5.0D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                10, 16, 2.5D, 2.2D, 0.0D, 0.0D, 0.0D));
        // S30 M8_ANALYZER：56 HP / 0.22 移速 / 5.0 紫阶法术 / 120 MP / 紫阶 tier2 / 20t 前摇 / 24t 冷却。
        put(new Entry(EnemyKind.M8_ANALYZER, 56.0D, 0.22D, 0.0D, 5.0D, 120.0D, 120.0D, 100.0D, 2,
                20, 24, 0.0D, 0.0D, 30.0D, 16.0D, 0.6D));
        // S31 B1_ARBITER：260 HP / 0.23 移速 / 14.0 重刃 / 0 MP 人造人 / 18t 前摇 / 28t 冷却 / 4.2 格 / 3.6 格。
        put(new Entry(EnemyKind.B1_ARBITER, 260.0D, 0.23D, 14.0D, 0.0D, 0.0D, 0.0D, 100.0D, 0,
                18, 28, 4.2D, 3.6D, 0.0D, 22.0D, 0.0D));
        // S31 B2_PRAYER：240 HP / 0.20 移速 / 9.0 近战 / 6.5 紫阶法术 / 160 MP / 20t 前摇 / 24t 冷却。
        put(new Entry(EnemyKind.B2_PRAYER, 240.0D, 0.20D, 9.0D, 6.5D, 160.0D, 160.0D, 100.0D, 2,
                20, 24, 3.2D, 2.8D, 40.0D, 18.0D, 0.0D));
    }

    private static void put(Entry entry) {
        BY_KIND.put(entry.kind(), entry);
    }

    public static Entry of(EnemyKind kind) {
        Entry entry = BY_KIND.get(kind);
        if (entry == null) {
            throw new IllegalArgumentException("No enemy profile for " + kind);
        }
        return entry;
    }

    /**
     * S27 渐进混淆曲线：试炼前 20% 房间绝不出现混淆变体；随后按房间进度
     * 在 5% / 10% / 18% 之间抬升。纯函数，NaN 一律按 0% 保护。
     */
    public static double variantChance(double actProgress01) {
        if (Double.isNaN(actProgress01) || actProgress01 < 0.20D) {
            return 0.0D;
        }
        if (actProgress01 < 0.40D) {
            return 0.05D;
        }
        if (actProgress01 < 0.70D) {
            return 0.10D;
        }
        return 0.18D;
    }

    /**
     * 原型 → 同族混淆变体。没有变体的原型（含本来就是变体的种类）返回自身。
     */
    public static EnemyKind variantOf(EnemyKind prototype) {
        if (prototype == null) {
            return null;
        }
        return switch (prototype) {
            case M1_FERAL -> EnemyKind.M1_DISGUISED;
            case M2_HEAVY -> EnemyKind.M2_OPPORTUNIST;
            case M4_CASTER -> EnemyKind.M4_OVERDRAFT;
            case M7_ARCHER -> EnemyKind.M7_EMPTY_STRING;
            case M6_ERODER -> EnemyKind.M6_HOLLOW;
            default -> prototype;
        };
    }

    /**
     * S28：头顶名牌可见种类（纯映射，不依赖 Minecraft Component）。混淆体在显形前
     * 伪装成同一套原型，避免客户端名牌提前泄露身份。
     */
    public static EnemyKind displayKind(EnemyKind kind) {
        if (kind == null) {
            return EnemyKind.M1_DISGUISED;
        }
        return switch (kind) {
            case M1_DISGUISED -> EnemyKind.PASSIVE_PATIENT;
            case M7_EMPTY_STRING -> EnemyKind.M7_ARCHER;
            case M6_HOLLOW -> EnemyKind.M6_ERODER;
            default -> kind;
        };
    }

    /**
     * 按 {@link #variantChance(double)} 从基础刷怪表里选混淆变体。
     *
     * <p>约束：
     * <ul>
     *   <li>{@code actProgress01 < 0.70} 时每房最多替换 1 只；</li>
     *   <li>同一原型在房内数量 &gt;= 2 时至少留 1 只原版教学样本；</li>
     *   <li>同一原型只有 1 只时，只有 {@code actProgress01 >= 0.40} 才允许替换；</li>
     *   <li>用 SplitMix64（seed 驱动）选点，同 seed / 同输入 / 同进度必得同结果。</li>
     * </ul>
     *
     * @return 新的不可变列表；不修改调用方传入的 baseKinds
     */
    public static List<EnemyKind> applyVariantCurve(List<EnemyKind> baseKinds,
                                                    double actProgress01, long seed) {
        if (baseKinds == null || baseKinds.isEmpty()) {
            return List.of();
        }
        double chance = variantChance(actProgress01);
        List<EnemyKind> result = new ArrayList<>(baseKinds.size());
        if (chance <= 0.0D) {
            for (EnemyKind kind : baseKinds) {
                result.add(kind);
            }
            return List.copyOf(result);
        }

        int[] totals = new int[EnemyKind.values().length];
        for (EnemyKind kind : baseKinds) {
            if (kind != null) {
                totals[kind.ordinal()]++;
            }
        }

        int[] replaced = new int[totals.length];
        int replacedRoomTotal = 0;
        boolean early = actProgress01 < 0.70D;
        boolean singletonAllowed = actProgress01 >= 0.40D;
        SplitMix64 random = new SplitMix64(seed);
        for (EnemyKind kind : baseKinds) {
            if (kind == null) {
                result.add(null);
                continue;
            }
            EnemyKind variant = variantOf(kind);
            if (variant == kind) {
                result.add(kind);
                continue;
            }
            int count = totals[kind.ordinal()];
            if (count <= 1 && !singletonAllowed) {
                result.add(kind);
                continue;
            }
            // 同原型 >= 2 时至少保留一只。count==1 时不受这条保护。
            if (count > 1 && replaced[kind.ordinal()] >= count - 1) {
                result.add(kind);
                continue;
            }
            if (early && replacedRoomTotal >= 1) {
                result.add(kind);
                continue;
            }
            if (random.nextDouble() < chance) {
                result.add(variant);
                replaced[kind.ordinal()]++;
                replacedRoomTotal++;
            } else {
                result.add(kind);
            }
        }
        return List.copyOf(result);
    }

    /**
     * 固定、跨平台稳定的 SplitMix64。只用于变体抽签，不能改成 Random / hashCode。
     */
    private static final class SplitMix64 {
        private long state;

        SplitMix64(long seed) {
            this.state = seed;
        }

        long nextLong() {
            long z = (this.state += 0x9E3779B97F4A7C15L);
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }

        /** 53 位精度的 [0,1) 均匀数。 */
        double nextDouble() {
            return (nextLong() >>> 11) * 0x1.0P-53;
        }
    }

    /** 调试命令 / 英文补全用的全部已实装 id（S30 起为 18 种）。 */
    public static List<String> playableIds() {
        List<String> ids = new ArrayList<>();
        for (EnemyKind kind : EnemyKind.values()) {
            if (kind.implemented()) {
                ids.add(kind.id());
            }
        }
        return ids;
    }

    private EnemyProfile() {
    }
}
