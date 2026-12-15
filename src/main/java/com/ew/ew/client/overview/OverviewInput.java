package com.ew.ew.client.overview;

import com.ew.ew.overview.OverviewModel.PersonalMode;

import java.util.Objects;

/**
 * Alt / Tab 总览的纯输入仲裁状态机。
 *
 * <p>它不引用 Minecraft 运行时的任何类型，所有条件由 {@link Frame} 每 tick 喂入，
 * 因而可以在 JUnit 中直接验证按住、切换、失焦与连发计时。滚轮不参与状态机：
 * {@link #CONSUMES_MOUSE_WHEEL} 恒为 false；非蓄力时的总览滚轮翻页由
 * {@link OverviewWheel} + EWClientEvents 单独仲裁，蓄力施法仍 100% 优先。
 *
 * <p>优先级：失焦/死亡/断线 → 怪物化锁定 → 外部 Screen → 魔法轮盘 / 蓄力 →
 * 个人详细 Screen → Tab / Alt 快速总览。被外部条件打断后，按键必须先松开再重新按下，
 * 避免 Alt+Tab 返回或关闭界面后残留按键立刻重新打开。
 */
public final class OverviewInput {

    public enum State {
        NONE, TEAM_VISIBLE, PERSONAL_PEEK, PERSONAL_SCREEN
    }

    /** 每 tick 的只读环境输入。时间使用 {@link System#nanoTime()} 风格的单调纳秒。 */
    public record Frame(
            long nowNanos,
            boolean focused,
            boolean disconnected,
            boolean alive,
            boolean monsterLocked,
            boolean externalScreen,
            boolean personalScreenOpen,
            boolean spellWheelOpen,
            boolean charging,
            boolean tabDown,
            boolean altDown,
            boolean pagePrevDown,
            boolean pageNextDown) {
        public Frame {
            nowNanos = Math.max(0L, nowNanos);
        }

        public static Frame idle(long nowNanos) {
            return new Frame(nowNanos, true, false, true, false, false, false, false, false,
                    false, false, false, false);
        }
    }

    /**
     * 一次 tick 的仲裁结果。{@code openPersonalScreen} 是打开 Screen 的一次性请求；
     * 其余布尔量用于 UI 页状态初始化 / 清理。
     */
    public record Update(
            State state,
            int pageDelta,
            boolean openPersonalScreen,
            boolean closePersonalScreen,
            boolean teamOpened,
            boolean personalOpened) {
        public Update {
            state = state == null ? State.NONE : state;
            pageDelta = Integer.signum(pageDelta);
        }

        public static Update none() {
            return new Update(State.NONE, 0, false, false, false, false);
        }
    }

    public static final long REPEAT_DELAY_NANOS = 350_000_000L;
    public static final long REPEAT_INTERVAL_NANOS = 180_000_000L;

    /** 输入仲裁永远不消费鼠标滚轮；保留这个常量供测试与调用方自证。 */
    public static final boolean CONSUMES_MOUSE_WHEEL = false;

    private State state = State.NONE;
    private PersonalMode personalMode = PersonalMode.HOLD;
    private PersonalMode teamTrigger = PersonalMode.HOLD;

    // 按下后必须经过一次 release 才能再次打开（失焦、开界面、关闭 Screen 后）。
    private boolean suppressTabUntilRelease;
    private boolean suppressAltUntilRelease;

    private boolean prevWasDown;
    private boolean nextWasDown;
    private int repeatDirection;
    private long nextRepeatNanos;

    public OverviewInput() {
    }

    public OverviewInput(PersonalMode personalMode) {
        setPersonalMode(personalMode);
    }

    public OverviewInput(PersonalMode personalMode, PersonalMode teamTrigger) {
        setPersonalMode(personalMode);
        setTeamTrigger(teamTrigger);
    }

    public State state() {
        return state;
    }

    public boolean consumesMouseWheel() {
        return CONSUMES_MOUSE_WHEEL;
    }

    public void setPersonalMode(PersonalMode mode) {
        this.personalMode = mode == null ? PersonalMode.HOLD : mode;
    }

    public PersonalMode personalMode() {
        return personalMode;
    }

    public void setTeamTrigger(PersonalMode mode) {
        this.teamTrigger = mode == null ? PersonalMode.HOLD : mode;
    }

    public PersonalMode teamTrigger() {
        return teamTrigger;
    }

    /** 交互式 TeamTabScreen 关闭时调用：这次 Tab 按下必须松开后重新按，不能立刻再开。 */
    public void suppressTeamUntilRelease() {
        suppressTabUntilRelease = true;
    }

    /** 断线/切服/退出模拟时彻底回到未打开状态，不保留任何临时按键锁存。 */
    public void reset() {
        state = State.NONE;
        suppressTabUntilRelease = false;
        suppressAltUntilRelease = false;
        clearRepeat();
    }

    public Update update(Frame frame) {
        Objects.requireNonNull(frame, "frame");

        if (!frame.tabDown()) {
            suppressTabUntilRelease = false;
        }
        if (!frame.altDown()) {
            suppressAltUntilRelease = false;
        }

        boolean hardBlock = !frame.focused()
                || frame.disconnected()
                || !frame.alive()
                || frame.monsterLocked()
                || frame.externalScreen()
                || frame.spellWheelOpen()
                || frame.charging();
        if (hardBlock) {
            boolean closeScreen = state == State.PERSONAL_SCREEN || frame.personalScreenOpen();
            state = State.NONE;
            suppressTabUntilRelease = frame.tabDown();
            suppressAltUntilRelease = frame.altDown();
            clearRepeat();
            return new Update(state, 0, false, closeScreen, false, false);
        }

        // 个人详细 Screen 高于快捷总览；Screen 自己处理键位和关闭。
        if (frame.personalScreenOpen()) {
            boolean entered = state != State.PERSONAL_SCREEN;
            state = State.PERSONAL_SCREEN;
            suppressAltUntilRelease = true;
            clearRepeat();
            return new Update(state, 0, false, false, false, entered);
        }
        if (state == State.PERSONAL_SCREEN) {
            // Screen 刚关闭（Esc、Alt 切换或外部关闭）。若 Alt 仍按着，必须松开后重按。
            state = State.NONE;
            suppressAltUntilRelease = frame.altDown();
            clearRepeat();
        }

        if (state == State.TEAM_VISIBLE) {
            if (frame.tabDown()) {
                return new Update(state, pagingDelta(frame), false, false, false, false);
            }
            state = State.NONE;
            clearRepeat();
        }
        if (state == State.PERSONAL_PEEK) {
            if (frame.altDown()) {
                return new Update(state, pagingDelta(frame), false, false, false, false);
            }
            state = State.NONE;
            clearRepeat();
        }

        boolean tab = frame.tabDown() && !suppressTabUntilRelease;
        boolean alt = frame.altDown() && !suppressAltUntilRelease;

        // 同一帧同时首次按下时，Tab 采用固定优先；若一先一后，则由先打开的状态直接控权。
        if (tab) {
            state = State.TEAM_VISIBLE;
            if (teamTrigger == PersonalMode.TOGGLE) {
                suppressTabUntilRelease = true;
            }
            clearRepeat();
            return new Update(state, 0, false, false, true, false);
        }
        if (alt) {
            if (personalMode == PersonalMode.TOGGLE) {
                state = State.PERSONAL_SCREEN;
                suppressAltUntilRelease = true;
                clearRepeat();
                return new Update(state, 0, true, false, false, true);
            }
            state = State.PERSONAL_PEEK;
            clearRepeat();
            return new Update(state, 0, false, false, false, true);
        }
        return Update.none();
    }

    /**
     * PageUp / PageDown：按下立刻翻一页；持续按住满 350 ms 后，每 180 ms 连发一次。
     * 两个翻页键同时按下时不产生翻页，等回到单键状态后重新按当前时序处理。
     */
    private int pagingDelta(Frame frame) {
        boolean prev = frame.pagePrevDown();
        boolean next = frame.pageNextDown();
        if (!prev && !next) {
            clearRepeat();
            return 0;
        }
        if (prev && next) {
            clearRepeat();
            return 0;
        }
        int direction = prev ? -1 : 1;
        boolean wasDown = prev ? prevWasDown : nextWasDown;
        prevWasDown = prev;
        nextWasDown = next;
        if (wasDown && repeatDirection == direction) {
            if (frame.nowNanos() < nextRepeatNanos) {
                return 0;
            }
            nextRepeatNanos = frame.nowNanos() + REPEAT_INTERVAL_NANOS;
            return direction;
        }
        // 新的单键按下（或方向改变）：立刻翻一页，并开始 350 ms 的首次连发倒计时。
        repeatDirection = direction;
        nextRepeatNanos = frame.nowNanos() + REPEAT_DELAY_NANOS;
        return direction;
    }

    private void clearRepeat() {
        prevWasDown = false;
        nextWasDown = false;
        repeatDirection = 0;
        nextRepeatNanos = 0L;
    }
}
