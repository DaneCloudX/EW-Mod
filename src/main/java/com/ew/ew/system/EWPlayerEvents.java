package com.ew.ew.system;

import com.ew.ew.EWMod;
import com.ew.ew.player.PlayerStats;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** 把游戏事件接到 {@link PlayerStats} 上。 */
@EventBusSubscriber(modid = EWMod.MODID)
public final class EWPlayerEvents {

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            if (player.tickCount%20==0) com.ew.ew.player.Destiny.updateCurse(player);
            PlayerStats.tick(player);
        }
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SpellCaster.forget(player);
            PlayerStats.onDeath(player);
        }
    }

    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            com.ew.ew.trial.RunProfile.restore(player);
            com.ew.ew.player.Destiny.bind(player);
            PlayerStats.onLogin(player);
            com.ew.ew.item.MindRemedy.grant(player);
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            com.ew.ew.trial.RunProfile.restore(player);
            com.ew.ew.player.Destiny.bind(player);
            PlayerStats.onRespawn(player);
        }
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SpellCaster.forget(player);
            PlayerStats.clearTransientState(player);
        }
    }

    private EWPlayerEvents() {
    }
}
