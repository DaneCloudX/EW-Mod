package com.ew.ew.overview;

import com.ew.ew.client.overview.OverviewInput;
import com.ew.ew.client.overview.OverviewSettings;
import com.ew.ew.client.overview.OverviewWheel;
import com.ew.ew.client.overview.ClientOverviewStore;
import com.ew.ew.overview.OverviewModel.PersonalMode;
import com.ew.ew.overview.OverviewModel.SortMode;
import com.ew.ew.overview.OverviewModel.TeamTabMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OverviewInputSettingsTest {

    private static final long MS = 1_000_000L;

    private static OverviewInput.Frame frame(
            long now,
            boolean focused,
            boolean disconnected,
            boolean alive,
            boolean monsterLocked,
            boolean externalScreen,
            boolean personalScreenOpen,
            boolean spellWheelOpen,
            boolean charging,
            boolean tabDown,
            boolean altDown,
            boolean pagePrevDown,
            boolean pageNextDown) {
        return new OverviewInput.Frame(now, focused, disconnected, alive, monsterLocked,
                externalScreen, personalScreenOpen, spellWheelOpen, charging, tabDown, altDown,
                pagePrevDown, pageNextDown);
    }

    private static OverviewInput.Frame tab(long now, boolean down) {
        return frame(now, true, false, true, false, false, false, false, false,
                down, false, false, false);
    }

    private static OverviewInput.Frame alt(long now, boolean down) {
        return frame(now, true, false, true, false, false, false, false, false,
                false, down, false, false);
    }

    private static OverviewInput.Frame both(long now, boolean tab, boolean alt) {
        return frame(now, true, false, true, false, false, false, false, false,
                tab, alt, false, false);
    }

    private static OverviewInput.Frame pages(long now, boolean altDown, boolean prev, boolean next) {
        return frame(now, true, false, true, false, false, false, false, false,
                false, altDown, prev, next);
    }

    @Test
    void tabAndAltHoldShareOneControllerWithFirstOpenerWinning() {
        OverviewInput input = new OverviewInput(PersonalMode.HOLD);
        OverviewInput.Update openTab = input.update(tab(100, true));
        assertEquals(OverviewInput.State.TEAM_VISIBLE, openTab.state());
        assertTrue(openTab.teamOpened());

        // Alt 后按下：Tab 仍控权，不切到个人速览。
        OverviewInput.Update rival = input.update(both(200, true, true));
        assertEquals(OverviewInput.State.TEAM_VISIBLE, rival.state());
        assertFalse(rival.personalOpened());
        assertEquals(OverviewInput.State.TEAM_VISIBLE, input.update(both(210, true, true)).state());

        // Tab 松开而 Alt 仍按住，才由仍然按住的 Alt 接管。
        OverviewInput.Update takeover = input.update(alt(220, true));
        assertEquals(OverviewInput.State.PERSONAL_PEEK, takeover.state());
        assertTrue(takeover.personalOpened());
        assertEquals(OverviewInput.State.PERSONAL_PEEK, input.update(alt(230, true)).state());
        assertEquals(OverviewInput.State.NONE, input.update(alt(240, false)).state());

        // Alt 先按下：Tab 后按不抢权。
        OverviewInput.Update altFirst = input.update(alt(300, true));
        assertEquals(OverviewInput.State.PERSONAL_PEEK, altFirst.state());
        OverviewInput.Update tabRival = input.update(both(310, true, true));
        assertEquals(OverviewInput.State.PERSONAL_PEEK, tabRival.state());
        assertEquals(OverviewInput.State.PERSONAL_PEEK, input.update(both(320, true, true)).state());
        assertEquals(OverviewInput.State.TEAM_VISIBLE, input.update(tab(330, true)).state());
        assertEquals(OverviewInput.State.NONE, input.update(tab(340, false)).state());
    }

    @Test
    void toggleModeOpensIndependentScreenAndNeedsAltReleaseBeforeReopening() {
        OverviewInput input = new OverviewInput(PersonalMode.TOGGLE);
        OverviewInput.Update opened = input.update(alt(100, true));
        assertEquals(OverviewInput.State.PERSONAL_SCREEN, opened.state());
        assertTrue(opened.openPersonalScreen());
        assertTrue(opened.personalOpened());
        assertFalse(opened.closePersonalScreen());

        // Screen 已经打开，Alt 仍按着也不重复发 open 请求。
        OverviewInput.Update openHeld = input.update(frame(110, true, false, true, false,
                false, true, false, false, false, true, false, false));
        assertEquals(OverviewInput.State.PERSONAL_SCREEN, openHeld.state());
        assertFalse(openHeld.openPersonalScreen());
        assertEquals(OverviewInput.State.PERSONAL_SCREEN,
                input.update(frame(120, true, false, true, false, false, true, false, false,
                        false, false, false, false)).state());

        // 按 Alt 关闭 Screen 的那一 tick，Screen 已不在；必须等 Alt 松开后重按才能重开。
        OverviewInput.Update closedByAlt = input.update(alt(130, true));
        assertEquals(OverviewInput.State.NONE, closedByAlt.state());
        assertFalse(closedByAlt.openPersonalScreen());
        assertEquals(OverviewInput.State.NONE, input.update(alt(140, true)).state());
        assertEquals(OverviewInput.State.NONE, input.update(alt(150, false)).state());
        OverviewInput.Update reopened = input.update(alt(160, true));
        assertEquals(OverviewInput.State.PERSONAL_SCREEN, reopened.state());
        assertTrue(reopened.openPersonalScreen());

        // HOLD 只开启速览层，永不请求交互式 Screen。
        OverviewInput hold = new OverviewInput(PersonalMode.HOLD);
        OverviewInput.Update peek = hold.update(alt(100, true));
        assertEquals(OverviewInput.State.PERSONAL_PEEK, peek.state());
        assertFalse(peek.openPersonalScreen());
        assertEquals(OverviewInput.State.NONE, hold.update(alt(110, false)).state());
    }

    @Test
    void chargingAndSpellWheelNeverOpenScreensAndNeverConsumeWheel() {
        assertFalse(OverviewInput.CONSUMES_MOUSE_WHEEL);
        OverviewInput input = new OverviewInput(PersonalMode.TOGGLE);
        assertFalse(input.consumesMouseWheel());

        OverviewInput.Update charging = input.update(frame(100, true, false, true, false,
                false, false, false, true, true, true, false, false));
        assertEquals(OverviewInput.State.NONE, charging.state());
        assertFalse(charging.openPersonalScreen());
        assertEquals(0, charging.pageDelta());
        assertFalse(OverviewInput.CONSUMES_MOUSE_WHEEL);

        // 蓄力结束后仍按着 Alt/Tab 不能自动弹界面，必须松开重按。
        assertEquals(OverviewInput.State.NONE, input.update(both(110, true, true)).state());
        assertEquals(OverviewInput.State.NONE, input.update(both(120, false, false)).state());
        OverviewInput.Update afterRelease = input.update(alt(130, true));
        assertTrue(afterRelease.openPersonalScreen());

        OverviewInput wheelInput = new OverviewInput(PersonalMode.HOLD);
        OverviewInput.Update wheel = wheelInput.update(frame(100, true, false, true, false,
                false, false, true, false, true, true, false, false));
        assertEquals(OverviewInput.State.NONE, wheel.state());
        assertFalse(wheel.openPersonalScreen());
        assertFalse(OverviewInput.CONSUMES_MOUSE_WHEEL);
    }

    @Test
    void monsterLockAndExternalScreensSuppressAllQuickOverlays() {
        OverviewInput input = new OverviewInput(PersonalMode.TOGGLE);
        OverviewInput.Update monster = input.update(frame(100, true, false, true, true,
                false, false, false, false, true, true, false, false));
        assertEquals(OverviewInput.State.NONE, monster.state());
        assertFalse(monster.openPersonalScreen());
        assertEquals(OverviewInput.State.NONE, input.update(both(110, true, true)).state());

        // 已经打开速览层时怪物化：立刻关闭；即使键还按着，解除后也要 release 再重按。
        OverviewInput peer = new OverviewInput(PersonalMode.HOLD);
        assertEquals(OverviewInput.State.PERSONAL_PEEK, peer.update(alt(100, true)).state());
        OverviewInput.Update locked = peer.update(frame(110, true, false, true, true, false,
                false, false, false, false, true, false, false));
        assertEquals(OverviewInput.State.NONE, locked.state());
        assertEquals(OverviewInput.State.NONE, peer.update(alt(120, true)).state());
        assertEquals(OverviewInput.State.NONE, peer.update(alt(130, false)).state());
        assertEquals(OverviewInput.State.PERSONAL_PEEK, peer.update(alt(140, true)).state());

        // HudEditor / 聊天栏 / 背包等外部 Screen 优先级高于快捷总览。
        OverviewInput chat = new OverviewInput(PersonalMode.TOGGLE);
        OverviewInput.Update external = chat.update(frame(100, true, false, true, false,
                true, false, false, false, true, true, false, false));
        assertEquals(OverviewInput.State.NONE, external.state());
        assertFalse(external.openPersonalScreen());
        assertEquals(OverviewInput.State.NONE,
                chat.update(frame(110, true, false, true, false, true, false, false, false,
                        false, false, false, false)).state());
    }

    @Test
    void blurClearsTransientStateAndStaleHeldKeyCannotReopen() {
        OverviewInput input = new OverviewInput(PersonalMode.HOLD);
        assertEquals(OverviewInput.State.TEAM_VISIBLE, input.update(tab(100, true)).state());
        OverviewInput.Update blurred = input.update(frame(110, false, false, true, false,
                false, false, false, false, true, false, false, false));
        assertEquals(OverviewInput.State.NONE, blurred.state());
        assertFalse(blurred.openPersonalScreen());

        // 回到焦点时 Tab 的 down 状态就算还残留，也不能直接弹出来。
        assertEquals(OverviewInput.State.NONE, input.update(tab(120, true)).state());
        assertEquals(OverviewInput.State.NONE, input.update(tab(130, false)).state());
        assertEquals(OverviewInput.State.TEAM_VISIBLE, input.update(tab(140, true)).state());

        // 个人速览与交互式 Screen 在失焦时都要退出。
        OverviewInput peek = new OverviewInput(PersonalMode.HOLD);
        assertEquals(OverviewInput.State.PERSONAL_PEEK, peek.update(alt(100, true)).state());
        assertEquals(OverviewInput.State.NONE, peek.update(frame(110, false, false, true,
                false, false, false, false, false, false, true, false, false)).state());
        assertEquals(OverviewInput.State.NONE, peek.update(alt(120, true)).state());

        OverviewInput toggle = new OverviewInput(PersonalMode.TOGGLE);
        assertEquals(OverviewInput.State.PERSONAL_SCREEN, toggle.update(alt(100, true)).state());
        OverviewInput.Update blurScreen = toggle.update(frame(110, false, false, true, false,
                false, true, false, false, false, true, false, false));
        assertEquals(OverviewInput.State.NONE, blurScreen.state());
        assertTrue(blurScreen.closePersonalScreen());
        assertEquals(OverviewInput.State.NONE, toggle.update(alt(120, true)).state());
    }

    @Test
    void pageRepeatIsImmediateThen350msThenEvery180ms() {
        OverviewInput input = new OverviewInput(PersonalMode.HOLD);
        assertEquals(OverviewInput.State.PERSONAL_PEEK, input.update(pages(0, true, false, false)).state());
        long down = 100 * MS;
        assertEquals(1, input.update(pages(down, true, false, true)).pageDelta());
        assertEquals(0, input.update(pages(down + 349 * MS, true, false, true)).pageDelta());
        assertEquals(1, input.update(pages(down + 350 * MS, true, false, true)).pageDelta());
        assertEquals(0, input.update(pages(down + 529 * MS, true, false, true)).pageDelta());
        assertEquals(1, input.update(pages(down + 530 * MS, true, false, true)).pageDelta());
        assertEquals(0, input.update(pages(down + 709 * MS, true, false, true)).pageDelta());
        assertEquals(1, input.update(pages(down + 710 * MS, true, false, true)).pageDelta());
        assertEquals(0, input.update(pages(down + 720 * MS, true, false, false)).pageDelta());

        long prevDown = 1_000 * MS;
        assertEquals(-1, input.update(pages(prevDown, true, true, false)).pageDelta());
        assertEquals(0, input.update(pages(prevDown + 349 * MS, true, true, false)).pageDelta());
        assertEquals(-1, input.update(pages(prevDown + 350 * MS, true, true, false)).pageDelta());
        assertEquals(-1, input.update(pages(prevDown + 530 * MS, true, true, false)).pageDelta());
        assertEquals(0, input.update(pages(prevDown + 540 * MS, true, false, false)).pageDelta());

        // 两个翻页键同时按住时不翻页；松开一个后重新按单键时序开始。
        assertEquals(1, input.update(pages(prevDown + 550 * MS, true, false, true)).pageDelta());
        assertEquals(0, input.update(pages(prevDown + 560 * MS, true, true, true)).pageDelta());
        assertEquals(1, input.update(pages(prevDown + 570 * MS, true, false, true)).pageDelta());
        assertEquals(0, input.update(pages(prevDown + 580 * MS, false, false, true)).pageDelta());
    }

    @Test
    void settingsDefaultsMissingInvalidFieldsUnknownKeysAndRoundTrip() {
        OverviewSettings defaults = OverviewSettings.decode(new Properties());
        assertTrue(defaults.enabled);
        assertEquals(TeamTabMode.AUTO, defaults.teamMode);
        assertEquals(SortMode.STABLE, defaults.teamSort);
        assertTrue(defaults.teamShowAvatar);
        assertTrue(defaults.teamShowPing);
        assertTrue(defaults.teamShowMana);
        assertTrue(defaults.teamShowSanity);
        assertTrue(defaults.teamShowSpectators);
        assertTrue(defaults.teamShowSummary);
        assertEquals(85, defaults.teamOpacity);
        assertEquals(100, defaults.teamScale);
        assertEquals(8, defaults.teamMaxRows);
        assertEquals(PersonalMode.HOLD, defaults.personalMode);
        assertEquals(0, defaults.personalDefaultPage);
        assertEquals(90, defaults.personalOpacity);
        assertEquals(100, defaults.personalScale);
        assertTrue(defaults.accessibilityStatusIcons);
        assertEquals(1, OverviewSettings.SCHEMA_VERSION);
        assertEquals(1, defaults.schemaVersion);

        Properties p = new Properties();
        p.setProperty("enabled", "definitely");
        p.setProperty("team.mode", "future");
        p.setProperty("team.sort", "RANDOM");
        p.setProperty("team.showPing", "false"); // 合法字段照常生效
        p.setProperty("team.opacity", "101");
        p.setProperty("team.scale", "not-a-number");
        p.setProperty("team.maxRows", "0");
        p.setProperty("personal.mode", "sideways");
        p.setProperty("personal.defaultPage", "2");
        p.setProperty("personal.opacity", "-1");
        p.setProperty("personal.scale", "10");
        p.setProperty("accessibility.statusIcons", "maybe");
        p.setProperty("future.unknown", "保留我");
        p.setProperty("another.unknown", "keep me");
        OverviewSettings broken = OverviewSettings.decode(p);
        assertTrue(broken.enabled);
        assertEquals(TeamTabMode.AUTO, broken.teamMode);
        assertEquals(SortMode.STABLE, broken.teamSort);
        assertFalse(broken.teamShowPing);
        assertEquals(85, broken.teamOpacity);
        assertEquals(100, broken.teamScale);
        assertEquals(8, broken.teamMaxRows);
        assertEquals(PersonalMode.HOLD, broken.personalMode);
        assertEquals(0, broken.personalDefaultPage);
        assertEquals(90, broken.personalOpacity);
        assertEquals(100, broken.personalScale);
        assertTrue(broken.accessibilityStatusIcons);

        // 单字段非法不能连坐相邻合法自定义值。
        Properties oneBad = new Properties();
        oneBad.setProperty("team.opacity", "55");
        oneBad.setProperty("team.scale", "oops");
        oneBad.setProperty("personal.opacity", "60");
        oneBad.setProperty("team.showMana", "false");
        OverviewSettings partial = OverviewSettings.decode(oneBad);
        assertEquals(55, partial.teamOpacity);
        assertEquals(100, partial.teamScale);
        assertEquals(60, partial.personalOpacity);
        assertFalse(partial.teamShowMana);

        Properties encoded = broken.encode();
        assertEquals("1", encoded.getProperty("schemaVersion"));
        assertEquals("保留我", encoded.getProperty("future.unknown"));
        assertEquals("keep me", encoded.getProperty("another.unknown"));
        assertEquals("AUTO", encoded.getProperty("team.mode"));
        assertEquals("false", encoded.getProperty("team.showPing"));
        assertEquals(broken, OverviewSettings.decode(encoded));
        assertEquals(defaults, OverviewSettings.decode(defaults.encode()));

        // 写入已有未知键的 Properties 时，两边的未知字段都保留。
        Properties mergeTarget = new Properties();
        mergeTarget.setProperty("target.unknown", "untouched");
        broken.encode(mergeTarget);
        assertEquals("untouched", mergeTarget.getProperty("target.unknown"));
        assertEquals("保留我", mergeTarget.getProperty("future.unknown"));
        assertEquals(90, OverviewSettings.decode(mergeTarget).personalOpacity);
    }

    @Test
    void settingsSaveIsAtomicAndLeavesS24ConfigAlone(@TempDir Path dir) throws IOException {
        assertTrue(OverviewSettings.defaultFile().toString().endsWith("ew-overview.properties"));
        assertFalse(OverviewSettings.defaultFile().toString().endsWith("ew-hud.properties"));

        Path s24 = Path.of("config", "ew-hud.properties");
        boolean existedBefore = Files.exists(s24);
        byte[] before = existedBefore ? Files.readAllBytes(s24) : null;

        Properties p = new Properties();
        p.setProperty("team.mode", "TALE");
        p.setProperty("team.opacity", "73");
        p.setProperty("future.unknown", "survives-save");
        OverviewSettings settings = OverviewSettings.decode(p);
        Path target = dir.resolve("config").resolve("ew-overview.properties");
        Files.createDirectories(target.getParent());
        Files.writeString(target, "old = value\n");
        OverviewSettings.save(target, settings);

        Path temp = target.resolveSibling("ew-overview.properties.tmp");
        assertFalse(Files.exists(temp), "temporary file must be moved/cleaned");
        Properties loaded = new Properties();
        try (InputStream in = Files.newInputStream(target)) {
            loaded.load(in);
        }
        assertEquals("1", loaded.getProperty("schemaVersion"));
        assertEquals("TALE", loaded.getProperty("team.mode"));
        assertEquals("survives-save", loaded.getProperty("future.unknown"));
        assertEquals(settings, OverviewSettings.load(target));

        boolean existedAfter = Files.exists(s24);
        byte[] after = existedAfter ? Files.readAllBytes(s24) : null;
        assertEquals(existedBefore, existedAfter);
        if (existedBefore) {
            assertNotNull(before);
            assertNotNull(after);
            assertArrayEquals(before, after, "S24 ew-hud.properties must not be touched");
        } else {
            assertNull(after);
        }
    }

    @Test
    void demoSourceIsDeterministicFixedSeedAndCoversRequiredStates() {
        for (OverviewModel.OverviewScene scene : new OverviewModel.OverviewScene[]{
                OverviewModel.OverviewScene.LOBBY, OverviewModel.OverviewScene.TRIAL,
                OverviewModel.OverviewScene.RESULT}) {
            ClientOverviewStore.DemoOverviewSource first =
                    new ClientOverviewStore.DemoOverviewSource(96, scene);
            ClientOverviewStore.DemoOverviewSource second =
                    new ClientOverviewStore.DemoOverviewSource(96, scene);
            assertTrue(first.isPreview());
            assertEquals(first.seed(), second.seed());
            assertEquals(first.snapshot(), second.snapshot(), "same fixed seed must be deterministic");
            assertEquals(96, first.snapshot().members().size());
            assertTrue(first.snapshot().members().stream().map(m -> m.roleId()).distinct().count() >= 5);

            boolean normal = false;
            boolean critical = false;
            boolean lowSanity = false;
            boolean locked = false;
            boolean monster = false;
            boolean downed = false;
            boolean spectator = false;
            for (var vitals : first.snapshot().vitals().values()) {
                normal |= vitals.statusBits() == 0;
                critical |= vitals.has(OverviewModel.MemberVitals.CRITICAL_HP);
                lowSanity |= vitals.has(OverviewModel.MemberVitals.LOW_SANITY);
                locked |= vitals.has(OverviewModel.MemberVitals.SANITY_LOCKED);
                monster |= vitals.has(OverviewModel.MemberVitals.MONSTER);
                downed |= vitals.has(OverviewModel.MemberVitals.DOWNED);
                spectator |= vitals.has(OverviewModel.MemberVitals.SPECTATOR);
            }
            assertTrue(normal && critical && lowSanity && locked && monster && downed && spectator,
                    "96-person demo must cover normal/critical/low/locked/monster/downed/spectator");
            assertEquals(96, new ClientOverviewStore.DemoOverviewSource(96, scene).snapshot()
                    .team().vitals().size());
        }
        assertThrows(IllegalArgumentException.class,
                () -> new ClientOverviewStore.DemoOverviewSource(0, OverviewModel.OverviewScene.LOBBY));
        assertThrows(IllegalArgumentException.class,
                () -> new ClientOverviewStore.DemoOverviewSource(97, OverviewModel.OverviewScene.LOBBY));
        assertThrows(IllegalArgumentException.class,
                () -> new ClientOverviewStore.DemoOverviewSource(4, OverviewModel.OverviewScene.NONE));
    }

    @Test
    void resettingTabDraftAndAltDraftNeverTouchesTheOtherGroup() {
        Properties base = OverviewSettings.defaults().encode();
        base.setProperty("team.mode", "VANILLA");
        base.setProperty("team.opacity", "12");
        base.setProperty("team.scale", "70");
        base.setProperty("personal.mode", "TOGGLE");
        base.setProperty("personal.opacity", "33");
        base.setProperty("personal.scale", "150");
        base.setProperty("enabled", "false");
        base.setProperty("accessibility.statusIcons", "false");
        base.setProperty("future.unknown", "keep-me");

        Properties afterTabReset = new Properties();
        afterTabReset.putAll(base);
        OverviewSettings.resetTeamDraft(afterTabReset);
        OverviewSettings tabReset = OverviewSettings.decode(afterTabReset);
        assertEquals(TeamTabMode.AUTO, tabReset.teamMode);
        assertEquals(SortMode.STABLE, tabReset.teamSort);
        assertEquals(85, tabReset.teamOpacity);
        assertEquals(100, tabReset.teamScale);
        assertEquals(8, tabReset.teamMaxRows);
        // Alt 与全局/未知字段原样保留。
        assertEquals(PersonalMode.TOGGLE, tabReset.personalMode);
        assertEquals(33, tabReset.personalOpacity);
        assertEquals(150, tabReset.personalScale);
        assertFalse(tabReset.enabled);
        assertFalse(tabReset.accessibilityStatusIcons);
        assertEquals("keep-me", afterTabReset.getProperty("future.unknown"));

        Properties afterAltReset = new Properties();
        afterAltReset.putAll(base);
        OverviewSettings.resetPersonalDraft(afterAltReset);
        OverviewSettings altReset = OverviewSettings.decode(afterAltReset);
        assertEquals(PersonalMode.HOLD, altReset.personalMode);
        assertEquals(0, altReset.personalDefaultPage);
        assertEquals(90, altReset.personalOpacity);
        assertEquals(100, altReset.personalScale);
        // Tab 字段不被重置 Alt 波及。
        assertEquals(TeamTabMode.VANILLA, altReset.teamMode);
        assertEquals(12, altReset.teamOpacity);
        assertEquals(70, altReset.teamScale);
        assertFalse(altReset.enabled);
        assertFalse(altReset.accessibilityStatusIcons);
        assertEquals("keep-me", afterAltReset.getProperty("future.unknown"));
    }

    @Test
    void cancellingOverviewDraftNeverOverwritesActiveOrDiskConfig() throws IOException {
        Path overview = OverviewSettings.defaultFile();
        Path s24 = Path.of("config", "ew-hud.properties");
        boolean overviewExisted = Files.exists(overview);
        byte[] overviewBefore = overviewExisted ? Files.readAllBytes(overview) : null;
        boolean s24Existed = Files.exists(s24);
        byte[] s24Before = s24Existed ? Files.readAllBytes(s24) : null;
        Properties activeBefore = OverviewSettings.active().encode();

        Properties draft = OverviewSettings.active().encode();
        draft.setProperty("team.mode", "VANILLA");
        draft.setProperty("personal.opacity", "15");
        draft.setProperty("future.draftOnly", "not-saved");
        OverviewSettings preview = OverviewSettings.decode(draft);
        assertEquals(TeamTabMode.VANILLA, preview.teamMode);
        assertEquals(15, preview.personalOpacity);

        // 取消/Esc 路径只丢弃 draft：活动配置与两个磁盘文件均保持原样。
        assertEquals(activeBefore, OverviewSettings.active().encode());
        assertNull(activeBefore.getProperty("future.draftOnly"));
        assertEquals(overviewExisted, Files.exists(overview));
        assertEquals(s24Existed, Files.exists(s24));
        if (overviewExisted) {
            assertArrayEquals(overviewBefore, Files.readAllBytes(overview),
                    "cancelling draft must not write ew-overview.properties");
        }
        if (s24Existed) {
            assertArrayEquals(s24Before, Files.readAllBytes(s24),
                    "overview draft must not touch S24 ew-hud.properties");
        }
        assertFalse(Files.exists(Path.of("config", "ew-overview.properties.tmp")));
    }

    @Test
    void teamWheelPageAndTriggerCodecFallbackAndResetIsolation() {
        OverviewSettings defaults = OverviewSettings.defaults();
        assertTrue(defaults.teamWheelPage);
        assertEquals(PersonalMode.HOLD, defaults.teamTrigger);

        Properties p = new Properties();
        p.setProperty("team.wheelPage", "false");
        p.setProperty("team.trigger", "TOGGLE");
        p.setProperty("personal.mode", "TOGGLE");
        p.setProperty("personal.opacity", "42");
        OverviewSettings decoded = OverviewSettings.decode(p);
        assertFalse(decoded.teamWheelPage);
        assertEquals(PersonalMode.TOGGLE, decoded.teamTrigger);
        assertEquals(PersonalMode.TOGGLE, decoded.personalMode);
        assertEquals(42, decoded.personalOpacity);
        Properties encoded = decoded.encode();
        assertEquals("false", encoded.getProperty("team.wheelPage"));
        assertEquals("TOGGLE", encoded.getProperty("team.trigger"));
        assertEquals(decoded, OverviewSettings.decode(encoded));

        Properties broken = new Properties();
        broken.setProperty("team.wheelPage", "maybe");
        broken.setProperty("team.trigger", "SIDEWAYS");
        broken.setProperty("personal.opacity", "37");
        OverviewSettings fallback = OverviewSettings.decode(broken);
        assertTrue(fallback.teamWheelPage);
        assertEquals(PersonalMode.HOLD, fallback.teamTrigger);
        assertEquals(37, fallback.personalOpacity, "one invalid team field must not reset Alt");

        Properties draft = decoded.encode();
        OverviewSettings.resetTeamDraft(draft);
        OverviewSettings tabReset = OverviewSettings.decode(draft);
        assertTrue(tabReset.teamWheelPage);
        assertEquals(PersonalMode.HOLD, tabReset.teamTrigger);
        assertEquals(PersonalMode.TOGGLE, tabReset.personalMode, "reset Tab must not touch Alt");
        assertEquals(42, tabReset.personalOpacity);

        Properties altDraft = decoded.encode();
        OverviewSettings.resetPersonalDraft(altDraft);
        OverviewSettings altReset = OverviewSettings.decode(altDraft);
        assertFalse(altReset.teamWheelPage, "reset Alt must not touch team.wheelPage");
        assertEquals(PersonalMode.TOGGLE, altReset.teamTrigger, "reset Alt must not touch team.trigger");
        assertEquals(PersonalMode.HOLD, altReset.personalMode);
    }

    @Test
    void teamToggleOpensOnceAndNeedsFreshTabPressAfterClosing() {
        OverviewInput input = new OverviewInput(PersonalMode.HOLD, PersonalMode.TOGGLE);
        assertEquals(PersonalMode.TOGGLE, input.teamTrigger());
        OverviewInput.Update opened = input.update(tab(100, true));
        assertEquals(OverviewInput.State.TEAM_VISIBLE, opened.state());
        assertTrue(opened.teamOpened());

        OverviewInput.Update screenTick = input.update(frame(110, true, false, true, false,
                true, false, false, false, true, false, false, false));
        assertEquals(OverviewInput.State.NONE, screenTick.state());
        input.suppressTeamUntilRelease();
        assertEquals(OverviewInput.State.NONE, input.update(tab(120, true)).state());
        assertEquals(OverviewInput.State.NONE, input.update(tab(130, false)).state());
        OverviewInput.Update reopened = input.update(tab(140, true));
        assertEquals(OverviewInput.State.TEAM_VISIBLE, reopened.state());
        assertTrue(reopened.teamOpened());

        OverviewInput blocked = new OverviewInput(PersonalMode.HOLD, PersonalMode.TOGGLE);
        OverviewInput.Update monster = blocked.update(frame(200, true, false, true, true, false,
                false, false, false, true, false, false, false));
        assertEquals(OverviewInput.State.NONE, monster.state());
        assertFalse(monster.teamOpened());
        OverviewInput.Update charging = blocked.update(frame(210, true, false, true, false, false,
                false, false, true, true, false, false, false));
        assertEquals(OverviewInput.State.NONE, charging.state());
        assertFalse(charging.teamOpened());
    }

    @Test
    void wheelPagingNeverConsumesWhileChargingSinglePageOrDisabled() {
        // 蓄力施法永远是最高优先级：即使多页且开关开启，也绝不消费滚轮。
        assertEquals(0, OverviewWheel.pageDelta(true, true, 5, 1.0D));
        assertEquals(0, OverviewWheel.pageDelta(true, true, 5, -1.0D));
        assertFalse(OverviewWheel.shouldConsume(true, true, 5, 1.0D));

        // 单页完全不拦截滚轮。
        assertEquals(0, OverviewWheel.pageDelta(false, true, 1, 1.0D));
        assertEquals(0, OverviewWheel.pageDelta(false, true, 1, -1.0D));
        assertFalse(OverviewWheel.shouldConsume(false, true, 1, 1.0D));

        // 开关关闭时不翻页、不消费。
        assertEquals(0, OverviewWheel.pageDelta(false, false, 5, 1.0D));
        assertEquals(0, OverviewWheel.pageDelta(false, false, 5, -1.0D));
        assertFalse(OverviewWheel.shouldConsume(false, false, 5, -1.0D));

        // 非蓄力 + 多页 + 开启：向上上一页、向下下一页并消费。
        assertEquals(-1, OverviewWheel.pageDelta(false, true, 5, 1.0D));
        assertEquals(1, OverviewWheel.pageDelta(false, true, 5, -1.0D));
        assertTrue(OverviewWheel.shouldConsume(false, true, 5, 1.0D));
        assertTrue(OverviewWheel.shouldConsume(false, true, 5, -1.0D));
        assertEquals(0, OverviewWheel.pageDelta(false, true, 5, 0.0D));
    }
}
