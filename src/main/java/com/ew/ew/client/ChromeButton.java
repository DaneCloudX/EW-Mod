package com.ew.ew.client;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * 自绘按钮：暗底 + 强调色描边 + 可选字形，悬停时整块提亮。
 *
 * <p>用它替掉原版灰色按钮，是因为原版按钮的灰和模组的暗金面板放在一起像两套 UI。
 * 颜色全部来自 {@link HudKit#accent()}，所以配置换色时按钮跟着换。
 */
public class ChromeButton extends Button {

    private final @Nullable Identifier glyph;

    public ChromeButton(int x, int y, int width, int height, Component message,
                        OnPress onPress, @Nullable Identifier glyph) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        this.glyph = glyph;
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        int accent = HudKit.accent();
        boolean hovered = this.isHoveredOrFocused();
        boolean active = this.active;

        int x = this.getX();
        int y = this.getY();
        int w = this.getWidth();
        int h = this.getHeight();

        int body = !active ? 0x90110E18 : hovered ? 0xE6241E2E : 0xE016131F;
        g.fill(x, y, x + w, y + h, body);
        g.fill(x, y, x + w, y + 1, hovered && active ? 0x30FFFFFF : 0x18FFFFFF);
        g.fill(x, y + h - 1, x + w, y + h, 0x50000000);

        int lineAlpha = !active ? 0x40 : hovered ? 0xFF : 0x80;
        int line = (lineAlpha << 24) | (accent & 0xFFFFFF);
        g.fill(x, y, x + w, y + 1, line);
        g.fill(x, y + h - 1, x + w, y + h, line);
        g.fill(x, y, x + 1, y + h, line);
        g.fill(x + w - 1, y, x + w, y + h, line);

        int textX = x + 6;
        if (this.glyph != null) {
            SpellGlyphs.draw(g, this.glyph, x + 5, y + (h - 16) / 2,
                    active ? 0xFFD9D2E4 : 0x80D9D2E4);
            textX = x + 24;
        }

        var font = Minecraft.getInstance().font;
        Component message = this.getMessage();
        int available = x + w - 6 - textX;
        int tx = textX + Math.max(0, (available - font.width(message)) / 2);
        int color = !active ? 0xFF6B6480 : hovered ? 0xFFFFFFFF : 0xFFE4DEF0;
        g.text(font, message, tx, y + (h - 8) / 2, color, true);
    }
}
