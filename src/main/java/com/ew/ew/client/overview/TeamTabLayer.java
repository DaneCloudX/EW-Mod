package com.ew.ew.client.overview;

import com.ew.ew.EWMod;
import com.ew.ew.config.EWClientConfig;
import com.ew.ew.overview.OverviewLayout;
import com.ew.ew.overview.OverviewModel.LobbyState;
import com.ew.ew.overview.OverviewModel.MemberIdentity;
import com.ew.ew.overview.OverviewModel.MemberVitals;
import com.ew.ew.overview.OverviewModel.OverviewScene;
import com.ew.ew.overview.OverviewModel.OverviewSnapshot;
import com.ew.ew.overview.OverviewModel.ResultSnapshot;
import com.ew.ew.overview.OverviewModel.TeamSnapshot;
import com.ew.ew.overview.OverviewModel.TeamTabMode;
import com.ew.ew.player.PathRole;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.GuiLayer;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import java.util.ArrayList;
import java.util.List;

/**
 * Tab 团队总览。
 *
 * <p>作为独立 GUI Layer 注册（单人世界按 Tab 也一定走到这里）；只有在
 * {@code VANILLA} 放行原版列表，{@code ENHANCED} 保留原版并仅在顶部叠一条摘要，
 * {@code TALE / AUTO} 由 Tale 接管并取消 {@link VanillaGuiLayers#TAB_LIST}。
 *
 * <p>每一帧只画 {@link OverviewLayout.TeamLayout#slots()} 中的当前页成员（最多 32 行）。
 * 所有成员行坐标来自纯布局引擎；视觉使用 S24 的深蓝终端配色，状态同时有文字标签。
 */
@EventBusSubscriber(modid = EWMod.MODID, value = Dist.CLIENT)
public final class TeamTabLayer implements GuiLayer {

    public static final Identifier ID = Identifier.fromNamespaceAndPath(EWMod.MODID, "team_tab");
    public static final TeamTabLayer INSTANCE = new TeamTabLayer();

    public static final int BG = 0x071420;
    public static final int SUB = 0x102332;
    public static final int BORDER = 0x365467;
    public static final int ACCENT = 0x73ECF3;
    public static final int HP = 0xFF565E;
    public static final int MP = 0x50EBF2;
    public static final int SAN = 0xC696FF;
    public static final int WARN = 0xFFBC57;
    public static final int OK = 0x67EFAD;
    private static final int TEXT = 0xEAF8FF;
    private static final int DIM = 0x8BA9B8;

    private TeamTabLayer() {
    }

    /** AUTO 仅在可展示的三种场景接管；NONE 回落到原版，避免未知世界误接管。 */
    public static TeamTabMode effectiveMode(TeamTabMode configured, OverviewScene scene) {
        TeamTabMode mode = configured == null ? TeamTabMode.AUTO : configured;
        if (mode != TeamTabMode.AUTO) {
            return mode;
        }
        return scene == OverviewScene.LOBBY || scene == OverviewScene.TRIAL
                || scene == OverviewScene.RESULT ? TeamTabMode.TALE : TeamTabMode.VANILLA;
    }

    /** 原版 Tab 列表的接管判断：只在有效 TALE 模式且总览 / 原版 HUD 开关都开启时取消。 */
    @SubscribeEvent
    public static void beforeVanillaTabList(RenderGuiLayerEvent.Pre event) {
        if (!VanillaGuiLayers.TAB_LIST.equals(event.getName())) {
            return;
        }
        OverviewSettings settings = OverviewSettings.active();
        if (!settings.enabled || !EWClientConfig.HUD_ENABLED.get()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        OverviewScene scene = ClientOverviewStore.snapshot().context().scene();
        if (effectiveMode(settings.teamMode, scene) == TeamTabMode.TALE) {
            event.setCanceled(true);
        }
    }

    @Override
    public void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        OverviewSettings settings = OverviewSettings.active();
        if (!settings.enabled || !EWClientConfig.HUD_ENABLED.get()) {
            return;
        }
        if (ClientOverviewStore.input().state() != OverviewInput.State.TEAM_VISIBLE) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null || minecraft.options.hideGui) {
            return;
        }
        renderSnapshot(graphics, ClientOverviewStore.snapshot(), settings,
                ClientOverviewStore.isPreview(), 0);
    }

    /**
     * 真实 TeamTabLayer 与 OverviewPreviewScreen 共用的唯一绘制入口。
     * 返回 false 表示当前 Tab 模式是 VANILLA，不接管原版列表。
     */
    public static boolean renderSnapshot(
            GuiGraphicsExtractor graphics, OverviewSnapshot snapshot, OverviewSettings settings,
            boolean preview, int topInsetPixels) {
        return renderSnapshot(graphics, snapshot, settings, preview, topInsetPixels, 0);
    }

    /** 供 TeamTabScreen 留出底部按钮区；与真实 Tab 渲染仍是同一个 drawTale/drawEnhanced。 */
    public static boolean renderSnapshot(
            GuiGraphicsExtractor graphics, OverviewSnapshot snapshot, OverviewSettings settings,
            boolean preview, int topInsetPixels, int bottomInsetPixels) {
        OverviewScene scene = snapshot.context().scene();
        TeamTabMode mode = effectiveMode(settings.teamMode, scene);
        if (mode == TeamTabMode.VANILLA) {
            return false;
        }
        float factor = Math.clamp(settings.teamScale, 50, 200) / 100.0F;
        int top = Math.max(0, topInsetPixels);
        int bottom = Math.max(0, bottomInsetPixels);
        int logicalW = Math.max(1, (int) (graphics.guiWidth() / factor));
        int logicalH = Math.max(1,
                (int) (Math.max(1, graphics.guiHeight() - top - bottom) / factor));
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(0, top);
        pose.scale(factor, factor);
        try {
            if (mode == TeamTabMode.ENHANCED) {
                drawEnhanced(graphics, settings, snapshot, scene, preview, logicalW, logicalH);
            } else {
                drawTale(graphics, settings, snapshot, scene, preview, logicalW, logicalH);
            }
        } finally {
            pose.popMatrix();
        }
        return true;
    }

    /** 当前显示成员数 / 缩放 / 分辨率下的真实页数，供滚轮与按钮启用判断。 */
    public static int pageCount(
            int guiWidth, int guiHeight, int topInsetPixels, int bottomInsetPixels,
            OverviewSettings settings, OverviewSnapshot snapshot) {
        float factor = Math.clamp(settings.teamScale, 50, 200) / 100.0F;
        int logicalW = Math.max(1, (int) (guiWidth / factor));
        int logicalH = Math.max(1, (int) (Math.max(1,
                guiHeight - Math.max(0, topInsetPixels) - Math.max(0, bottomInsetPixels)) / factor));
        List<MemberIdentity> displayed = displayedMembers(settings, snapshot.team());
        return OverviewLayout.computeTeamLayout(displayed.size(), logicalW, logicalH,
                settings.teamMaxRows, ClientOverviewStore.teamPage()).pageCount();
    }

    private static void drawEnhanced(
            GuiGraphicsExtractor g, OverviewSettings settings, OverviewSnapshot snapshot,
            OverviewScene scene, boolean preview, int logicalW, int logicalH) {
        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        TeamSnapshot team = snapshot.team();
        List<MemberIdentity> displayed = displayedMembers(settings, team);
        int alerts = 0;
        for (MemberIdentity member : displayed) {
            if (OverviewLayout.isAlert(team.vitalsFor(member))) {
                alerts++;
            }
        }
        String text = tr("ew.overview.team.enhanced", displayed.size(), alerts, sceneTitle(scene));
        if (preview) {
            text = text + "  ·  " + tr("ew.overview.team.preview");
        }
        int width = Math.min(Math.max(120, logicalW - 16), 560);
        int x = Math.max(8, (logicalW - width) / 2);
        int y = 10;
        int alpha = alpha(settings.teamOpacity);
        g.fill(x, y, x + width, y + 20, argb(alpha, SUB));
        g.fill(x, y, x + width, y + 1, argb(Math.max(alpha, 180), preview ? WARN : ACCENT));
        g.fill(x, y + 19, x + width, y + 20, argb(alpha, BORDER));
        if (preview) {
            g.fill(x, y, x + 2, y + 20, argb(255, WARN));
        }
        g.text(font, fit(font, text, width - 12), x + 6, y + 6, argb(255, TEXT), true);
    }

    private static void drawTale(
            GuiGraphicsExtractor g, OverviewSettings settings, OverviewSnapshot snapshot,
            OverviewScene scene, boolean preview, int logicalW, int logicalH) {
        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        TeamSnapshot team = snapshot.team();
        List<MemberIdentity> displayed = displayedMembers(settings, team);
        OverviewLayout.TeamLayout layout = OverviewLayout.computeTeamLayout(
                displayed.size(), logicalW, logicalH, settings.teamMaxRows,
                ClientOverviewStore.teamPage());
        ClientOverviewStore.setTeamPage(layout.page());

        int alpha = alpha(settings.teamOpacity);
        g.fill(0, 0, logicalW, logicalH, argb(Math.min(105, alpha / 2), 0x000000));
        int x = layout.contentLeft();
        int y = layout.contentTop();
        int w = layout.contentWidth();
        int h = layout.contentHeight();
        g.fill(x, y, x + w, y + h, argb(alpha, BG));
        g.fill(x, y, x + w, y + 1, argb(Math.max(alpha, 190), preview ? WARN : ACCENT));
        g.fill(x, y, x + 1, y + h, argb(alpha, BORDER));
        g.fill(x + w - 1, y, x + w, y + h, argb(alpha, BORDER));
        g.fill(x, y + h - 1, x + w, y + h, argb(alpha, BORDER));
        if (preview) {
            g.fill(x, y, x + 2, y + h, argb(255, WARN));
        }

        int alerts = 0;
        for (MemberIdentity member : displayed) {
            if (OverviewLayout.isAlert(team.vitalsFor(member))) {
                alerts++;
            }
        }
        int header = layout.headerHeight();
        if (header >= 10) {
            String title = tr("ew.overview.team.title") + "  ·  " + sceneTitle(scene);
            g.text(font, fit(font, title, w - 12), x + 6, y + 4, argb(255, ACCENT), true);
            if (preview) {
                String mark = tr("ew.overview.team.preview");
                g.text(font, mark, x + w - 6 - font.width(mark), y + 5, argb(255, WARN), true);
            }
            if (settings.teamShowSummary && header >= 24) {
                String summary;
                ResultSnapshot result = snapshot.result();
                if (scene == OverviewScene.RESULT && !result.outcome().isBlank()) {
                    summary = tr("ew.overview.team.result_summary", result.outcome(),
                            result.roomsCleared(), result.totalRooms(), result.contribution());
                    summary = summary + "  ·  " + tr("ew.overview.team.summary",
                            displayed.size(), alerts, layout.page() + 1, layout.pageCount());
                } else {
                    summary = tr("ew.overview.team.summary", displayed.size(), alerts,
                            layout.page() + 1, layout.pageCount());
                }
                g.text(font, fit(font, summary, w - 12), x + 6, y + 15,
                        argb(255, alerts > 0 ? WARN : DIM), false);
            }
            if (header >= 35 && !layout.slots().isEmpty()) {
                drawCaptions(g, font, layout, scene, settings, x, y + header - 11, alpha);
            }
        }

        if (layout.slots().isEmpty()) {
            String empty = tr("ew.overview.team.empty");
            g.text(font, empty, x + (w - font.width(empty)) / 2,
                    y + Math.max(header, (h - 8) / 2), argb(255, DIM), false);
        } else {
            for (OverviewLayout.Slot slot : layout.slots()) {
                MemberIdentity identity = displayed.get(slot.memberIndex());
                MemberVitals values = team.vitalsFor(identity);
                drawRow(g, font, slot, identity, values, scene, settings, team.context().selfUuid(),
                        alpha, layout.columnWidth());
            }
        }

        int footer = layout.footerHeight();
        if (footer >= 10) {
            int fy = y + h - footer;
            String page = tr("ew.overview.page_indicator", layout.page() + 1, layout.pageCount());
            g.text(font, page, x + w - 6 - font.width(page), fy + 3, argb(255, ACCENT), false);
            int hintW = Math.max(0, w - 16 - font.width(page));
            if (hintW > 20) {
                g.text(font, fit(font, tr("ew.overview.team.hint"), hintW), x + 6, fy + 3,
                        argb(255, DIM), false);
            }
        }
    }

    private static List<MemberIdentity> displayedMembers(OverviewSettings settings, TeamSnapshot team) {
        OverviewScene scene = team.context().scene();
        List<MemberIdentity> sorted = OverviewLayout.sortMembers(team.members(), team.vitals(),
                team.context().selfUuid(), scene, settings.teamSort);
        if (settings.teamShowSpectators) {
            return sorted;
        }
        List<MemberIdentity> result = new ArrayList<>(sorted.size());
        for (MemberIdentity member : sorted) {
            if (!isSpectator(member, team.vitalsFor(member))) {
                result.add(member);
            }
        }
        return result;
    }

    private static boolean isSpectator(MemberIdentity member, MemberVitals vitals) {
        return member.lobbyState() == LobbyState.SPECTATING
                || vitals != null && vitals.has(MemberVitals.SPECTATOR);
    }

    private static void drawCaptions(
            GuiGraphicsExtractor g, Font font, OverviewLayout.TeamLayout layout,
            OverviewScene scene, OverviewSettings settings, int x, int y, int alpha) {
        boolean trial = scene == OverviewScene.TRIAL;
        Geometry cols = geometry(layout.columnWidth(), trial, settings);
        int rowWidth = layout.columnWidth();
        for (int column = 0; column < layout.columns(); column++) {
            int cx = x + column * (rowWidth + layout.columnGap());
            int color = argb(255, DIM);
            g.text(font, fit(font, tr("ew.overview.team.member"), cols.nameW),
                    cx + cols.nameX, y, color, false);
            if (trial) {
                int at = 0;
                g.text(font, fit(font, tr("ew.overview.team.hp"), cols.statW[at]),
                        cx + cols.statX[at], y, argb(255, HP), false);
                if (settings.teamShowMana) {
                    at++;
                    g.text(font, fit(font, tr("ew.overview.team.mp"), cols.statW[at]),
                            cx + cols.statX[at], y, argb(255, MP), false);
                }
                if (settings.teamShowSanity) {
                    at++;
                    g.text(font, fit(font, tr("ew.overview.team.san"), cols.statW[at]),
                            cx + cols.statX[at], y, argb(255, SAN), false);
                }
                g.text(font, fit(font, tr("ew.overview.team.status"), cols.statusW),
                        cx + cols.statusX, y, color, false);
            } else {
                g.text(font, fit(font, tr("ew.overview.team.role"), cols.roleW),
                        cx + cols.roleX, y, color, false);
                g.text(font, fit(font, tr(scene == OverviewScene.RESULT
                                ? "ew.overview.team.final" : "ew.overview.team.state"), cols.stateW),
                        cx + cols.stateX, y, color, false);
                if (settings.teamShowPing) {
                    g.text(font, fit(font, tr("ew.overview.team.ping"), cols.pingW),
                            cx + cols.pingX, y, color, false);
                }
            }
        }
    }

    private static void drawRow(
            GuiGraphicsExtractor g, Font font, OverviewLayout.Slot slot,
            MemberIdentity member, MemberVitals values, OverviewScene scene,
            OverviewSettings settings, java.util.UUID selfUuid, int alpha, int rowW) {
        int rowH = slot.height();
        int x = slot.x();
        int y = slot.y();
        g.fill(x, y, x + rowW, y + rowH, argb(slot.row() % 2 == 0 ? alpha : Math.max(0, alpha * 2 / 3),
                SUB));
        g.fill(x, y + rowH - 1, x + rowW, y + rowH,
                argb(Math.max(0, Math.min(alpha, 70)), BORDER));
        boolean trial = scene == OverviewScene.TRIAL;
        Geometry cols = geometry(rowW, trial, settings);

        int avatarY = y + (rowH - cols.avatar) / 2;
        if (cols.avatar > 0) {
            g.fill(x + cols.pad, avatarY, x + cols.pad + cols.avatar, avatarY + cols.avatar,
                    argb(Math.max(alpha, 160), 0x1C3B4C));
            String initial = member.name().isEmpty() ? "?" : member.name().substring(0, 1);
            int tx = x + cols.pad + (cols.avatar - font.width(initial)) / 2;
            g.text(font, initial, tx, avatarY, argb(255, ACCENT), false);
        }
        boolean self = selfUuid != null && selfUuid.equals(member.uuid());
        int nameY = y + Math.max(1, (rowH - 8) / 2);
        g.text(font, fit(font, member.name(), cols.nameW), x + cols.nameX, nameY,
                argb(255, self ? ACCENT : TEXT), false);

        if (trial) {
            int at = 0;
            int textY = y + Math.max(1, (rowH - 12) / 2);
            drawStat(g, font, x, y, rowH, cols, at++, values == null ? null : values.hpPct(),
                    HP, settings.teamOpacity, textY);
            if (settings.teamShowMana) {
                drawStat(g, font, x, y, rowH, cols, at++, values == null ? null : values.mpPct(),
                        MP, settings.teamOpacity, textY);
            }
            if (settings.teamShowSanity) {
                drawStat(g, font, x, y, rowH, cols, at++, values == null ? null : values.sanPct(),
                        SAN, settings.teamOpacity, textY);
            }
            StatusText status = statusText(values, cols.compact);
            int sx = x + cols.statusX;
            int textX = sx;
            int available = cols.statusW;
            if (settings.accessibilityStatusIcons && !cols.compact && available >= 10) {
                g.fill(sx, textY + 2, sx + 3, textY + 5, argb(255, status.rgb()));
                textX += 6;
                available -= 6;
            }
            g.text(font, fit(font, status.text(), available), textX, textY,
                    argb(255, status.rgb()), true);
        } else {
            String role = roleLabel(member.roleId());
            g.text(font, fit(font, role, cols.roleW), x + cols.roleX, nameY, argb(255, DIM), false);
            String state = lobbyStateLabel(member.lobbyState());
            g.text(font, fit(font, state, cols.stateW), x + cols.stateX, nameY,
                    argb(255, member.lobbyState() == LobbyState.SPECTATING ? SAN
                            : member.lobbyState() == LobbyState.UNKNOWN ? DIM : OK), false);
            if (settings.teamShowPing) {
                String ping = member.ping() < 0 ? "—" : cols.compact
                        ? Integer.toString(member.ping()) : member.ping() + "ms";
                int pingColor = member.ping() < 0 ? DIM : member.ping() <= 80 ? OK
                        : member.ping() <= 150 ? WARN : HP;
                g.text(font, fit(font, ping, cols.pingW), x + cols.pingX, nameY,
                        argb(255, pingColor), false);
            }
        }
    }

    private static void drawStat(
            GuiGraphicsExtractor g, Font font, int x, int y, int rowH, Geometry cols, int index,
            Integer pct, int rgb, int opacity, int textY) {
        int cellX = x + cols.statX[index];
        int cellW = cols.statW[index];
        boolean unknown = pct == null || pct == MemberVitals.UNKNOWN;
        String value = unknown ? "—" : cols.compact ? Integer.toString(pct) : pct + "%";
        g.text(font, fit(font, value, cellW), cellX + Math.max(0, (cellW - font.width(value)) / 2),
                textY, argb(255, unknown ? DIM : rgb), false);
        int barY = y + rowH - 5;
        g.fill(cellX, barY, cellX + cellW, barY + 2, argb(alpha(opacity), 0x173142));
        if (!unknown) {
            int fill = Math.round(cellW * Math.clamp(pct, 0, 100) / 100.0F);
            if (fill > 0) {
                g.fill(cellX, barY, cellX + fill, barY + 2, argb(255, rgb));
            }
        }
    }

    private record StatusText(String text, int rgb) {
    }

    private static StatusText statusText(MemberVitals values, boolean compact) {
        if (values == null) {
            return status("normal", compact, DIM);
        }
        if (values.has(MemberVitals.DEAD)) {
            return status("dead", compact, DIM);
        }
        if (values.has(MemberVitals.DOWNED)) {
            return status("downed", compact, HP);
        }
        if (values.has(MemberVitals.MONSTER)) {
            return status("monster", compact, HP);
        }
        if (values.has(MemberVitals.DISCONNECTED)) {
            return status("disconnected", compact, DIM);
        }
        if (values.has(MemberVitals.SPECTATOR)) {
            return status("spectator", compact, SAN);
        }
        if (values.has(MemberVitals.CRITICAL_HP)) {
            return status("critical", compact, HP);
        }
        if (values.has(MemberVitals.LOW_SANITY)) {
            return status("low_sanity", compact, WARN);
        }
        if (values.has(MemberVitals.SANITY_LOCKED)) {
            return status("locked", compact, WARN);
        }
        return status("normal", compact, OK);
    }

    private static StatusText status(String id, boolean compact, int rgb) {
        return new StatusText(tr("ew.overview.status." + (compact ? "short." : "") + id), rgb);
    }

    private static String roleLabel(int roleId) {
        PathRole[] roles = PathRole.values();
        return roleId >= 0 && roleId < roles.length ? roles[roleId].title : tr("ew.overview.role.none");
    }

    private static String lobbyStateLabel(LobbyState state) {
        return switch (state) {
            case PRESENT -> tr("ew.overview.lobby.present");
            case SELECTING -> tr("ew.overview.lobby.selecting");
            case CONFIGURED -> tr("ew.overview.lobby.configured");
            case READY -> tr("ew.overview.lobby.ready");
            case SPECTATING -> tr("ew.overview.lobby.spectating");
            case UNKNOWN -> tr("ew.overview.lobby.unknown");
        };
    }

    private static String sceneTitle(OverviewScene scene) {
        return switch (scene) {
            case LOBBY -> tr("ew.overview.team.lobby");
            case TRIAL -> tr("ew.overview.team.trial");
            case RESULT -> tr("ew.overview.team.result");
            default -> tr("ew.overview.team.none");
        };
    }

    private static Geometry geometry(int colW, boolean trial, OverviewSettings settings) {
        boolean compact = colW < 150;
        int pad = compact ? 2 : 3;
        int avatar = settings.teamShowAvatar && colW >= 64 ? compact ? 8 : 12 : 0;
        int avatarGap = avatar > 0 ? compact ? 1 : 2 : 0;
        int nameW = compact ? 18 : Math.max(24, colW * 32 / 100 - avatar);
        nameW = Math.max(4, Math.min(nameW, Math.max(4, colW - pad * 2 - avatar - avatarGap - 26)));
        int nameX = pad + avatar + avatarGap;
        int workStart = pad + avatar + avatarGap + nameW;
        int statusW = Math.min(compact ? 11 : 32, Math.max(4, colW - workStart - pad - 4));
        int statusX = colW - pad - statusW;
        int workEnd = Math.max(workStart + 4, statusX - (compact ? 2 : 4));

        int[] statX = new int[0];
        int[] statW = new int[0];
        int roleX = workStart;
        int roleW = 0;
        int stateX = workStart;
        int stateW = 0;
        int pingX = workEnd;
        int pingW = 0;
        if (trial) {
            int count = 1 + (settings.teamShowMana ? 1 : 0) + (settings.teamShowSanity ? 1 : 0);
            int gap = compact ? 1 : 2;
            int each = Math.max(1, (workEnd - workStart - gap * (count - 1)) / count);
            statX = new int[count];
            statW = new int[count];
            for (int i = 0; i < count; i++) {
                statX[i] = workStart + i * (each + gap);
                statW[i] = each;
            }
        } else {
            pingW = settings.teamShowPing ? Math.min(compact ? 20 : 26,
                    Math.max(0, workEnd - workStart - 6)) : 0;
            pingX = workEnd - pingW;
            int remaining = Math.max(0, workEnd - workStart - (pingW > 0 ? 2 : 0) - pingW);
            roleW = Math.max(1, remaining * 48 / 100);
            stateW = Math.max(1, remaining - roleW - (remaining > roleW ? 2 : 0));
            stateX = roleX + roleW + (remaining > roleW ? 2 : 0);
        }
        return new Geometry(compact, pad, avatar, avatarGap, nameX, nameW, workStart, statusX, statusW,
                workEnd, statX, statW, roleX, roleW, stateX, stateW, pingX, pingW);
    }

    private static final class Geometry {
        final boolean compact;
        final int pad;
        final int avatar;
        final int avatarGap;
        final int nameX;
        final int nameW;
        final int workStart;
        final int statusX;
        final int statusW;
        final int workEnd;
        final int[] statX;
        final int[] statW;
        final int roleX;
        final int roleW;
        final int stateX;
        final int stateW;
        final int pingX;
        final int pingW;

        Geometry(boolean compact, int pad, int avatar, int avatarGap, int nameX, int nameW,
                 int workStart, int statusX, int statusW, int workEnd, int[] statX, int[] statW,
                 int roleX, int roleW, int stateX, int stateW, int pingX, int pingW) {
            this.compact = compact;
            this.pad = pad;
            this.avatar = avatar;
            this.avatarGap = avatarGap;
            this.nameX = nameX;
            this.nameW = nameW;
            this.workStart = workStart;
            this.statusX = statusX;
            this.statusW = statusW;
            this.workEnd = workEnd;
            this.statX = statX;
            this.statW = statW;
            this.roleX = roleX;
            this.roleW = roleW;
            this.stateX = stateX;
            this.stateW = stateW;
            this.pingX = pingX;
            this.pingW = pingW;
        }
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

    static String fit(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0) {
            return "";
        }
        if (font.width(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        if (font.width(ellipsis) > maxWidth) {
            return "";
        }
        int end = text.length();
        while (end > 0) {
            String candidate = text.substring(0, end) + ellipsis;
            if (font.width(candidate) <= maxWidth) {
                return candidate;
            }
            end--;
        }
        return ellipsis;
    }
}
