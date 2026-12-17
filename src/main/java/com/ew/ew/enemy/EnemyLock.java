package com.ew.ew.enemy;

/**
 * S26.2 —— M7 Relc 观测长弓手的瞄准 / 锁定状态机（纯 Java，零 Minecraft 依赖，可直接单测）。
 *
 * <p>服务端每个 tick 喂给它「当前目标 / 距离 / 是否看得见 / 是否在近身撤离」，
 * 它只输出阶段、进度与「这一 tick 该不该放箭」。真正的箭矢生成在 {@code TrialHumanoid}，
 * 客户端只读取同步字段做脚下缩环预警，绝不跑这套逻辑。
 *
 * <h2>阶段时长（{@link LockConfig#defaultConfig()}）</h2>
 * <pre>
 *   IDLE ──发现目标──▶ DETECT (6 tick)
 *        ──▶ LOCKING (24 tick，内环从外向内收缩)
 *        ──▶ CONFIRMED (8 tick，进入瞬间闭合固定射击方向)
 *        ──▶ 出手（同一时刻再校验一次视线）──▶ RECOVER (36 tick) ──▶ IDLE
 * </pre>
 *
 * <h2>掩体遮挡</h2>
 * {@code DETECT / LOCKING} 期间失去视线，进度不前进，反而每 tick {@code -2}；
 * 跌到 {@code <= 0} 立即退回 {@code IDLE} 解除锁定。{@code CONFIRMED} 阶段进度封闭，
 * 不再受遮挡影响，但**出手那一 tick 会再校验一次视线**：若被掩体挡住，
 * {@link Shot#blocked()} 为 {@code true}，调用方只能空放 / 射向掩体，绝不允许穿墙或追踪。
 *
 * <p>{@link LockConfig#emptyStringVariant()} 是给 S26.3「空弦」混淆变体预留的**行为配置位**：
 * 本轮只保存该位，不实现任何空弦行为（默认 {@code false}）。
 */
public final class EnemyLock {

    /** 锁定阶段。 */
    public enum Stage {
        IDLE,
        DETECT,
        LOCKING,
        CONFIRMED,
        RECOVER
    }

    /**
     * 行为参数（为后续「空弦」变体预留）。
     *
     * @param detectTicks         发现耗时（默认 6 tick）
     * @param lockingTicks        锁定耗时（默认 24 tick）
     * @param confirmedTicks      确认耗时（默认 8 tick，进入时固定射击方向）
     * @param recoverTicks        射击后恢复（默认 36 tick）
     * @param range               最大射程（默认 22 格）
     * @param retreatDistance     近身撤离阈值（默认 6.5 格）
     * @param coverDecayPerTick   丢失视线时每 tick 的进度衰减（默认 2）
     * @param emptyStringVariant  S26.3「空弦」变体预留位；本轮不读取、不产生行为
     */
    public record LockConfig(
            int detectTicks,
            int lockingTicks,
            int confirmedTicks,
            int recoverTicks,
            double range,
            double retreatDistance,
            int coverDecayPerTick,
            boolean emptyStringVariant
    ) {
        public LockConfig {
            detectTicks = Math.max(1, detectTicks);
            lockingTicks = Math.max(1, lockingTicks);
            confirmedTicks = Math.max(1, confirmedTicks);
            recoverTicks = Math.max(1, recoverTicks);
            range = Math.max(0.0D, range);
            retreatDistance = Math.max(0.0D, retreatDistance);
            coverDecayPerTick = Math.max(1, coverDecayPerTick);
        }

        public static LockConfig defaultConfig() {
            return new LockConfig(5, 18, 6, 24, 22.0D, 6.5D, 2, false);
        }

        /** 只改预留位，其余参数不动（本轮没有调用方）。 */
        public LockConfig withEmptyStringVariant(boolean enabled) {
            return new LockConfig(detectTicks, lockingTicks, confirmedTicks, recoverTicks,
                    range, retreatDistance, coverDecayPerTick, enabled);
        }
    }

    /**
     * 一次「可以放箭」的结算结果。
     *
     * @param targetId  锁定的目标实体 id
     * @param dirX      进入 CONFIRMED 那一 tick 固定下来的方向（已归一化）
     * @param dirY      同上
     * @param dirZ      同上
     * @param blocked   出手瞬间再校验：{@code true} = 视线被掩体挡住，只能空放、不得穿墙
     */
    public record Shot(int targetId, double dirX, double dirY, double dirZ, boolean blocked) {
    }

    public static final LockConfig DEFAULT_CONFIG = LockConfig.defaultConfig();

    private final LockConfig config;

    private Stage stage = Stage.IDLE;
    private int targetId;
    private int ticks;
    private double fixedDirX;
    private double fixedDirY;
    private double fixedDirZ;
    private boolean retreating;
    private Shot pendingShot;

    public EnemyLock() {
        this(DEFAULT_CONFIG);
    }

    public EnemyLock(LockConfig config) {
        this.config = config == null ? DEFAULT_CONFIG : config;
    }

    // ---------------------------------------------------------------- 读数

    public LockConfig config() {
        return config;
    }

    public Stage stage() {
        return stage;
    }

    public boolean isIdle() {
        return stage == Stage.IDLE;
    }

    /** 正在发现 / 锁定 / 确认（模型据此摆拉弓姿态）。 */
    public boolean isAiming() {
        return stage == Stage.DETECT || stage == Stage.LOCKING || stage == Stage.CONFIRMED;
    }

    public int targetId() {
        return targetId;
    }

    /** 当前阶段已经走过的 tick 数（进入新阶段时归零）。 */
    public int ticks() {
        return ticks;
    }

    public boolean isRetreating() {
        return retreating;
    }

    public double fixedDirX() {
        return fixedDirX;
    }

    public double fixedDirY() {
        return fixedDirY;
    }

    public double fixedDirZ() {
        return fixedDirZ;
    }

    /**
     * 同步给客户端的「锁定进度」0..1：
     * DETECT 为 0；LOCKING 从 0 平滑走到 1；CONFIRMED 已闭合为 1；其余为 0。
     */
    public float progress01() {
        return switch (stage) {
            case LOCKING -> clamp01(ticks / (float) config.lockingTicks());
            case CONFIRMED -> 1.0F;
            default -> 0.0F;
        };
    }

    /** 整条链路（DETECT+LOCKING+CONFIRMED）的归一化进度，主要给单测 / 调试读。 */
    public float overallProgress01() {
        int detect = config.detectTicks();
        int locking = config.lockingTicks();
        int confirmed = config.confirmedTicks();
        int total = Math.max(1, detect + locking + confirmed);
        int elapsed = switch (stage) {
            case DETECT -> ticks;
            case LOCKING -> detect + ticks;
            case CONFIRMED -> detect + locking + ticks;
            default -> 0;
        };
        return clamp01(elapsed / (float) total);
    }

    // ---------------------------------------------------------------- 状态

    /** 强制解除（目标丢失 / 换目标 / 超出射程 / 弓手被移除）。 */
    public void reset() {
        this.stage = Stage.IDLE;
        this.targetId = 0;
        this.ticks = 0;
        this.fixedDirX = 0.0D;
        this.fixedDirY = 0.0D;
        this.fixedDirZ = 0.0D;
        this.retreating = false;
        this.pendingShot = null;
    }

    /**
     * 每 tick 调用一次。
     *
     * @param wantedTarget     当前目标实体 id；{@code <= 0} = 没有目标
     * @param distance         与目标的距离（格）
     * @param hasLineOfSight   当前这一 tick 目标是否没有实体方块遮挡
     * @param isRetreating     玩家是否逼近到近身撤离阈值以内（此时优先拉远，不推进发现 / 锁定）
     * @param aimX             从眼睛指向目标瞄准点的方向（无需归一化）
     * @param aimY             同上
     * @param aimZ             同上
     */
    public void tick(int wantedTarget, double distance, boolean hasLineOfSight,
                     boolean isRetreating, double aimX, double aimY, double aimZ) {
        this.retreating = isRetreating;

        if (wantedTarget <= 0) {
            resetKeepingRetreat();
            return;
        }
        // 目标切换：立刻丢弃旧进度，本 tick 从全新 DETECT 开始。
        if (stage != Stage.IDLE && wantedTarget != targetId) {
            reset();
            this.retreating = isRetreating;
        }
        if (!Double.isFinite(distance) || distance > config.range()) {
            // 超出射程：立刻重置。
            reset();
            this.retreating = isRetreating;
            return;
        }
        if (stage == Stage.IDLE) {
            this.targetId = wantedTarget;
            this.stage = Stage.DETECT;
            this.ticks = 0;
            this.fixedDirX = 0.0D;
            this.fixedDirY = 0.0D;
            this.fixedDirZ = 0.0D;
        }

        switch (stage) {
            case DETECT, LOCKING -> tickHunting(hasLineOfSight, isRetreating, aimX, aimY, aimZ);
            case CONFIRMED -> tickConfirmed(hasLineOfSight, aimX, aimY, aimZ);
            case RECOVER -> {
                ticks++;
                if (ticks >= config.recoverTicks()) {
                    reset();
                    this.retreating = isRetreating;
                }
            }
            case IDLE -> {
            }
        }
    }

    private void resetKeepingRetreat() {
        reset();
    }

    private void tickHunting(boolean hasLineOfSight, boolean isRetreating,
                             double aimX, double aimY, double aimZ) {
        if (!hasLineOfSight) {
            // 掩体遮挡：进度按 coverDecayPerTick（默认 2）逐 tick 回退，<=0 退回 IDLE。
            ticks -= config.coverDecayPerTick();
            if (ticks <= 0) {
                reset();
                this.retreating = isRetreating;
            }
            return;
        }
        if (isRetreating) {
            // 玩家贴脸：优先拉远，发现 / 锁定进度冻结（不 0 帧瞬发）。
            return;
        }
        ticks++;
        if (stage == Stage.DETECT) {
            if (ticks >= config.detectTicks()) {
                stage = Stage.LOCKING;
                ticks = 0;
            }
        } else if (ticks >= config.lockingTicks()) {
            stage = Stage.CONFIRMED;
            ticks = 0;
            captureDirection(aimX, aimY, aimZ);
        }
    }

    private void tickConfirmed(boolean hasLineOfSight, double aimX, double aimY, double aimZ) {
        // CONFIRMED 阶段进度封闭：方向在进入时已固定，不再追随目标转动。
        if (ticks == 0 && fixedDirX == 0.0D && fixedDirY == 0.0D && fixedDirZ == 0.0D) {
            captureDirection(aimX, aimY, aimZ);
        }
        ticks++;
        if (ticks >= config.confirmedTicks()) {
            // 出手瞬间再校验一次视线：被掩体挡住 = blocked（只能空放 / 射向掩体，不穿墙不追踪）。
            pendingShot = new Shot(targetId, fixedDirX, fixedDirY, fixedDirZ, !hasLineOfSight);
            stage = Stage.RECOVER;
            ticks = 0;
        }
    }

    private void captureDirection(double aimX, double aimY, double aimZ) {
        double len = Math.sqrt(aimX * aimX + aimY * aimY + aimZ * aimZ);
        if (!Double.isFinite(len) || len < 1.0E-6D) {
            // 退化方向：沿 +Z（没有目标瞄准点时的稳定回退）。
            fixedDirX = 0.0D;
            fixedDirY = 0.0D;
            fixedDirZ = 1.0D;
            return;
        }
        fixedDirX = aimX / len;
        fixedDirY = aimY / len;
        fixedDirZ = aimZ / len;
    }

    /**
     * 取出本 tick 刚结算的射击；最多返回一次，之后自动清空。
     *
     * @return 没有待发射结算时返回 {@code null}
     */
    public Shot takeShot() {
        Shot shot = pendingShot;
        pendingShot = null;
        return shot;
    }

    private static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
