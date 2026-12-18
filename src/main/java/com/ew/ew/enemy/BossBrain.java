package com.ew.ew.enemy;

import java.util.EnumMap;

/**
 * S31 双多阶段 Boss 的纯 Java 状态机（零 Minecraft 依赖，可在普通 JUnit 直接驱动）。
 */
public final class BossBrain {

    public enum Phase {
        PHASE_1,
        PHASE_2,
        PHASE_3
    }

    /** 生命比例分档：>70% P1，>35%..70% P2，<=35% P3；NaN 保持原阶段。 */
    private static Phase phaseFor(double hpRatio) {
        if (!Double.isFinite(hpRatio)) {
            return null;
        }
        if (hpRatio > 0.70D) {
            return Phase.PHASE_1;
        }
        if (hpRatio > 0.35D) {
            return Phase.PHASE_2;
        }
        return Phase.PHASE_3;
    }

    private BossBrain() {
    }

    /** B1 Relc 终端仲裁机：模块轮转、终端封锁与 P3 假前摇/真前摇保护。 */
    public static final class Arbiter {

        public enum Module {
            HEAVY,
            STRIKER,
            BOW
        }

        public static final int LOCKOUT_TICKS = 240;
        public static final int MAX_SIMULTANEOUS_LOCKS = 2;
        public static final int P3_MIN_TRUE_TELEGRAPH_TICKS = 12;

        private Phase phase = Phase.PHASE_1;
        private Module activeModule = Module.HEAVY;
        private final EnumMap<Module, Integer> lockRemaining = new EnumMap<>(Module.class);
        private boolean p3Feinting;
        private int pendingTrueTelegraphTicks;

        public Arbiter() {
            for (Module module : Module.values()) {
                lockRemaining.put(module, 0);
            }
        }

        public Phase phase() {
            return phase;
        }

        public Module activeModule() {
            return activeModule;
        }

        public int lockRemaining(Module module) {
            if (module == null) {
                return 0;
            }
            return Math.max(0, lockRemaining.getOrDefault(module, 0));
        }

        public boolean isLocked(Module module) {
            return lockRemaining(module) > 0;
        }

        public int lockedCount() {
            int count = 0;
            for (Module module : Module.values()) {
                if (isLocked(module)) {
                    count++;
                }
            }
            return count;
        }

        public boolean isP3Feinting() {
            return p3Feinting;
        }

        public int pendingTrueTelegraphTicks() {
            return pendingTrueTelegraphTicks;
        }

        /** 单向前进：只允许 P1→P2→P3，绝不因血量回升而倒退。 */
        public void advancePhase(double hpRatio) {
            Phase target = phaseFor(hpRatio);
            if (target != null && target.ordinal() > this.phase.ordinal()) {
                this.phase = target;
            }
        }

        /**
         * 终端封锁一个模块：已封锁或已有 2 个同时封锁时返回 false（幂等防并发争抢）。
         * 若封的正是当前模块，立刻按 HEAVY→STRIKER→BOW 轮换到下一个未封锁模块。
         */
        public boolean tryLockModule(Module mod) {
            if (mod == null || isLocked(mod)
                    || lockedCount() >= MAX_SIMULTANEOUS_LOCKS) {
                return false;
            }
            lockRemaining.put(mod, LOCKOUT_TICKS);
            if (mod == activeModule) {
                activeModule = rotateNextModule();
            }
            return true;
        }

        /** 每 tick 单调推进阶段并递减封锁计时器与 P3 真前摇保护计时。 */
        public void tick(double hpRatio) {
            advancePhase(hpRatio);
            for (Module module : Module.values()) {
                int remaining = lockRemaining.getOrDefault(module, 0);
                if (remaining > 0) {
                    lockRemaining.put(module, remaining - 1);
                }
            }
            if (pendingTrueTelegraphTicks > 0) {
                pendingTrueTelegraphTicks--;
                if (pendingTrueTelegraphTicks == 0) {
                    p3Feinting = false;
                }
            }
        }

        /** 轮换到当前模块之后的下一个未封锁模块；全部封锁的非法态下保持当前。 */
        public Module rotateNextModule() {
            Module[] values = Module.values();
            for (int step = 1; step <= values.length; step++) {
                Module candidate = values[(activeModule.ordinal() + step) % values.length];
                if (!isLocked(candidate)) {
                    activeModule = candidate;
                    return candidate;
                }
            }
            return activeModule;
        }

        /**
         * P3 假前摇切招：仅 P3 且目标未封锁时允许。切招后立即进入至少 12t 的真实前摇；
         * 保护计时未结束前再次调用不会改换真目标，保证不可变更。
         */
        public Module beginP3FeintSwitch(Module targetTrueModule) {
            if (this.phase != Phase.PHASE_3 || targetTrueModule == null
                    || isLocked(targetTrueModule)) {
                return null;
            }
            if (this.p3Feinting && this.pendingTrueTelegraphTicks > 0) {
                return this.activeModule;
            }
            this.activeModule = targetTrueModule;
            this.pendingTrueTelegraphTicks = Math.max(P3_MIN_TRUE_TELEGRAPH_TICKS, 12);
            this.p3Feinting = true;
            return targetTrueModule;
        }

        public int packState() {
            return ((phase.ordinal() & 0x3) << 5)
                    | ((activeModule.ordinal() & 0x3) << 3)
                    | (isLocked(Module.HEAVY) ? 1 : 0)
                    | (isLocked(Module.STRIKER) ? 2 : 0)
                    | (isLocked(Module.BOW) ? 4 : 0);
        }

        public static Phase unpackPhase(int code) {
            int ordinal = (code >>> 5) & 0x3;
            return ordinal < Phase.values().length ? Phase.values()[ordinal] : Phase.PHASE_1;
        }

        public static Module unpackModule(int code) {
            int ordinal = (code >>> 3) & 0x3;
            return ordinal < Module.values().length ? Module.values()[ordinal] : Module.HEAVY;
        }

        public static boolean unpackLocked(int code, Module module) {
            if (module == null) {
                return false;
            }
            int bit = switch (module) {
                case HEAVY -> 1;
                case STRIKER -> 2;
                case BOW -> 4;
            };
            return (code & bit) != 0;
        }
    }

    /** B2 幻信仰·无声祷告者：补给节点断供、80t 献祭透支、原子异化与双结局。 */
    public static final class Prayer {

        public enum EndingRoute {
            PENDING("", ""),
            LUCID_TERMINATION("止祷者", "静祷遗核"),
            FULL_MUTATION("弑信者", "裂信残核");

            private final String title;
            private final String core;

            EndingRoute(String title, String core) {
                this.title = title;
                this.core = core;
            }

            public String title() {
                return title;
            }

            public String core() {
                return core;
            }
        }

        public static final int SACRIFICE_INTERVAL_TICKS = 80;
        public static final double NODE_MANA_PER_TICK = 1.2D;
        public static final int MAX_ACOLYTES = 2;

        private Phase phase = Phase.PHASE_1;
        private int activeNodes;
        private boolean mutated;
        private boolean overdrafting;
        private EndingRoute ending = EndingRoute.PENDING;
        private int sacrificeCooldown;

        public Phase phase() {
            return phase;
        }

        public int activeNodes() {
            return activeNodes;
        }

        public boolean isMutated() {
            return mutated;
        }

        public boolean isOverdrafting() {
            return overdrafting;
        }

        public EndingRoute ending() {
            return ending;
        }

        public int sacrificeCooldown() {
            return sacrificeCooldown;
        }

        public void setActiveNodes(int count) {
            this.activeNodes = Math.max(0, Math.min(3, count));
            if (this.activeNodes > 0) {
                this.sacrificeCooldown = 0;
                this.overdrafting = false;
            }
        }

        /** 推进阶段、献祭冷却；理智归零时自动走一次原子异化。 */
        public void tick(double hpRatio, double currentMana, double currentSanity) {
            Phase target = phaseFor(hpRatio);
            if (target != null && target.ordinal() > this.phase.ordinal()) {
                this.phase = target;
            }
            if (this.activeNodes > 0) {
                this.sacrificeCooldown = 0;
                this.overdrafting = false;
            } else if (this.sacrificeCooldown > 0) {
                this.sacrificeCooldown--;
            }
            if (currentSanity <= 0.0D) {
                applyMutationOnce();
            }
            if (this.mutated) {
                this.overdrafting = false;
            }
        }

        /**
         * 仅在断供（0 节点）、空蓝（<=1.0）、冷却结束且未异化时可发动 100% MP 上限献祭。
         * 返回 true 的同时武装 80t 冷却与透支标记，调用方随后用 EnemyVitals 统一公式结算。
         */
        public boolean shouldCastSacrifice(double currentMana) {
            if (this.mutated || this.activeNodes != 0 || this.sacrificeCooldown > 0
                    || !(currentMana <= 1.0D)) {
                return false;
            }
            this.sacrificeCooldown = SACRIFICE_INTERVAL_TICKS;
            this.overdrafting = true;
            return true;
        }

        /** 原子单次异化：保持 kind/血量由实体层负责；状态机只锁 mutated 与 P3 单调。 */
        public boolean applyMutationOnce() {
            if (this.mutated) {
                return false;
            }
            this.mutated = true;
            if (this.phase.ordinal() < Phase.PHASE_3.ordinal()) {
                this.phase = Phase.PHASE_3;
            }
            this.overdrafting = false;
            return true;
        }

        /** 死亡结局锁死：异化或理智归零 → 弑信者；否则止祷者。 */
        public EndingRoute resolveOnDeath(double remainingSanity) {
            if (this.ending != EndingRoute.PENDING) {
                return this.ending;
            }
            this.ending = (this.mutated || remainingSanity <= 0.0D)
                    ? EndingRoute.FULL_MUTATION : EndingRoute.LUCID_TERMINATION;
            return this.ending;
        }

        public int packState() {
            return ((phase.ordinal() & 0x3) << 4)
                    | ((activeNodes & 0x3) << 2)
                    | (mutated ? 2 : 0)
                    | (overdrafting ? 1 : 0);
        }

        public static Phase unpackPrayerPhase(int code) {
            int ordinal = (code >>> 4) & 0x3;
            return ordinal < Phase.values().length ? Phase.values()[ordinal] : Phase.PHASE_1;
        }

        public static int unpackPrayerNodes(int code) {
            return (code >>> 2) & 0x3;
        }

        public static boolean unpackPrayerMutated(int code) {
            return (code & 2) != 0;
        }

        public static boolean unpackPrayerOverdrafting(int code) {
            return (code & 1) != 0;
        }
    }
}
