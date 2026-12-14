package com.ew.ew.client;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * P0 的 GUI 贴图句柄。
 *
 * <p>贴图都是「明度底图」：只烤亮度不烤色相，画的时候用 ARGB 颜色乘上去，
 * 所以同一张 {@code chrome.png} 能同时服务七个档位色、暗金描边、危险态。
 *
 * <p>为什么用普通贴图而不是 GUI sprite 图集：
 * 图集要配 {@code .mcmeta} 声明九宫格，而且 sprite 缺失时的回退行为很难控制；
 * 这里直接用 {@code blit} 带 UV 自己切九宫格，既能染色，又能在贴图缺失时
 * 安静退回纯色块（资源包删了图也不会白屏）。
 */
public final class HudAssets {

    public static final Identifier CHROME = Identifier.fromNamespaceAndPath("ew", "textures/gui/chrome.png");
    public static final Identifier BAR_TROUGH = Identifier.fromNamespaceAndPath("ew", "textures/gui/bar_trough.png");
    public static final Identifier BAR_FILL = Identifier.fromNamespaceAndPath("ew", "textures/gui/bar_fill.png");
    public static final Identifier VIGNETTE = Identifier.fromNamespaceAndPath("ew", "textures/gui/vignette.png");
    public static final Identifier ORNAMENT_TL = Identifier.fromNamespaceAndPath("ew", "textures/gui/ornament_tl.png");
    public static final Identifier ORNAMENT_TR = Identifier.fromNamespaceAndPath("ew", "textures/gui/ornament_tr.png");
    public static final Identifier ORNAMENT_BL = Identifier.fromNamespaceAndPath("ew", "textures/gui/ornament_bl.png");
    public static final Identifier ORNAMENT_BR = Identifier.fromNamespaceAndPath("ew", "textures/gui/ornament_br.png");
    public static final Identifier GRAIN = Identifier.fromNamespaceAndPath("ew", "textures/gui/grain.png");

    /**
     * 缺失记录带过期时间：资源重载（F3+T）期间探测会瞬时失败，
     * 如果缓存成永久缺失，重载之后面板就永远退回纯色块了——踩过这个坑。
     * 所以缺失只记 1 秒，之后重新探测。
     */
    private static final Map<Identifier, Long> MISSING = new HashMap<>();
    private static final long RETRY_NANOS = 1_000_000_000L;

    public static boolean available(Identifier id) {
        Long until = MISSING.get(id);
        if (until != null) {
            if (System.nanoTime() < until) {
                return false;
            }
            MISSING.remove(id);
        }
        try {
            boolean present = Minecraft.getInstance().getResourceManager().getResource(id).isPresent();
            if (!present) {
                MISSING.put(id, System.nanoTime() + RETRY_NANOS);
            }
            return present;
        } catch (Exception silent) {
            MISSING.put(id, System.nanoTime() + RETRY_NANOS);
            return false;
        }
    }

    private HudAssets() {
    }
}
