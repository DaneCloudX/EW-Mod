package com.ew.ew.client;

import com.ew.ew.client.enemy.HumanoidModel;
import com.ew.ew.client.enemy.HumanoidRenderer;
import com.ew.ew.registry.EWBlockEntities;
import com.ew.ew.registry.EWEntities;

import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/**
 * 客户端渲染器注册。
 *
 * <p>这个 NeoForge 版本的 {@code @EventBusSubscriber} 只覆盖游戏总线，
 * 模组总线上的事件必须在 {@link com.ew.ew.EWModClient} 的构造里手动 {@code addListener}。
 */
public final class EWClientRenderers {

    /** S26.1 试手小怪的 64×64 人形模型层。 */
    public static void onRegisterLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(HumanoidModel.LAYER_LOCATION, HumanoidModel::createBodyLayer);
    }

    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(EWBlockEntities.QUALITY_ANALYZER.get(),
                context -> new QualityAnalyzerRenderer());
        // ew:trial_humanoid 的唯一渲染器（六种 kind 共用，靠同步 kind 换皮 / 换姿态）。
        event.registerEntityRenderer(EWEntities.TRIAL_HUMANOID.get(), HumanoidRenderer::new);
    }

    private EWClientRenderers() {
    }
}
