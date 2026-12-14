package com.ew.ew.client;

import com.ew.ew.config.EWClientConfig;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * HUD 的公共画法：整块面板、凹槽、渐变条、投影文字。
 *
 * <p>只有矩形可以画（没有圆角、没有描边原语），所以"好看"全靠**分层**：
 * 投影 → 底 → 顶面高光 → 底边暗边 → 内容。一像素的明暗差就足够让人眼读出"这是一块凸起的板"。
 *
 * <p>所有颜色走暗金 + 近黑，和模组的"古旧法器"调子一致；数值条用各自的语义色。
 */
public final class HudKit {

    /** 面板底色：近黑，带一点冷紫，避免死黑。 */
    public static final int PANEL = 0xE6141119;
    /** 面板高光（上/左 1px）。 */
    public static final int BEVEL_LIGHT = 0x1EFFFFFF;
    /** 面板暗边（下/右 1px）。 */
    public static final int BEVEL_DARK = 0x66000000;
    /** 外描边：暗金。 */
    public static final int FRAME = 0x55C9A86A;
    /** 内容凹槽的底色。 */
    public static final int SLOT = 0xFF0B0910;
    /** 凹槽内阴影（顶部 1px）。 */
    public static final int SLOT_SHADOW = 0x80000000;

    /**
     * 画一块面板。x/y 是内容左上角，w/h 是内容尺寸。
     *
     * <p>优先走贴图九宫格（{@link HudChrome}）：边缘、圆角、斜面、内阴影都在图里，
     * 而且颜色靠染色，一张图就能换整套配色。贴图不可用时退回下面的纯矩形画法。
     */
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, int pad) {
        panel(g, x, y, w, h, pad, pad, pad, pad);
    }

    /** 四边不等距：左边留白给图标/锁。 */
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h,
                             int padLeft, int padTop, int padRight, int padBottom) {
        if (HudChrome.panel(g, x, y, w, h, padLeft, padTop, padRight, padBottom, accent())) {
            return;
        }
        int pad = Math.max(Math.max(padLeft, padRight), Math.max(padTop, padBottom));
        int x0 = x - pad;
        int y0 = y - pad;
        int x1 = x + w + pad;
        int y1 = y + h + pad;

        // 投影：往下偏 1px，颜色很淡，只为了让面板从背景里"浮"起来
        g.fill(x0, y1, x1, y1 + 1, 0x50000000);
        g.fill(x1, y0 + 1, x1 + 1, y1 + 1, 0x30000000);

        // 底
        g.fill(x0, y0, x1, y1, PANEL);
        // 外描边（暗金）
        g.fill(x0, y0, x1, y0 + 1, FRAME);
        g.fill(x0, y1 - 1, x1, y1, FRAME);
        g.fill(x0, y0, x0 + 1, y1, FRAME);
        g.fill(x1 - 1, y0, x1, y1, FRAME);
        // 内斜面：上左提亮、下右压暗，制造凸起感
        g.fill(x0 + 1, y0 + 1, x1 - 1, y0 + 2, BEVEL_LIGHT);
        g.fill(x0 + 1, y0 + 1, x0 + 2, y1 - 1, BEVEL_LIGHT);
        g.fill(x0 + 1, y1 - 2, x1 - 1, y1 - 1, BEVEL_DARK);
        g.fill(x1 - 2, y0 + 1, x1 - 1, y1 - 1, BEVEL_DARK);
    }

    /** 画一个凹进去的格子（物品槽 / 条槽）。 */
    public static void slot(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, SLOT);
        g.fill(x, y, x + w, y + 1, SLOT_SHADOW);          // 顶部内阴影
        g.fill(x, y, x + 1, y + h, SLOT_SHADOW);          // 左侧内阴影
        g.fill(x, y + h - 1, x + w, y + h, 0x18FFFFFF);   // 底部反光
        g.fill(x + w - 1, y, x + w, y + h, 0x14FFFFFF);   // 右侧反光
    }

    /**
     * 一条数值槽：凹槽 + 渐变填充 + 顶部高光 + 末端亮线。
     *
     * @param frac  0~1
     * @param rgb   0xRRGGBB
     * @param pulse 0~1，低理智时让整条轻微呼吸（1 = 不变）
     */
    public static void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, double frac,
                           int rgb, float pulse, boolean glow) {
        int tinted = scale(rgb, pulse);
        if (HudChrome.bar(g, x, y, w, h, frac, tinted)) {
            return;
        }
        slot(g, x, y, w, h);

        int filled = (int) Math.round((w - 2) * Mth.clamp(frac, 0.0D, 1.0D));
        if (filled <= 0) {
            return;
        }
        int left = x + 1;
        int top = y + 1;
        int bottom = y + h - 1;
        int right = left + filled;

        int body = scale(rgb, pulse);
        int light = scale(rgb, pulse * 1.25F);
        // 竖向渐变：上亮下暗，条才有厚度
        g.fillGradient(left, top, right, bottom, 0xFF000000 | light, 0xFF000000 | body);
        // 顶部 1px 高光
        g.fill(left, top, right, top + 1, 0x66FFFFFF);
        // 末端亮线（读数边界）
        if (filled > 2) {
            g.fill(right - 1, top, right, bottom, 0xCCFFFFFF);
        }
        // 外发光：只在需要强调时画（低理智）
        if (glow) {
            g.fill(left, bottom, right, bottom + 1, 0x80FFFFFF & (0x00FFFFFF | (body & 0xFFFFFF)));
        }
    }

    /** 居中画一行文字（带投影）。 */
    public static void textCenter(GuiGraphicsExtractor g, Font font, Component text, int cx, int y, int color) {
        g.text(font, text, cx - font.width(text) / 2, y, color, true);
    }

    /** 居中画一行文字（字符串版）。 */
    public static void textCenter(GuiGraphicsExtractor g, Font font, String text, int cx, int y, int color) {
        g.text(font, text, cx - font.width(text) / 2, y, color, true);
    }

    /** 读配置里的主强调色。填错就当暗金，不崩。 */
    public static int accent() {
        String raw = EWClientConfig.HUD_ACCENT_COLOR.get();
        try {
            String value = raw.trim();
            if (value.startsWith("0x") || value.startsWith("0X")) {
                value = value.substring(2);
            }
            if (value.startsWith("#")) {
                value = value.substring(1);
            }
            return Integer.parseInt(value, 16) & 0xFFFFFF;
        } catch (RuntimeException bad) {
            return 0xC9A86A;
        }
    }

    /** 按比例缩放一个 0xRRGGBB 颜色，用来做同色系的明暗层次。 */
    public static int scale(int rgb, float factor) {
        int r = Mth.clamp(Math.round(((rgb >> 16) & 0xFF) * factor), 0, 255);
        int gg = Mth.clamp(Math.round(((rgb >> 8) & 0xFF) * factor), 0, 255);
        int b = Mth.clamp(Math.round((rgb & 0xFF) * factor), 0, 255);
        return (r << 16) | (gg << 8) | b;
    }

    /** 两个 0xRRGGBB 之间插值。 */
    public static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF;
        int ag = (a >> 8) & 0xFF;
        int ab = a & 0xFF;
        int br = (b >> 16) & 0xFF;
        int bg = (b >> 8) & 0xFF;
        int bb = b & 0xFF;
        int r = Math.round(ar + (br - ar) * t);
        int g = Math.round(ag + (bg - ag) * t);
        int bl = Math.round(ab + (bb - ab) * t);
        return (r << 16) | (g << 8) | bl;
    }

    private HudKit() {
    }
}
