package com.ew.ew.judge;

import com.ew.ew.EWMod;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * 给玩家背包里的装备补掷判定。
 *
 * <h2>为什么是事件驱动，不是每 tick 扫描</h2>
 * 物品进背包只有三个口子：**捡起来 / 关掉容器（合成、锻造、开箱）/ 登录**。
 * 盯着这三个事件就够了，没必要每秒把 36 格翻一遍——
 * 那个开销虽然小，但它是**常驻**的，而事件驱动是**只在有事发生时**才跑。
 *
 * <p>每件物品只会被算一次：掷过之后 {@code ew:judges_rolled} 就挡住了，
 * 之后的每一次检查只是一次组件命中，不做品质计算。
 */
@EventBusSubscriber(modid = EWMod.MODID)
public final class JudgeRollEvents {

    private JudgeRollEvents() {
    }

    /** 捡起地上的物品。 */
    @SubscribeEvent
    public static void onPickup(ItemEntityPickupEvent.Post event) {
        if (event.getPlayer() instanceof ServerPlayer player) {
            rollInventory(player);
        }
    }

    /**
     * 关掉任何容器界面：合成台、锻造台、熔炉、箱子、玩家背包。
     *
     * <p>合成和锻造的结果都在这时候落进背包，一个事件覆盖全部工作台。
     */
    @SubscribeEvent
    public static void onContainerClosed(PlayerContainerEvent.Close event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            rollInventory(player);
        }
    }

    /** 登录（离线期间背包可能被外部改过）。 */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            rollInventory(player);
        }
    }

    /**
     * 扫一遍背包，给还没掷过的物品掷判定。
     *
     * <p>已经掷过的直接跳过：只做一次组件存在性检查，不碰品质公式。
     */
    private static void rollInventory(ServerPlayer player) {
        if (JudgeRegistry.all().isEmpty()) {
            return;
        }
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
            if (stack.isEmpty() || JudgeRoll.isRolled(stack)) {
                continue;
            }
            if (JudgeRoll.rollInto(stack,com.ew.ew.player.Destiny.of(player)) && !JudgeRoll.get(stack).isEmpty()) {
                player.sendSystemMessage(Component
                        .translatable("ew.judge.rolled", stack.getHoverName())
                        .withStyle(ChatFormatting.AQUA));
            }
        }
    }
}
