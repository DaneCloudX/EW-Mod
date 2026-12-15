package com.ew.ew;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

// This class will not load on dedicated servers. Accessing client side code from here is safe.
@Mod(value = EWMod.MODID, dist = Dist.CLIENT)
// You can use EventBusSubscriber to automatically register all static methods in the class annotated with @SubscribeEvent
@EventBusSubscriber(modid = EWMod.MODID, value = Dist.CLIENT)
public class EWModClient {


    public EWModClient(ModContainer container, net.neoforged.bus.api.IEventBus modEventBus) {
        // 方块实体渲染器必须挂在模组总线上；本版本的 @EventBusSubscriber 只覆盖游戏总线
        modEventBus.addListener(com.ew.ew.client.EWClientRenderers::onRegisterRenderers);
        // S26.1 试手小怪：模型层定义 + 实体渲染器都挂在模组总线（不能靠自动发现）。
        modEventBus.addListener(com.ew.ew.client.EWClientRenderers::onRegisterLayerDefinitions);
        // Allows NeoForge to create a config screen for this mod's configs.
        // The config screen is accessed by going to the Mods screen > clicking on your mod > clicking on config.
        // Do not forget to add translations for your config options to the en_us.json file.
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        // Some client setup code
        EWMod.LOGGER.info("HELLO FROM CLIENT SETUP");
        EWMod.LOGGER.info("MINECRAFT NAME >> {}", Minecraft.getInstance().getUser().getName());
    }
}
