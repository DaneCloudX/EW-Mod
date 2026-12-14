package com.ew.ew.client;

import java.util.List;

import com.ew.ew.EWMod;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * 物品提示里显示判定。
 *
 * <p>判定挂在**物品类型**上，所以同名的每一把都带同样的判定——
 * 玩家在背包里就该看得见，而不是必须拿去检测台才知道。
 *
 * <p>表没同步时**什么都不加**：宁可少一行，也不要在多人服上凭空编一句。
 */
@EventBusSubscriber(modid = EWMod.MODID, value = Dist.CLIENT)
public final class JudgeTooltip {

    private JudgeTooltip() {
    }

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        List<String> ids = com.ew.ew.judge.JudgeRoll.get(event.getItemStack());
        if (ids.isEmpty()) {
            return;
        }
        if (!com.ew.ew.judge.JudgeRoll.isRevealed(event.getItemStack())) {
            // 没检测过：只暗示"有东西"，不说是什么
            event.getToolTip().add(Component.translatable("ew.judge.hidden")
                    .withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.ITALIC));
            return;
        }
        // 解封的灵魂武器：词条也转成血红色，和名字、LORE 保持一致
        boolean awakened = !com.ew.ew.item.CloudScythe.isSealed(event.getItemStack())
                && event.getItemStack().getItem() instanceof com.ew.ew.item.CloudScythe;
        ChatFormatting colour = awakened ? ChatFormatting.DARK_RED : ChatFormatting.AQUA;

        for (String id : ids) {
            event.getToolTip().add(Component.literal("◆ " + ClientJudgeTable.displayName(id))
                    .withStyle(colour));
        }
    }
}
