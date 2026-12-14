package com.ew.ew.judge;

import com.ew.ew.EWMod;
import com.ew.ew.item.CloudScythe;

import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.SweepAttackEvent;

/**
 * Cloud (クラウド) 的横扫。
 *
 * <h2>为什么自己算</h2>
 * 26.x 里没有「横扫半径」这个属性或组件——{@code SweepAttackEvent} 只给
 * 「这次要不要横扫」的开关，不给范围。所以想扫得比剑远，只能：
 * <ol>
 *   <li>把原版的横扫取消掉</li>
 *   <li>自己按更大的半径重算一遍</li>
 * </ol>
 *
 * <p>半径 3.0 格（原版约 1.0），伤害取面板的 60%。
 */
@EventBusSubscriber(modid = EWMod.MODID)
public final class CloudSweep {

    /** 横扫半径（格）。原版约 1.0。 */
    private static final double RADIUS = 3.0D;
    /** 横扫伤害占面板的比例。 */
    private static final float RATIO = 0.6F;

    private CloudSweep() {
    }

    @SubscribeEvent
    public static void onSweep(SweepAttackEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (!(player.getMainHandItem().getItem() instanceof CloudScythe)) {
            return;
        }
        if (!event.isSweeping()) {
            return; // 没达到横扫条件（下坠、冲刺等），不接管
        }
        // ⚠ 这个事件**两端都会触发**。以前这里直接强转 ServerLevel，客户端一横扫就崩。
        if (!(player.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            // 客户端只接管"取消"，让原版横扫粒子不要和我们的范围打架
            event.setCanceled(true);
            return;
        }

        // 只取消原版的窄范围横扫；真正的范围伤害在 JudgeEngine.onDamage 里做。
        // 这样不依赖"原版横扫到底触发没触发"——命中是确定会发生的事件。
        event.setCanceled(true);
    }
}
