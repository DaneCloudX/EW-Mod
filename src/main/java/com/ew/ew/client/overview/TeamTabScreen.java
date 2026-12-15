package com.ew.ew.client.overview;

import com.ew.ew.client.overview.TeamTabLayer;
import com.ew.ew.overview.OverviewModel.OverviewSnapshot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * team.trigger=TOGGLE 时由单击 Tab 打开的轻量团队终端。
 *
 * <p>不复制任何团队布局：直接调用 TeamTabLayer.renderSnapshot（真实 drawTale /
 * drawEnhanced），只在屏幕底部叠加可点击翻页/关闭按钮。isPauseScreen=false，
 * 再次按 Tab 或 Esc 关闭；打开资格由 EWClientEvents 在非怪物锁定、非蓄力时判定。
 */
public final class TeamTabScreen extends Screen {
    private static final int BG = 0xF2061423;
    private static final int SUB = 0xFF172D40;
    private static final int BORDER = 0xFF365467;
    private static final int ACCENT = 0xFF74E7F1;
    private static final int TEXT = 0xFFE1EBF7;
    private static final int DIM = 0xFF8BA9B8;
    private static final int WARN = 0xFFFFBC57;
    private static final int BOTTOM_INSET = 28;

    private boolean sawTabRelease;

    public TeamTabScreen() {
        super(Component.translatable("ew.overview.team.title"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float dt) {
    }

    @Override
    public void tick() {
        if (minecraft != null && !minecraft.options.keyPlayerList.isDown()) {
            sawTabRelease = true;
        }
        super.tick();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (minecraft != null && minecraft.options.keyPlayerList.matches(event)) {
            if (sawTabRelease) {
                ClientOverviewStore.input().suppressTeamUntilRelease();
                onClose();
            }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (minecraft != null && minecraft.options.keyPlayerList.matches(event)) {
            sawTabRelease = true;
            return true;
        }
        return super.keyReleased(event);
    }

    private record Rect(int x, int y, int w, int h) {
        boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private record ButtonRects(Rect prev, Rect next, Rect close) {
    }

    private ButtonRects buttons() {
        Font font = minecraft == null ? null : minecraft.font;
        String prev = tr("ew.overview.personal.prev");
        String next = tr("ew.overview.personal.next");
        String close = tr("ew.overview.personal.close");
        int prevW = Math.max(30, (font == null ? 30 : font.width(prev) + 14));
        int nextW = Math.max(30, (font == null ? 30 : font.width(next) + 14));
        int closeW = Math.max(30, (font == null ? 30 : font.width(close) + 14));
        int gap = 5;
        int gapBeforeClose = 12;
        int total = prevW + gap + nextW + gapBeforeClose + closeW;
        int x = Math.max(4, (width - total) / 2);
        int y = height - 21;
        Rect prevRect = new Rect(x, y, prevW, 16);
        x += prevW + gap;
        Rect nextRect = new Rect(x, y, nextW, 16);
        x += nextW + gapBeforeClose;
        Rect closeRect = new Rect(x, y, closeW, 16);
        return new ButtonRects(prevRect, nextRect, closeRect);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float dt) {
        OverviewSettings settings = OverviewSettings.active();
        OverviewSnapshot snapshot = ClientOverviewStore.snapshot();
        boolean drawn = TeamTabLayer.renderSnapshot(g, snapshot, settings,
                ClientOverviewStore.isPreview(), 0, BOTTOM_INSET);
        if (!drawn) {
            String hint = tr("ew.overview.preview.vanilla_hint");
            g.centeredText(font, TeamTabLayer.fit(font, hint, width - 24), width / 2,
                    Math.max(30, height / 2 - 12), WARN);
        }
        g.fill(0, height - BOTTOM_INSET, width, height, BG);
        g.fill(0, height - BOTTOM_INSET, width, height - BOTTOM_INSET + 1, BORDER);
        ButtonRects rects = buttons();
        int pages = TeamTabLayer.pageCount(width, height, 0, BOTTOM_INSET, settings, snapshot);
        int page = ClientOverviewStore.teamPage();
        drawButton(g, rects.prev, tr("ew.overview.personal.prev"),
                page > 0, rects.prev.contains(mouseX, mouseY));
        drawButton(g, rects.next, tr("ew.overview.personal.next"),
                page + 1 < pages, rects.next.contains(mouseX, mouseY));
        drawButton(g, rects.close, tr("ew.overview.personal.close"),
                true, rects.close.contains(mouseX, mouseY));
        String mark = tr("ew.overview.page_indicator", page + 1, Math.max(1, pages));
        g.text(font, mark, Math.max(4, (width - font.width(mark)) / 2),
                Math.max(4, height - BOTTOM_INSET - 12), ACCENT, false);
    }

    private void drawButton(GuiGraphicsExtractor g, Rect rect, String label,
                            boolean enabled, boolean hover) {
        int body = !enabled ? 0xFF101F2B : hover ? 0xFF35566B : SUB;
        g.fill(rect.x(), rect.y(), rect.x() + rect.w(), rect.y() + rect.h(), body);
        if (enabled && hover) {
            g.fill(rect.x(), rect.y(), rect.x() + rect.w(), rect.y() + 1, ACCENT);
        }
        g.centeredText(font, label, rect.x() + rect.w() / 2,
                rect.y() + Math.max(1, (rect.h() - 8) / 2),
                enabled ? (hover ? 0xFFFFFFFF : TEXT) : DIM);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (event.button() != 0) {
            return false;
        }
        ButtonRects rects = buttons();
        OverviewSettings settings = OverviewSettings.active();
        OverviewSnapshot snapshot = ClientOverviewStore.snapshot();
        int pages = TeamTabLayer.pageCount(width, height, 0, BOTTOM_INSET, settings, snapshot);
        if (rects.close().contains(event.x(), event.y())) {
            onClose();
            return true;
        }
        if (rects.prev().contains(event.x(), event.y())) {
            if (ClientOverviewStore.teamPage() > 0) {
                ClientOverviewStore.turnTeamPage(-1);
            }
            return true;
        }
        if (rects.next().contains(event.x(), event.y())) {
            if (ClientOverviewStore.teamPage() + 1 < pages) {
                ClientOverviewStore.turnTeamPage(1);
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
        OverviewSettings settings = OverviewSettings.active();
        if (!settings.teamWheelPage) {
            return false;
        }
        int pages = TeamTabLayer.pageCount(width, height, 0, BOTTOM_INSET,
                settings, ClientOverviewStore.snapshot());
        if (pages <= 1) {
            return false;
        }
        ClientOverviewStore.turnTeamPage(dy > 0.0D ? -1 : 1);
        return true;
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
}
