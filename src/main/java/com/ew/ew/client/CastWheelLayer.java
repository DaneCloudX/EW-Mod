package com.ew.ew.client;

import com.ew.ew.config.EWClientConfig;
import com.ew.ew.spell.SpellDef;
import com.ew.ew.spell.SpellTier;

import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.gui.GuiLayer;

/**
 * R 键轮盘：6 个格子在半径 92 的圆上，鼠标指向哪格高亮哪格。
 *
 * <p>这一版是 P1 重做后的几何：
 * <ul>
 *   <li>半径 92、格宽 92、格高 22 —— 相邻格子在竖直方向最少差 46，**不会叠压**；</li>
 *   <li>外圈法阵是一张 256×256 的环形贴图（8 段、四角留缺口），一次绘制而不是 96 颗小方块；</li>
 *   <li>选中提示不再画在格子里面，而是**格子外侧** r=106～112 的一段弧，hover 时整段点亮。</li>
 * </ul>
 */
public final class CastWheelLayer implements GuiLayer {

    public static final Identifier ID = Identifier.fromNamespaceAndPath("ew", "cast_wheel");
    public static final CastWheelLayer INSTANCE = new CastWheelLayer();

    private static final Identifier RING = Identifier.fromNamespaceAndPath("ew", "textures/gui/wheel_ring.png");

    private static final int CELL_W = 92;
    private static final int CELL_H = 22;
    private static final double RADIUS = 92.0D;

    /** 环形贴图是 256×256，中心在 (128,128)，环带在半径 106～112。 */
    private static final int RING_TEX = 256;
    private static final double ARC_RADIUS = 109.0D;
    private static final double ARC_HALF_DEG = 24.0D;

    private CastWheelLayer() {
    }

    @Override
    public void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (!EWClientConfig.HUD_ENABLED.get() || !CastController.isWheelOpen()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.options.hideGui || minecraft.screen != null) {
            return;
        }

        int cx = graphics.guiWidth() / 2;
        int cy = graphics.guiHeight() / 2;
        int accent = HudKit.accent();

        // 世界压暗
        graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), 0x70000000);

        // 法阵环：一张图，染色到强调色
        if (HudAssets.available(RING)) {
            graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,
                    RING, cx - RING_TEX / 2, cy - RING_TEX / 2,
                    0, 0, RING_TEX, RING_TEX, RING_TEX, RING_TEX, RING_TEX, RING_TEX,
                    0x88_000000 | accent);
        }

        int hover = CastController.wheelHover();
        int current = SpellWheel.selected();

        // 先画 6 个格子
        for (int i = 0; i < SpellWheel.SLOTS; i++) {
            double angle = angleOf(i);
            int cellX = cx + (int) Math.round(Math.cos(angle) * RADIUS) - CELL_W / 2;
            int cellY = cy + (int) Math.round(Math.sin(angle) * RADIUS) - CELL_H / 2;
            boolean active = i == hover;
            boolean selected = i == current;
            drawCell(graphics, cellX, cellY, SpellWheel.def(i), active, selected, accent);
        }

        // 再画外侧弧：选中的那一格留一段暗弧，hover 的那一格点亮并向外挪
        for (int i = 0; i < SpellWheel.SLOTS; i++) {
            if (SpellWheel.def(i) == null) {
                continue;
            }
            double angle = (-90.0D + i * (360.0D / SpellWheel.SLOTS));
            if (i == hover) {
                drawArc(graphics, cx, cy, angle, ARC_RADIUS + 2.0D, (0xC0 << 24) | accent);
            } else if (i == current) {
                drawArc(graphics, cx, cy, angle, ARC_RADIUS, (0x50 << 24) | accent);
            }
        }

        // 中心：优先显示 hover 的那一格（预览「松开就放这个」），没有 hover 才回落到当前选中
        SpellDef center = hover >= 0 ? SpellWheel.def(hover) : SpellWheel.def(current);
        if (center != null) {
            int color = SpellTier.byIndex(center.tierMin()).color();
            drawSmallRing(graphics, cx, cy, 15.0D, (0x60 << 24) | (color & 0xFFFFFF));
            SpellGlyphs.drawForSpell(graphics, center, cx - 8, cy - 8, 0xFF000000 | (color & 0xFFFFFF));
        }

        // 顶部提示
        Component hint = Component.translatable("ew.wheel.hint").withStyle(ChatFormatting.GRAY);
        HudKit.textCenter(graphics, minecraft.font, hint, cx, 16, 0xFFB9B2C6);
    }

    private static double angleOf(int slot) {
        return Math.toRadians(-90.0D + slot * (360.0D / SpellWheel.SLOTS));
    }

    private static void drawCell(GuiGraphicsExtractor g, int x, int y, SpellDef def,
                                 boolean active, boolean selected, int accent) {
        int body = def == null ? 0xA0110E18
                : active ? 0xE6241E2E : selected ? 0xD01A1626 : 0xC016131F;
        g.fill(x, y, x + CELL_W, y + CELL_H, body);
        // 上亮下暗的斜面
        g.fill(x, y, x + CELL_W, y + 1, active ? 0x30FFFFFF : 0x18FFFFFF);
        g.fill(x, y + CELL_H - 1, x + CELL_W, y + CELL_H, 0x50000000);

        if (active) {
            int line = 0xFF000000 | accent;
            g.fill(x, y, x + CELL_W, y + 1, line);
            g.fill(x, y + CELL_H - 1, x + CELL_W, y + CELL_H, line);
            g.fill(x, y, x + 1, y + CELL_H, line);
            g.fill(x + CELL_W - 1, y, x + CELL_W, y + CELL_H, line);
        } else if (selected) {
            int line = (0x70 << 24) | accent;
            g.fill(x, y, x + CELL_W, y + 1, line);
            g.fill(x, y + CELL_H - 1, x + CELL_W, y + CELL_H, line);
        }

        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        if (def == null) {
            SpellGlyphs.draw(g, SpellGlyphs.EMPTY, x + 4, y + 3, 0x60FFFFFF);
            HudKit.textCenter(g, font, Component.translatable("ew.wheel.empty"),
                    x + 28 + (CELL_W - 32) / 2, y + 7, 0xFF6B6478);
            return;
        }

        int color = SpellTier.byIndex(def.tierMin()).color();
        SpellGlyphs.drawForSpell(g, def, x + 4, y + 3, 0xFF000000 | (color & 0xFFFFFF));
        int textColor = active ? 0xFFFFFFFF : 0xFFD9D2E4;
        g.text(font, ClientSpells.title(def), x + 24, y + 7, textColor, true);
    }

    /** 沿圆弧画一段 3px 粗的短线。 */
    private static void drawArc(GuiGraphicsExtractor g, int cx, int cy, double centerDeg,
                                double radius, int color) {
        int steps = 30;
        for (int i = 0; i <= steps; i++) {
            double deg = centerDeg - ARC_HALF_DEG + (2.0D * ARC_HALF_DEG) * i / steps;
            double rad = Math.toRadians(deg);
            int x = cx + (int) Math.round(Math.cos(rad) * radius);
            int y = cy + (int) Math.round(Math.sin(rad) * radius);
            g.fill(x - 1, y - 1, x + 2, y + 2, color);
        }
    }

    /** 中心那一圈细环：36 段小方块拼的圆。 */
    private static void drawSmallRing(GuiGraphicsExtractor g, int cx, int cy, double radius, int color) {
        int steps = 36;
        for (int i = 0; i < steps; i++) {
            double rad = Math.PI * 2.0D * i / steps;
            int x = cx + (int) Math.round(Math.cos(rad) * radius);
            int y = cy + (int) Math.round(Math.sin(rad) * radius);
            g.fill(x, y, x + 1, y + 1, color);
        }
    }
}
