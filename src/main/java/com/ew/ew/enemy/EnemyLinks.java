package com.ew.ew.enemy;

import com.ew.ew.enemy.EnemyProfile.EnemyKind;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * S26.2 —— M5 圣典辅策体的「双光丝」纯逻辑（零 Minecraft 依赖，可直接单测）。
 *
 * <p>每只 M5 持有一个 {@link Board}（最多两条连接）。服务端每个 tick 把附近候选
 * （id / 种类 / 距离 / 视线 / 精神力上限 / 是否已异化）喂给 {@link Board#tick(List)}，
 * 它负责全部硬约束的裁定：
 *
 * <ul>
 *   <li>最多同时连接 2 名不同目标；</li>
 *   <li>{@link LinkType#SHIELD}（金白）：目标受到伤害 -25%，只给前排近战；</li>
 *   <li>{@link LinkType#MANA}（青蓝）：目标每秒 +30 MP（1.5 MP/tick），只给
 *       {@code manaMax > 0} 且未异化的 M4 施法者；</li>
 *   <li>同类光丝不叠加：{@link #shieldedDamage(double, int)} 与 {@link #manaPerTick(int)}
 *       对 1 条和 N 条连接返回同一份效果；</li>
 *   <li>禁止连 M5、禁止给 manaMax &lt;= 0 的 M2 / M7 人造人回蓝、禁止给已异化的 FERAL 回蓝；</li>
 *   <li>连接上限 12 格，超距立即断；视线被实体方块遮挡连续 12 tick 断；</li>
 *   <li>{@link #onDamaged()}：M5 受击立即断开全部连接并进入 40 tick 恢复冷却。</li>
 * </ul>
 */
public final class EnemyLinks {

    /** 光丝类型。字符串 {@code NONE} 也用于同步字段的「空槽」。 */
    public enum LinkType {
        NONE,
        SHIELD,
        MANA;

        public static LinkType byName(String raw) {
            if (raw != null) {
                for (LinkType type : values()) {
                    if (type.name().equals(raw)) {
                        return type;
                    }
                }
            }
            return NONE;
        }
    }

    public static final int MAX_LINKS = 2;
    /** 连接上限距离（格）。 */
    public static final double MAX_DISTANCE = 12.0D;
    /** 视线被实体方块连续遮挡多少 tick 后断线。 */
    public static final int HIDDEN_BREAK_TICKS = 12;
    /** M5 受击后的恢复冷却（tick）。 */
    public static final int RECOVERY_TICKS = 40;
    /** 护盾减伤比例 25%。 */
    public static final double SHIELD_DAMAGE_REDUCTION = 0.25D;
    /** 护盾后伤害倍率 0.75。 */
    public static final double SHIELD_DAMAGE_MULTIPLIER = 1.0D - SHIELD_DAMAGE_REDUCTION;
    /** 回蓝：每秒 30 MP。 */
    public static final double MANA_PER_SECOND = 30.0D;
    /** 回蓝：每 tick 1.5 MP（20 tick/s）。 */
    public static final double MANA_PER_TICK = MANA_PER_SECOND / 20.0D;
    /** S28 M9 受难者单束供能距离。 */
    public static final double SUFFERER_MAX_DISTANCE = 14.0D;
    /** S28 M9 每秒供能 50 MP。 */
    public static final double SUFFERER_MANA_PER_SECOND = 50.0D;
    /** S28 M9 每 tick 供能 2.5 MP。 */
    public static final double SUFFERER_MANA_PER_TICK = SUFFERER_MANA_PER_SECOND / 20.0D;
    /** S28 断链抽干 MP 后对施法体的理智冲击 35 点。 */
    public static final double SUFFERER_BACKLASH_SANITY_LOSS = 35.0D;

    /**
     * 候选目标快照（纯数值）。
     *
     * @param entityId        目标实体 id
     * @param kind            目标种类
     * @param distance        与 M5 的距离（格）
     * @param hasLineOfSight  当前是否没有实体方块遮挡
     * @param manaMax         目标的精神力上限（来自 {@link EnemyProfile.Entry#manaMax()}）
     * @param mutated         是否已异化
     */
    public record Candidate(int entityId, EnemyKind kind, double distance, boolean hasLineOfSight,
                            double manaMax, boolean mutated) {
    }

    /** 已建立的一条连接（不可变快照）。 */
    public record Link(int entityId, LinkType type, int hiddenTicks) {
    }

    private EnemyLinks() {
    }

    // ---------------------------------------------------------------- 资格摘要（单测可见）

    /** 护盾只给前排近战：重刃 / 投机者 / 伪装清醒体 / 异化体。 */
    public static boolean shieldEligible(Candidate candidate) {
        if (candidate == null || candidate.kind() == null) {
            return false;
        }
        return switch (candidate.kind()) {
            case M2_HEAVY, M2_OPPORTUNIST, M1_DISGUISED, M1_FERAL -> true;
            default -> false;
        };
    }

    /**
     * 回蓝只给真正有精神力上限、且未异化的 M4 施法者。
     * M2 / M7 Relc 人造人（manaMax = 0）、M1_FERAL / 已异化体、M5 一律不合法。
     */
    public static boolean manaEligible(Candidate candidate) {
        if (candidate == null || candidate.mutated()) {
            return false;
        }
        if (!(candidate.manaMax() > 0.0D) || !Double.isFinite(candidate.manaMax())) {
            return false;
        }
        return candidate.kind() == EnemyKind.M4_CASTER || candidate.kind() == EnemyKind.M4_OVERDRAFT;
    }

    private static boolean inRange(Candidate candidate, double maxDistance) {
        return Double.isFinite(candidate.distance())
                && candidate.distance() >= 0.0D
                && candidate.distance() <= maxDistance;
    }

    // ---------------------------------------------------------------- 效果（同类不叠加）

    /**
     * 护盾结算：无论目标身上挂了几条 SHIELD 连接，最终只乘一次 0.75。
     *
     * @param rawDamage        原始伤害
     * @param shieldLinkCount  指向该目标的 SHIELD 连接条数（0 = 没有护盾）
     */
    public static double shieldedDamage(double rawDamage, int shieldLinkCount) {
        if (shieldLinkCount <= 0) {
            return rawDamage;
        }
        return rawDamage * SHIELD_DAMAGE_MULTIPLIER;
    }

    /**
     * 回蓝结算：无论目标身上挂了几条 MANA 连接，每 tick 只回一份 1.5 MP。
     *
     * @param manaLinkCount 指向该目标的 MANA 连接条数（0 = 没有回蓝）
     */
    public static double manaPerTick(int manaLinkCount) {
        if (manaLinkCount <= 0) {
            return 0.0D;
        }
        return MANA_PER_TICK;
    }

    /** S28 M9 同类供能丝不叠加：任意正条数都只给一份 2.5 MP/t。 */
    public static double suffererManaPerTick(int suffererManaLinkCount) {
        return suffererManaLinkCount > 0 ? SUFFERER_MANA_PER_TICK : 0.0D;
    }

    // ---------------------------------------------------------------- 每只 M5 的连接板

    private static final class Slot {
        private final int entityId;
        private final LinkType type;
        private int hiddenTicks;

        private Slot(int entityId, LinkType type, int hiddenTicks) {
            this.entityId = entityId;
            this.type = type;
            this.hiddenTicks = hiddenTicks;
        }
    }

    /**
     * 一只 M5 的连接板（两条槽位：A / B）。纯状态机，不持有任何实体引用。
     */
    public static final class Board {

        private Slot a;
        private Slot b;
        private int recovery;
        private final int maxLinks;
        private final boolean allowShield;
        private final double maxDistance;
        private final int hiddenBreakTicks;
        private final boolean suffererMode;

        public Board() {
            this(MAX_LINKS, true, MAX_DISTANCE, HIDDEN_BREAK_TICKS, false);
        }

        private Board(int maxLinks, boolean allowShield, double maxDistance,
                      int hiddenBreakTicks, boolean suffererMode) {
            this.maxLinks = maxLinks;
            this.allowShield = allowShield;
            this.maxDistance = maxDistance;
            this.hiddenBreakTicks = hiddenBreakTicks;
            this.suffererMode = suffererMode;
        }

        /**
         * S28：M9 受难者的单束供能板。maxLinks=1、禁盾、14 格内且当 tick 有视线才维持；
         * 受击不会触发 M5 的 40t 断链冷却。
         */
        public static Board suffererBoard() {
            return new Board(1, false, SUFFERER_MAX_DISTANCE, 1, true);
        }

        public int recoveryTicks() {
            return recovery;
        }

        public boolean coolingDown() {
            return recovery > 0;
        }

        /** 当前连接（最多 2 条，顺序为槽 A、B）。 */
        public List<Link> links() {
            List<Link> out = new ArrayList<>(2);
            if (a != null) {
                out.add(new Link(a.entityId, a.type, a.hiddenTicks));
            }
            if (b != null) {
                out.add(new Link(b.entityId, b.type, b.hiddenTicks));
            }
            return List.copyOf(out);
        }

        public Link linkA() {
            return a == null ? null : new Link(a.entityId, a.type, a.hiddenTicks);
        }

        public Link linkB() {
            return b == null ? null : new Link(b.entityId, b.type, b.hiddenTicks);
        }

        public boolean hasLinkTo(int entityId) {
            return (a != null && a.entityId == entityId) || (b != null && b.entityId == entityId);
        }

        /** 立即清空连接（不进入冷却；切换种类 / 移除实体时使用）。 */
        public void clearLinks() {
            a = null;
            b = null;
        }

        /**
         * M5 受击打断：立刻断开全部光丝，并进入 40 tick 恢复冷却。
         *
         * @return 本次受击前是否存在连接
         */
        public boolean onDamaged() {
            boolean had = a != null || b != null;
            if (this.suffererMode) {
                // 受难者供能丝独立于 M5 的圣典体系：受击不断、不进入 40t 冷却。
                return had;
            }
            a = null;
            b = null;
            recovery = RECOVERY_TICKS;
            return had;
        }

        /**
         * 服务端每 tick 调用一次。
         *
         * @param candidates 附近候选快照（可以包含自己 / M5 / 不合格对象，会被过滤）
         */
        public void tick(List<Candidate> candidates) {
            if (recovery > 0) {
                recovery--;
                return;
            }
            List<Candidate> list = candidates == null ? List.of() : candidates;

            // 1. 维持 / 校验已有连接：目标消失、资格失效、超距（>12）立即断；
            //    视线被遮挡则累计 hiddenTicks，连续 12 tick 断。
            a = refresh(a, list);
            b = refresh(b, list);
            if (a == null && b != null) {
                a = b;
                b = null;
            }
            int free = this.maxLinks - (a == null ? 0 : 1) - (b == null ? 0 : 1);
            if (free == 0) {
                return;
            }

            // 2. 新连接候选（必须 12 格内、视线通畅、资格合法）。
            Set<Integer> linked = new HashSet<>();
            boolean hasShield = false;
            boolean hasMana = false;
            for (Slot slot : new Slot[]{a, b}) {
                if (slot != null) {
                    linked.add(slot.entityId);
                    hasShield |= slot.type == LinkType.SHIELD;
                    hasMana |= slot.type == LinkType.MANA;
                }
            }
            List<Candidate> shields = new ArrayList<>();
            List<Candidate> manas = new ArrayList<>();
            for (Candidate candidate : list) {
                if (candidate == null || linked.contains(candidate.entityId())) {
                    continue;
                }
                if (!inRangeForBoard(candidate) || !candidate.hasLineOfSight()) {
                    continue;
                }
                if (this.allowShield && shieldEligible(candidate)) {
                    shields.add(candidate);
                } else if (manaEligible(candidate)) {
                    manas.add(candidate);
                }
            }
            Comparator<Candidate> byDistance = Comparator
                    .comparingDouble(Candidate::distance)
                    .thenComparingInt(Candidate::entityId);
            shields.sort(byDistance);
            manas.sort(byDistance);

            // 3. 优先级：先保体系完整（若还没有护盾 → 最近近战；若还没有回蓝 → 最近施法者），
            //    空槽再按距离补更多护盾 / 回蓝。最多 2 个不同目标。
            List<Candidate> order = new ArrayList<>();
            if (this.allowShield && !hasShield && !shields.isEmpty()) {
                order.add(shields.get(0));
            }
            if (!hasMana && !manas.isEmpty()) {
                order.add(manas.get(0));
            }
            for (Candidate candidate : shields) {
                if (!order.contains(candidate)) {
                    order.add(candidate);
                }
            }
            for (Candidate candidate : manas) {
                if (!order.contains(candidate)) {
                    order.add(candidate);
                }
            }
            for (Candidate candidate : order) {
                if (free <= 0) {
                    break;
                }
                if (linked.contains(candidate.entityId())) {
                    continue;
                }
                Slot slot = new Slot(candidate.entityId,
                        manaEligible(candidate) ? LinkType.MANA : LinkType.SHIELD, 0);
                if (a == null) {
                    a = slot;
                } else {
                    b = slot;
                }
                linked.add(candidate.entityId());
                free--;
            }
        }

        private Slot refresh(Slot slot, List<Candidate> list) {
            if (slot == null) {
                return null;
            }
            Candidate found = null;
            for (Candidate candidate : list) {
                if (candidate != null && candidate.entityId() == slot.entityId) {
                    found = candidate;
                    break;
                }
            }
            if (found == null) {
                return null;
            }
            boolean stillEligible = slot.type == LinkType.SHIELD
                    ? this.allowShield && shieldEligible(found)
                    : manaEligible(found);
            if (!stillEligible || !inRangeForBoard(found)) {
                return null;
            }
            if (found.hasLineOfSight()) {
                slot.hiddenTicks = 0;
            } else {
                slot.hiddenTicks++;
                if (slot.hiddenTicks >= this.hiddenBreakTicks) {
                    return null;
                }
            }
            return slot;
        }

        private boolean inRangeForBoard(Candidate candidate) {
            return inRange(candidate, this.maxDistance);
        }
    }
}
