package com.ew.ew.overview;

import com.ew.ew.overview.OverviewModel.MemberIdentity;
import com.ew.ew.overview.OverviewModel.MemberVitals;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OverviewLayoutTest {

    private static final int LOBBY = OverviewModel.LobbyState.PRESENT.ordinal();
    private static final int SELECTING = OverviewModel.LobbyState.SELECTING.ordinal();
    private static final int CONFIGURED = OverviewModel.LobbyState.CONFIGURED.ordinal();
    private static final int READY = OverviewModel.LobbyState.READY.ordinal();
    private static final int SPECTATING = OverviewModel.LobbyState.SPECTATING.ordinal();

    private static MemberIdentity member(int id, String name, int participation, int joinOrder) {
        return new MemberIdentity(id, uuid(id + 1), name, -1, participation, joinOrder, 30);
    }

    private static UUID uuid(int n) {
        return new UUID(0L, n);
    }

    @Test
    void teamCountsPaginateWithoutGapsAndStayInsideSafeArea() {
        int[] counts = {0, 1, 8, 9, 16, 17, 32, 33, 64, 96, 97, 200};
        int[][] screens = {{320, 240}, {1920, 1080}};
        for (int[] screen : screens) {
            int w = screen[0];
            int h = screen[1];
            for (int count : counts) {
                OverviewLayout.TeamLayout first = OverviewLayout.computeTeamLayout(count, w, h, 8, 0);
                assertTrue(first.pageSize() >= 1, "pageSize lower bound");
                assertTrue(first.pageSize() <= 32, "pageSize upper bound");
                assertTrue(first.pageCount() >= 1);
                assertEquals(0, OverviewLayout.computeTeamLayout(count, w, h, 8, -999).page());
                assertEquals(first.pageCount() - 1,
                        OverviewLayout.computeTeamLayout(count, w, h, 8, first.pageCount() + 999).page());

                boolean[] seen = new boolean[count];
                for (int page = 0; page < first.pageCount(); page++) {
                    OverviewLayout.TeamLayout layout =
                            OverviewLayout.computeTeamLayout(count, w, h, 8, page);
                    assertEquals(page, layout.page());
                    assertEquals(page * layout.pageSize(), layout.startIndex());
                    assertEquals(Math.min(count, layout.startIndex() + layout.pageSize()), layout.endIndex());
                    assertEquals(layout.endIndex() - layout.startIndex(), layout.slots().size());
                    assertTrue(layout.slots().size() <= 32);
                    assertTrue(layout.columns() >= 1);
                    assertTrue(layout.rowsPerColumn() >= 1);
                    for (OverviewLayout.Slot slot : layout.slots()) {
                        assertTrue(slot.memberIndex() >= 0 && slot.memberIndex() < count);
                        assertFalse(seen[slot.memberIndex()], "member must not repeat across pages");
                        seen[slot.memberIndex()] = true;
                        assertTrue(slot.x() >= OverviewLayout.MARGIN_X, "left margin");
                        assertTrue(slot.y() >= OverviewLayout.MARGIN_Y, "top margin");
                        assertTrue(slot.x() + slot.width() <= w - OverviewLayout.MARGIN_X, "right safe edge");
                        assertTrue(slot.y() + slot.height() <= h - OverviewLayout.MARGIN_Y, "bottom safe edge");
                        assertTrue(slot.width() > 0 && slot.height() > 0);
                    }
                    assertTrue(layout.contentLeft() >= OverviewLayout.MARGIN_X);
                    assertTrue(layout.contentTop() >= OverviewLayout.MARGIN_Y);
                    assertTrue(layout.contentLeft() + layout.contentWidth() <= w - OverviewLayout.MARGIN_X);
                    assertTrue(layout.contentTop() + layout.contentHeight() <= h - OverviewLayout.MARGIN_Y);
                }
                for (int i = 0; i < count; i++) {
                    assertTrue(seen[i], "member " + i + " must appear exactly once for count=" + count);
                }
            }
        }
    }

    @Test
    void targetDensitiesShrinkOrPaginateOnNarrowScreens() {
        OverviewLayout.TeamLayout full8 = OverviewLayout.computeTeamLayout(8, 1920, 1080, 8, 0);
        assertEquals(1, full8.columns());
        assertTrue(full8.columnWidth() >= 300);
        assertEquals(22, full8.rowHeight());

        OverviewLayout.TeamLayout standard16 = OverviewLayout.computeTeamLayout(16, 1920, 1080, 8, 0);
        assertEquals(2, standard16.columns());
        assertTrue(standard16.columnWidth() >= 180);
        assertEquals(19, standard16.rowHeight());

        OverviewLayout.TeamLayout compact32 = OverviewLayout.computeTeamLayout(32, 1920, 1080, 8, 0);
        assertEquals(4, compact32.columns());
        assertTrue(compact32.columnWidth() >= 104);
        assertEquals(18, compact32.rowHeight());
        assertEquals(1, compact32.pageCount());

        OverviewLayout.TeamLayout compact96 = OverviewLayout.computeTeamLayout(96, 1920, 1080, 8, 0);
        assertEquals(4, compact96.columns());
        assertEquals(32, compact96.pageSize());
        assertEquals(3, compact96.pageCount());

        // 320×240 下 1~8 人目标 1 列，但高度放不下 8 行（8×22），必须提前分页。
        OverviewLayout.TeamLayout narrow8 = OverviewLayout.computeTeamLayout(8, 320, 240, 8, 0);
        assertEquals(1, narrow8.columns());
        assertTrue(narrow8.pageSize() < 8);
        assertTrue(narrow8.pageCount() > 1);
        assertTrue(narrow8.columnWidth() >= 300);

        // 17~32 人的 4 列最小 104 在 320 宽放不下，缩到 2 列且仍满足最小列宽。
        OverviewLayout.TeamLayout narrow17 = OverviewLayout.computeTeamLayout(17, 320, 240, 8, 0);
        assertEquals(2, narrow17.columns());
        assertTrue(narrow17.columnWidth() >= 104);
        assertEquals(18, narrow17.rowHeight());
        assertTrue(narrow17.pageCount() >= 2);

        // 连 64×40 这种比需求更窄的屏幕也至少保留一行，不越出安全区。
        OverviewLayout.TeamLayout tiny = OverviewLayout.computeTeamLayout(17, 64, 40, 8, 0);
        assertTrue(tiny.pageSize() >= 1);
        assertTrue(tiny.pageSize() <= 32);
        for (OverviewLayout.Slot slot : tiny.slots()) {
            assertTrue(slot.x() >= 8 && slot.x() + slot.width() <= 56);
            assertTrue(slot.y() >= 10 && slot.y() + slot.height() <= 30);
        }
    }

    @Test
    void stableSortKeepsSelfFirstAndIgnoresVitalsChanges() {
        MemberIdentity self = new MemberIdentity(0, uuid(90), "我", -1, CONFIGURED, 99, 20);
        MemberIdentity configured = member(1, "已配置", READY, 6);
        MemberIdentity selecting = member(2, "配置中", SELECTING, 4);
        MemberIdentity present = member(3, "未选择", LOBBY, 2);
        MemberIdentity spectator = member(4, "观战", SPECTATING, 0);
        List<MemberIdentity> lobby = new ArrayList<>(
                List.of(spectator, present, selecting, configured, self));
        Map<Integer, MemberVitals> vitals = new LinkedHashMap<>();
        vitals.put(0, new MemberVitals(0, 95, 90, 90, 0));
        vitals.put(1, new MemberVitals(1, 20, 90, 90, MemberVitals.CRITICAL_HP));
        vitals.put(2, new MemberVitals(2, 80, 10, 10, MemberVitals.LOW_SANITY));
        vitals.put(3, new MemberVitals(3, 50, 50, 50, MemberVitals.MONSTER));
        vitals.put(4, new MemberVitals(4, 255, 255, 255, MemberVitals.SPECTATOR));

        List<MemberIdentity> lobbySorted = OverviewLayout.sortMembers(lobby, vitals, self.uuid(),
                OverviewModel.OverviewScene.LOBBY, OverviewModel.SortMode.STABLE);
        assertEquals(List.of(self, configured, selecting, present, spectator), lobbySorted);

        // 血量/状态完全对调、输入顺序反转后 STABLE 仍然一致。
        Map<Integer, MemberVitals> changed = new LinkedHashMap<>();
        changed.put(0, new MemberVitals(0, 5, 5, 5, MemberVitals.DOWNED | MemberVitals.LOW_SANITY));
        changed.put(1, new MemberVitals(1, 100, 100, 100, 0));
        changed.put(2, new MemberVitals(2, 100, 100, 100, 0));
        changed.put(3, new MemberVitals(3, 100, 100, 100, 0));
        changed.put(4, new MemberVitals(4, 100, 100, 100, 0));
        List<MemberIdentity> reversed = new ArrayList<>(lobby);
        java.util.Collections.reverse(reversed);
        assertEquals(lobbySorted, OverviewLayout.sortMembers(reversed, changed, self.uuid(),
                OverviewModel.OverviewScene.LOBBY, OverviewModel.SortMode.STABLE));

        MemberIdentity trialSelf = new MemberIdentity(10, uuid(100), "自", -1, READY, 99, 10);
        MemberIdentity late = member(11, "后加入", CONFIGURED, 5);
        MemberIdentity early = member(12, "先加入", CONFIGURED, 1);
        MemberIdentity middle = member(13, "中", CONFIGURED, 3);
        MemberIdentity spec = member(14, "看", SPECTATING, -10);
        List<MemberIdentity> trial = List.of(late, spec, middle, trialSelf, early);
        List<MemberIdentity> trialSorted = OverviewLayout.sortMembers(trial, vitals, trialSelf.uuid(),
                OverviewModel.OverviewScene.TRIAL, OverviewModel.SortMode.STABLE);
        assertEquals(List.of(trialSelf, early, middle, late, spec), trialSorted);
        assertEquals(trialSorted, OverviewLayout.sortMembers(trial, changed, trialSelf.uuid(),
                OverviewModel.OverviewScene.TRIAL, OverviewModel.SortMode.STABLE));
    }

    @Test
    void sameNameUsesUuidAsStableFallback() {
        UUID low = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID high = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
        MemberIdentity a = new MemberIdentity(1, low, "同名", -1, CONFIGURED, 2, 10);
        MemberIdentity b = new MemberIdentity(2, high, "同名", -1, CONFIGURED, 2, 10);
        MemberIdentity self = new MemberIdentity(0, uuid(500), "我", -1, CONFIGURED, 50, 10);
        for (List<MemberIdentity> input : List.of(List.of(b, a, self), List.of(self, b, a))) {
            List<MemberIdentity> sorted = OverviewLayout.sortMembers(input, Map.of(), self.uuid(),
                    OverviewModel.OverviewScene.TRIAL, OverviewModel.SortMode.STABLE);
            assertEquals(List.of(self, a, b), sorted);
        }
    }

    @Test
    void alertFirstPromotesAlertsOnlyInDungeonScenes() {
        MemberIdentity self = new MemberIdentity(0, uuid(1), "我", -1, READY, 0, 10);
        MemberIdentity normal = new MemberIdentity(1, uuid(2), "普通", -1, READY, 1, 10);
        MemberIdentity monster = new MemberIdentity(2, uuid(3), "怪物化", -1, READY, 2, 10);
        MemberIdentity critical = new MemberIdentity(3, uuid(4), "濒危", -1, READY, 3, 10);
        MemberIdentity lowSan = new MemberIdentity(4, uuid(5), "低理智", -1, READY, 4, 10);
        MemberIdentity locked = new MemberIdentity(5, uuid(6), "锁定", -1, READY, 5, 10);
        MemberIdentity downed = new MemberIdentity(6, uuid(7), "倒地", -1, READY, 6, 10);
        List<MemberIdentity> members = List.of(self, normal, monster, critical, lowSan, locked, downed);
        Map<Integer, MemberVitals> vitals = new LinkedHashMap<>();
        vitals.put(0, new MemberVitals(0, 100, 100, 100, 0));
        vitals.put(1, new MemberVitals(1, 100, 100, 100, 0));
        vitals.put(2, new MemberVitals(2, 50, 50, 50, MemberVitals.MONSTER));
        vitals.put(3, new MemberVitals(3, 5, 50, 50, MemberVitals.CRITICAL_HP));
        vitals.put(4, new MemberVitals(4, 50, 50, 10, MemberVitals.LOW_SANITY));
        vitals.put(5, new MemberVitals(5, 50, 50, 60, MemberVitals.SANITY_LOCKED));
        vitals.put(6, new MemberVitals(6, 0, 0, 0, MemberVitals.DOWNED));

        List<MemberIdentity> stable = OverviewLayout.sortMembers(members, vitals, self.uuid(),
                OverviewModel.OverviewScene.TRIAL, OverviewModel.SortMode.STABLE);
        assertEquals(members, stable);
        List<MemberIdentity> alert = OverviewLayout.sortMembers(members, vitals, self.uuid(),
                OverviewModel.OverviewScene.TRIAL, OverviewModel.SortMode.ALERT_FIRST);
        assertEquals(List.of(monster, critical, lowSan, locked, downed, self, normal), alert);

        // 大厅态不启用 ALERT_FIRST，仍与 STABLE 相同。
        assertEquals(stable, OverviewLayout.sortMembers(members, vitals, self.uuid(),
                OverviewModel.OverviewScene.LOBBY, OverviewModel.SortMode.ALERT_FIRST));
        // 结算页也保持稳定顺序；ALERT_FIRST 只作用于试炼副本态。
        assertEquals(stable, OverviewLayout.sortMembers(members, vitals, self.uuid(),
                OverviewModel.OverviewScene.RESULT, OverviewModel.SortMode.ALERT_FIRST));
        // 非警报者保持原稳定顺序。
        List<MemberIdentity> tail = alert.subList(5, alert.size());
        assertEquals(List.of(self, normal), tail);
    }

    @Test
    void paginateListClampsAndCoversEveryItem() {
        int[] totals = {0, 1, 5, 7, 14, 15, 31, 100};
        int[] sizes = {1, 5, 8};
        for (int total : totals) {
            for (int pageSize : sizes) {
                OverviewLayout.ListPage probe = OverviewLayout.paginateList(total, pageSize, 0);
                assertTrue(probe.pageCount() >= 1);
                assertEquals(Math.max(1, pageSize), probe.pageSize());
                assertEquals(0, OverviewLayout.paginateList(total, pageSize, -100).page());
                assertEquals(probe.pageCount() - 1,
                        OverviewLayout.paginateList(total, pageSize, probe.pageCount() + 100).page());
                boolean[] seen = new boolean[total];
                for (int page = 0; page < probe.pageCount(); page++) {
                    OverviewLayout.ListPage p = OverviewLayout.paginateList(total, pageSize, page);
                    assertEquals(page, p.page());
                    assertTrue(p.startIndex() >= 0 && p.startIndex() <= total);
                    assertTrue(p.endIndex() >= p.startIndex() && p.endIndex() <= total);
                    assertTrue(p.endIndex() - p.startIndex() <= pageSize);
                    for (int i = p.startIndex(); i < p.endIndex(); i++) {
                        assertFalse(seen[i]);
                        seen[i] = true;
                    }
                }
                for (boolean hit : seen) {
                    assertTrue(hit);
                }
            }
        }
        OverviewLayout.ListPage zero = OverviewLayout.paginateList(0, 0, -9);
        assertEquals(1, zero.pageSize());
        assertEquals(1, zero.pageCount());
        assertEquals(0, zero.page());
        assertEquals(0, zero.startIndex());
        assertEquals(0, zero.endIndex());
    }
}
