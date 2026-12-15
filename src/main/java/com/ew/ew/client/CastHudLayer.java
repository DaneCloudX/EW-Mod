package com.ew.ew.client;

import com.ew.ew.spell.CastRules;
import com.ew.ew.config.EWClientConfig;
import com.ew.ew.config.EWConfig;
import com.ew.ew.spell.SpellCost;
import com.ew.ew.spell.SpellDef;
import com.ew.ew.spell.SpellTier;

import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.gui.GuiLayer;

/**
 * 蓄力时快捷栏上方的一条"施法提示"：图标 · 构式 · 档位 · 代价，下面一排档位刻度。
 *
 * <p>它是"你现在的选择"的唯一文字反馈 —— 法阵告诉你档位颜色，这一条告诉你具体数字，
 * 以及**这一发会不会动用理智**。
 */
public final class CastHudLayer implements GuiLayer {

    public static final Identifier ID = Identifier.fromNamespaceAndPath("ew", "cast_hud");
    public static final CastHudLayer INSTANCE = new CastHudLayer();

    private CastHudLayer() {
    }

    @Override
    public void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (!EWClientConfig.HUD_ENABLED.get() || !CastController.isCharging()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.options.hideGui || minecraft.screen != null) {
            return;
        }

        SpellDef def = CastController.activeSpell();
        if (def == null) {
            return;
        }
        SpellTier tier = SpellTier.byIndex(CastController.tier());
        double maxMana = ClientStats.maxMana(player);
        double cost = SpellCost.castMana(def, tier, maxMana);
        double mana = ClientStats.mana(player);

        Font font = minecraft.font;
        MutableComponent line = ClientSpells.title(def)
                .append(Component.literal("   ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.translatable(tier.translationKey())
                        .withStyle(style -> style.withColor(tier.color())))
                .append(Component.literal("   ").withStyle(ChatFormatting.DARK_GRAY));

        double fixed = SpellCost.castSanity(def, tier);
        double extra = SpellCost.overdraft(cost - mana, maxMana);
        double sanity = ClientStats.sanity(player);
        String mode = EWConfig.safe(EWConfig.CAST_OVERDRAFT_MODE);
        line = line.append(Component.literal(String.format(java.util.Locale.ROOT, "%.0f ", cost)))
                .append(Component.translatable("ew.hud.mana_short").withStyle(ChatFormatting.GRAY));
        if (fixed > 0 || extra > 0) {
            line = line.append(Component.translatable("ew.hud.sanity_cost",
                    String.format(java.util.Locale.ROOT, "%.2f", fixed + extra)).withStyle(ChatFormatting.RED));
        }
        if ((sanity <= fixed && fixed > 0) || !SpellCost.payable(sanity - fixed, extra)
                || (extra > 0 && !CastRules.allows(mode, true))) {
            line = line.append(Component.translatable("ew.hud.unpayable").withStyle(ChatFormatting.RED));
        } else if (extra > 0) {
            line = line.append(Component.translatable("AUTO".equals(mode) ? "ew.hud.auto" :
                    player.isShiftKeyDown() ? "ew.hud.confirmed" : "ew.hud.shift").withStyle(ChatFormatting.GOLD));
        }

        // ---- 面板：16px 图标 + 一行字
        int iconSize = 16;
        int pad = 5;
        int textX = iconSize + 6;
        int contentW = textX + font.width(line);
        int contentH = 16;
        int cx = graphics.guiWidth() / 2;
        int panelX = cx - (contentW + pad * 2) / 2 + pad;
        int panelY = graphics.guiHeight() - 64 - TaleHud.lift(graphics.guiWidth(),graphics.guiHeight());

        String warning=com.ew.ew.player.Mind.warning(sanity,sanity-fixed-extra,ClientStats.lockBelow(),
                ClientStats.decayBelow(),ClientStats.locked(player) || !EWConfig.safe(EWConfig.SANITY_LOCK_ENABLED));
        if (!warning.isEmpty() && (extra>0 || fixed>0))
            HudKit.textCenter(graphics,font,Component.literal(warning),cx,panelY-19,0xFFFF819D);
        HudKit.panel(graphics, panelX, panelY, contentW, contentH, pad);
        graphics.item(SpellIcons.icon(def), panelX, panelY);
        graphics.text(font, line, panelX + textX, panelY + 4, 0xFFFFFFFF, true);

        // ---- 档位刻度：一格一段，当前档亮、够不到的暗
        drawTierLadder(graphics, panelX, panelY + contentH + pad + 3, contentW, def, tier);
    }

    private static void drawTierLadder(GuiGraphicsExtractor graphics, int x, int y, int width,
                                       SpellDef def, SpellTier current) {
        int maxTier = Math.min(def.tierMax(), SpellTier.count() - 1);
        int count = maxTier - def.tierMin() + 1;
        if (count <= 0) {
            return;
        }
        int gap = 3;
        int cell = 16;
        int total = count * cell + (count - 1) * gap;
        int startX = x + (width - total) / 2;
        for (int i = 0; i < count; i++) {
            int index = def.tierMin() + i;
            int cx = startX + i * (cell + gap);
            int color = SpellTier.byIndex(index).color();
            boolean active = index == current.ordinal();
            if (active) {
                graphics.fill(cx, y, cx + cell, y + 3, 0xFF000000 | color);
                graphics.fill(cx, y - 1, cx + cell, y, 0x66FFFFFF);   // 顶上一条高光
            } else {
                graphics.fill(cx, y + 1, cx + cell, y + 2, 0x50FFFFFF);
            }
        }
    }
}
