package com.ew.ew.trial;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * S28 独立跨房事件状态机（100% 纯 Java，零 Minecraft 依赖）。
 *
 * <p>它管理「事件房抉择 → 下一战斗房修正 → 清场后归零」的生命周期：
 * <ul>
 *   <li>不读写 {@link TrialRun#room()}、history、Gift，也不触碰 RunProfile / Overview；</li>
 *   <li>事件奖励先放 {@code pending}，只有显式 {@link #activateForNextCombat()} 才移入
 *       {@code active}；事件房本身不提前消耗；</li>
 *   <li>{@link #onCombatCleared()} 只清空 active，并返回这份 active 的额外清场 MP；</li>
 *   <li>同一事件同一局重复提交返回 alreadyResolved=true，不重复施加立即效果或叠乘。</li>
 * </ul>
 */
public final class RunEventState {

    /** S28 四类事件；id 是调试命令 / 文本展示用的稳定字符串。 */
    public enum EventKind {
        OVERDRAFT_CREDIT("overdraft", 2),
        ANOMALY_OBSERVATION("observe", 2),
        LAST_CAST("last_cast", 2),
        OBSERVATION_EXPERIMENT("experiment", 3);

        private final String id;
        private final int optionCount;

        EventKind(String id, int optionCount) {
            this.id = id;
            this.optionCount = optionCount;
        }

        public String id() {
            return id;
        }

        public int optionCount() {
            return optionCount;
        }

        /** 不认识的名字返回 null（调试命令据此失败，不悄悄回退成别的事件）。 */
        public static EventKind byId(String raw) {
            if (raw == null) {
                return null;
            }
            for (EventKind kind : values()) {
                if (kind.id.equals(raw)) {
                    return kind;
                }
            }
            return null;
        }

        public static EventKind byOrdinal(int ordinal) {
            EventKind[] values = values();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : null;
        }

        /** 确定性的四选一；同一 seed 永远同一事件，used by startInterlude。 */
        public static EventKind pickForSeed(long seed) {
            EventKind[] values = values();
            long mixed = mix(seed ^ 0x73A9C51D2E4B6F80L);
            return values[(int) Math.floorMod(mixed, values.length)];
        }
    }

    /**
     * 一次抉择对外携带的立即效果。纯数学，不直接触碰玩家：
     * manaGain 为 MP 增量，healthGain 为 HP 增量，sanityMultiplier 为当前理智倍率；
     * sanityCap 是可选上限（ANOMALY_OBSERVATION 的 65 点保证异常感知）。
     *
     * @param alreadyResolved true 表示这是重复提交，所有 immediate 效果应为空/中性
     * @param ambushFeralPending true 表示 LAST_CAST 选 A，需要房间刷半血 M1_FERAL
     */
    public record Resolution(
            EventKind kind,
            int optionIndex,
            double manaGain,
            double healthGain,
            double sanityMultiplier,
            double sanityCap,
            boolean alreadyResolved,
            boolean ambushFeralPending
    ) {
        public Resolution {
            sanityMultiplier = Double.isFinite(sanityMultiplier)
                    ? Math.max(0.0D, sanityMultiplier) : 1.0D;
            if (Double.isNaN(sanityCap)) {
                sanityCap = Double.POSITIVE_INFINITY;
            }
        }

        public boolean hasImmediateEffect() {
            return manaGain != 0.0D || healthGain != 0.0D || sanityMultiplier != 1.0D;
        }

        /** 按当前理智应用倍率与可选上限（仅算术，不含 PlayerStats clamp）。 */
        public double sanityAfter(double currentSanity) {
            if (!Double.isFinite(currentSanity)) {
                return currentSanity;
            }
            double value = Math.max(0.0D, currentSanity) * sanityMultiplier;
            if (Double.isFinite(sanityCap)) {
                value = Math.min(value, sanityCap);
            }
            return Math.max(0.0D, value);
        }

        public static Resolution noop(EventKind kind, int optionIndex, boolean alreadyResolved) {
            return new Resolution(kind, optionIndex, 0.0D, 0.0D, 1.0D,
                    Double.POSITIVE_INFINITY, alreadyResolved, false);
        }
    }

    /** 一份跨房修正。每次激活都整体替换 active，清场整体归零。 */
    private static final class Modifiers {
        float allDamageMult = 1.0F;
        float meleeDamageMult = 1.0F;
        float spellDamageMult = 1.0F;
        float incomingDamageMult = 1.0F;
        double extraManaRegenPerSec = 0.0D;
        double clearBonusMana = 0.0D;
        boolean forcedAnomalyReveal;

        boolean hasAny() {
            return allDamageMult != 1.0F || meleeDamageMult != 1.0F
                    || spellDamageMult != 1.0F || incomingDamageMult != 1.0F
                    || extraManaRegenPerSec != 0.0D || clearBonusMana != 0.0D
                    || forcedAnomalyReveal;
        }
    }

    private Modifiers pending = new Modifiers();
    private Modifiers active = new Modifiers();
    private final Set<EventKind> resolvedKinds = EnumSet.noneOf(EventKind.class);
    private EventKind offeredKind;
    private boolean interludeOffered;
    private boolean interludeActive;
    private boolean lastCastAmbushPending;

    // ------------------------------------------------------------ 生命周期

    public boolean interludeOffered() {
        return interludeOffered;
    }

    public boolean interludeActive() {
        return interludeActive;
    }

    /** 以 seed 确定性地开启事件房，并记录本局只插入一次的事件转场。 */
    public EventKind startInterlude(long seed) {
        return startEvent(EventKind.pickForSeed(seed));
    }

    /** 进入指定事件房。不清空此前已经 pending 的跨房修正（同局正常只发生一次）。 */
    public EventKind startEvent(EventKind kind) {
        Objects.requireNonNull(kind, "kind");
        if (this.offeredKind == kind) {
            // 幂等重入（调试重发 / 同 tick 双通知）：不抹掉已选 LAST_CAST A 的伏击 pending，
            // 也不把已经解决的事件重新激活；重复 resolve 仍由 resolvedKinds 拦成 no-op。
            if (!resolvedKinds.contains(kind)) {
                this.interludeOffered = true;
                this.interludeActive = true;
            }
            return kind;
        }
        this.offeredKind = kind;
        this.interludeOffered = true;
        this.interludeActive = true;
        this.lastCastAmbushPending = false;
        return kind;
    }

    public EventKind offeredKind() {
        return offeredKind;
    }

    public boolean isResolved(EventKind kind) {
        return kind != null && resolvedKinds.contains(kind);
    }

    /** LAST_CAST 选 A 后、击杀伏击者之前为 true。 */
    public boolean spawnAmbushFeral() {
        return lastCastAmbushPending;
    }

    /**
     * 提交一项事件抉择。重复提交（同 kind 已解决）只返回 alreadyResolved=true 的中性结果，
     * 不重复发立即资源、不重复叠乘 pending。
     */
    public Resolution resolveOption(EventKind kind, int optionIndex) {
        Objects.requireNonNull(kind, "kind");
        if (optionIndex < 0 || optionIndex >= kind.optionCount()) {
            throw new IllegalArgumentException("optionIndex " + optionIndex + " out of range for " + kind);
        }
        if (resolvedKinds.contains(kind)) {
            return Resolution.noop(kind, optionIndex, true);
        }
        // 纯逻辑单测 / 调试可直接 startEvent；若直接 resolve 也按该事件开启。
        if (this.offeredKind == null || this.offeredKind != kind) {
            startEvent(kind);
        }

        this.resolvedKinds.add(kind);
        this.interludeActive = false;
        double mana = 0.0D;
        double health = 0.0D;
        double sanityMult = 1.0D;
        double sanityCap = Double.POSITIVE_INFINITY;
        boolean ambush = false;

        switch (kind) {
            case OVERDRAFT_CREDIT -> {
                if (optionIndex == 0) {
                    mana = 60.0D;
                    sanityMult = 0.82D;
                    pending.allDamageMult = 1.20F;
                } else {
                    health = 4.0D;
                }
            }
            case ANOMALY_OBSERVATION -> {
                if (optionIndex == 0) {
                    sanityMult = 0.75D;
                    sanityCap = 65.0D;
                    pending.forcedAnomalyReveal = true;
                    pending.clearBonusMana = 35.0D;
                } else {
                    sanityMult = 1.15D;
                }
            }
            case LAST_CAST -> {
                if (optionIndex == 0) {
                    this.lastCastAmbushPending = true;
                    ambush = true;
                } else {
                    mana = 30.0D;
                    sanityMult = 1.10D;
                }
            }
            case OBSERVATION_EXPERIMENT -> {
                if (optionIndex == 0) {
                    pending.meleeDamageMult = 0.85F;
                    pending.spellDamageMult = 1.35F;
                    pending.extraManaRegenPerSec = 2.0D;
                } else if (optionIndex == 1) {
                    pending.meleeDamageMult = 1.35F;
                    pending.spellDamageMult = 0.85F;
                    pending.incomingDamageMult = 0.85F;
                } else {
                    health = 4.0D;
                }
            }
        }
        return new Resolution(kind, optionIndex, mana, health, sanityMult, sanityCap,
                false, ambush);
    }

    /**
     * LAST_CAST 选 A 的伏击击杀结算：立即 +6 HP，并写入下一战斗房 allDamageMult=1.30。
     * 重复调用返回 alreadyResolved=true 的中性结果，不重复治疗 / 叠乘。
     */
    public Resolution completeLastCastAmbush() {
        if (!lastCastAmbushPending) {
            return Resolution.noop(EventKind.LAST_CAST, 0, true);
        }
        lastCastAmbushPending = false;
        pending.allDamageMult = 1.30F;
        return new Resolution(EventKind.LAST_CAST, 0, 0.0D, 6.0D, 1.0D,
                Double.POSITIVE_INFINITY, false, false);
    }

    /**
     * 事件房离开 / 下一次进入战斗房时调用。只有 pending 有内容才转移，且不会把
     * 已 active 的修正覆盖成中性；事件未解决时也绝不提前消耗 pending。
     */
    public boolean activateForNextCombat() {
        if (this.interludeActive || !this.pending.hasAny()) {
            return false;
        }
        this.active = this.pending;
        this.pending = new Modifiers();
        return true;
    }

    /** 战斗房清场：返回 active 的额外清场 MP，并把 active 全部归零（不再影响第二场）。 */
    public double onCombatCleared() {
        double bonus = this.active.clearBonusMana;
        this.active = new Modifiers();
        return bonus;
    }

    /** 失败 / 撤离 / 新开局：全部状态、pending、active、已解决记录一次清空。 */
    public void reset() {
        this.pending = new Modifiers();
        this.active = new Modifiers();
        this.resolvedKinds.clear();
        this.offeredKind = null;
        this.interludeOffered = false;
        this.interludeActive = false;
        this.lastCastAmbushPending = false;
    }

    // ------------------------------------------------------------ 只读战斗修正

    /** spell=true 读法术倍率，false 读近战倍率；两者都乘 allDamageMult。 */
    public float outgoingDamageMultiplier(boolean spell) {
        return this.active.allDamageMult
                * (spell ? this.active.spellDamageMult : this.active.meleeDamageMult);
    }

    public float incomingDamageMultiplier() {
        return this.active.incomingDamageMult;
    }

    public double extraManaRegenPerSecond() {
        return this.active.extraManaRegenPerSec;
    }

    public boolean forcedAnomalyReveal() {
        return this.active.forcedAnomalyReveal;
    }

    /** pending 只供调试 / 单测观察，不能直接当战斗修正使用。 */
    public boolean hasPendingModifiers() {
        return this.pending.hasAny();
    }

    public boolean hasActiveModifiers() {
        return this.active.hasAny();
    }

    /**
     * 主动降理智观测的纯数学辅助：先扣 25%，若仍高于 65 就压到 65，
     * 保证在默认 100 理智上限下严格低于 70% 的异常感知阈值。
     */
    public static double targetSanityAfterObserve(double currentSanity) {
        if (!Double.isFinite(currentSanity)) {
            return 0.0D;
        }
        double after = Math.max(0.0D, currentSanity) * 0.75D;
        return Math.min(after, 65.0D);
    }

    private static long mix(long z) {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
