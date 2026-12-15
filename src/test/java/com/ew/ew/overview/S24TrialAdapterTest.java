package com.ew.ew.overview;

import com.ew.ew.overview.OverviewModel.LobbyState;
import com.ew.ew.overview.OverviewModel.OverviewScene;
import com.ew.ew.player.PathRole;
import com.ew.ew.trial.S24TrialAdapter;
import com.ew.ew.trial.TrialRun;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class S24TrialAdapterTest {

    @BeforeEach
    void resetAdapter() {
        S24TrialAdapter.clearResult();
    }

    @Test
    void noTrialLobbyStateNeverFabricatesReady() {
        assertEquals(LobbyState.PRESENT,
                S24TrialAdapter.lobbyState(false, false, false, false));
        assertEquals(LobbyState.SELECTING,
                S24TrialAdapter.lobbyState(false, true, false, false));
        assertEquals(LobbyState.CONFIGURED,
                S24TrialAdapter.lobbyState(false, true, true, true));
        assertEquals(LobbyState.SPECTATING,
                S24TrialAdapter.lobbyState(true, true, true, true));

        for (int mask = 0; mask < 16; mask++) {
            boolean role = (mask & 1) != 0;
            boolean fate = (mask & 2) != 0;
            boolean gift = (mask & 4) != 0;
            for (boolean spectator : new boolean[]{false, true}) {
                LobbyState state = S24TrialAdapter.lobbyState(spectator, role, fate, gift);
                assertFalse(state == LobbyState.READY,
                        "S24 configuration completion must never become multiplayer READY");
                if (!spectator && role && fate && gift) {
                    assertEquals(LobbyState.CONFIGURED, state);
                }
            }
        }
    }

    @Test
    void trialRoomPhaseStructuredRouteAndBlessingsMap() {
        TrialRun run = new TrialRun(42);
        run.opening(2);
        run.clear();
        TrialRun.Gift picked = run.pick(1);
        assertNotNull(picked);
        assertTrue(run.travel(1));
        assertEquals(2, run.room());

        var observation = S24TrialAdapter.fromTrialRun(run, LobbyState.CONFIGURED,
                PathRole.AVENGER.ordinal(), "GIFTED", "多向共鸣", 321);
        assertEquals(OverviewScene.TRIAL, observation.scene());
        assertEquals(LobbyState.CONFIGURED, observation.lobbyState());
        assertTrue(observation.running());
        assertEquals(321, observation.elapsedTicks());
        assertEquals(2, observation.roomNumber());
        assertEquals(run.phase().name(), observation.phase());
        assertEquals(run.site().name().toLowerCase(java.util.Locale.ROOT), observation.roomId());
        assertEquals(run.site().title, observation.roomName());
        assertEquals(List.of("entry", observation.roomId()),
                observation.route().stream().map(S24TrialAdapter.RouteRoomView::id).toList());
        assertEquals(List.of(TrialRun.Room.ENTRY.title, run.site().title),
                observation.route().stream().map(S24TrialAdapter.RouteRoomView::title).toList());
        assertEquals(S24TrialAdapter.openingBlessing(2), observation.openingBlessing());
        assertFalse(observation.openingBlessing().isBlank());
        assertTrue(observation.blessings().contains(picked.text));
        assertTrue(observation.roomEffects().contains(run.site().detail));
    }

    @Test
    void ancientRoleAndTaleModelAreIndependentFields() {
        TrialRun run = new TrialRun(7);
        var a = S24TrialAdapter.fromTrialRun(run, LobbyState.CONFIGURED,
                PathRole.BREAKER.ordinal(), "COMMON", "采集中", 10);
        var b = S24TrialAdapter.fromTrialRun(run, LobbyState.CONFIGURED,
                PathRole.HUNTER.ordinal(), "GIFTED", "多向共鸣", 10);
        assertEquals(PathRole.BREAKER.ordinal(), a.roleId());
        assertEquals("采集中", a.taleModel());
        assertEquals(PathRole.HUNTER.ordinal(), b.roleId());
        assertEquals("多向共鸣", b.taleModel());
        assertTrue(a.roleId() != b.roleId());
        // 相同 Tale 模型可以搭配任意古职业；模型不是从职业算出来的，反之亦然。
        var sameModel = S24TrialAdapter.fromTrialRun(run, LobbyState.CONFIGURED,
                PathRole.HUNTER.ordinal(), "GIFTED", "采集中", 10);
        assertEquals("采集中", sameModel.taleModel());
        assertEquals(PathRole.HUNTER.ordinal(), sameModel.roleId());
    }

    @Test
    void frozenResultKeepsPreRestoreValuesAndIgnoresLaterLiveReset() {
        TrialRun run = new TrialRun(99);
        run.opening(1);
        run.clear();
        run.pick(1);
        run.travel(1);
        var observation = S24TrialAdapter.fromTrialRun(run, LobbyState.CONFIGURED,
                PathRole.REDEEMER.ordinal(), "CHOSEN", "多向共鸣", 444);
        UUID owner = new UUID(10L, 20L);
        var frozen = S24TrialAdapter.freezeFromObservation(1000L, owner, "玩家甲",
                observation, "试炼失败", false, true);
        assertEquals(owner, frozen.owner());
        assertEquals("试炼失败", frozen.outcome());
        assertTrue(frozen.failed());
        assertFalse(frozen.victory());
        assertEquals(observation.route(), frozen.route());
        assertEquals(observation.blessings(), frozen.blessings());
        assertEquals(observation.roleId(), frozen.roleId());
        assertEquals(observation.fateId(), frozen.fateId());
        assertEquals(observation.taleModel(), frozen.taleModel());
        assertEquals(observation.openingBlessing(), frozen.openingBlessing());
        assertEquals(observation.roomNumber(), frozen.reachedRoom());
        assertEquals(TrialRun.LAST, frozen.totalRooms());
        assertEquals(observation.elapsedTicks(), frozen.durationTicks());

        // 模拟 restore 后局内路线/祝福/职业现场已经改变；冻结观察仍只读冻结值。
        run.clear();
        run.fail();
        var resultObservation = S24TrialAdapter.resultObservation(frozen);
        assertEquals(OverviewScene.RESULT, resultObservation.scene());
        assertEquals(observation.roleId(), resultObservation.roleId());
        assertEquals(observation.fateId(), resultObservation.fateId());
        assertEquals(observation.blessings(), resultObservation.blessings());
        assertEquals(observation.route(), resultObservation.route());
        assertEquals(observation.openingBlessing(), resultObservation.openingBlessing());
        assertFalse(resultObservation.running());

        // restore 后的大厅观察不残留旧试炼路线、祝福、收益与局内职业/天命。
        var restoredLobby = S24TrialAdapter.lobbyObservation(-1, "", "", "采集中",
                LobbyState.PRESENT);
        assertTrue(restoredLobby.route().isEmpty());
        assertTrue(restoredLobby.blessings().isEmpty());
        assertTrue(restoredLobby.roomEffects().isEmpty());
        assertEquals(-1, restoredLobby.roleId());
        assertEquals("", restoredLobby.fateId());
        assertEquals(0, restoredLobby.roomNumber());
    }

    @Test
    void resultIsRetained600TicksAndClearedByNewTrialOrNewFreeze() {
        var observation = S24TrialAdapter.lobbyObservation(1, "COMMON", "烈日",
                "采集中", LobbyState.CONFIGURED);
        UUID owner = new UUID(1L, 2L);
        var frozen = S24TrialAdapter.freezeFromObservation(1000L, owner, "甲",
                observation, "通关", true, false);
        assertNotNull(S24TrialAdapter.activeResult(1599L));
        assertNull(S24TrialAdapter.activeResult(1600L),
                "30 seconds = 600 ticks must expire the frozen settlement");
        assertTrue(S24TrialAdapter.expireIfDue(1601L) == false);

        var first = S24TrialAdapter.freezeFromObservation(2000L, owner, "甲",
                observation, "通关", true, false);
        S24TrialAdapter.clearResult(); // 新试炼开始会调用同一清理入口
        assertNull(S24TrialAdapter.activeResult(2001L));
        var second = S24TrialAdapter.freezeFromObservation(3000L, owner, "甲",
                observation, "试炼失败", false, true);
        assertNotNull(S24TrialAdapter.activeResult(3500L));
        assertEquals("试炼失败", S24TrialAdapter.activeResult(3500L).outcome());
        assertTrue(second.failed());
        assertFalse(first.victory() == second.victory());
    }
}
