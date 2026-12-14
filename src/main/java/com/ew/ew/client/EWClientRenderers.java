package com.ew.ew.client;

import com.ew.ew.registry.EWBlockEntities;

import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/**
 * 客户端渲染器注册。
 *
 * <p>这个 NeoForge 版本的 {@code @EventBusSubscriber} 只覆盖游戏总线，
 * 模组总线上的事件必须在 {@link com.ew.ew.EWModClient} 的构造里手动 {@code addListener}。
 */
public final class EWClientRenderers {

    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(EWBlockEntities.QUALITY_ANALYZER.get(),
                context -> new QualityAnalyzerRenderer());
    }

    private EWClientRenderers() {
    }
}
