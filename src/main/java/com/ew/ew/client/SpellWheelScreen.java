package com.ew.ew.client;

import com.ew.ew.spell.SpellDef;
import com.ew.ew.spell.SpellTier;
import com.ew.ew.spell.Spells;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 轮盘配置界面：左边选格子，右边点构式就放进去。
 *
 * <p>控件是自绘的 {@link ChromeButton}，配色跟着 `accentColor` 走，
 * 每行左边是构式字形（染色 = 该构式最低档的颜色）。
 */
public class SpellWheelScreen extends Screen {

    private static final int PANEL_W = 430;
    private static final int PANEL_H = 236;
    private static final int ROW = 24;
    private static final int BTN_W = 168;
    private static final int BTN_H = 20;

    private int selectedSlot;
    private int page;

    void refresh() { rebuildWidgets(); }

    private int panelX;
    private int panelY;
    private int leftX;
    private int rightX;
    private int topY;

    public SpellWheelScreen() {
        this(SpellWheel.selected());
    }

    public SpellWheelScreen(int selectedSlot) {
        super(Component.translatable("ew.wheel.title"));
        this.selectedSlot = selectedSlot;
    }

    @Override
    protected void init() {
        panelX = (this.width - PANEL_W) / 2;
        panelY = (this.height - PANEL_H) / 2;
        leftX = panelX + 34;
        rightX = panelX + 228;
        topY = panelY + 46;

        for (int i = 0; i < SpellWheel.SLOTS; i++) {
            final int index = i;
            SpellDef assigned = SpellWheel.def(index);
            addRenderableWidget(new ChromeButton(leftX, topY + i * ROW, BTN_W, BTN_H, slotLabel(index),
                    button -> {
                        selectedSlot = index;
                        rebuildWidgets();
                    },
                    assigned == null ? SpellGlyphs.EMPTY : SpellGlyphs.of(assigned)));
        }

        var spells = ClientSpells.all().stream().sorted(java.util.Comparator.comparing(d -> !d.id().startsWith("ew:learned/"))).toList();
        int pages = Math.max(1, (spells.size() + SpellWheel.SLOTS - 1) / SpellWheel.SLOTS);
        page = Math.min(page, pages - 1);
        int start = page * SpellWheel.SLOTS;
        for (int j = 0; j < SpellWheel.SLOTS && start + j < spells.size(); j++) {
            final SpellDef def = spells.get(start + j);
            addRenderableWidget(new ChromeButton(rightX, topY + j * ROW, BTN_W, BTN_H,
                    ClientSpells.title(def),
                    button -> {
                        SpellWheel.set(selectedSlot, def.id());
                        // 放好一格自动跳到下一格，连续排 6 格不用来回点
                        selectedSlot = (selectedSlot + 1) % SpellWheel.SLOTS;
                        rebuildWidgets();
                    },
                    SpellGlyphs.of(def)));
        }

        var selectedDef=SpellWheel.def(selectedSlot);
        if (selectedDef!=null && selectedDef.id().startsWith("ew:learned/"))
            addRenderableWidget(new ChromeButton(rightX+88,panelY+18,80,20,Component.literal("构式详情"),
                    b -> minecraft.setScreen(new FormulaScreen(this,selectedDef.id())),null));
        int bottom = topY + SpellWheel.SLOTS * ROW + 10;
        if (pages > 1) {
            addRenderableWidget(new ChromeButton(panelX+149, bottom, 32, BTN_H, Component.literal("<"),
                    button -> { page = (page+pages-1)%pages; rebuildWidgets(); }, null));
            addRenderableWidget(new ChromeButton(panelX+249, bottom, 32, BTN_H, Component.literal(">"),
                    button -> { page = (page+1)%pages; rebuildWidgets(); }, null));
        }
        addRenderableWidget(new ChromeButton(leftX, bottom, 96, BTN_H,
                Component.translatable("ew.wheel.clear"),
                button -> {
                    SpellWheel.set(selectedSlot, null);
                    rebuildWidgets();
                },
                null));
        addRenderableWidget(new ChromeButton(rightX + BTN_W - 96, bottom, 96, BTN_H,
                Component.translatable("gui.done"),
                button -> onClose(),
                null));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), 0xA0000000);
        HudKit.panel(graphics, panelX, panelY, PANEL_W, PANEL_H, 6);

        HudKit.textCenter(graphics, this.font, this.title.copy().withStyle(ChatFormatting.GOLD),
                panelX + PANEL_W / 2, panelY + 14, 0xFFFFE9A8);

        graphics.text(this.font, Component.translatable("ew.wheel.column.slots"),
                leftX, panelY + 28, 0xFF8E86A0, false);
        graphics.text(this.font, Component.translatable("ew.wheel.column.spells"),
                rightX, panelY + 28, 0xFF8E86A0, false);

        int pages = (ClientSpells.all().size()+SpellWheel.SLOTS-1)/SpellWheel.SLOTS;
        if (pages > 1) HudKit.textCenter(graphics, this.font, Component.literal((page+1)+" / "+pages),
                panelX+PANEL_W/2, topY+SpellWheel.SLOTS*ROW+16, 0xFFFFE9A8);

        // 选中的那一格：在按钮外圈铺一条强调色高亮带
        int accent = HudKit.accent();
        int bandY = topY + selectedSlot * ROW;
        graphics.fill(leftX - 4, bandY - 2, leftX + BTN_W + 1, bandY + BTN_H + 1, (0x28 << 24) | (accent & 0xFFFFFF));

        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private static int tierColor(SpellDef def) {
        return SpellTier.byIndex(def.tierMin()).color() & 0xFFFFFF;
    }

    private Component slotLabel(int index) {
        SpellDef def = SpellWheel.def(index);
        String name = def == null ? Component.translatable("ew.wheel.empty").getString()
                : ClientSpells.title(def).getString();
        return Component.literal((index + 1) + ". " + name);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
