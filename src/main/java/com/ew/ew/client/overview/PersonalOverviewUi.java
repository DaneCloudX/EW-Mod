package com.ew.ew.client.overview;

import com.mojang.blaze3d.platform.InputConstants;
import com.ew.ew.EWMod;
import com.ew.ew.client.EWKeyMappings;
import com.ew.ew.config.EWClientConfig;
import com.ew.ew.overview.OverviewLayout;
import com.ew.ew.overview.OverviewModel.BuildEntry;
import com.ew.ew.overview.OverviewModel.BuildEntryType;
import com.ew.ew.overview.OverviewModel.OverviewSnapshot;
import com.ew.ew.overview.OverviewModel.PersonalMode;
import com.ew.ew.overview.OverviewModel.PersonalSnapshot;
import com.ew.ew.overview.OverviewModel.SoulWeaponStatus;
import com.ew.ew.overview.OverviewModel.SpellEntry;
import com.ew.ew.player.Fate;
import com.ew.ew.player.PathRole;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.gui.GuiLayer;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;

/**
 * Alt 双页个人总览：按住 Alt 的速览 GuiLayer 与单击 Alt 打开的独立 Screen
 * 共用 {@link #draw(GuiGraphicsExtractor, boolean)} 这一套布局和绘制代码。
 *
 * <p>第 1 页是个人与构筑，第 2 页是构式与装备判定。第 2 页的长构式列表用
 * {@link OverviewLayout#paginateList(int, int, int)} 分页，PgUp / PgDn 同时承担主翻页与
 * 页内翻页：第 1 页 → 第 2 页第 1 页列表 → 第 2 页后续列表页，反向逐级返回。
 */
public final class PersonalOverviewUi extends Screen {

    public static final Identifier PEEK_ID = Identifier.fromNamespaceAndPath(EWMod.MODID,
            "personal_overview_peek");
    public static final PeekLayer PEEK_LAYER = new PeekLayer();

    private static final int SPELL_PAGE_SIZE = 8;
    private static final int BG = 0x071420;
    private static final int SUB = 0x102332;
    private static final int BORDER = 0x365467;
    private static final int ACCENT = 0x73ECF3;
    private static final int HP = 0xFF565E;
    private static final int MP = 0x50EBF2;
    private static final int SAN = 0xC696FF;
    private static final int WARN = 0xFFBC57;
    private static final int OK = 0x67EFAD;
    private static final int TEXT = 0xEAF8FF;
    private static final int DIM = 0x8BA9B8;

    private record Rect(int x, int y, int w, int h) {
        boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private record Controls(float factor, int logicalW, int logicalH,
                            int panelX, int panelY, int panelW, int panelH,
                            Rect tab1, Rect tab2, Rect prev, Rect next, Rect close,
                            int contentTop, int contentBottom) {
    }

    private boolean pageRepeatHeld;
    private int pageRepeatDirection;
    private int pageRepeatKeyCode;
    private long pageRepeatAtNanos;

    public PersonalOverviewUi() {
        super(Component.translatable("ew.overview.personal.title"));
    }

    @Override
    protected void init() {
        // 自绘双页，无需原版 widget。
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // 不让原版先铺一层模糊背景；draw 里统一铺科技终端暗幕。
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        draw(graphics, true, 0, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (event.button() != 0 || minecraft == null) {
            return false;
        }
        OverviewSettings settings = OverviewSettings.active();
        Controls c = controls(width, height, 0, settings, font);
        double lx = event.x() / c.factor();
        double ly = event.y() / c.factor();
        if (c.tab1().contains(lx, ly)) {
            ClientOverviewStore.setPersonalMainPage(0);
            ClientOverviewStore.setPersonalSpellPage(0);
            return true;
        }
        if (c.tab2().contains(lx, ly)) {
            ClientOverviewStore.setPersonalMainPage(1);
            ClientOverviewStore.setPersonalSpellPage(0);
            return true;
        }
        if (c.close().contains(lx, ly)) {
            onClose();
            return true;
        }
        if (c.prev().contains(lx, ly)) {
            if (canPrev()) {
                turnPage(-1);
            }
            return true;
        }
        if (c.next().contains(lx, ly)) {
            if (canNext()) {
                turnPage(1);
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy == 0.0D) {
            return false;
        }
        turnPage(dy > 0.0D ? -1 : 1);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (EWKeyMappings.PAGE_PREV.matches(event)) {
            beginPageRepeat(-1, key);
            return true;
        }
        if (EWKeyMappings.PAGE_NEXT.matches(event)) {
            beginPageRepeat(1, key);
            return true;
        }
        if (EWKeyMappings.OVERVIEW.matches(event)
                && OverviewSettings.active().personalMode == PersonalMode.TOGGLE) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (EWKeyMappings.PAGE_PREV.matches(event) || EWKeyMappings.PAGE_NEXT.matches(event)) {
            pageRepeatHeld = false;
            return true;
        }
        return super.keyReleased(event);
    }

    @Override
    public void tick() {
        super.tick();
        // 独立 Screen 也要有失焦/丢 release 的防卡键：窗口失焦或物理键已松开时立即停掉
        // 本页的连发锁存；不能依赖系统一定把 KeyReleased 送进 Screen。
        if (minecraft == null || !minecraft.isWindowActive()) {
            pageRepeatHeld = false;
            return;
        }
        if (!pageRepeatHeld) {
            return;
        }
        if (!InputConstants.isKeyDown(minecraft.getWindow(), pageRepeatKeyCode)) {
            pageRepeatHeld = false;
            return;
        }
        long now = System.nanoTime();
        if (now >= pageRepeatAtNanos) {
            turnPage(pageRepeatDirection);
            pageRepeatAtNanos = now + OverviewInput.REPEAT_INTERVAL_NANOS;
        }
    }

    /**
     * 独立 Screen 走 Screen 自己的 keyPressed / tick 生命周期，但连发节奏仍严格复用总览的
     * 350 ms 首次延迟、180 ms 间隔；原版操作系统的 key-repeat 事件不会额外翻页。
     */
    private void beginPageRepeat(int direction, int keyCode) {
        if (pageRepeatHeld) {
            return;
        }
        pageRepeatHeld = true;
        pageRepeatDirection = direction;
        pageRepeatKeyCode = keyCode;
        turnPage(direction);
        pageRepeatAtNanos = System.nanoTime() + OverviewInput.REPEAT_DELAY_NANOS;
    }

    /**
     * PgUp / PgDn 的共享翻页逻辑：第 1 页 ⇄ 第 2 页，并在第 2 页内翻构式列表。
     * 无论 Peek 还是独立 Screen 都调用这里，因此两者的页状态完全一致。
     */
    public static void turnPage(int delta) {
        if (delta == 0) {
            return;
        }
        int main = ClientOverviewStore.personalMainPage();
        int spellPage = ClientOverviewStore.personalSpellPage();
        if (main == 0 && delta > 0) {
            ClientOverviewStore.setPersonalMainPage(1);
            ClientOverviewStore.setPersonalSpellPage(0);
            return;
        }
        if (main == 0) {
            return;
        }
        int total = ClientOverviewStore.snapshot().personal().spells().size();
        OverviewLayout.ListPage page = OverviewLayout.paginateList(total, SPELL_PAGE_SIZE, spellPage);
        if (delta > 0) {
            if (page.page() + 1 < page.pageCount()) {
                ClientOverviewStore.setPersonalSpellPage(page.page() + 1);
            }
        } else {
            if (page.page() > 0) {
                ClientOverviewStore.setPersonalSpellPage(page.page() - 1);
            } else {
                ClientOverviewStore.setPersonalMainPage(0);
                ClientOverviewStore.setPersonalSpellPage(0);
            }
        }
    }

    /** 逻辑页总数：主页面 0 + 第 2 页构式列表页数（列表至少 1 页）。 */
    public static int pageCount() {
        int total = ClientOverviewStore.snapshot().personal().spells().size();
        return 1 + OverviewLayout.paginateList(total, SPELL_PAGE_SIZE,
                ClientOverviewStore.personalSpellPage()).pageCount();
    }

    private static int pageIndex() {
        if (ClientOverviewStore.personalMainPage() == 0) {
            return 0;
        }
        int total = ClientOverviewStore.snapshot().personal().spells().size();
        return 1 + OverviewLayout.paginateList(total, SPELL_PAGE_SIZE,
                ClientOverviewStore.personalSpellPage()).page();
    }

    public static boolean canPrev() {
        return pageIndex() > 0;
    }

    public static boolean canNext() {
        return pageIndex() + 1 < pageCount();
    }

    /** 绘制与鼠标命中共用的小几何模型；topInset 只改变预览时的纵向起点。 */
    private static Controls controls(int guiWidth, int guiHeight, int topInsetPixels,
                                     OverviewSettings settings, Font font) {
        float factor = Math.clamp(settings.personalScale, 50, 200) / 100.0F;
        int top = Math.max(0, topInsetPixels);
        int logicalW = Math.max(1, (int) (guiWidth / factor));
        int logicalH = Math.max(1, (int) (Math.max(1, guiHeight - top) / factor));
        int panelW = Math.min(720, Math.max(120, logicalW - 16));
        int panelH = Math.min(390, Math.max(110, logicalH - 20));
        int px = (logicalW - panelW) / 2;
        int py = (logicalH - panelH) / 2;
        int tabY = py + 21;
        int tabH = 12;
        int tab1W = font.width(tr("ew.overview.personal.tab1")) + 10;
        Rect tab1 = new Rect(px + 12, tabY, tab1W, tabH);
        int tab2W = font.width(tr("ew.overview.personal.tab2")) + 10;
        Rect tab2 = new Rect(tab1.x() + tab1.w() + 4, tabY, tab2W, tabH);
        int buttonY = py + panelH - 24;
        int buttonH = 15;
        int prevW = font.width(tr("ew.overview.personal.prev")) + 14;
        int nextW = font.width(tr("ew.overview.personal.next")) + 14;
        int closeW = font.width(tr("ew.overview.personal.close")) + 14;
        Rect prev = new Rect(px + 12, buttonY, prevW, buttonH);
        Rect next = new Rect(prev.x() + prev.w() + 4, buttonY, nextW, buttonH);
        Rect close = new Rect(px + panelW - 12 - closeW, buttonY, closeW, buttonH);
        return new Controls(factor, logicalW, logicalH, px, py, panelW, panelH,
                tab1, tab2, prev, next, close, py + 38, buttonY - 3);
    }

    /** 按住 Alt 的速览层：只在状态机确认 PERSONAL_PEEK 且当前没有 Screen 时绘制。 */
    public static final class PeekLayer implements GuiLayer {
        private PeekLayer() {
        }

        @Override
        public void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
            OverviewSettings settings = OverviewSettings.active();
            if (!settings.enabled || !EWClientConfig.HUD_ENABLED.get()) {
                return;
            }
            if (ClientOverviewStore.input().state() != OverviewInput.State.PERSONAL_PEEK) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null || minecraft.options.hideGui) {
                return;
            }
            draw(graphics, false);
        }
    }

    /** Peek 与 Screen 的共同入口；所有坐标先在逻辑屏幕里布局，再统一缩放。 */
    public static void draw(GuiGraphicsExtractor g, boolean screenMode) {
        draw(g, screenMode, 0);
    }

    /**
     * 与真实 Screen/Peek 共用绘制；topInsetPixels 供模拟预览页把顶部控制条留在外面，
     * 其余布局/水印/翻页与真实个人总览逐像素同一套代码。
     */
    public static void draw(GuiGraphicsExtractor g, boolean screenMode, int topInsetPixels) {
        draw(g, screenMode, topInsetPixels, -1, -1);
    }

    public static void draw(GuiGraphicsExtractor g, boolean screenMode, int topInsetPixels,
                            int mouseX, int mouseY) {
        OverviewSettings settings = OverviewSettings.active();
        OverviewSnapshot snapshot = ClientOverviewStore.snapshot();
        PersonalSnapshot personal = snapshot.personal();
        Font font = Minecraft.getInstance().font;
        Controls c = controls(g.guiWidth(), g.guiHeight(), topInsetPixels, settings, font);
        float factor = c.factor();
        int top = Math.max(0, topInsetPixels);
        int logicalW = c.logicalW();
        int logicalH = c.logicalH();
        boolean hasMouse = mouseX >= 0 && mouseY >= 0;
        double lmx = hasMouse ? mouseX / factor : -1.0D;
        double lmy = hasMouse ? (mouseY - top) / factor : -1.0D;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(0, top);
        pose.scale(factor, factor);
        try {
            g.fill(0, 0, logicalW, logicalH, 0xA0000000);
            int panelW = c.panelW();
            int panelH = c.panelH();
            int px = c.panelX();
            int py = c.panelY();
            int alpha = alpha(settings.personalOpacity);
            g.fill(px, py, px + panelW, py + panelH, argb(alpha, BG));
            g.fill(px, py, px + panelW, py + 1, argb(Math.max(alpha, 200), ACCENT));
            g.fill(px, py, px + 1, py + panelH, argb(alpha, BORDER));
            g.fill(px + panelW - 1, py, px + panelW, py + panelH, argb(alpha, BORDER));
            g.fill(px, py + panelH - 1, px + panelW, py + panelH, argb(alpha, BORDER));
            if (ClientOverviewStore.isPreview()) {
                g.fill(px, py, px + 2, py + panelH, argb(255, WARN));
            }

            int x = px + 12;
            int right = px + panelW - 12;
            g.text(font, tr("ew.overview.personal.title"), x, py + 10, argb(255, ACCENT), true);
            if (ClientOverviewStore.isPreview()) {
                String preview = tr("ew.overview.personal.preview");
                g.text(font, preview, right - font.width(preview), py + 10,
                        argb(255, WARN), true);
            }
            int page = Math.clamp(ClientOverviewStore.personalMainPage(), 0, 1);
            drawTab(g, font, c.tab1(), tr("ew.overview.personal.tab1"), page == 0,
                    hasMouse && c.tab1().contains(lmx, lmy), settings);
            drawTab(g, font, c.tab2(), tr("ew.overview.personal.tab2"), page == 1,
                    hasMouse && c.tab2().contains(lmx, lmy), settings);
            String pageMark = tr("ew.overview.page_indicator", page + 1, 2);
            g.text(font, pageMark, right - font.width(pageMark), py + 23, argb(255, DIM), false);

            int contentTop = c.contentTop();
            int footerY = c.contentBottom();
            if (page == 0) {
                drawPersonalPage(g, font, personal, x, contentTop, right, footerY);
            } else {
                drawBuildPage(g, font, personal, x, contentTop, right, footerY);
            }
            if (screenMode) {
                drawFooterButton(g, font, c.prev(), tr("ew.overview.personal.prev"),
                        canPrev(), hasMouse && c.prev().contains(lmx, lmy), settings);
                drawFooterButton(g, font, c.next(), tr("ew.overview.personal.next"),
                        canNext(), hasMouse && c.next().contains(lmx, lmy), settings);
                drawFooterButton(g, font, c.close(), tr("ew.overview.personal.close"),
                        true, hasMouse && c.close().contains(lmx, lmy), settings);
            } else {
                String footer = tr("ew.overview.personal.footer_peek");
                g.text(font, fit(font, footer, panelW - 24), x, py + panelH - 12,
                        argb(255, DIM), false);
            }
        } finally {
            pose.popMatrix();
        }
    }

    private static void drawTab(GuiGraphicsExtractor g, Font font, Rect rect, String label,
                                boolean selected, boolean hover, OverviewSettings settings) {
        int alpha = alpha(settings.personalOpacity);
        int body = selected ? argb(Math.max(alpha, 215), ACCENT)
                : hover ? argb(alpha, 0x35566B) : argb(alpha, SUB);
        g.fill(rect.x(), rect.y(), rect.x() + rect.w(), rect.y() + rect.h(), body);
        if (hover && !selected) {
            g.fill(rect.x(), rect.y(), rect.x() + rect.w(), rect.y() + 1, ACCENT);
        }
        g.centeredText(font, label, rect.x() + rect.w() / 2,
                rect.y() + Math.max(1, (rect.h() - 8) / 2),
                selected ? 0xFF05151F : argb(255, TEXT));
    }

    private static void drawFooterButton(GuiGraphicsExtractor g, Font font, Rect rect,
                                         String label, boolean enabled, boolean hover,
                                         OverviewSettings settings) {
        int alpha = alpha(settings.personalOpacity);
        int body = !enabled ? argb(Math.max(60, alpha / 2), SUB)
                : hover ? argb(alpha, 0x35566B) : argb(alpha, SUB);
        g.fill(rect.x(), rect.y(), rect.x() + rect.w(), rect.y() + rect.h(), body);
        if (enabled && hover) {
            g.fill(rect.x(), rect.y(), rect.x() + rect.w(), rect.y() + 1, ACCENT);
        }
        g.centeredText(font, label, rect.x() + rect.w() / 2,
                rect.y() + Math.max(1, (rect.h() - 8) / 2),
                enabled ? (hover ? 0xFFFFFFFF : argb(255, TEXT)) : argb(150, DIM));
    }

    private static void drawPersonalPage(
            GuiGraphicsExtractor g, Font font, PersonalSnapshot p,
            int x, int y, int right, int footerY) {
        int line = 11;
        String name = p.identity().name().isBlank() ? tr("ew.overview.personal.unknown") : p.identity().name();
        g.text(font, fit(font, name, right - x), x, y, argb(255, ACCENT), true);
        y += line;

        String role = roleLabel(p.roleId());
        if (p.roleId() >= 0) {
            role = role + " · " + tr(p.awake() ? "ew.overview.personal.awakened"
                    : "ew.overview.personal.not_awakened");
        }
        g.text(font, fit(font, tr("ew.overview.personal.ancient_role") + "：" + role, right - x),
                x, y, argb(255, TEXT), false);
        y += line;

        String model = p.taleModel().isBlank() ? "—" : p.taleModel();
        String modelLine = tr("ew.overview.personal.tale_model") + "（"
                + tr("ew.overview.personal.tale_model_note") + "）：" + model;
        g.text(font, fit(font, modelLine, right - x), x, y, argb(255, MP), false);
        y += line;

        g.text(font, fit(font, tr("ew.overview.personal.fate") + "：" + fateLabel(p.fateId()),
                right - x), x, y, argb(255, SAN), false);
        y += line;

        g.text(font, fit(font, tr("ew.overview.personal.health") + "  "
                + raw(p.health()) + " / " + raw(p.maxHealth()), right - x), x, y,
                argb(255, HP), false);
        y += line;
        g.text(font, fit(font, tr("ew.overview.personal.mana") + "  "
                + raw(p.mana()) + " / " + raw(p.maxMana()), right - x), x, y,
                argb(255, MP), false);
        y += line;
        g.text(font, fit(font, tr("ew.overview.personal.sanity") + "  "
                + raw(p.sanity()) + " / " + raw(p.maxSanity()), right - x), x, y,
                argb(255, SAN), false);
        y += line;

        String sanityFlags = tr("ew.overview.personal.sanity_locked") + "："
                + tr(p.sanityLocked() ? "ew.overview.personal.yes" : "ew.overview.personal.no")
                + "  ·  " + tr("ew.overview.personal.mind_stage") + "："
                + tr("ew.overview.personal.stage." + p.mindStage());
        g.text(font, fit(font, sanityFlags, right - x), x, y, argb(255, WARN), false);
        y += line;
        if (p.monster() || p.monsterPending()) {
            String state = (p.monster() ? tr("ew.overview.personal.monster") : "")
                    + (p.monster() && p.monsterPending() ? " · " : "")
                    + (p.monsterPending() ? tr("ew.overview.personal.pending") : "");
            g.text(font, fit(font, state, right - x), x, y, argb(255, HP), true);
            y += line;
        }

        if (!p.hasTrialSummary() || y + line >= footerY) {
            return;
        }
        y += 3;
        g.fill(x, y, right, y + 1, argb(100, BORDER));
        y += 5;
        g.text(font, tr("ew.overview.personal.trial"), x, y, argb(255, ACCENT), true);
        y += line;
        if (!p.trialRoute().isBlank() && y + 8 <= footerY) {
            g.text(font, fit(font, tr("ew.overview.personal.route") + "：" + p.trialRoute(), right - x),
                    x, y, argb(255, TEXT), false);
            y += line;
        }
        List<BuildEntry> entries = p.buildEntries();
        int index = 0;
        for (; index < entries.size(); index++) {
            if (y + 8 > footerY) {
                break;
            }
            BuildEntry entry = entries.get(index);
            String text = "[" + buildTypeLabel(entry.type()) + "] " + entry.label()
                    + (entry.detail().isBlank() ? "" : " · " + entry.detail());
            g.text(font, fit(font, text, right - x), x, y, buildColor(entry.type()), false);
            y += line;
        }
        if (index < entries.size() && y + 8 <= footerY) {
            g.text(font, tr("ew.overview.personal.more", entries.size() - index), x, y,
                    argb(255, DIM), false);
        }
    }

    private static void drawBuildPage(
            GuiGraphicsExtractor g, Font font, PersonalSnapshot p,
            int x, int y, int right, int footerY) {
        List<SpellEntry> spells = p.spells();
        OverviewLayout.ListPage listPage = OverviewLayout.paginateList(spells.size(), SPELL_PAGE_SIZE,
                ClientOverviewStore.personalSpellPage());
        ClientOverviewStore.setPersonalSpellPage(listPage.page());
        g.text(font, tr("ew.overview.personal.spells") + "  (" + spells.size() + ")", x, y,
                argb(255, ACCENT), true);
        String spellMark = tr("ew.overview.personal.spell_page", listPage.page() + 1,
                listPage.pageCount());
        g.text(font, fit(font, spellMark, 110), right - Math.min(110, font.width(spellMark)), y,
                argb(255, DIM), false);
        y += 12;
        if (spells.isEmpty()) {
            g.text(font, tr("ew.overview.personal.no_spells"), x + 2, y, argb(255, DIM), false);
            y += 12;
        } else {
            for (int i = listPage.startIndex(); i < listPage.endIndex(); i++) {
                if (y + 8 > footerY) {
                    break;
                }
                SpellEntry spell = spells.get(i);
                String prof = tr("ew.overview.personal.proficiency", spell.level(), spell.xp(),
                        spell.nextLevelXp());
                int profW = font.width(prof);
                g.fill(x, y - 1, right, y + 8, argb(100, SUB));
                g.text(font, fit(font, spell.name(), Math.max(8, right - x - profW - 10)),
                        x + 3, y, argb(255, TEXT), false);
                g.text(font, prof, right - profW, y, argb(255, spell.level() >= 3 ? OK : DIM), false);
                y += 10;
            }
            y += 4;
        }

        g.fill(x, y, right, y + 1, argb(100, BORDER));
        y += 5;
        g.text(font, tr("ew.overview.personal.main_hand"), x, y, argb(255, ACCENT), true);
        y += 10;
        String hand = p.mainHandName().isBlank() ? tr("ew.overview.personal.empty_hand") : p.mainHandName();
        g.text(font, fit(font, hand, right - x), x, y, argb(255, TEXT), false);
        y += 10;
        String judges;
        if (!p.mainHandJudges().isEmpty()) {
            judges = String.join(" / ", p.mainHandJudges());
        } else {
            judges = tr(p.judgeTableSynced() ? "ew.overview.personal.no_judges"
                    : "ew.overview.personal.judges_unsynced");
        }
        if (!p.mainHandJudges().isEmpty() && !p.judgeTableSynced()) {
            judges = judges + "  (" + tr("ew.overview.personal.judges_unsynced") + ")";
        }
        g.text(font, fit(font, judges, right - x), x, y, argb(255, WARN), false);
        y += 13;

        if (y + 9 > footerY) {
            return;
        }
        g.fill(x, y, right, y + 1, argb(100, BORDER));
        y += 5;
        g.text(font, tr("ew.overview.personal.soul_weapons"), x, y, argb(255, ACCENT), true);
        y += 10;
        if (p.soulWeapons().isEmpty()) {
            if (y + 8 <= footerY) {
                g.text(font, tr("ew.overview.personal.no_soul"), x, y, argb(255, DIM), false);
            }
            return;
        }
        int shown = 0;
        for (SoulWeaponStatus weapon : p.soulWeapons()) {
            if (y + 8 > footerY) {
                break;
            }
            String text = weapon.location() + " · " + weapon.name() + " · "
                    + tr(weapon.sealed() ? "ew.overview.personal.sealed"
                    : "ew.overview.personal.unsealed");
            g.text(font, fit(font, text, right - x), x, y,
                    argb(255, weapon.sealed() ? WARN : OK), false);
            y += 10;
            shown++;
        }
        if (shown < p.soulWeapons().size() && y + 8 <= footerY) {
            g.text(font, tr("ew.overview.personal.more", p.soulWeapons().size() - shown),
                    x, y, argb(255, DIM), false);
        }
    }

    private static String roleLabel(int roleId) {
        PathRole[] roles = PathRole.values();
        return roleId >= 0 && roleId < roles.length ? roles[roleId].title
                : tr("ew.overview.role.none");
    }

    private static String fateLabel(String fateId) {
        if (fateId == null || fateId.isBlank()) {
            return tr("ew.overview.personal.fate_unset");
        }
        try {
            Fate fate = Fate.valueOf(fateId);
            return fate.title + "（" + fate.rate() + "）";
        } catch (IllegalArgumentException unknown) {
            return fateId;
        }
    }

    private static String buildTypeLabel(BuildEntryType type) {
        return switch (type) {
            case BLESSING -> tr("ew.overview.build.blessing");
            case ROOM_EFFECT -> tr("ew.overview.build.room_effect");
            case RELIC -> tr("ew.overview.build.relic");
            case CURSE -> tr("ew.overview.build.curse");
            case TEMPORARY -> tr("ew.overview.build.temporary");
            case OTHER -> tr("ew.overview.build.other");
        };
    }

    private static int buildColor(BuildEntryType type) {
        return switch (type) {
            case BLESSING -> OK;
            case ROOM_EFFECT -> ACCENT;
            case RELIC -> SAN;
            case CURSE -> HP;
            case TEMPORARY -> MP;
            case OTHER -> TEXT;
        };
    }

    private static String raw(double value) {
        if (!Double.isFinite(value)) {
            return "—";
        }
        String text = String.format(Locale.ROOT, "%.2f", value);
        while (text.contains(".") && text.endsWith("0")) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.endsWith(".")) {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }

    private static int alpha(int opacity) {
        return Math.clamp((int) Math.round(255 * Math.clamp(opacity, 0, 100) / 100.0D), 0, 255);
    }

    private static int argb(int alpha, int rgb) {
        return (Math.clamp(alpha, 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    private static String fit(Font font, String text, int maxWidth) {
        return TeamTabLayer.fit(font, text, maxWidth);
    }
}
