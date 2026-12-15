package com.ew.ew.client.overview;

import com.ew.ew.overview.OverviewDataSource;
import com.ew.ew.overview.OverviewModel.OverviewScene;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * S25.3 的 H 编辑器衔接界面：总览设置页与模拟预览页。
 *
 * <p>两个 Screen 都只操作总览自己的草稿/预览数据源，不碰 S24 的 HudLayout 草稿或
 * ew-hud.properties。设置页用独立的 Properties 草稿，只有“保存”才走 OverviewSettings 的
 * 原子写盘；取消/Esc 只返回 parent。预览页复用 TeamTabLayer / PersonalOverviewUi 的真实
 * 渲染入口，关闭时通过 ClientOverviewStore.restoreSource 还原先前数据源。
 */
public final class OverviewScreens {

    private static final int BG = 0xF2061423;
    private static final int SUB = 0xFF172D40;
    private static final int BORDER = 0xFF365467;
    private static final int ACCENT = 0xFF74E7F1;
    private static final int TEXT = 0xFFE1EBF7;
    private static final int DIM = 0xFF8BA9B8;
    private static final int WARN = 0xFFFFBC57;
    private static final int ERROR = 0xFFFF8599;

    private static final int[] PREVIEW_COUNTS = {1, 8, 16, 32, 48, 64, 96};

    private OverviewScreens() {
    }

    // ================================================================ settings screen

    private enum FieldKind {
        BOOL, ENUM, INT, PAGE
    }

    private record Field(String labelKey, String key, FieldKind kind, String[] values,
                         int min, int max, int step) {
    }

    private static final List<Field> LEFT_FIELDS = List.of(
            new Field("ew.overview.settings.enabled", "enabled", FieldKind.BOOL,
                    null, 0, 0, 0),
            new Field("ew.overview.settings.team.mode", "team.mode", FieldKind.ENUM,
                    new String[]{"AUTO", "TALE", "ENHANCED", "VANILLA"}, 0, 0, 0),
            new Field("ew.overview.settings.team.sort", "team.sort", FieldKind.ENUM,
                    new String[]{"STABLE", "ALERT_FIRST"}, 0, 0, 0),
            new Field("ew.overview.settings.team.trigger", "team.trigger", FieldKind.ENUM,
                    new String[]{"HOLD", "TOGGLE"}, 0, 0, 0),
            new Field("ew.overview.settings.team.wheel", "team.wheelPage", FieldKind.BOOL,
                    null, 0, 0, 0),
            new Field("ew.overview.settings.team.avatar", "team.showAvatar",
                    FieldKind.BOOL, null, 0, 0, 0),
            new Field("ew.overview.settings.team.ping", "team.showPing",
                    FieldKind.BOOL, null, 0, 0, 0),
            new Field("ew.overview.settings.team.mana", "team.showMana",
                    FieldKind.BOOL, null, 0, 0, 0),
            new Field("ew.overview.settings.team.sanity", "team.showSanity",
                    FieldKind.BOOL, null, 0, 0, 0),
            new Field("ew.overview.settings.team.spectators", "team.showSpectators",
                    FieldKind.BOOL, null, 0, 0, 0),
            new Field("ew.overview.settings.team.summary", "team.showSummary",
                    FieldKind.BOOL, null, 0, 0, 0),
            new Field("ew.overview.settings.team.opacity", "team.opacity",
                    FieldKind.INT, null, 0, 100, 5),
            new Field("ew.overview.settings.team.scale", "team.scale",
                    FieldKind.INT, null, 50, 200, 5));

    private static final List<Field> RIGHT_FIELDS = List.of(
            new Field("ew.overview.settings.personal.mode", "personal.mode",
                    FieldKind.ENUM, new String[]{"HOLD", "TOGGLE"}, 0, 0, 0),
            new Field("ew.overview.settings.personal.page", "personal.defaultPage",
                    FieldKind.PAGE, null, 0, 1, 1),
            new Field("ew.overview.settings.personal.opacity", "personal.opacity",
                    FieldKind.INT, null, 0, 100, 5),
            new Field("ew.overview.settings.personal.scale", "personal.scale",
                    FieldKind.INT, null, 50, 200, 5));

    private static final Properties DEFAULTS = OverviewSettings.defaults().encode();

    private record Rect(int x, int y, int w, int h) {
        boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private record FieldGeometry(Rect value, Rect minus, Rect plus) {
    }

    private record Hit(Rect rect, int action, Field field, int delta, String label) {
    }

    private static final int ACTION_FIELD = 0;
    private static final int ACTION_RESET_TAB = 1;
    private static final int ACTION_RESET_PERSONAL = 2;
    private static final int ACTION_CANCEL = 3;
    private static final int ACTION_SAVE = 4;
    private static final int ACTION_RETURN = 5;

    /**
     * 设置页：编辑独立总览草稿；取消/Esc 不落盘，保存才原子写入 ew-overview.properties。
     * 返回时父 Screen（HudEditor）的 draft 原样保留。
     */
    public static class SettingsScreen extends Screen {
        private final Screen parent;
        private final Properties draft;
        private List<Hit> hits = List.of();
        private String error = "";

        public SettingsScreen(Screen parent) {
            super(Component.translatable("ew.overview.settings.title"));
            this.parent = parent;
            this.draft = OverviewSettings.active().encode();
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        @Override
        public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float dt) {
        }

        @Override
        public void onClose() {
            closeToParent();
        }

        private void closeToParent() {
            if (minecraft != null) {
                minecraft.setScreen(parent);
            }
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
                closeToParent();
                return true;
            }
            return super.keyPressed(event);
        }

        private int panelX() {
            return (width - panelW()) / 2;
        }

        private int panelY() {
            return (height - panelH()) / 2;
        }

        private int panelW() {
            return Math.max(220, Math.min(520, width - 12));
        }

        private int panelH() {
            return Math.max(150, Math.min(224, height - 8));
        }

        private int rowsTop() {
            return panelY() + 30;
        }

        private int rowHeight() {
            int rows = Math.max(LEFT_FIELDS.size(), RIGHT_FIELDS.size());
            return Math.max(8, Math.min(12, (panelH() - 74) / Math.max(1, rows)));
        }

        private int leftX() {
            return panelX() + 10;
        }

        private int leftW() {
            int inner = panelW() - 20;
            return (inner - 8) * 56 / 100;
        }

        private int rightX() {
            return leftX() + leftW() + 8;
        }

        private int rightW() {
            return panelX() + panelW() - 10 - rightX();
        }

        private FieldGeometry geometry(Field field, int colX, int colW, int rowY) {
            int boxH = Math.max(8, rowHeight() - 1);
            if (field.kind() == FieldKind.INT) {
                int valueW = Math.min(44, Math.max(24, colW / 3));
                int buttonW = 14;
                int valueX = colX + colW - valueW - buttonW * 2 - 4;
                return new FieldGeometry(new Rect(valueX, rowY, valueW, boxH),
                        new Rect(valueX - buttonW - 2, rowY, buttonW, boxH),
                        new Rect(valueX + valueW + 2, rowY, buttonW, boxH));
            }
            int w = Math.min(104, Math.max(58, colW * 45 / 100));
            return new FieldGeometry(new Rect(colX + colW - w, rowY, w, boxH), null, null);
        }

        private List<Hit> buildHits() {
            List<Hit> out = new ArrayList<>();
            int rowH = rowHeight();
            for (int i = 0; i < LEFT_FIELDS.size(); i++) {
                Field field = LEFT_FIELDS.get(i);
                int rowY = rowsTop() + i * rowH;
                FieldGeometry geom = geometry(field, leftX(), leftW(), rowY);
                if (field.kind() == FieldKind.INT) {
                    out.add(new Hit(geom.minus(), ACTION_FIELD, field, -field.step(), "−"));
                    out.add(new Hit(geom.plus(), ACTION_FIELD, field, field.step(), "+"));
                } else {
                    out.add(new Hit(geom.value(), ACTION_FIELD, field, 0, ""));
                }
            }
            for (int i = 0; i < RIGHT_FIELDS.size(); i++) {
                Field field = RIGHT_FIELDS.get(i);
                int rowY = rowsTop() + i * rowH;
                FieldGeometry geom = geometry(field, rightX(), rightW(), rowY);
                if (field.kind() == FieldKind.INT) {
                    out.add(new Hit(geom.minus(), ACTION_FIELD, field, -field.step(), "−"));
                    out.add(new Hit(geom.plus(), ACTION_FIELD, field, field.step(), "+"));
                } else {
                    out.add(new Hit(geom.value(), ACTION_FIELD, field, 0, ""));
                }
            }
            int buttonY = panelY() + panelH() - 24;
            int gap = 4;
            int inner = panelW() - 20;
            int w = Math.max(26, (inner - gap * 4) / 5);
            String[] labels = {
                    tr("ew.overview.settings.reset_tab"),
                    tr("ew.overview.settings.reset_alt"),
                    tr("ew.overview.settings.cancel"),
                    tr("ew.overview.settings.save"),
                    tr("ew.overview.settings.return")};
            int[] actions = {ACTION_RESET_TAB, ACTION_RESET_PERSONAL, ACTION_CANCEL,
                    ACTION_SAVE, ACTION_RETURN};
            for (int i = 0; i < labels.length; i++) {
                int bx = leftX() + i * (w + gap);
                out.add(new Hit(new Rect(bx, buttonY, w, 16), actions[i], null, 0, labels[i]));
            }
            return out;
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
            if (event.button() != 0) {
                return false;
            }
            hits = buildHits();
            for (Hit hit : hits) {
                if (!hit.rect().contains(event.x(), event.y())) {
                    continue;
                }
                switch (hit.action()) {
                    case ACTION_FIELD -> editField(hit.field(), hit.delta());
                    case ACTION_RESET_TAB -> {
                        OverviewSettings.resetTeamDraft(draft);
                        error = "";
                    }
                    case ACTION_RESET_PERSONAL -> {
                        OverviewSettings.resetPersonalDraft(draft);
                        error = "";
                    }
                    case ACTION_CANCEL, ACTION_RETURN -> closeToParent();
                    case ACTION_SAVE -> saveDraft();
                    default -> {
                    }
                }
                return true;
            }
            return false;
        }

        private void saveDraft() {
            try {
                OverviewSettings next = OverviewSettings.decode(draft);
                OverviewSettings.saveActive(next);
                error = "";
                closeToParent();
            } catch (IOException | RuntimeException failure) {
                error = tr("ew.overview.settings.save_failed");
            }
        }

        private void editField(Field field, int delta) {
            error = "";
            String current = draft.getProperty(field.key(), DEFAULTS.getProperty(field.key(), ""));
            switch (field.kind()) {
                case BOOL -> draft.setProperty(field.key(),
                        Boolean.toString(!"true".equalsIgnoreCase(current)));
                case ENUM -> {
                    String[] values = field.values();
                    int index = 0;
                    for (int i = 0; i < values.length; i++) {
                        if (values[i].equalsIgnoreCase(current)) {
                            index = i;
                            break;
                        }
                    }
                    draft.setProperty(field.key(),
                            values[(index + 1) % values.length]);
                }
                case PAGE -> {
                    int page = parse(current, 0);
                    draft.setProperty(field.key(), Integer.toString((page + 1) % 2));
                }
                case INT -> {
                    int value = parse(current, field.min());
                    int next = Math.clamp(value + delta, field.min(), field.max());
                    draft.setProperty(field.key(), Integer.toString(next));
                }
            }
        }

        private static int parse(String raw, int fallback) {
            try {
                return Integer.parseInt(raw);
            } catch (NumberFormatException invalid) {
                return fallback;
            }
        }

        private String display(Field field) {
            String raw = draft.getProperty(field.key(), DEFAULTS.getProperty(field.key(), ""));
            return switch (field.kind()) {
                case BOOL -> tr("true".equalsIgnoreCase(raw)
                        ? "ew.overview.settings.on" : "ew.overview.settings.off");
                case PAGE -> parse(raw, 0) == 0 ? tr("ew.overview.settings.page1")
                        : tr("ew.overview.settings.page2");
                case INT -> raw + "%";
                case ENUM -> raw.toUpperCase(Locale.ROOT);
            };
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float dt) {
            g.fill(0, 0, width, height, 0x99000C19);
            int x = panelX();
            int y = panelY();
            int w = panelW();
            int h = panelH();
            g.fill(x, y, x + w, y + h, BG);
            g.fill(x, y, x + w, y + 1, ACCENT);
            g.fill(x, y, x + 1, y + h, BORDER);
            g.fill(x + w - 1, y, x + w, y + h, BORDER);
            g.fill(x, y + h - 1, x + w, y + h, BORDER);

            g.text(font, tr("ew.overview.settings.title"), x + 10, y + 7, ACCENT, true);
            g.text(font, fit(font, tr("ew.overview.settings.hint"), w - 20), x + 10, y + 19,
                    DIM, false);
            if (!error.isBlank()) {
                int ew = font.width(error);
                g.text(font, fit(font, error, Math.max(20, w - 20 - font.width(
                                tr("ew.overview.settings.hint")) - 6)), x + w - 10 - ew,
                        y + 19, ERROR, false);
            }

            hits = buildHits();
            drawFields(g, LEFT_FIELDS, leftX(), leftW(), mouseX, mouseY);
            drawFields(g, RIGHT_FIELDS, rightX(), rightW(), mouseX, mouseY);
            for (Hit hit : hits) {
                if (hit.action() == ACTION_FIELD) {
                    continue;
                }
                drawBox(g, hit.rect(), mouseX, mouseY, hit.label(), false);
            }
            String footer = tr("ew.overview.settings.draft_note");
            int footerWidth = w - 20;
            if (footerWidth > 40) {
                g.text(font, fit(font, footer, footerWidth), x + 10,
                        panelY() + panelH() - 38, DIM, false);
            }
        }

        private void drawFields(GuiGraphicsExtractor g, List<Field> fields,
                                int colX, int colW, int mouseX, int mouseY) {
            int rowH = rowHeight();
            for (int i = 0; i < fields.size(); i++) {
                Field field = fields.get(i);
                int rowY = rowsTop() + i * rowH;
                FieldGeometry geom = geometry(field, colX, colW, rowY);
                g.text(font, fit(font, tr(field.labelKey()),
                                Math.max(10, geom.value().x() - colX - 4)),
                        colX, rowY + 2, TEXT, false);
                drawBox(g, geom.value(), mouseX, mouseY, display(field), false);
                if (field.kind() == FieldKind.INT) {
                    drawBox(g, geom.minus(), mouseX, mouseY, "−", false);
                    drawBox(g, geom.plus(), mouseX, mouseY, "+", false);
                }
            }
        }

        private void drawBox(GuiGraphicsExtractor g, Rect rect, int mouseX, int mouseY,
                             String text, boolean accent) {
            boolean hover = rect.contains(mouseX, mouseY);
            int body = hover ? 0xFF35566B : SUB;
            g.fill(rect.x(), rect.y(), rect.x() + rect.w(), rect.y() + rect.h(), body);
            if (hover || accent) {
                g.fill(rect.x(), rect.y(), rect.x() + rect.w(), rect.y() + 1, ACCENT);
            }
            g.centeredText(font, text, rect.x() + rect.w() / 2,
                    rect.y() + Math.max(1, (rect.h() - 8) / 2),
                    hover ? 0xFFFFFFFF : TEXT);
        }
    }

    // ================================================================ preview screen

    private enum Action {
        TARGET, SCENE, COUNT, PREV, NEXT, BACK
    }

    private record ControlHit(Rect rect, Action action, int value, String label,
                              boolean selected) {
    }

    private record Bar(int height, List<ControlHit> hits) {
    }

    /**
     * H 编辑器的模拟预览页：顶部控制条自己画，主体直接调用真实 Tab/Alt 渲染器；
     * 打开时保存 prior source，关闭/移除时恢复，绝不留下预览脏 source/page/输入状态。
     */
    public static class PreviewScreen extends Screen {
        private static final int BAR_HEIGHT = 46;

        private final Screen parent;
        private final OverviewDataSource previousSource;
        private OverviewDataSource activePreview;
        private boolean personalTarget;
        private OverviewScene scene = OverviewScene.LOBBY;
        private int count = 32;
        private List<ControlHit> hits = List.of();

        public PreviewScreen(Screen parent) {
            super(Component.translatable("ew.overview.preview.title"));
            this.parent = parent;
            this.previousSource = ClientOverviewStore.source();
            applyDemo();
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        @Override
        public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float dt) {
        }

        private void applyDemo() {
            ClientOverviewStore.showDemo(count, scene);
            activePreview = ClientOverviewStore.source();
        }

        private void restorePreviewSource() {
            if (activePreview != null && ClientOverviewStore.source() == activePreview) {
                ClientOverviewStore.restoreSource(previousSource);
            }
            activePreview = null;
            hits = List.of();
        }

        @Override
        public void onClose() {
            restorePreviewSource();
            if (minecraft != null) {
                minecraft.setScreen(parent);
            }
        }

        @Override
        public void removed() {
            restorePreviewSource();
            super.removed();
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
                onClose();
                return true;
            }
            return super.keyPressed(event);
        }

        private String sceneLabel(OverviewScene value) {
            return switch (value) {
                case LOBBY -> tr("ew.overview.preview.scene.lobby");
                case TRIAL -> tr("ew.overview.preview.scene.trial");
                case RESULT -> tr("ew.overview.preview.scene.result");
                default -> value.name();
            };
        }

        private Bar buildBar() {
            List<ControlHit> list = new ArrayList<>();
            Font font = minecraft == null ? null : minecraft.font;
            // 第一行：返回按钮（标题与水印在 extractRenderState 里单独绘制）
            String back = tr("ew.overview.preview.back");
            int backW = Math.max(24, font == null ? 28 : font.width(back) + 10);
            list.add(new ControlHit(new Rect(Math.max(2, width - backW - 4), 1, backW, 12),
                    Action.BACK, 0, back, false));

            // 第二行：目标 / 场景 / 上一页 / 下一页
            int x = 4;
            int y = 16;
            int h = 14;
            String target = tr(personalTarget ? "ew.overview.preview.target.personal"
                    : "ew.overview.preview.target.team");
            int tw = Math.max(28, (font == null ? 36 : font.width(target) + 10));
            list.add(new ControlHit(new Rect(x, y, tw, h), Action.TARGET, personalTarget ? 1 : 0,
                    target, personalTarget));
            x += tw + 8;
            for (OverviewScene option : new OverviewScene[]{
                    OverviewScene.LOBBY, OverviewScene.TRIAL, OverviewScene.RESULT}) {
                String label = sceneLabel(option);
                int w = Math.max(24, (font == null ? 24 : font.width(label) + 10));
                list.add(new ControlHit(new Rect(x, y, w, h), Action.SCENE, option.ordinal(),
                        label, option == scene));
                x += w + 4;
            }
            x += 4;
            String prev = tr("ew.overview.preview.prev");
            String next = tr("ew.overview.preview.next");
            int prevW = Math.max(24, (font == null ? 28 : font.width(prev) + 10));
            list.add(new ControlHit(new Rect(x, y, prevW, h), Action.PREV, -1, prev, false));
            x += prevW + 4;
            int nextW = Math.max(24, (font == null ? 28 : font.width(next) + 10));
            list.add(new ControlHit(new Rect(x, y, nextW, h), Action.NEXT, 1, next, false));

            // 第三行：人数档位。
            int cy = 32;
            int ch = 13;
            String countLabel = tr("ew.overview.preview.count");
            x = 4 + (font == null ? 0 : font.width(countLabel)) + 5;
            for (int option : PREVIEW_COUNTS) {
                String label = Integer.toString(option);
                int w = Math.max(22, (font == null ? 22 : font.width(label) + 10));
                list.add(new ControlHit(new Rect(x, cy, w, ch), Action.COUNT, option, label,
                        option == count));
                x += w + 3;
            }
            return new Bar(BAR_HEIGHT, List.copyOf(list));
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
            if (event.button() != 0) {
                return false;
            }
            Bar bar = buildBar();
            for (ControlHit hit : bar.hits()) {
                if (!hit.rect().contains(event.x(), event.y())) {
                    continue;
                }
                switch (hit.action()) {
                    case TARGET -> personalTarget = !personalTarget;
                    case SCENE -> {
                        OverviewScene next = OverviewScene.values()[hit.value()];
                        if (next != scene) {
                            scene = next;
                            applyDemo();
                        }
                    }
                    case COUNT -> {
                        if (hit.value() != count) {
                            count = hit.value();
                            applyDemo();
                        }
                    }
                    case PREV -> turnPage(-1);
                    case NEXT -> turnPage(1);
                    case BACK -> onClose();
                }
                return true;
            }
            return false;
        }

        private void turnPage(int delta) {
            if (personalTarget) {
                PersonalOverviewUi.turnPage(delta);
            } else {
                ClientOverviewStore.turnTeamPage(delta);
            }
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float dt) {
            Bar bar = buildBar();
            hits = bar.hits();
            g.fill(0, 0, width, height, 0x66000000);
            g.fill(0, 0, width, BAR_HEIGHT, BG);
            g.fill(0, BAR_HEIGHT - 1, width, BAR_HEIGHT, ACCENT);
            g.fill(0, 0, 1, BAR_HEIGHT, BORDER);

            String title = tr("ew.overview.preview.title");
            String watermark = tr("ew.overview.preview.watermark");
            g.text(font, title, 4, 3, ACCENT, true);
            int wx = 4 + font.width(title) + 8;
            g.text(font, fit(font, watermark, Math.max(8, width - wx - 36)), wx, 3, WARN, true);
            String countText = tr("ew.overview.preview.count");
            g.text(font, countText, 4, 35, DIM, false);

            for (ControlHit hit : bar.hits()) {
                boolean hover = hit.rect().contains(mouseX, mouseY);
                g.fill(hit.rect().x(), hit.rect().y(),
                        hit.rect().x() + hit.rect().w(), hit.rect().y() + hit.rect().h(),
                        hit.selected() ? ACCENT : hover ? 0xFF35566B : SUB);
                g.centeredText(font, hit.label(), hit.rect().x() + hit.rect().w() / 2,
                        hit.rect().y() + Math.max(1, (hit.rect().h() - 8) / 2),
                        hit.selected() ? 0xFF05151F : TEXT);
            }

            if (personalTarget) {
                PersonalOverviewUi.draw(g, true, BAR_HEIGHT);
            } else {
                boolean drawn = TeamTabLayer.renderSnapshot(g, ClientOverviewStore.snapshot(),
                        OverviewSettings.active(), true, BAR_HEIGHT);
                if (!drawn) {
                    String hint = tr("ew.overview.preview.vanilla_hint");
                    int ty = BAR_HEIGHT + Math.max(18, height / 2 - 12);
                    g.centeredText(font, fit(font, hint, width - 24), width / 2, ty, WARN);
                }
            }
        }
    }

    // 描述性别名：与需求文本里的 OverviewSettingsScreen / OverviewPreviewScreen 对齐；
    // HudEditor 使用上面的紧凑名 SettingsScreen / PreviewScreen。
    public static final class OverviewSettingsScreen extends SettingsScreen {
        public OverviewSettingsScreen(Screen parent) {
            super(parent);
        }
    }

    public static final class OverviewPreviewScreen extends PreviewScreen {
        public OverviewPreviewScreen(Screen parent) {
            super(parent);
        }
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    private static String fit(Font font, String text, int maxWidth) {
        return TeamTabLayer.fit(font, text, maxWidth);
    }
}
