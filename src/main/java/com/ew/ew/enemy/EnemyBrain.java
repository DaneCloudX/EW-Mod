package com.ew.ew.enemy;

import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;

import java.util.List;

/**
 * 敌方动作状态机（纯 Java，可直接单测）。
 *
 * <p>它只管「现在摆什么姿态、已经摆了多久、下一次能不能出手、谁该被打」；
 * 真正的寻路 / 伤害 / 粒子在 {@link EnemyGoals} 与 {@link TrialHumanoid}。
 *
 * <ul>
 *   <li>前摇 / 出手 / 后摇计时：{@link #poseTicks()} + {@link #windupFinished(int)}</li>
 *   <li>假重刃绕背检测 + 反手冷却：{@link #tryFlankCounter(boolean, boolean, int)}</li>
 *   <li>伪装清醒体暴走阈值：{@link #shouldBurst(double, double)} / {@link #provoke()}</li>
 *   <li>敌我不分择敌评分：{@link #selectFeralTarget(List)}</li>
 * </ul>
 */
public final class EnemyBrain {

    /** 「最近受击」的加分窗口（tick）。 */
    public static final int RECENT_ATTACK_WINDOW_TICKS = 120;
    /** 被刚打过时最多能抵消多少格距离劣势。 */
    public static final double RECENT_ATTACK_BONUS = 4.0D;

    /**
     * 异化体的候选目标。只带数值，不保存实体引用。
     *
     * @param entityId             候选实体 id（返回它）
     * @param distance             与自己的距离
     * @param ticksSinceAttackedMe 这个候选最近一次打自己是几 tick 前；没打过用
     *                             {@code Integer.MAX_VALUE}
     * @param player               是否玩家（评分不加偏袒，只用于调用方自己的过滤）
     * @param alive                是否活着
     */
    public record FeralCandidate(
            int entityId,
            double distance,
            int ticksSinceAttackedMe,
            boolean player,
            boolean alive
    ) {
    }

    private EnemyKind kind;
    private CombatPose pose = CombatPose.IDLE;
    private int poseTicks;
    private int attackCooldown;
    private int sweepCooldown;
    private boolean enraged;
    private boolean provoked;
    private int provokedTicks;

    public EnemyBrain() {
        this(EnemyKind.M1_DISGUISED);
    }

    public EnemyBrain(EnemyKind kind) {
        setKind(kind);
    }

    // ---------------------------------------------------------------- 读数

    public EnemyKind kind() {
        return kind;
    }

    public CombatPose pose() {
        return pose;
    }

    public int poseTicks() {
        return poseTicks;
    }

    public int attackCooldown() {
        return attackCooldown;
    }

    public int sweepCooldown() {
        return sweepCooldown;
    }

    public boolean isEnraged() {
        return enraged;
    }

    public boolean isProvoked() {
        return provoked;
    }

    // ---------------------------------------------------------------- 状态

    public void setKind(EnemyKind kind) {
        this.kind = kind == null ? EnemyKind.M1_DISGUISED : kind;
        this.pose = this.kind == EnemyKind.M1_FERAL ? CombatPose.FERAL_CHARGE : CombatPose.IDLE;
        this.poseTicks = 0;
        this.attackCooldown = 0;
        this.sweepCooldown = 0;
        this.enraged = this.kind == EnemyKind.M1_FERAL;
        this.provoked = false;
        this.provokedTicks = 0;
    }

    /**
     * 原地异化：保留实体的其它一切，只把动作状态切到敌我不分的 FERAL。
     */
    public void resetToFeral() {
        this.kind = EnemyKind.M1_FERAL;
        this.pose = CombatPose.FERAL_CHARGE;
        this.poseTicks = 0;
        this.attackCooldown = 0;
        this.sweepCooldown = 0;
        this.enraged = true;
        this.provoked = false;
        this.provokedTicks = 0;
    }

    /** 每 tick 调用一次：姿态年龄 +1，冷却 / 激怒计时 -1。 */
    public void tick() {
        this.poseTicks++;
        if (this.attackCooldown > 0) {
            this.attackCooldown--;
        }
        if (this.sweepCooldown > 0) {
            this.sweepCooldown--;
        }
        if (this.provokedTicks > 0) {
            this.provokedTicks--;
            if (this.provokedTicks == 0) {
                this.provoked = false;
            }
        }
    }

    /** 切姿态；同姿态重复调用不重置计时（避免动画一直卡在第一帧）。 */
    public void setPose(CombatPose next) {
        if (next == null) {
            return;
        }
        if (this.pose != next) {
            this.pose = next;
            this.poseTicks = 0;
        }
    }

    /** 强行重启动画（例如同一姿态需要重新前摇）。 */
    public void forcePose(CombatPose next) {
        this.pose = next == null ? CombatPose.IDLE : next;
        this.poseTicks = 0;
    }

    public void setAttackCooldown(int ticks) {
        this.attackCooldown = Math.max(0, ticks);
    }

    public void setSweepCooldown(int ticks) {
        this.sweepCooldown = Math.max(0, ticks);
    }

    /** 前摇是否已经走满 {@code windupTicks} 个 tick。 */
    public boolean windupFinished(int windupTicks) {
        return this.poseTicks >= Math.max(1, windupTicks);
    }

    // ---------------------------------------------------------------- 伪装清醒体

    /**
     * 被打时记一笔；最多保留一段时间，不打断已经暴走的状态。
     * 伪装体用它提前开暴走；投机者用它把下一次贴身变成反手横扫。
     */
    public void provoke() {
        if (this.enraged
                || (this.kind != EnemyKind.M1_DISGUISED && this.kind != EnemyKind.M2_OPPORTUNIST)) {
            return;
        }
        this.provoked = true;
        this.provokedTicks = 80;
    }

    /** 玩家进入触发距离，或刚刚打了它 → 暴走条件成立。 */
    public boolean shouldBurst(double distance, double triggerRange) {
        if (this.kind != EnemyKind.M1_DISGUISED || this.enraged) {
            return false;
        }
        return this.provoked || distance <= triggerRange;
    }

    /** 从冷静缓步切换到高速连斩；只会成功一次。 */
    public boolean startBurst() {
        if (this.kind != EnemyKind.M1_DISGUISED || this.enraged) {
            return false;
        }
        this.enraged = true;
        this.provoked = false;
        this.provokedTicks = 0;
        this.pose = CombatPose.FERAL_CHARGE;
        this.poseTicks = 0;
        return true;
    }

    // ---------------------------------------------------------------- 投机者反手

    /**
     * 假重刃的绕背 / 贴身反制。
     *
     * @param flankedOrPressured 玩家在侧面或背后，或刚刚打了它
     * @param withinReach        玩家已在反手横扫的触发距离内
     * @param cooldownTicks      这次反手之后要等多久才能再反手
     * @return true = 本次触发并切到 {@link CombatPose#OPPORTUNIST_SWEEP}
     */
    public boolean tryFlankCounter(boolean flankedOrPressured, boolean withinReach,
                                   int cooldownTicks) {
        if (this.kind != EnemyKind.M2_OPPORTUNIST || !flankedOrPressured || !withinReach) {
            return false;
        }
        if (this.sweepCooldown > 0 || this.pose == CombatPose.OPPORTUNIST_SWEEP) {
            return false;
        }
        this.pose = CombatPose.OPPORTUNIST_SWEEP;
        this.poseTicks = 0;
        this.sweepCooldown = Math.max(1, cooldownTicks);
        return true;
    }

    // ---------------------------------------------------------------- 敌我不分择敌

    /**
     * 距最近的优先；最近打自己的候选获得最多 4 格的「仇恨抵扣」，
     * 抵消量随时间线性衰减到 0。玩家和其它活体一视同仁（不做玩家优先）。
     *
     * @return 分数最低的实体 id；没有可用目标返回 -1
     */
    public static int selectFeralTarget(List<FeralCandidate> candidates) {
        int bestId = -1;
        double bestScore = Double.MAX_VALUE;
        if (candidates == null) {
            return bestId;
        }
        for (FeralCandidate candidate : candidates) {
            if (candidate == null || !candidate.alive() || candidate.entityId() <= 0) {
                continue;
            }
            if (!Double.isFinite(candidate.distance())) {
                continue;
            }
            double score = score(candidate);
            if (score < bestScore - 1.0E-9D) {
                bestScore = score;
                bestId = candidate.entityId();
            }
        }
        return bestId;
    }

    /** 越小越优先。 */
    public static double score(FeralCandidate candidate) {
        return Math.max(0.0D, candidate.distance()) - recencyBonus(candidate.ticksSinceAttackedMe());
    }

    /** 与地面渲染图形 100% 同源的扇形判定（原点 (0,0)、朝向 yawRad、半径 radius、半角 halfAngleRad）。 */
    public static boolean inSector(double dx, double dz, double yawRad, double radius, double halfAngleRad) {
        double distSq = dx * dx + dz * dz;
        if (distSq > radius * radius) {
            return false;
        }
        if (distSq < 1.0E-6D) {
            return true;
        }
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double dot = (dx * fx + dz * fz) / Math.sqrt(distSq);
        return dot >= Math.cos(halfAngleRad);
    }

    /** 与地面渲染图形 100% 同源的直线矩形通道判定（前向 [minFwd, maxFwd]、横向 [-halfWidth, +halfWidth]）。 */
    public static boolean inLane(double dx, double dz, double yawRad,
                                 double minFwd, double maxFwd, double halfWidth) {
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double rx = Math.cos(yawRad);
        double rz = Math.sin(yawRad);
        double fwd = dx * fx + dz * fz;
        double side = Math.abs(dx * rx + dz * rz);
        return fwd >= minFwd && fwd <= maxFwd && side <= halfWidth;
    }

    public static double recencyBonus(int ticksSinceAttackedMe) {
        if (ticksSinceAttackedMe < 0 || ticksSinceAttackedMe > RECENT_ATTACK_WINDOW_TICKS) {
            return 0.0D;
        }
        double left = 1.0D - ticksSinceAttackedMe / (double) RECENT_ATTACK_WINDOW_TICKS;
        return RECENT_ATTACK_BONUS * left;
    }

    // ---------------------------------------------------------------- 存档

    public void restore(CombatPose pose, int poseTicks, int attackCooldown, int sweepCooldown,
                        boolean enraged, boolean provoked) {
        this.pose = pose == null ? CombatPose.IDLE : pose;
        this.poseTicks = Math.max(0, poseTicks);
        this.attackCooldown = Math.max(0, attackCooldown);
        this.sweepCooldown = Math.max(0, sweepCooldown);
        this.enraged = enraged;
        this.provoked = provoked;
        this.provokedTicks = provoked ? 80 : 0;
    }
}
