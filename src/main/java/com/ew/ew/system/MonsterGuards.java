package com.ew.ew.system;

import com.ew.ew.EWMod;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * 服务端的输入兜底：客户端可以改，所以这些必须在服务端再拦一遍。
 *
 * <p>被冻结的玩家不能攻击、不能使用/交互、不能丢物品。聊天不拦（设定书要求保留）。
 *
 * <p>注意：NeoForge 不允许给抽象事件 {@code PlayerInteractEvent} 注册监听，
 * 必须逐个具体子类写（Empty 结尾的两个不可取消，所以不列）。
 */
@EventBusSubscriber(modid = EWMod.MODID)
public final class MonsterGuards {

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && MonsterSystem.isLocked(player)
                && !MonsterAi.isAiAttacking(player)) {   // AI 自己出手时放行
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onInteractBlock(PlayerInteractEvent.RightClickBlock event) {
        cancelIfLocked(event);
    }

    @SubscribeEvent
    public static void onInteractItem(PlayerInteractEvent.RightClickItem event) {
        cancelIfLocked(event);
    }

    @SubscribeEvent
    public static void onInteractEntity(PlayerInteractEvent.EntityInteract event) {
        cancelIfLocked(event);
    }

    @SubscribeEvent
    public static void onInteractEntitySpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        cancelIfLocked(event);
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        cancelIfLocked(event);
    }

    @SubscribeEvent
    public static void onItemToss(ItemTossEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player && MonsterSystem.isLocked(player)) {
            event.setCanceled(true);
            // 取消后物品已经从背包里移除了，要还回去
            player.getInventory().add(event.getEntity().getItem());
        }
    }

    private static void cancelIfLocked(PlayerInteractEvent event) {
        if (event instanceof ICancellableEvent cancellable
                && event.getEntity() instanceof ServerPlayer player
                && MonsterSystem.isLocked(player)) {
            cancellable.setCanceled(true);
        }
    }

    private MonsterGuards() {
    }
}
