package com.ew.ew.client;

import net.minecraft.client.player.ClientInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

/**
 * 怪物态的"合成输入"：假装玩家按着 W（必要时冲刺 / 侧移 / 跳）。
 *
 * <p>这样位移、碰撞、台阶、重力、跳跃全部由客户端原生物理完成，
 * 玩家实体本身就带着真实皮肤和动作，不需要新实体、也不需要自定义渲染器。
 */
public final class BotInput extends ClientInput {

    public enum Mode {
        /** 站住不动。 */
        STOP,
        /** 前进。 */
        WALK,
        /** 冲刺前进。 */
        SPRINT
    }

    private static Mode mode = Mode.STOP;
    private static float strafe;

    /**
     * 跳跃要保持的 tick 数。
     *
     * <p>以前是一个「下一 tick 跳一次」的布尔量 —— 问题在于 {@code ClientInput#tick()}
     * 一个游戏 tick 里可能被调用不止一次，第一次消费掉之后，第二次又把 keyPresses 覆盖回
     * {@code jump=false}，于是起跳请求被**静默吃掉**。改成保持几 tick，
     * 不管这帧调用几次都还能读到 true。
     */
    private static int jumpTicks;

    public static void setMode(Mode value) {
        mode = value;
    }

    /** 侧移方向 -1（左）~ 1（右），卡住时用来绕障碍。 */
    public static void setStrafe(float value) {
        strafe = Math.max(-1.0F, Math.min(1.0F, value));
    }

    /**
     * 请求起跳，并保持若干 tick。
     *
     * @param ticks 保持多久（一般 3~4 就够，斜坡/台阶需要连续几帧）
     */
    public static void requestJump(int ticks) {
        jumpTicks = Math.max(jumpTicks, ticks);
    }

    /** 当前是否还在「按着跳」。 */
    public static boolean isJumping() {
        return jumpTicks > 0;
    }

    public static void reset() {
        mode = Mode.STOP;
        strafe = 0.0F;
        jumpTicks = 0;
    }

    @Override
    public void tick() {
        if (mode == Mode.STOP) {
            this.keyPresses = Input.EMPTY;
            this.moveVector = Vec2.ZERO;
            jumpTicks = 0;
            return;
        }

        boolean jump = jumpTicks > 0;
        if (jump) {
            jumpTicks--;
        }
        float side = strafe;

        this.keyPresses = new Input(
                true,
                false,
                side < 0.0F,
                side > 0.0F,
                jump,
                false,
                mode == Mode.SPRINT);
        this.moveVector = new Vec2(side, 1.0F).normalized();
    }
}
