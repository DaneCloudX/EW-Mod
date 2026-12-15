package com.ew.ew.overview;

import com.ew.ew.overview.OverviewModel.LobbyState;
import com.ew.ew.overview.OverviewModel.MemberIdentity;
import com.ew.ew.overview.OverviewModel.MemberVitals;
import com.ew.ew.overview.OverviewModel.OverviewScene;
import com.ew.ew.overview.OverviewModel.SortMode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * S25 总览的纯排序 / 分页 / 几何布局引擎。
 *
 * <p>这里不碰 Minecraft、字体或渲染器。所有坐标都先按逻辑屏幕（缩放前）计算，
 * 渲染器只需要照着 {@link TeamLayout#slots()} 画，因此可以完整地用 JUnit 验证。
 */
public final class OverviewLayout {

    public static final int MARGIN_X = 8;
    public static final int MARGIN_Y = 10;
    public static final int MAX_PAGE_SIZE = 32;
    public static final int COLUMN_GAP = 8;
    public static final int HEADER_HEIGHT = 38;
    public static final int FOOTER_HEIGHT = 16;
    public static final int MAX_COLUMN_WIDTH = 460;

    private OverviewLayout() {
    }

    /**
     * 成员稳定排序。
     *
     * <ul>
     *   <li>{@link SortMode#STABLE}：本人始终第一；大厅按“已配置/就绪 → 配置中 → 未选择 → 观战”，
     *       副本按“参与者（固定 joinOrder）→ 观战”；同组最后以 UUID 文本作全序兜底，输入顺序与
     *       血量变化都不能改变顺序。</li>
     *   <li>{@link SortMode#ALERT_FIRST}：仅在试炼副本态（{@link OverviewScene#TRIAL}）把怪物化、
     *       倒地、濒危低血、低理智或理智锁定者提到前面，其余继续沿用稳定顺序；大厅与结算保持
     *       STABLE 的完整顺序。</li>
     * </ul>
     */
    public static List<MemberIdentity> sortMembers(
            List<MemberIdentity> members,
            Map<Integer, MemberVitals> vitals,
            UUID selfUuid,
            OverviewScene scene,
            SortMode mode) {
        List<MemberIdentity> copy = new ArrayList<>();
        if (members != null) {
            for (MemberIdentity member : members) {
                if (member != null) {
                    copy.add(member);
                }
            }
        }
        OverviewScene actualScene = scene == null ? OverviewScene.NONE : scene;
        SortMode actualMode = mode == null ? SortMode.STABLE : mode;
        Comparator<MemberIdentity> stable = stableComparator(vitals, selfUuid, actualScene);
        Comparator<MemberIdentity> comparator = stable;
        if (actualMode == SortMode.ALERT_FIRST && actualScene == OverviewScene.TRIAL) {
            comparator = Comparator
                    .comparingInt((MemberIdentity member) -> isAlert(
                            vitals == null ? null : vitals.get(member.memberId())) ? 0 : 1)
                    .thenComparing(stable);
        }
        copy.sort(comparator);
        return List.copyOf(copy);
    }

    /** 一个成员是否应出现在“警报优先”的前排。 */
    public static boolean isAlert(MemberVitals vitals) {
        if (vitals == null) {
            return false;
        }
        return vitals.has(MemberVitals.MONSTER)
                || vitals.has(MemberVitals.DOWNED)
                || vitals.has(MemberVitals.CRITICAL_HP)
                || vitals.has(MemberVitals.LOW_SANITY)
                || vitals.has(MemberVitals.SANITY_LOCKED);
    }

    private static Comparator<MemberIdentity> stableComparator(
            Map<Integer, MemberVitals> vitals, UUID selfUuid, OverviewScene scene) {
        return (left, right) -> {
            int self = Boolean.compare(
                    !isSelf(left, selfUuid), !isSelf(right, selfUuid)); // true(1) 排前面
            if (self != 0) {
                return self;
            }
            int group = Integer.compare(groupOf(left, vitals, scene), groupOf(right, vitals, scene));
            if (group != 0) {
                return group;
            }
            int join = Integer.compare(left.joinOrder(), right.joinOrder());
            if (join != 0) {
                return join;
            }
            int uuid = left.uuid().toString().compareTo(right.uuid().toString());
            if (uuid != 0) {
                return uuid;
            }
            int name = left.name().compareTo(right.name());
            if (name != 0) {
                return name;
            }
            return Integer.compare(left.memberId(), right.memberId());
        };
    }

    private static boolean isSelf(MemberIdentity member, UUID selfUuid) {
        return selfUuid != null && selfUuid.equals(member.uuid());
    }

    private static int groupOf(
            MemberIdentity member, Map<Integer, MemberVitals> vitals, OverviewScene scene) {
        MemberVitals values = vitals == null ? null : vitals.get(member.memberId());
        boolean spectator = member.lobbyState() == LobbyState.SPECTATING
                || values != null && values.has(MemberVitals.SPECTATOR);
        if (scene == OverviewScene.LOBBY) {
            if (spectator) {
                return 4;
            }
            return switch (member.lobbyState()) {
                case CONFIGURED, READY -> 0;
                case SELECTING -> 1;
                case PRESENT -> 2;
                case UNKNOWN -> 3;
                case SPECTATING -> 4;
            };
        }
        if (scene == OverviewScene.TRIAL || scene == OverviewScene.RESULT) {
            return spectator ? 1 : 0;
        }
        return spectator ? 1 : 0;
    }

    /**
     * 团队人数适配与分页。
     *
     * <p>人数决定目标列数与行高；屏幕宽高只允许缩小列数、提前分页，绝不产生越界行。
     * 返回的 {@link TeamLayout#slots()} 只包含请求页（已夹紧）的成员，按列优先、每列均衡排布，
     * 因此跨页遍历既无重复也无遗漏。
     */
    public static TeamLayout computeTeamLayout(
            int totalMembers, int screenW, int screenH, int maxRows, int requestedPage) {
        int total = Math.max(0, totalMembers);
        int width = Math.max(1, screenW);
        int height = Math.max(1, screenH);
        int requestedRows = Math.max(1, maxRows);

        int rowHeight = total <= 8 ? 22 : total <= 16 ? 19 : 18;
        int targetColumns = total <= 8 ? 1 : total <= 16 ? 2 : 4;
        int minColumnWidth = total <= 8 ? 300 : total <= 16 ? 180 : 104;

        // 安全区先留出左右 8、上下 10；极端小屏仍保证非负 / 至少 1 像素可用。
        int usableWidth = Math.max(1, width - MARGIN_X * 2);
        int usableHeight = Math.max(1, height - MARGIN_Y * 2);

        int columns = targetColumns;
        int gap = COLUMN_GAP;
        while (columns > 1 && columns * minColumnWidth + (columns - 1) * gap > usableWidth) {
            columns--;
        }
        if (columns == 1) {
            gap = 0;
        }
        int share = (usableWidth - gap * (columns - 1)) / columns;
        int columnWidth = Math.max(1, Math.min(MAX_COLUMN_WIDTH, share));
        if (columns > 1 && share < minColumnWidth) {
            // 理论上循环已保证 share >= min，仅作为整数除法的防御。
            columns = 1;
            gap = 0;
            columnWidth = Math.max(1, Math.min(MAX_COLUMN_WIDTH, usableWidth));
        }

        int headerHeight = Math.min(HEADER_HEIGHT, Math.max(0, usableHeight / 4));
        int footerHeight = Math.min(FOOTER_HEIGHT, Math.max(0, usableHeight / 10));
        int rowsAreaHeight = usableHeight - headerHeight - footerHeight;
        if (rowsAreaHeight < rowHeight) {
            // 240 高以下的极端窗口：先收起摘要区，再必要时压缩行高，至少保留一行。
            headerHeight = 0;
            footerHeight = 0;
            rowsAreaHeight = usableHeight;
            if (rowsAreaHeight < rowHeight) {
                rowHeight = Math.max(1, rowsAreaHeight);
            }
        }
        int rowsByHeight = Math.max(1, rowsAreaHeight / rowHeight);
        int rowsByPageCap = Math.max(1, MAX_PAGE_SIZE / columns);
        int rowsPerColumn = Math.max(1,
                Math.min(Math.min(requestedRows, rowsByHeight), rowsByPageCap));

        int pageSize = Math.max(1, Math.min(MAX_PAGE_SIZE, rowsPerColumn * columns));
        int pageCount = total == 0 ? 1 : (total + pageSize - 1) / pageSize;
        int page = Math.clamp(requestedPage, 0, pageCount - 1);
        int startIndex = total == 0 ? 0 : page * pageSize;
        int endIndex = Math.min(total, startIndex + (total == 0 ? 0 : pageSize));
        int onPage = endIndex - startIndex;

        int panelWidth = columns * columnWidth + gap * (columns - 1);
        int contentLeft = MARGIN_X + Math.max(0, (usableWidth - panelWidth) / 2);
        int contentTop = MARGIN_Y;
        int rowsTop = contentTop + headerHeight;
        int rowsOnColumn = onPage == 0 ? 0 : (onPage + columns - 1) / columns;

        List<Slot> slots = new ArrayList<>(onPage);
        for (int local = 0; local < onPage; local++) {
            int column = local / rowsOnColumn;
            int row = local % rowsOnColumn;
            int x = contentLeft + column * (columnWidth + gap);
            int y = rowsTop + row * rowHeight;
            slots.add(new Slot(startIndex + local, local, column, row, x, y, columnWidth, rowHeight));
        }
        return new TeamLayout(total, width, height, columns, rowsPerColumn, pageSize, pageCount,
                page, startIndex, endIndex, columnWidth, rowHeight, gap,
                contentLeft, contentTop, panelWidth, usableHeight, headerHeight, footerHeight,
                slots);
    }

    /**
     * 第 2 页任意长列表（构式列表）分页。空列表返回一页空页，页码始终夹紧。
     */
    public static ListPage paginateList(int totalItems, int pageSize, int requestedPage) {
        int total = Math.max(0, totalItems);
        int size = Math.max(1, pageSize);
        int pageCount = total == 0 ? 1 : (total + size - 1) / size;
        int page = Math.clamp(requestedPage, 0, pageCount - 1);
        int start = total == 0 ? 0 : page * size;
        int end = Math.min(total, start + (total == 0 ? 0 : size));
        return new ListPage(total, size, pageCount, page, start, end);
    }

    /**
     * 纯几何布局结果。{@code contentLeft/Top/Width/Height} 是背景面板（不越出安全区）；
     * {@code slots} 是当前页唯一需要绘制的行。
     */
    public record TeamLayout(
            int totalMembers,
            int screenW,
            int screenH,
            int columns,
            int rowsPerColumn,
            int pageSize,
            int pageCount,
            int page,
            int startIndex,
            int endIndex,
            int columnWidth,
            int rowHeight,
            int columnGap,
            int contentLeft,
            int contentTop,
            int contentWidth,
            int contentHeight,
            int headerHeight,
            int footerHeight,
            List<Slot> slots) {
        public TeamLayout {
            slots = slots == null ? List.of() : List.copyOf(slots);
        }

        public int rows() {
            return rowsPerColumn;
        }

        public boolean isEmpty() {
            return slots.isEmpty();
        }
    }

    /** 一个成员行的最终坐标；{@code pageIndex} 是当前页内序号（0 起）。 */
    public record Slot(
            int memberIndex,
            int pageIndex,
            int column,
            int row,
            int x,
            int y,
            int width,
            int height) {
    }

    /** 长列表分页结果（start 含、end 不含）。 */
    public record ListPage(
            int totalItems,
            int pageSize,
            int pageCount,
            int page,
            int startIndex,
            int endIndex) {
    }
}
