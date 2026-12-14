package com.ew.ew.client;

import com.ew.ew.EWMod;
import com.ew.ew.registry.EWAttachments;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;

/**
 * 怪物态 / 转化中的客户端输入接管。
 *
 * <p>两种模式：
 * <ul>
 *   <li><b>转化中</b>——换成完全空的 input，玩家什么都按不出来；</li>
 *   <li><b>怪物态</b>——换成 {@link BotInput}，由 {@link MonsterSteering} 指挥往前走。</li>
 * </ul>
 *
 * <p>为什么要换实例：{@code KeyboardInput#tick()} 每 tick 直接读键盘，
 * 而 {@code MovementInputUpdateEvent} 在 tick 之后才发，清 keyPresses 拦不住本 tick 的位移。
 */
public final class MonsterInputLock {

    private static final ClientInput FROZEN = new ClientInput();
    private static final BotInput BOT = new BotInput();
    private static ClientInput saved;

    public static boolean isLocked(LocalPlayer player) {
        return player.getData(EWAttachments.MONSTER) || player.getData(EWAttachments.MONSTER_PENDING);
    }

    /**
     * 是否处于「完全冻结」的转化中状态（还没变成怪物）。
     *
     * <p>注意这和 {@link #isLocked} 不是一回事：怪物态虽然也不归玩家管，
     * 但输入是 {@link BotInput} 在开车，它的 keyPresses **不能**被清掉，
     * 否则跳跃/冲刺这些走 keyPresses 的动作永远发不出去。
     */
    public static boolean isFrozen(LocalPlayer player) {
        return player.getData(EWAttachments.MONSTER_PENDING) && !player.getData(EWAttachments.MONSTER);
    }

    public static void tick(LocalPlayer player, Minecraft minecraft) {
        boolean locked = isLocked(player);
        boolean steering = player.getData(EWAttachments.MONSTER);

        ClientInput desired = !locked ? null : (steering ? BOT : FROZEN);

        if (desired == null) {
            if (saved != null) {
                player.input = saved;
                saved = null;
                EWMod.LOGGER.info("[EW] 客户端输入已恢复");
            }
        } else if (player.input != desired) {
            if (player.input != FROZEN && player.input != BOT) {
                saved = player.input;
            }
            player.input = desired;
            EWMod.LOGGER.info("[EW] 客户端输入已接管（{}）", steering ? "自动行走" : "完全冻结");
        }

        if (locked && minecraft.screen != null && !(minecraft.screen instanceof ChatScreen)) {
            minecraft.setScreen(null);
        }

        // 鼠标解绑：视角彻底不归玩家控制（否则鼠标还能转视角）
        if (locked) {
            if (minecraft.mouseHandler.isMouseGrabbed()) {
                minecraft.mouseHandler.releaseMouse();
                EWMod.LOGGER.info("[EW] 鼠标已解绑（视角不受控）");
            }
        } else if (minecraft.screen == null && !minecraft.mouseHandler.isMouseGrabbed()) {
            // 轮盘开着的时候鼠标归轮盘管，否则这里每 tick 都会把光标抓回去，
            // 指针一动就被重置，扇区永远选不中。
            if (CastController.isWheelOpen()) {
                return;
            }
            minecraft.mouseHandler.grabMouse();
            EWMod.LOGGER.info("[EW] 鼠标已重新绑定");
        }
    }

    private MonsterInputLock() {
    }
}
