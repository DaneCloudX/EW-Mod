package com.ew.ew.client;

import com.ew.ew.net.CastFeedbackPayload;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/**
 * 接收服务端的施法结果。
 *
 * <p>三件事：记住冷却、把被拒绝的原因说清楚、成功时给一声确认音。
 * 没有这一步，玩家按下去只会「什么也没发生」，那是最难查的一类困惑。
 */
public final class CastFeedbackHandler {

    public static void accept(CastFeedbackPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        CastController.onFeedback(payload.spellId(), payload.result(), payload.cooldownTicks());

        switch (CastFeedbackPayload.Result.byId(payload.result())) {
            case OK -> minecraft.getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_RESONATE, 0.8F, 0.35F));
            case NO_MANA -> minecraft.player.sendSystemMessage(
                    Component.translatable("ew.cast.no_mana_generic").withStyle(ChatFormatting.RED));
            case COOLDOWN -> {
                if (payload.cooldownTicks() > 0) minecraft.player.sendSystemMessage(
                        Component.translatable("ew.cast.cooldown").withStyle(ChatFormatting.GRAY));
            }
            case INTERRUPTED -> minecraft.player.sendSystemMessage(
                    Component.translatable("ew.cast.interrupted").withStyle(ChatFormatting.GOLD));
            case BUSY -> minecraft.player.sendSystemMessage(
                    Component.translatable("ew.cast.busy").withStyle(ChatFormatting.GRAY));
            case INSUFFICIENT -> minecraft.player.sendSystemMessage(
                    Component.translatable("ew.cast.insufficient").withStyle(ChatFormatting.DARK_RED));
            case BLOCKED, INVALID -> minecraft.player.sendSystemMessage(
                    Component.translatable("ew.cast.blocked").withStyle(ChatFormatting.GRAY));
        }
    }

    private CastFeedbackHandler() {
    }
}
