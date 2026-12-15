package com.ew.ew.client;

import com.ew.ew.EWMod;

import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

/**
 * 施法相关的按键。
 *
 * <p>施法本身不再是按键，而是**右键**（手持法杖时右键被吃掉，像弓一样）。
 * 这样滚轮就完全还给了原版：切快捷栏、翻页都不受影响。
 *
 * <ul>
 *   <li>{@link #WHEEL} —— 按住出轮盘，鼠标选格，松开在该格快放；</li>
 *   <li>{@link #CONFIG} —— 打开轮盘配置界面。</li>
 * </ul>
 */
@EventBusSubscriber(modid = EWMod.MODID, value = Dist.CLIENT)
public final class EWKeyMappings {

    public static final KeyMapping.Category CATEGORY =
            new KeyMapping.Category(Identifier.fromNamespaceAndPath(EWMod.MODID, "magic"));

    /** 按住出轮盘，松开施放。 */
    public static final KeyMapping WHEEL =
            new KeyMapping("key.ew.wheel", GLFW.GLFW_KEY_R, CATEGORY);

    /** 打开轮盘配置界面。 */
    public static final KeyMapping HUD = new KeyMapping("key.ew.hud", GLFW.GLFW_KEY_H, CATEGORY);
    public static final KeyMapping FATE = new KeyMapping("key.ew.fate", GLFW.GLFW_KEY_J, CATEGORY);
    public static final KeyMapping CONFIG =
            new KeyMapping("key.ew.wheel_config", GLFW.GLFW_KEY_G, CATEGORY);

    @SubscribeEvent
    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.registerCategory(CATEGORY);
        event.register(WHEEL);
        event.register(CONFIG);
        event.register(FATE);
        event.register(HUD);
    }

    private EWKeyMappings() {
    }
}
