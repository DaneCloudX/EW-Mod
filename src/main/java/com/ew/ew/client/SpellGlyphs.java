package com.ew.ew.client;

import com.ew.ew.spell.SpellDef;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * 构式字形：16×16 的两值小图，画的时候乘档位色。
 *
 * <p>比「借原版物品图标」好在语义对得上——火焰棒不叫 Flame Barrage，
 * 但一朵火苗叫。字形本身只有明暗两档，换档位不需要新图。
 *
 * <p>贴图缺失时自动退回原版物品图标（{@link SpellIcons}），不会画出空白格子。
 */
public final class SpellGlyphs {

    public static final Identifier FIRE = id("fire");
    public static final Identifier ICE = id("ice");
    public static final Identifier THUNDER = id("thunder");
    public static final Identifier HOLY = id("holy");
    public static final Identifier SHADOW = id("shadow");
    public static final Identifier EMPTY = id("empty");
    public static final Identifier ARCANE = id("arcane");
    public static final Identifier FALLBACK = id("fallback");

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath("ew", "textures/gui/glyph_" + name + ".png");
    }

    /** 元素 → 字形贴图。 */
    public static Identifier of(SpellDef def) {
        if (def == null) {
            return EMPTY;
        }
        return switch (def.element()) {
            case FIRE -> FIRE;
            case ICE -> ICE;
            case THUNDER -> THUNDER;
            case HOLY -> HOLY;
            case SHADOW -> SHADOW;
            case NONE -> ARCANE;
        };
    }

    /**
     * 画一个 16×16 字形。
     *
     * @param tint ARGB，通常传档位色
     * @return false 表示贴图缺失，调用方可以退回物品图标
     */
    public static boolean draw(GuiGraphicsExtractor g, Identifier glyph, int x, int y, int tint) {
        return draw(g, glyph, x, y, 16, tint);
    }

    public static boolean draw(GuiGraphicsExtractor g, Identifier glyph, int x, int y, int size, int tint) {
        if (glyph == null || !HudAssets.available(glyph)) {
            return false;
        }
        g.blit(RenderPipelines.GUI_TEXTURED, glyph, x, y, 0, 0, size, size, 16, 16, 16, 16, tint);
        return true;
    }

    /** 画构式的字形，缺图时退回物品图标。 */
    public static void drawForSpell(GuiGraphicsExtractor g, SpellDef def, int x, int y, int tint) {
        if (!draw(g, of(def), x, y, tint)) {
            g.item(SpellIcons.icon(def), x, y);
        }
    }

    /** 画构式的字形（指定尺寸），缺图时退回 16px 物品图标。 */
    public static void drawForSpell(GuiGraphicsExtractor g, SpellDef def, int x, int y, int size, int tint) {
        if (!draw(g, of(def), x, y, size, tint)) {
            g.item(SpellIcons.icon(def), x, y);
        }
    }

    private SpellGlyphs() {
    }
}
