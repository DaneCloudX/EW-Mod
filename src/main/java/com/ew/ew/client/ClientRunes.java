package com.ew.ew.client;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import com.ew.ew.net.RunePayload;
import com.ew.ew.net.RuneUpdatePayload;

import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

/**
 * 客户端持有的活动法阵，每个都带一个小状态机。
 *
 * <pre>
 * DRAWING ──complete──▶ COMPLETE ──(寿命到)──▶ 移除
 *    │                     ↑
 *    └──interrupt──▶ FROZEN ┘（定格 400ms，再 600ms 淡出）
 * </pre>
 *
 * <p>进度全部按本地毫秒算，不按 tick —— 渲染跑在帧间隔里，按 tick 算在低帧率下会明显卡顿。
 * 服务端只告诉客户端「何时开始、何时画完、何时被掐断」，具体曲线客户端自己决定。
 */
public final class ClientRunes {

    /** COMPLETE 到达时如果还没画完，用这么久补齐（不是硬跳）。 */
    public static final double CATCH_UP_MS = 110.0D;
    /** 冻结后保持满亮度的时间。 */
    public static final double FROZEN_HOLD_MS = 400.0D;
    /** 冻结后淡出的时间。 */
    public static final double FROZEN_FADE_MS = 600.0D;

    private static final Map<Integer, Rune> ACTIVE = new LinkedHashMap<>();

    /** 一个正在播放的法阵。状态会变，所以是可变对象而不是 record。 */
    public static final class Rune {
        public final int id;
        public final Vec3 center;
        public final Vec3 normal;
        public final int style;
        public final float radius;
        public final int kind;
        public final int tier;
        public final int element;
        public final long startMs;
        public final int lifeMs;
        public final int drawMs;

        public int state;
        public long stateAtMs;
        public double progressAtState;
        public double secondsAtState;

        Rune(RunePayload p, long now) {
            this.id = p.runeId();
            this.center = p.pos();
            this.normal = p.normal();
            this.style = p.style();
            this.radius = p.radius();
            this.kind = p.kind();
            this.tier = p.tier();
            this.element = p.element();
            this.startMs = now;
            this.lifeMs = Math.max(1, p.lifeMs());
            this.drawMs = Math.max(1, p.drawMs());
            this.state = p.state();
            this.stateAtMs = now;
            this.progressAtState = progressRaw(now);
            this.secondsAtState = 0.0D;
        }

        public boolean frozen() {
            return state == RunePayload.STATE_FROZEN
                    || state == RunePayload.STATE_SHATTERED;
        }

        /** 崩碎：冻结后快速消失（失败比打断更干脆）。 */
        public boolean shattered() {
            return state == RunePayload.STATE_SHATTERED;
        }

        public double ageMs(long now) {
            return now - startMs;
        }

        /** 不受状态影响的基础进度（0..1）。 */
        private double progressRaw(long now) {
            return Math.min(1.0D, Math.max(0.0D, ageMs(now) / drawMs));
        }

        /** 实际绘制进度：冻结时就地停住，COMPLETE 时快速补齐。 */
        public double progress(long now) {
            if (state == RunePayload.STATE_DRAWING) {
                return progressRaw(now);
            }
            if (state == RunePayload.STATE_FROZEN) {
                return progressAtState;
            }
            // COMPLETE：从接到消息那一刻的进度，用 CATCH_UP_MS 线性推到 1
            if (progressAtState >= 1.0D) {
                return 1.0D;
            }
            double t = (now - stateAtMs) / CATCH_UP_MS;
            return Math.min(1.0D, progressAtState + t * (1.0D - progressAtState));
        }

        /**
         * 旋转相位（秒）。
         *
         * <p>冻结后必须返回快照值：否则「停下不画了但还在转」会非常出戏。
         */
        public double seconds(long now) {
            if (state == RunePayload.STATE_FROZEN) {
                return secondsAtState;
            }
            return ageMs(now) / 1000.0D;
        }

        /** 0..1 不透明度。 */
        public double alpha(long now) {
            if (state == RunePayload.STATE_SHATTERED) {
                // 崩碎：不留冻结那 400ms 静止，260ms 内直接淡掉。
                // 「被打断」是凝固，「崩碎」是当场消失——两者必须在时间上分开。
                return Math.max(0.0D, 1.0D - (now - stateAtMs) / 260.0D);
            }
            if (state == RunePayload.STATE_FROZEN) {
                double u = now - stateAtMs;
                if (u <= FROZEN_HOLD_MS) {
                    return 1.0D;
                }
                return Math.max(0.0D, 1.0D - (u - FROZEN_HOLD_MS) / FROZEN_FADE_MS);
            }

            double fadeIn = Math.min(1.0D, ageMs(now) / 150.0D);

            if (state == RunePayload.STATE_COMPLETE) {
                // 画完瞬间来一个过曝衰减：1.0 → 0.85，让「画完 = 爆发」有节拍
                double since = now - stateAtMs;
                double flash = 0.85D + 0.15D * Math.max(0.0D, 1.0D - since / 120.0D);
                double fadeOut = Math.min(1.0D,
                        Math.max(0.0D, (lifeMs - ageMs(now)) / (lifeMs * 0.25D)));
                return flash * fadeOut;
            }

            // DRAWING：绘制期压到 0.85，留出 COMPLETE 那一跳的余量
            return fadeIn * 0.85D;
        }

        /** 半径倍率：正常收尾时扩散，冻结时只轻微凝固。 */
        public double expand(long now) {
            if (state == RunePayload.STATE_FROZEN) {
                double u = now - stateAtMs;
                double f = Math.min(1.0D, Math.max(0.0D, (u - FROZEN_HOLD_MS) / FROZEN_FADE_MS));
                return 1.0D + 0.06D * f;
            }
            double life = Math.min(1.0D, Math.max(0.0D, ageMs(now) / lifeMs));
            double fadeOut = life > 0.75D ? (life - 0.75D) / 0.25D : 0.0D;
            return 1.0D + 0.30D * fadeOut * fadeOut;
        }

        /** 冻结后 400ms 内断点高亮渐隐（0..1）。 */
        public double breakpointFade(long now) {
            if (!frozen()) {
                return 0.0D;
            }
            return Math.max(0.0D, 1.0D - (now - stateAtMs) / FROZEN_HOLD_MS);
        }

        public boolean alive(long now) {
            if (frozen()) {
                return (now - stateAtMs) < (FROZEN_HOLD_MS + FROZEN_FADE_MS);
            }
            return ageMs(now) < lifeMs;
        }

        void applyState(int newState, long now) {
            if (this.state == newState) {
                return;
            }
            this.progressAtState = progress(now);
            this.secondsAtState = seconds(now);
            this.state = newState;
            this.stateAtMs = now;
        }
    }

    public static void accept(RunePayload payload) {
        ACTIVE.put(payload.runeId(), new Rune(payload, Util.getMillis()));
    }

    public static void update(RuneUpdatePayload payload) {
        Rune rune = ACTIVE.get(payload.runeId());
        if (rune != null) {
            rune.applyState(payload.state(), Util.getMillis());
        }
    }

    /** 渲染前调一次：清掉过期的。 */
    public static Collection<Rune> snapshot(long now) {
        ACTIVE.values().removeIf(rune -> !rune.alive(now));
        return ACTIVE.values();
    }

    public static void clear() {
        ACTIVE.clear();
    }

    private ClientRunes() {
    }
}
