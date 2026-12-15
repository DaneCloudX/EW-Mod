package com.ew.ew.overview;

import com.ew.ew.client.overview.ClientOverviewStore;
import com.ew.ew.net.PersonalOverviewPayload;
import com.ew.ew.net.TeamOverviewPayload;
import com.ew.ew.overview.OverviewModel.LobbyState;
import com.ew.ew.overview.OverviewModel.MemberIdentity;
import com.ew.ew.overview.OverviewModel.MemberVitals;
import com.ew.ew.overview.OverviewModel.OverviewScene;
import com.ew.ew.trial.S24TrialAdapter;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OverviewSyncPrivacyTest {

    private static final UUID A = new UUID(0xA1L, 1L);
    private static final UUID B = new UUID(0xB2L, 2L);

    @Test
    void sharedSamplingRunsOnceForManySubscribersAndEveryFiveTicks() {
        FakeEnv env = new FakeEnv();
        env.online(List.of(A, B));
        env.roster = rosterOf(4);
        env.vitals = vitalsOf(4);
        RecordingSink sink = new RecordingSink();
        OverviewSync.Coordinator coordinator = new OverviewSync.Coordinator(sink);

        coordinator.open(A, env, 0);
        coordinator.open(B, env, 0);
        assertEquals(1, env.samples, "two OPEN at the same tick share one O(N) sample");
        assertEquals(List.of(TeamOverviewPayload.Kind.CONTEXT, TeamOverviewPayload.Kind.ROSTER,
                        TeamOverviewPayload.Kind.VITALS),
                kinds(sink.team(A)));
        assertEquals(kinds(sink.team(A)), kinds(sink.team(B)));
        assertEquals(2, coordinator.activeSubscriberCount());

        sink.clear();
        for (int tick = 1; tick <= 4; tick++) {
            coordinator.tick(tick, env);
        }
        assertEquals(1, env.samples, "no sampling before the next 5-tick boundary");
        assertTrue(sink.team(A).isEmpty());

        coordinator.tick(5, env);
        assertEquals(2, env.samples, "one more shared sample at tick 5");
        assertEquals(List.of(TeamOverviewPayload.Kind.VITALS), kinds(sink.team(A)));
        assertEquals(List.of(TeamOverviewPayload.Kind.VITALS), kinds(sink.team(B)));
        assertEquals(1, sink.team(A).size(), "each subscriber receives the shared snapshot once");
        assertEquals(1, sink.team(B).size());
    }

    @Test
    void closeHasFortyTickGraceAndReopenReusesSession() {
        FakeEnv env = new FakeEnv();
        env.online(List.of(A));
        env.roster = rosterOf(2);
        env.vitals = vitalsOf(2);
        RecordingSink sink = new RecordingSink();
        OverviewSync.Coordinator coordinator = new OverviewSync.Coordinator(sink);

        coordinator.open(A, env, 0);
        int firstSession = coordinator.sessionId(A);
        coordinator.close(A, 10);
        coordinator.tick(20, env);
        assertTrue(sink.team(A).stream().noneMatch(p -> p.sessionId() != firstSession));
        sink.clear();

        coordinator.open(A, env, 49); // 39 ticks after CLOSE, inside 40-tick grace
        assertEquals(firstSession, coordinator.sessionId(A));
        assertTrue(sink.team(A).stream().allMatch(p -> p.sessionId() == firstSession));
        assertTrue(sink.team(A).stream().anyMatch(p -> p.kind() == TeamOverviewPayload.Kind.VITALS));

        sink.clear();
        coordinator.close(A, 60);
        coordinator.tick(100, env); // exactly CLOSE+40 is still inside inclusive grace
        coordinator.open(A, env, 100);
        assertEquals(firstSession, coordinator.sessionId(A));

        coordinator.close(A, 110);
        coordinator.open(A, env, 151); // past grace: new session
        assertNotEquals(firstSession, coordinator.sessionId(A));
        assertTrue(sink.team(A).stream().anyMatch(p -> p.sessionId() != firstSession));
    }

    @Test
    void leaseExpiresAt240TicksAndRenewExtendsIt() {
        FakeEnv env = new FakeEnv();
        env.online(List.of(A));
        env.roster = rosterOf(1);
        env.vitals = vitalsOf(1);
        RecordingSink sink = new RecordingSink();
        OverviewSync.Coordinator coordinator = new OverviewSync.Coordinator(sink);

        coordinator.open(A, env, 0);
        int firstSession = coordinator.sessionId(A);
        coordinator.renew(A, 100);
        coordinator.tick(339, env);
        assertEquals(1, coordinator.activeSubscriberCount(),
                "239 ticks after renew is still under lease");
        coordinator.tick(340, env); // 240 ticks after renew
        assertEquals(0, coordinator.activeSubscriberCount());
        assertEquals(-1, coordinator.sessionId(A));

        coordinator.open(A, env, 340);
        assertNotEquals(firstSession, coordinator.sessionId(A));
        assertTrue(coordinator.sessionId(A) >= 0);
    }

    @Test
    void noSubscribersMeansNoSamplingAndNoTeamBroadcast() {
        FakeEnv env = new FakeEnv();
        env.online(List.of(A, B));
        env.roster = rosterOf(2);
        env.vitals = vitalsOf(2);
        env.personal.put(A, personal("A_FATE", "A_BLESS"));
        env.personal.put(B, personal("B_FATE", "B_BLESS"));
        RecordingSink sink = new RecordingSink();
        OverviewSync.Coordinator coordinator = new OverviewSync.Coordinator(sink);
        coordinator.invalidatePersonal(A); // 模拟登录事件：只对 dirty 玩家发一次 personal
        coordinator.invalidatePersonal(B);

        for (int tick = 0; tick <= 25; tick++) {
            coordinator.tick(tick, env);
        }
        assertEquals(0, env.samples, "no sampleVitals without an active subscriber");
        assertTrue(sink.sent.stream().noneMatch(sent -> sent.payload instanceof TeamOverviewPayload));
        // 私人包仍只在首次观察到变化时分别定向发送。
        assertEquals(1, sink.personal(A).size());
        assertEquals(1, sink.personal(B).size());
    }

    @Test
    void rosterChangeSendsRosterBeforeVitalsAndContextTicksDoNotSpam() {
        FakeEnv env = new FakeEnv();
        env.online(List.of(A));
        env.roster = rosterOf(2);
        env.vitals = vitalsOf(2);
        env.context = contextOf(OverviewScene.TRIAL, 100L);
        RecordingSink sink = new RecordingSink();
        OverviewSync.Coordinator coordinator = new OverviewSync.Coordinator(sink);
        coordinator.open(A, env, 0);

        sink.clear();
        env.context = contextOf(OverviewScene.TRIAL, 101L); // only serverTicks differs
        coordinator.tick(1, env);
        assertTrue(sink.team(A).isEmpty(),
                "volatile serverTicks alone must not cause CONTEXT every tick");

        env.roster = rosterOf(3);
        env.vitals = vitalsOf(3);
        coordinator.tick(2, env);
        List<TeamOverviewPayload> afterRoster = sink.team(A);
        assertEquals(List.of(TeamOverviewPayload.Kind.ROSTER, TeamOverviewPayload.Kind.VITALS),
                kinds(afterRoster));
        assertEquals(2, env.samples, "roster change takes exactly one fresh shared sample");
        assertTrue(afterRoster.get(0).revision() < afterRoster.get(1).revision());
        assertEquals(3, afterRoster.get(0).roster().size());
        assertEquals(3, afterRoster.get(1).vitals().size());

        sink.clear();
        env.context = new TeamOverviewPayload.Context(OverviewScene.RESULT,
                77, 5, "core", "核心区", "WON", 22L, false);
        coordinator.tick(3, env);
        assertEquals(List.of(TeamOverviewPayload.Kind.CONTEXT), kinds(sink.team(A)));
        assertEquals(OverviewScene.RESULT, sink.team(A).get(0).context().scene());
    }

    @Test
    void openDuringResultRetentionSendsResultAfterVitals() {
        FakeEnv env = new FakeEnv();
        env.online(List.of(A));
        env.roster = rosterOf(1);
        env.vitals = vitalsOf(1);
        env.result = new TeamOverviewPayload.Result(true, false, "通关", 5, 5, 1234L,
                List.of(new TeamOverviewPayload.PublicParticipant(0, "A", 1)));
        RecordingSink sink = new RecordingSink();
        OverviewSync.Coordinator coordinator = new OverviewSync.Coordinator(sink);
        coordinator.open(A, env, 0);
        assertEquals(List.of(TeamOverviewPayload.Kind.CONTEXT, TeamOverviewPayload.Kind.ROSTER,
                        TeamOverviewPayload.Kind.VITALS, TeamOverviewPayload.Kind.RESULT),
                kinds(sink.team(A)));
    }

    @Test
    void oldSessionAndOldRevisionPacketsAreDiscarded() {
        ClientOverviewStore.TeamAssembler assembler = new ClientOverviewStore.TeamAssembler();
        TeamOverviewPayload.Context ctx2 = contextOf(OverviewScene.TRIAL, 50L);
        assertTrue(assembler.accept(TeamOverviewPayload.context(2, 1, ctx2)));
        assertTrue(assembler.accept(TeamOverviewPayload.roster(2, 2, rosterOf(2))));
        assertTrue(assembler.accept(TeamOverviewPayload.vitals(2, 3, vitalsOf(2))));
        assertEquals(2, assembler.sessionId());
        assertEquals(3, assembler.revision());

        assertFalse(assembler.accept(TeamOverviewPayload.context(1, 99,
                contextOf(OverviewScene.LOBBY, 999L))));
        assertFalse(assembler.accept(TeamOverviewPayload.roster(2, 2, rosterOf(1))));
        assertFalse(assembler.accept(TeamOverviewPayload.vitals(2, 1, List.of())));
        assertEquals(2, assembler.sessionId());
        assertEquals(3, assembler.revision());
        assertEquals(OverviewScene.TRIAL, assembler.context().scene());
        assertEquals(2, assembler.roster().size());
        assertEquals(2, assembler.vitals().size());

        // 新 session 到来后旧 session 即使 revision 更大也要被丢弃。
        assertTrue(assembler.accept(TeamOverviewPayload.context(3, 1,
                contextOf(OverviewScene.RESULT, 500L))));
        assertFalse(assembler.accept(TeamOverviewPayload.context(2, 999, ctx2)));
        assertEquals(3, assembler.sessionId());
        assertEquals(OverviewScene.RESULT, assembler.context().scene());
    }

    @Test
    void teamAssemblerUsesUnknownPlaceholdersUntilVitalsArrive() {
        ClientOverviewStore.TeamAssembler assembler = new ClientOverviewStore.TeamAssembler();
        assertTrue(assembler.accept(TeamOverviewPayload.context(1, 1,
                contextOf(OverviewScene.TRIAL, 0L))));
        assertTrue(assembler.accept(TeamOverviewPayload.roster(1, 2, rosterOf(2))));
        var self = assembler.roster().get(0);
        var partial = assembler.buildTeam(self.uuid(), LobbyState.PRESENT);
        assertTrue(partial != null);
        assertEquals(2, partial.vitals().size());
        for (var values : partial.vitals().values()) {
            assertEquals(255, values.hpPct());
            assertEquals(255, values.mpPct());
            assertEquals(255, values.sanPct());
        }
        assertTrue(assembler.accept(TeamOverviewPayload.vitals(1, 3, vitalsOf(2))));
        var complete = assembler.buildTeam(self.uuid(), LobbyState.PRESENT);
        assertEquals(2, complete.vitals().size());
        assertEquals(75, complete.vitals().get(1).hpPct());
    }

    @Test
    void disconnectAndStopClearSubscriptionsAndCaches() {
        FakeEnv env = new FakeEnv();
        env.online(List.of(A));
        env.roster = rosterOf(1);
        env.vitals = vitalsOf(1);
        env.personal.put(A, personal("A_FATE", "A_BLESS"));
        RecordingSink sink = new RecordingSink();
        OverviewSync.Coordinator coordinator = new OverviewSync.Coordinator(sink);
        coordinator.open(A, env, 0);
        int firstSession = coordinator.sessionId(A);

        coordinator.disconnect(A);
        assertEquals(0, coordinator.activeSubscriberCount());
        coordinator.tick(1, env);
        assertTrue(sink.team(A).stream().allMatch(p -> p.sessionId() == firstSession));
        // 断线清掉 personal 缓存，因此下一 tick 可重新建立；但不再有任何 team 广播。
        coordinator.open(A, env, 2);
        assertNotEquals(firstSession, coordinator.sessionId(A));

        coordinator.clear();
        assertEquals(0, coordinator.activeSubscriberCount());
        sink.clear();
        env.online(List.of());
        coordinator.tick(10, env);
        assertTrue(sink.sent.isEmpty());
        assertTrue(coordinator.sampleIntervalTicks() == 5);
        assertTrue(coordinator.closeGraceTicks() == 40);
        assertTrue(coordinator.leaseTicks() == 240);
    }

    @Test
    void privatePersonalDataOnlyGoesToItsOwnerAndTeamPayloadsStayPublic() {
        FakeEnv env = new FakeEnv();
        env.online(List.of(A, B));
        env.roster = rosterOf(2);
        env.vitals = vitalsOf(2);
        env.personal.put(A, personal("SECRET_FATE_A", "SECRET_BLESS_A"));
        env.personal.put(B, personal("SECRET_FATE_B", "SECRET_BLESS_B"));
        RecordingSink sink = new RecordingSink();
        OverviewSync.Coordinator coordinator = new OverviewSync.Coordinator(sink);
        coordinator.invalidatePersonal(A);
        coordinator.invalidatePersonal(B);

        coordinator.tick(0, env);
        assertEquals(1, sink.personal(A).size());
        assertEquals(1, sink.personal(B).size());
        assertEquals("SECRET_FATE_A", sink.personal(A).get(0).lobby().fateId());
        assertEquals("SECRET_FATE_B", sink.personal(B).get(0).lobby().fateId());
        assertTrue(sink.personal(A).stream().allMatch(
                p -> p.lobby().fateId().equals("SECRET_FATE_A")));
        assertTrue(sink.personal(B).stream().allMatch(
                p -> p.lobby().fateId().equals("SECRET_FATE_B")));

        coordinator.open(A, env, 1);
        coordinator.open(B, env, 1);
        coordinator.tick(2, env);
        List<CustomPacketPayload> allToA = sink.payloadsTo(A);
        List<CustomPacketPayload> allToB = sink.payloadsTo(B);
        for (CustomPacketPayload payload : allToA) {
            if (payload instanceof TeamOverviewPayload team) {
                byte[] bytes = codecBytes(team);
                String wire = new String(bytes, StandardCharsets.ISO_8859_1);
                assertFalse(wire.contains("SECRET_FATE_A"));
                assertFalse(wire.contains("SECRET_FATE_B"));
                assertFalse(wire.contains("SECRET_BLESS_A"));
                assertFalse(wire.contains("SECRET_BLESS_B"));
            }
        }
        for (CustomPacketPayload payload : allToB) {
            if (payload instanceof TeamOverviewPayload team) {
                String wire = new String(codecBytes(team), StandardCharsets.ISO_8859_1);
                assertFalse(wire.contains("SECRET_FATE_A"));
                assertFalse(wire.contains("SECRET_FATE_B"));
                assertFalse(wire.contains("SECRET_BLESS_A"));
                assertFalse(wire.contains("SECRET_BLESS_B"));
            }
        }

        // 只有 A 的大厅配置变化：只有 A 收到新的 PersonalOverviewPayload。
        sink.clear();
        env.personal.put(A, personal("SECRET_FATE_A2", "SECRET_BLESS_A2"));
        coordinator.tick(7, env); // 5 tick later the active-subscriber personal scan sees A
        assertEquals(1, sink.personal(A).size());
        assertEquals(0, sink.personal(B).size());
        assertEquals("SECRET_FATE_A2", sink.personal(A).get(0).lobby().fateId());
    }

    @Test
    void explicitPresentationDirtyAfterRetentionExpirySendsCleanContextAndResult() {
        FakeEnv env = new FakeEnv();
        env.online(List.of(A));
        env.roster = rosterOf(2);
        env.vitals = vitalsOf(2);
        env.context = contextOf(OverviewScene.RESULT, 0L);
        env.result = new TeamOverviewPayload.Result(true, false, "通关", 5, 5, 1200L,
                List.of(new TeamOverviewPayload.PublicParticipant(0, "A", 1)));
        RecordingSink sink = new RecordingSink();
        OverviewSync.Coordinator coordinator = new OverviewSync.Coordinator(sink);
        coordinator.open(A, env, 0);
        sink.clear();

        env.context = contextOf(OverviewScene.LOBBY, 600L);
        env.result = null;
        for (int tick = 100; tick <= 500; tick += 100) {
            coordinator.renew(A, tick);
        }
        coordinator.renew(A, 590); // active subscriber follows the normal renew cycle
        coordinator.markPresentationDirty();
        coordinator.tick(600, env);
        List<TeamOverviewPayload> messages = sink.team(A);
        assertFalse(messages.isEmpty());
        assertEquals(TeamOverviewPayload.Kind.CONTEXT, messages.getFirst().kind());
        assertEquals(OverviewScene.LOBBY, messages.getFirst().context().scene());
        TeamOverviewPayload last = messages.getLast();
        assertEquals(TeamOverviewPayload.Kind.RESULT, last.kind());
        assertEquals("", last.result().reason());
        assertFalse(last.result().victory());
        assertFalse(last.result().failed());
    }

    @Test
    void actualSettlementExpiryHookMarksDirtyOnceAndSendsCleanContext() {
        S24TrialAdapter.clearResult();
        try {
            FakeEnv env = new FakeEnv();
            env.online(List.of(A));
            env.roster = rosterOf(2);
            env.vitals = vitalsOf(2);
            env.context = contextOf(OverviewScene.RESULT, 0L);
            env.result = new TeamOverviewPayload.Result(true, false, "通关", 5, 5, 1200L,
                    List.of(new TeamOverviewPayload.PublicParticipant(0, "A", 1)));
            S24TrialAdapter.freezeFromObservation(0L, A, "A",
                    S24TrialAdapter.lobbyObservation(1, "COMMON", "烈日", "采集中",
                            LobbyState.CONFIGURED), "通关", true, false);
            RecordingSink sink = new RecordingSink();
            OverviewSync.Coordinator coordinator = new OverviewSync.Coordinator(sink);
            coordinator.open(A, env, 0);
            for (int tick = 100; tick <= 500; tick += 100) {
                coordinator.renew(A, tick);
            }
            sink.clear();

            env.context = contextOf(OverviewScene.LOBBY, 600L);
            env.result = null;
            assertTrue(OverviewSync.expireSettlement(600, coordinator),
                    "the actual S24TrialAdapter expiry path must report expiry exactly once");
            assertFalse(OverviewSync.expireSettlement(601, coordinator));
            coordinator.tick(600, env);
            List<TeamOverviewPayload> messages = sink.team(A);
            assertFalse(messages.isEmpty());
            assertEquals(TeamOverviewPayload.Kind.CONTEXT, messages.getFirst().kind());
            assertEquals(OverviewScene.LOBBY, messages.getFirst().context().scene());
            TeamOverviewPayload last = messages.getLast();
            assertEquals(TeamOverviewPayload.Kind.RESULT, last.kind());
            assertEquals("", last.result().reason());
            assertFalse(last.result().victory());
            assertFalse(last.result().failed());
        } finally {
            S24TrialAdapter.clearResult();
        }
    }

    @Test
    void ninetySixPlayersThirtyMinuteVirtualTickStress() {
        FakeEnv env = new FakeEnv();
        env.online = new ArrayList<>();
        env.online.add(A);
        for (int i = 0; i < 95; i++) {
            env.online.add(new UUID(0x525L, i + 1L));
        }
        env.roster = rosterOf(96);
        env.vitals = vitalsOf(96);
        env.context = contextOf(OverviewScene.TRIAL, 0L);
        CountingSink sink = new CountingSink();
        OverviewSync.Coordinator coordinator = new OverviewSync.Coordinator(sink);

        coordinator.open(A, env, 0);
        int firstSession = coordinator.sessionId(A);
        for (int tick = 1; tick <= 36000; tick++) {
            if (tick % 100 == 0) {
                coordinator.renew(A, tick);
            }
            coordinator.tick(tick, env);
            if (tick % 1000 == 0) {
                assertTrue(coordinator.trackedSubscriptionCount() <= 1,
                        "subscription cache bounded by tracked player");
                assertTrue(coordinator.cachedPersonalCount() <= env.online.size(),
                        "personal cache bounded by online population");
            }
        }
        assertEquals(1, coordinator.activeSubscriberCount());
        assertEquals(1, coordinator.trackedSubscriptionCount());
        assertEquals(7201, env.samples,
                "initial OPEN sample + one O(N) sample every 5 ticks for 36000 ticks");

        long bytes30 = sink.teamBytes;
        int teamPackets30 = sink.teamPackets;
        int vitalsPackets30 = sink.vitalsPackets;
        int rosterPackets30 = sink.rosterPackets;
        int contextPackets30 = sink.contextPackets;
        System.out.println("STRESS_96_30MIN_BYTES=" + bytes30
                + " TEAM_PACKETS=" + teamPackets30
                + " VITALS_PACKETS=" + vitalsPackets30
                + " ROSTER_PACKETS=" + rosterPackets30
                + " CONTEXT_PACKETS=" + contextPackets30
                + " SAMPLES=" + env.samples);
        assertTrue(bytes30 > 3_000_000L && bytes30 < 4_500_000L,
                "30-minute 96-player compact stream bytes must stay bounded: " + bytes30);
        assertEquals(7201, vitalsPackets30);
        assertEquals(1, rosterPackets30);
        assertEquals(1, contextPackets30);

        // 停止续订后再走 240 tick：租约回收，不再继续采样/广播；重新 OPEN 得到新 session。
        for (int tick = 36001; tick <= 36240; tick++) {
            coordinator.tick(tick, env);
        }
        assertEquals(0, coordinator.activeSubscriberCount());
        assertEquals(0, coordinator.trackedSubscriptionCount());
        int samplesAfterLease = env.samples;
        for (int tick = 36241; tick <= 36300; tick++) {
            coordinator.tick(tick, env);
        }
        assertEquals(samplesAfterLease, env.samples, "expired subscription must stop sampling");
        coordinator.open(A, env, 36300);
        assertTrue(coordinator.sessionId(A) > firstSession);
        assertEquals(1, coordinator.activeSubscriberCount());
    }

    // ------------------------------------------------------------ fixtures

    private static PersonalOverviewPayload personal(String fate, String blessing) {
        return new PersonalOverviewPayload(100.0D, 100.0D, 70.0D, 30.0D,
                new PersonalOverviewPayload.LobbyChoice(1, fate, blessing,
                        LobbyState.CONFIGURED),
                PersonalOverviewPayload.TrialBuild.empty(), null);
    }

    private static TeamOverviewPayload.Context contextOf(OverviewScene scene, long ticks) {
        return new TeamOverviewPayload.Context(scene, 0, 0, "", "", scene.name(), ticks, false);
    }

    private static List<MemberIdentity> rosterOf(int count) {
        List<MemberIdentity> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(new MemberIdentity(i, new UUID(i + 1L, 0L), "成员" + i, i % 5,
                    LobbyState.CONFIGURED.ordinal(), i, 10 + i));
        }
        return out;
    }

    private static List<MemberVitals> vitalsOf(int count) {
        List<MemberVitals> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(new MemberVitals(i, i == 0 ? 255 : 75, 60, 80, i & 0xFF));
        }
        return out;
    }

    private static List<TeamOverviewPayload.Kind> kinds(List<TeamOverviewPayload> payloads) {
        return payloads.stream().map(TeamOverviewPayload::kind).toList();
    }

    private static byte[] codecBytes(TeamOverviewPayload payload) {
        io.netty.buffer.ByteBuf raw = io.netty.buffer.Unpooled.buffer();
        try {
            var buf = new net.minecraft.network.RegistryFriendlyByteBuf(
                    raw, net.minecraft.core.RegistryAccess.EMPTY);
            TeamOverviewPayload.STREAM_CODEC.encode(buf, payload);
            byte[] out = new byte[buf.readableBytes()];
            buf.getBytes(buf.readerIndex(), out);
            return out;
        } finally {
            raw.release();
        }
    }

    private static final class FakeEnv implements OverviewSync.Environment {
        private List<UUID> online = List.of();
        private TeamOverviewPayload.Context context = contextOf(OverviewScene.LOBBY, 0L);
        private List<MemberIdentity> roster = rosterOf(2);
        private TeamOverviewPayload.Result result;
        private List<MemberVitals> vitals = vitalsOf(2);
        private int samples;
        private final Map<UUID, PersonalOverviewPayload> personal = new LinkedHashMap<>();

        void online(List<UUID> ids) {
            online = List.copyOf(ids);
        }

        @Override
        public List<UUID> onlinePlayers() {
            return online;
        }

        @Override
        public TeamOverviewPayload.Context context() {
            return context;
        }

        @Override
        public List<MemberIdentity> roster() {
            return roster;
        }

        @Override
        public TeamOverviewPayload.Result result() {
            return result;
        }

        @Override
        public List<MemberVitals> sampleVitals(List<MemberIdentity> members) {
            samples++;
            return vitals;
        }

        @Override
        public PersonalOverviewPayload personal(UUID player) {
            return personal.get(player);
        }
    }

    private record Sent(UUID recipient, CustomPacketPayload payload) {
    }

    private static final class RecordingSink implements OverviewSync.Sink {
        private final List<Sent> sent = new ArrayList<>();

        @Override
        public void send(UUID recipient, CustomPacketPayload payload) {
            sent.add(new Sent(recipient, payload));
        }

        void clear() {
            sent.clear();
        }

        List<TeamOverviewPayload> team(UUID recipient) {
            return sent.stream().filter(entry -> entry.recipient.equals(recipient)
                            && entry.payload instanceof TeamOverviewPayload)
                    .map(entry -> (TeamOverviewPayload) entry.payload).toList();
        }

        List<PersonalOverviewPayload> personal(UUID recipient) {
            return sent.stream().filter(entry -> entry.recipient.equals(recipient)
                            && entry.payload instanceof PersonalOverviewPayload)
                    .map(entry -> (PersonalOverviewPayload) entry.payload).toList();
        }

        List<CustomPacketPayload> payloadsTo(UUID recipient) {
            return sent.stream().filter(entry -> entry.recipient.equals(recipient))
                    .map(Sent::payload).toList();
        }
    }

    private static final class CountingSink implements OverviewSync.Sink {
        private long teamBytes;
        private int teamPackets;
        private int vitalsPackets;
        private int rosterPackets;
        private int contextPackets;

        @Override
        public void send(UUID recipient, CustomPacketPayload payload) {
            if (payload instanceof TeamOverviewPayload team) {
                teamBytes += codecBytes(team).length;
                teamPackets++;
                switch (team.kind()) {
                    case VITALS -> vitalsPackets++;
                    case ROSTER -> rosterPackets++;
                    case CONTEXT -> contextPackets++;
                    default -> {
                    }
                }
            }
        }
    }
}
