package com.ew.ew.client;

import com.ew.ew.config.EWClientConfig;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * 贴图化的 HUD 装饰层：九宫格面板、数值槽、暗角、角饰、噪点。
 *
 * <p>所有贴图都是明度底图，颜色靠 {@code blit(..., color)} 乘法染色，
 * 所以同一张面板图能同时是「暗金面板」「冰蓝面板」「危险红面板」。
 *
 * <p>贴图缺失时 {@link HudAssets#available} 会返回 false，调用方退回纯色块的旧画法——
 * 资源包里删了图不会白屏，也不会崩。
 */
public final class HudChrome {

    private HudChrome() {
    }

    // ================================================================ 九宫格

    /**
     * 把一张正方形贴图按九宫格拉伸到任意尺寸。
     *
     * <p>角块取贴图的四角，边块单向拉伸，中心块双向拉伸。
     * 目标尺寸太小时（例如 10px 高的条）角块会被压到 min(border, min(w,h)/2)，
     * 否则角会互相盖住。
     */
    public static void nineSlice(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h,
                                 int texW, int texH, int border, int color) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int c = Math.min(border, Math.min(w, h) / 2);
        if (c < 1) {
            c = 1;
        }
        int srcC = border;
        int midSrcW = texW - srcC * 2;
        int midSrcH = texH - srcC * 2;

        int right = x + w;
        int bottom = y + h;
        int midDstW = w - c * 2;
        int midDstH = h - c * 2;

        // 四角
        blit(g, id, x, y, 0, 0, c, c, srcC, srcC, texW, texH, color);
        blit(g, id, right - c, y, texW - srcC, 0, c, c, srcC, srcC, texW, texH, color);
        blit(g, id, x, bottom - c, 0, texH - srcC, c, c, srcC, srcC, texW, texH, color);
        blit(g, id, right - c, bottom - c, texW - srcC, texH - srcC, c, c, srcC, srcC, texW, texH, color);

        if (midDstW > 0) {
            // 上下两边
            blit(g, id, x + c, y, srcC, 0, midDstW, c, midSrcW, srcC, texW, texH, color);
            blit(g, id, x + c, bottom - c, srcC, texH - srcC, midDstW, c, midSrcW, srcC, texW, texH, color);
        }
        if (midDstH > 0) {
            // 左右两边
            blit(g, id, x, y + c, 0, srcC, c, midDstH, srcC, midSrcH, texW, texH, color);
            blit(g, id, right - c, y + c, texW - srcC, srcC, c, midDstH, srcC, midSrcH, texW, texH, color);
        }
        if (midDstW > 0 && midDstH > 0) {
            // 中心
            blit(g, id, x + c, y + c, srcC, srcC, midDstW, midDstH, midSrcW, midSrcH, texW, texH, color);
        }
    }

    private static void blit(GuiGraphicsExtractor g, Identifier id, int x, int y, float u, float v,
                             int dw, int dh, int sw, int sh, int tw, int th, int color) {
        if (dw <= 0 || dh <= 0 || sw <= 0 || sh <= 0) {
            return;
        }
        g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, u, v, dw, dh, sw, sh, tw, th, color);
    }

    // ================================================================ 面板

    /**
     * 画一块面板。{@code pad} 是文字/内容到面板边缘的留白。
     *
     * @return false 表示贴图不可用，调用方应退回纯色画法
     */
    public static boolean panel(GuiGraphicsExtractor g, int x, int y, int w, int h, int pad, int accent) {
        return panel(g, x, y, w, h, pad, pad, pad, pad, accent);
    }

    /** 四边不等距版本：左边要给小锁、图标让位时用。 */
    public static boolean panel(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                int padLeft, int padTop, int padRight, int padBottom, int accent) {
        if (!"chrome".equalsIgnoreCase(EWClientConfig.HUD_PANEL_STYLE.get())) {
            return false;
        }
        if (!HudAssets.available(HudAssets.CHROME)) {
            return false;
        }
        int px = x - padLeft;
        int py = y - padTop;
        int pw = w + padLeft + padRight;
        int ph = h + padTop + padBottom;

        // 贴图缺失时的兜底投影（贴图自带一圈暗边，这里只补一层很淡的外影）
        g.fill(px, py + ph, px + pw, py + ph + 1, 0x50000000);

        // 注意：染色值必须带 0xFF alpha，否则整块面板全透明（踩过）
        int tint = 0xFF000000 | (accent & 0xFFFFFF);
        nineSlice(g, HudAssets.CHROME, px, py, pw, ph, 48, 48, 16, tint);

        int grain = EWClientConfig.HUD_GRAIN.get();
        if (grain > 0) {
            grain(g, px + 3, py + 3, pw - 6, ph - 6, grain);
        }
        if (EWClientConfig.HUD_ORNAMENTS.get() && pw >= 30 && ph >= 30) {
            ornament(g, px + 4, py + 4, accent, 0);
            ornament(g, px + pw - 4 - 9, py + ph - 4 - 9, accent, 3);
        }
        return true;
    }

    /**
     * 四角装饰：只画左上和右下，斜向平衡看起来是「有意为之」而不是漏了两个。
     *
     * <p>四个朝向用四张预旋转好的图，不走矩阵变换——省得旋转把像素糊成半像素。
     */
    public static void ornament(GuiGraphicsExtractor g, int x, int y, int accent, int corner) {
        var id = switch (corner) {
            case 1 -> HudAssets.ORNAMENT_TR;
            case 2 -> HudAssets.ORNAMENT_BL;
            case 3 -> HudAssets.ORNAMENT_BR;
            default -> HudAssets.ORNAMENT_TL;
        };
        if (!HudAssets.available(id)) {
            return;
        }
        int tint = (0x86 << 24) | (accent & 0xFFFFFF);
        blit(g, id, x, y, 0, 0, 9, 9, 9, 9, 9, 9, tint);
    }

    /** 噪点材质：8×8 平铺，alpha 由强度决定。 */
    public static void grain(GuiGraphicsExtractor g, int x, int y, int w, int h, int strength) {
        if (!HudAssets.available(HudAssets.GRAIN)) {
            return;
        }
        int alpha = Math.max(0, Math.min(60, strength)) * 255 / 100;
        if (alpha <= 0) {
            return;
        }
        int tint = (alpha << 24) | 0xFFFFFF;
        for (int gy = y; gy < y + h; gy += 8) {
            for (int gx = x; gx < x + w; gx += 8) {
                int dw = Math.min(8, x + w - gx);
                int dh = Math.min(8, y + h - gy);
                blit(g, HudAssets.GRAIN, gx, gy, 0, 0, dw, dh, dw, dh, 8, 8, tint);
            }
        }
    }

    // ================================================================ 数值槽

    /**
     * 画一条数值槽：九宫格凹槽 + 横向拉伸的填充。
     *
     * @return false 表示贴图不可用
     */
    public static boolean bar(GuiGraphicsExtractor g, int x, int y, int w, int h, double frac, int rgb) {
        if (!HudAssets.available(HudAssets.BAR_TROUGH) || !HudAssets.available(HudAssets.BAR_FILL)) {
            return false;
        }
        nineSlice(g, HudAssets.BAR_TROUGH, x, y, w, h, 16, 16, 4, 0xFFFFFFFF);

        int inner = w - 4;
        if (inner <= 0 || h - 4 <= 0) {
            return true;
        }
        int filled = (int) Math.round(inner * Math.max(0.0D, Math.min(1.0D, frac)));
        if (filled <= 0) {
            return true;
        }
        int color = 0xFF000000 | (rgb & 0xFFFFFF);
        blit(g, HudAssets.BAR_FILL, x + 2, y + 2, 0, 0, filled, h - 4, 16, 16, 16, 16, color);
        // 末梢一条亮线，读数边界
        if (filled > 1) {
            g.fill(x + 2 + filled - 1, y + 2, x + 2 + filled, y + h - 2, 0xCCFFFFFF);
        }
        return true;
    }

    // ================================================================ 暗角

    public static boolean vignette(GuiGraphicsExtractor g, int w, int h, int rgb, int alpha) {
        if (alpha <= 0 || !HudAssets.available(HudAssets.VIGNETTE)) {
            return false;
        }
        int tint = (Math.min(255, alpha) << 24) | (rgb & 0xFFFFFF);
        blit(g, HudAssets.VIGNETTE, 0, 0, 0, 0, w, h, 64, 64, 64, 64, tint);
        return true;
    }
}
