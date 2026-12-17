package com.ew.ew.enemy;

import java.util.EnumMap;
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
        M7_ARCHER("m7_archer", true);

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
        ARCHER_AIM;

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
            return this == CAST_NORMAL || this == CAST_OVERDRAFT;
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

    /** 调试命令 / 英文补全用的六个可刷 id。 */
    public static java.util.List<String> playableIds() {
        java.util.List<String> ids = new java.util.ArrayList<>();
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
