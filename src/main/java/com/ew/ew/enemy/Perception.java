package com.ew.ew.enemy;

import com.ew.ew.enemy.EnemyProfile.EnemyKind;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * S26.2 —— 玩家低理智「异常感知」纯逻辑引擎（零 Minecraft 依赖，可直接单测）。
 *
 * <ul>
 *   <li>阈值回差：理智比例 {@code < 70%} 开启，{@code > 75%} 关闭；70..75% 维持原状态，防临界闪烁；</li>
 *   <li>脉冲节奏：每 60 tick 触发一次，单次持续 12 tick；{@link #pulseIntensity(int)} 给出 0..1 淡入淡出强度；</li>
 *   <li>目标筛选：半径 16 格内，按距离由近及远最多返回 6 个异常目标；</li>
 *   <li>异常对象：尚未暴走的 {@link EnemyKind#M1_DISGUISED}、{@link EnemyKind#M2_OPPORTUNIST}（假重刃）、
 *       尚未异化的 {@link EnemyKind#M4_OVERDRAFT}，S27 的 {@link EnemyKind#M7_EMPTY_STRING}，
 *       S28 的 {@link EnemyKind#M6_HOLLOW}。</li>
 * </ul>
 *
 * <p>本类只做纯判定；客户端读取 {@code ClientStats.sanity(player)} 后把比例喂给
 * {@link #update(double)}，渲染仍由 {@code EnemyEffects} 做（保留深度测试）。
 */
public final class Perception {

    /** 低于该比例（严格小于）开启异常感知。 */
    public static final double ENTER_RATIO = 0.70D;
    /** 高于该比例（严格大于）关闭异常感知。 */
    public static final double EXIT_RATIO = 0.75D;
    /** 脉冲周期（tick）。 */
    public static final int PULSE_PERIOD_TICKS = 60;
    /** 单次脉冲持续（tick）：3 tick 快入 + 12 tick 清晰稳停 + 11 tick 缓消（总计 26 tick = 1.3s）。 */
    public static final int PULSE_DURATION_TICKS = 26;
    /** 世界空间感知扫描波从脚下扩散到 16 格的时长（tick）。 */
    public static final int WAVE_DURATION_TICKS = 14;
    /** 感知半径（格）。 */
    public static final double RADIUS = 16.0D;
    /** 单次最多返回的异常目标数。 */
    public static final int MAX_TARGETS = 6;

    /** 渲染候选：只带数值 / 枚举，不保存实体引用。 */
    public record Candidate(int entityId, EnemyKind kind, double distance, boolean enraged, boolean mutated) {
        /** 是否是异常感知的对象（且仍在 16 格内）。 */
        public boolean abnormal() {
            if (entityId <= 0 || !Double.isFinite(distance) || distance < 0.0D || distance > RADIUS) {
                return false;
            }
            if (kind == null) {
                return false;
            }
            return switch (kind) {
                case M1_DISGUISED -> !enraged;
                case M2_OPPORTUNIST -> true;
                case M4_OVERDRAFT -> !mutated;
                case M7_EMPTY_STRING -> true;
                case M6_HOLLOW -> true;
                default -> false;
            };
        }
    }

    private boolean active;

    public boolean active() {
        return active;
    }

    public void reset() {
        this.active = false;
    }

    /**
     * 喂入当前理智比例（0..1），按回差更新开启 / 关闭状态并返回新状态。
     * 重复以相同比例调用是幂等的。
     */
    public boolean update(double sanityRatio) {
        this.active = nextActive(this.active, sanityRatio);
        return this.active;
    }

    /**
     * 回差状态转移：已在开启态时只有严格 {@code > 75%} 才关闭；关闭态时只有严格
     * {@code < 70%} 才开启；70..75% 保持原状态。
     */
    public static boolean nextActive(boolean currentlyActive, double sanityRatio) {
        if (!Double.isFinite(sanityRatio)) {
            return false;
        }
        if (currentlyActive) {
            return !(sanityRatio > EXIT_RATIO);
        }
        return sanityRatio < ENTER_RATIO;
    }

    /** 当前 tick 是否处于脉冲窗口（相位 0..25，每 60 tick 一轮）。 */
    public static boolean inPulse(int tick) {
        return Math.floorMod(tick, PULSE_PERIOD_TICKS) < PULSE_DURATION_TICKS;
    }

    /**
     * 单次脉冲的 0..1 强度（离散 tick 版，便于纯逻辑测试）。
     * 相位 0..3 快速淡入，3..15 稳停 1.0，15..26 平滑淡出；窗口之外返回 0。
     */
    public static float pulseIntensity(int tick) {
        return pulseIntensity((double) tick);
    }

    /**
     * 连续时间（含客户端 partialTick）的 0..1 脉冲强度，让 60/144fps 淡入淡出完全顺滑。
     */
    public static float pulseIntensity(double continuousTick) {
        if (!Double.isFinite(continuousTick)) {
            return 0.0F;
        }
        double period = PULSE_PERIOD_TICKS;
        double phase = ((continuousTick % period) + period) % period;
        if (phase >= PULSE_DURATION_TICKS) {
            return 0.0F;
        }
        if (phase < 3.0D) {
            return (float) (phase / 3.0D);
        }
        if (phase <= 15.0D) {
            return 1.0F;
        }
        double out = (PULSE_DURATION_TICKS - phase) / (PULSE_DURATION_TICKS - 15.0D);
        return (float) Math.max(0.0D, Math.min(1.0D, out));
    }

    /**
     * 玩家脚下扩散的淡紫感知扫描波进度（0..1，覆盖前 {@link #WAVE_DURATION_TICKS} tick）；
     * 不在脉冲窗口内返回 0，扫描波扫完但残影仍在停留期时返回 1。
     */
    public static float scanWaveProgress(double continuousTick) {
        if (!Double.isFinite(continuousTick)) {
            return 0.0F;
        }
        double period = PULSE_PERIOD_TICKS;
        double phase = ((continuousTick % period) + period) % period;
        if (phase >= PULSE_DURATION_TICKS) {
            return 0.0F;
        }
        if (phase >= WAVE_DURATION_TICKS) {
            return 1.0F;
        }
        return (float) (phase / WAVE_DURATION_TICKS);
    }

    /**
     * 目标筛选：异常对象、16 格内、按距离由近及远、最多 6 个。
     * 返回的列表不可变。
     */
    public static List<Candidate> selectTargets(List<Candidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        List<Candidate> chosen = new ArrayList<>();
        for (Candidate candidate : candidates) {
            if (candidate != null && candidate.abnormal()) {
                chosen.add(candidate);
            }
        }
        chosen.sort(Comparator.comparingDouble(Candidate::distance)
                .thenComparingInt(Candidate::entityId));
        if (chosen.size() > MAX_TARGETS) {
            return List.copyOf(chosen.subList(0, MAX_TARGETS));
        }
        return List.copyOf(chosen);
    }
}
