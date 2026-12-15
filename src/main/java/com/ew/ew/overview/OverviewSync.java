package com.ew.ew.overview;

import com.ew.ew.EWMod;
import com.ew.ew.config.EWConfig;
import com.ew.ew.net.OverviewSubscribePayload;
import com.ew.ew.net.PersonalOverviewPayload;
import com.ew.ew.net.TeamOverviewPayload;
import com.ew.ew.overview.OverviewModel.LobbyState;
import com.ew.ew.overview.OverviewModel.MemberIdentity;
import com.ew.ew.overview.OverviewModel.MemberVitals;
import com.ew.ew.overview.OverviewModel.OverviewFeature;
import com.ew.ew.overview.OverviewModel.OverviewScene;
import com.ew.ew.player.PlayerStats;
import com.ew.ew.system.MonsterSystem;
import com.ew.ew.trial.S24TrialAdapter;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * S25.2 服务端共享采样 + 订阅同步服务。
 *
 * <p>{@link Coordinator} 是纯 Java 核心：不出现任何 Minecraft 类型，环境由
 * {@link Environment} 注入，发送由 {@link Sink} 注入，因此可以完整用 JUnit 验证
 * O(N) 共享采样、40 tick 宽限、240 tick 租约、名册变更顺序、断线清理与私人隔离。
 * 外围静态事件方法只把 MinecraftServer 的在线玩家 / S24TrialAdapter 观察值喂给核心。
 */
@EventBusSubscriber(modid = EWMod.MODID)
public final class OverviewSync {

    private static final int SAMPLE_INTERVAL_TICKS = 5;
    private static final int CLOSE_GRACE_TICKS = 40;
    private static final int LEASE_TICKS = 240;
    private static final int RENEW_TICKS = 100;

    private static final Map<UUID, Integer> JOIN_ORDER = new HashMap<>();
    private static int nextJoinOrder = 1;
    private static volatile MinecraftServer activeServer;
    private static final Coordinator COORDINATOR = new Coordinator(OverviewSync::send);

    private OverviewSync() {
    }

    // ================================================================ pure core

    /**
     * 纯核心依赖面。所有集合与记录都由调用方提供，不读取 Minecraft 全局状态。
     */
    public interface Environment {
        List<UUID> onlinePlayers();

        TeamOverviewPayload.Context context();

        List<MemberIdentity> roster();

        TeamOverviewPayload.Result result();

        List<MemberVitals> sampleVitals(List<MemberIdentity> roster);

        PersonalOverviewPayload personal(UUID player);
    }

    @FunctionalInterface
    public interface Sink {
        void send(UUID recipient, CustomPacketPayload payload);
    }

    /**
     * 服务端订阅状态机。OPEN 发完整快照；CLOSE 保留 40 tick 宽限；240 tick 无续订回收。
     * 所有团队发送都带该会话单调递增 revision；不同会话的 sessionId 单调递增。
     */
    public static final class Coordinator {

        private final Sink sink;
        private final Map<UUID, Subscription> subscriptions = new LinkedHashMap<>();
        private final Map<UUID, PersonalOverviewPayload> personalSent = new HashMap<>();
        private final Set<UUID> personalDirty = new LinkedHashSet<>();

        private int nextSessionId = 1;
        private boolean observed;
        private boolean presentationDirty = true;
        private TeamOverviewPayload.Context lastContext;
        private List<MemberIdentity> lastRoster = List.of();
        private TeamOverviewPayload.Result lastResult;

        private long lastSampleTick = Long.MIN_VALUE;
        private long lastPersonalScanTick = Long.MIN_VALUE;
        private List<MemberIdentity> lastSampledRoster = List.of();
        private List<MemberVitals> lastVitals;

        public Coordinator(Sink sink) {
            this.sink = Objects.requireNonNull(sink, "sink");
        }

        /** 登录 / 切维 / 场景主动刷新时调用，下一 tick 即使值相同也会广播 context/roster。 */
        public synchronized void markPresentationDirty() {
            presentationDirty = true;
        }

        /** 玩家属性、大厅选择或试炼构筑变化提示（也可以直接由 personal() 差异检测）。 */
        public synchronized void invalidatePersonal(UUID player) {
            personalSent.remove(player);
            if (player != null) {
                personalDirty.add(player);
            }
        }

        public synchronized void open(UUID player, Environment env, long now) {
            Objects.requireNonNull(player, "player");
            Objects.requireNonNull(env, "env");
            if (!online(env).contains(player)) {
                return;
            }
            Subscription sub = subscriptions.get(player);
            if (sub != null && expiredOrPastGrace(sub, now)) {
                subscriptions.remove(player);
                sub = null;
            }
            if (sub == null) {
                sub = new Subscription(player, nextSessionId++);
                subscriptions.put(player, sub);
            }
            sub.open = true;
            sub.lastRenew = now;
            sub.graceUntil = 0L;

            TeamOverviewPayload.Context context = env.context();
            List<MemberIdentity> roster = safeRoster(env.roster());
            TeamOverviewPayload.Result result = env.result();
            List<MemberVitals> vitals = ensureVitals(env, roster, now);
            sendContext(sub, context);
            sendRoster(sub, roster);
            sendVitals(sub, vitals);
            if (result != null) {
                sendResult(sub, result);
            }
            if (!observed) {
                observed = true;
                lastContext = context;
                lastRoster = roster;
                lastResult = result;
                presentationDirty = false;
            }
            PersonalOverviewPayload personal = env.personal(player);
            if (personal != null) {
                // OPEN 总是强制重发本人 personal：客户端在新 session 落地时会清掉旧会话
                // 的个人缓存与权威上限，必须在本批订阅回复中立即拿回当前本人数据。
                sink.send(player, personal);
                personalSent.put(player, personal);
                personalDirty.remove(player);
            }
        }

        public synchronized void renew(UUID player, long now) {
            Subscription sub = subscriptions.get(player);
            if (sub == null || !sub.open) {
                return;
            }
            if (now - sub.lastRenew >= LEASE_TICKS) {
                subscriptions.remove(player);
                return;
            }
            sub.lastRenew = now;
        }

        public synchronized void close(UUID player, long now) {
            Subscription sub = subscriptions.get(player);
            if (sub == null || !sub.open) {
                return;
            }
            if (now - sub.lastRenew >= LEASE_TICKS) {
                subscriptions.remove(player);
                return;
            }
            sub.open = false;
            sub.graceUntil = now + CLOSE_GRACE_TICKS;
        }

        /** 断线、踢出、服务器停止时彻底清理。 */
        public synchronized void disconnect(UUID player) {
            subscriptions.remove(player);
            personalSent.remove(player);
            personalDirty.remove(player);
        }

        public synchronized void clear() {
            subscriptions.clear();
            personalSent.clear();
            personalDirty.clear();
            nextSessionId = 1;
            observed = false;
            presentationDirty = true;
            lastContext = null;
            lastRoster = List.of();
            lastResult = null;
            lastSampleTick = Long.MIN_VALUE;
            lastPersonalScanTick = Long.MIN_VALUE;
            lastSampledRoster = List.of();
            lastVitals = null;
        }

        /**
         * 每个服务端 tick 调一次。没有活跃订阅者时：不调用 sampleVitals、不广播任何团队包，
         * 只更新观察基准与按差异发送定向 personal（无变化则零发送）。
         */
        public synchronized void tick(long now, Environment env) {
            Objects.requireNonNull(env, "env");
            List<UUID> online = online(env);
            Set<UUID> onlineSet = new LinkedHashSet<>(online);
            subscriptions.entrySet().removeIf(entry -> {
                Subscription sub = entry.getValue();
                if (!onlineSet.contains(sub.player)) {
                    return true;
                }
                return sub.open ? now - sub.lastRenew >= LEASE_TICKS
                        : now > sub.graceUntil || now - sub.lastRenew >= LEASE_TICKS;
            });
            List<Subscription> active = new ArrayList<>();
            for (Subscription sub : subscriptions.values()) {
                if (sub.open) {
                    active.add(sub);
                }
            }

            TeamOverviewPayload.Context context = env.context();
            List<MemberIdentity> roster = safeRoster(env.roster());
            TeamOverviewPayload.Result result = env.result();
            // serverTicks 每 tick 变化，但它只是快照的采样时间，不构成场景变更；
            // 否则 CONTEXT 会退化成每 tick 广播。检测时忽略该易变字段。
            boolean contextChanged = presentationDirty || !observed
                    || !sameContext(lastContext, context);
            boolean rosterChanged = presentationDirty || !observed
                    || !Objects.equals(lastRoster, roster);
            boolean resultChanged = presentationDirty || !observed
                    || !Objects.equals(lastResult, result);

            if (!active.isEmpty()) {
                if (contextChanged) {
                    for (Subscription sub : active) {
                        sendContext(sub, context);
                    }
                }
                if (rosterChanged) {
                    for (Subscription sub : active) {
                        sendRoster(sub, roster);
                    }
                }
                boolean due = lastVitals == null
                        || !lastSampledRoster.equals(roster)
                        || now < lastSampleTick
                        || now - lastSampleTick >= SAMPLE_INTERVAL_TICKS;
                if (rosterChanged || due) {
                    List<MemberVitals> vitals = ensureVitals(env, roster, now);
                    for (Subscription sub : active) {
                        sendVitals(sub, vitals);
                    }
                }
                if (resultChanged) {
                    TeamOverviewPayload.Result toSend = result == null
                            ? TeamOverviewPayload.Result.empty() : result;
                    for (Subscription sub : active) {
                        sendResult(sub, toSend);
                    }
                }
            }

            lastContext = context;
            lastRoster = roster;
            lastResult = result;
            observed = true;
            presentationDirty = false;

            personalSent.keySet().removeIf(id -> !onlineSet.contains(id));
            personalDirty.removeIf(id -> !onlineSet.contains(id));
            // 私人包也是变化驱动：有活跃订阅时每 5 tick 检查一次全员差异；
            // 登录/切维等显式 dirty 即使没有订阅者也只立即查该玩家一次。
            // 没有订阅者、也没有 dirty 时不会逐 tick 扫描所有在线玩家。
            if (!active.isEmpty() && (lastPersonalScanTick == Long.MIN_VALUE
                    || now < lastPersonalScanTick
                    || now - lastPersonalScanTick >= SAMPLE_INTERVAL_TICKS)) {
                lastPersonalScanTick = now;
                for (UUID player : online) {
                    sendPersonalIfChanged(player, env.personal(player));
                }
            }
            if (!personalDirty.isEmpty()) {
                List<UUID> dirty = new ArrayList<>(personalDirty);
                personalDirty.clear();
                for (UUID player : dirty) {
                    if (onlineSet.contains(player)) {
                        sendPersonalIfChanged(player, env.personal(player));
                    }
                }
            }
        }

        private void sendPersonalIfChanged(UUID player, PersonalOverviewPayload payload) {
            if (payload == null) {
                return;
            }
            PersonalOverviewPayload previous = personalSent.get(player);
            if (!Objects.equals(previous, payload)) {
                sink.send(player, payload);
                personalSent.put(player, payload);
            }
        }

        private List<MemberVitals> ensureVitals(
                Environment env, List<MemberIdentity> roster, long now) {
            if (lastVitals == null || !lastSampledRoster.equals(roster)
                    || now < lastSampleTick || now - lastSampleTick >= SAMPLE_INTERVAL_TICKS) {
                List<MemberVitals> sampled = env.sampleVitals(roster);
                lastVitals = sampled == null ? List.of() : List.copyOf(sampled);
                lastSampledRoster = List.copyOf(roster);
                lastSampleTick = now;
            }
            return lastVitals;
        }

        private void sendContext(Subscription sub, TeamOverviewPayload.Context context) {
            if (context == null) {
                return;
            }
            sink.send(sub.player, TeamOverviewPayload.context(
                    sub.sessionId, ++sub.revision, context));
        }

        private void sendRoster(Subscription sub, List<MemberIdentity> roster) {
            sink.send(sub.player, TeamOverviewPayload.roster(
                    sub.sessionId, ++sub.revision, roster));
        }

        private void sendVitals(Subscription sub, List<MemberVitals> vitals) {
            sink.send(sub.player, TeamOverviewPayload.vitals(
                    sub.sessionId, ++sub.revision, vitals));
        }

        private void sendResult(Subscription sub, TeamOverviewPayload.Result result) {
            sink.send(sub.player, TeamOverviewPayload.result(
                    sub.sessionId, ++sub.revision, result));
        }

        private boolean expiredOrPastGrace(Subscription sub, long now) {
            if (now - sub.lastRenew >= LEASE_TICKS) {
                return true;
            }
            return !sub.open && now > sub.graceUntil;
        }

        private static List<UUID> online(Environment env) {
            List<UUID> online = env.onlinePlayers();
            return online == null ? List.of() : online;
        }

        private static List<MemberIdentity> safeRoster(List<MemberIdentity> roster) {
            return roster == null ? List.of() : List.copyOf(roster);
        }

        private static boolean sameContext(
                TeamOverviewPayload.Context left, TeamOverviewPayload.Context right) {
            if (left == right) {
                return true;
            }
            if (left == null || right == null) {
                return false;
            }
            return left.scene() == right.scene()
                    && left.featureFlags() == right.featureFlags()
                    && left.roomNumber() == right.roomNumber()
                    && left.roomId().equals(right.roomId())
                    && left.roomName().equals(right.roomName())
                    && left.phase().equals(right.phase())
                    && left.running() == right.running();
        }

        public synchronized int activeSubscriberCount() {
            int count = 0;
            for (Subscription sub : subscriptions.values()) {
                if (sub.open) {
                    count++;
                }
            }
            return count;
        }

        public synchronized int sessionId(UUID player) {
            Subscription sub = subscriptions.get(player);
            return sub == null ? -1 : sub.sessionId;
        }

        public synchronized int revision(UUID player) {
            Subscription sub = subscriptions.get(player);
            return sub == null ? -1 : sub.revision;
        }

        public synchronized int trackedSubscriptionCount() {
            return subscriptions.size();
        }

        public synchronized int cachedPersonalCount() {
            return personalSent.size();
        }

        public int sampleIntervalTicks() {
            return SAMPLE_INTERVAL_TICKS;
        }

        public int closeGraceTicks() {
            return CLOSE_GRACE_TICKS;
        }

        public int leaseTicks() {
            return LEASE_TICKS;
        }

        public int renewTicks() {
            return RENEW_TICKS;
        }

        private static final class Subscription {
            final UUID player;
            final int sessionId;
            int revision;
            boolean open;
            long lastRenew;
            long graceUntil;

            Subscription(UUID player, int sessionId) {
                this.player = player;
                this.sessionId = sessionId;
            }
        }
    }

    // ================================================================ NeoForge wiring

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        activeServer = server;
        long now = server.getTickCount();
        expireSettlement(now, COORDINATOR);
        COORDINATOR.tick(now, new ServerEnvironment(server));
    }

    /**
     * 30 秒结算保留期到期清理的唯一接线入口：返回 true 表示本次真的发生到期，
     * 并强制下一次 Coordinator.tick 广播干净 CONTEXT/空 RESULT（不依赖旧字段差异）。
     * 纯静态可测：OverviewSyncPrivacyTest 用真实 S24TrialAdapter 冻结→到期走同一条路径。
     */
    public static boolean expireSettlement(long nowTick, Coordinator coordinator) {
        boolean expired = S24TrialAdapter.expireIfDue(nowTick);
        if (expired && coordinator != null) {
            coordinator.markPresentationDirty();
        }
        return expired;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            JOIN_ORDER.putIfAbsent(player.getUUID(), nextJoinOrder++);
            COORDINATOR.invalidatePersonal(player.getUUID());
            COORDINATOR.markPresentationDirty();
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            COORDINATOR.disconnect(player.getUUID());
            JOIN_ORDER.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            COORDINATOR.invalidatePersonal(player.getUUID());
            COORDINATOR.markPresentationDirty();
        }
    }

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        activeServer = event.getServer();
        JOIN_ORDER.clear();
        nextJoinOrder = 1;
        S24TrialAdapter.clearResult();
        COORDINATOR.clear();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        COORDINATOR.clear();
        JOIN_ORDER.clear();
        nextJoinOrder = 1;
        S24TrialAdapter.clearResult();
        activeServer = null;
    }

    /** 网络 C2S 入口（已在服务端主线程 enqueueWork 中调用）。 */
    public static void handleSubscribe(ServerPlayer player, OverviewSubscribePayload.Action action) {
        if (player == null || action == null) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        activeServer = server;
        long now = server.getTickCount();
        // 如果到期 tick 恰好在客户端订阅包处理前被观察调用消耗，也要补一次 dirty。
        expireSettlement(now, COORDINATOR);
        switch (action) {
            case OPEN -> COORDINATOR.open(player.getUUID(), new ServerEnvironment(server), now);
            case RENEW -> COORDINATOR.renew(player.getUUID(), now);
            case CLOSE -> COORDINATOR.close(player.getUUID(), now);
        }
    }

    private static void send(UUID recipient, CustomPacketPayload payload) {
        MinecraftServer server = activeServer;
        if (server == null || recipient == null || payload == null) {
            return;
        }
        ServerPlayer player = server.getPlayerList().getPlayer(recipient);
        if (player != null) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    // ================================================================ server snapshot adapter

    private static final class ServerEnvironment implements Environment {
        private final MinecraftServer server;

        ServerEnvironment(MinecraftServer server) {
            this.server = server;
        }

        @Override
        public List<UUID> onlinePlayers() {
            List<UUID> out = new ArrayList<>();
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                out.add(player.getUUID());
            }
            return List.copyOf(out);
        }

        @Override
        public TeamOverviewPayload.Context context() {
            long now = server.getTickCount();
            S24TrialAdapter.Observation observation = S24TrialAdapter.globalObservation(server);
            int features = switch (observation.scene()) {
                case TRIAL, RESULT -> OverviewFeature.maskOf(
                        OverviewFeature.TRIAL_ROOM, OverviewFeature.TRIAL_ROUTE,
                        OverviewFeature.BLESSINGS, OverviewFeature.ACTS);
                default -> 0;
            };
            return new TeamOverviewPayload.Context(observation.scene(), features,
                    observation.roomNumber(), observation.roomId(), observation.roomName(),
                    observation.phase(), now, observation.running());
        }

        @Override
        public List<MemberIdentity> roster() {
            List<ServerPlayer> players = new ArrayList<>(server.getPlayerList().getPlayers());
            players.sort(Comparator.comparingInt(
                            (ServerPlayer player) -> JOIN_ORDER.getOrDefault(player.getUUID(), Integer.MAX_VALUE))
                    .thenComparing(player -> player.getStringUUID()));
            boolean trialRunning = S24TrialAdapter.globalObservation(server).scene() == OverviewScene.TRIAL;
            List<MemberIdentity> out = new ArrayList<>(players.size());
            for (int i = 0; i < players.size(); i++) {
                ServerPlayer player = players.get(i);
                LobbyState state;
                if (S24TrialAdapter.inTrial(player)) {
                    state = LobbyState.CONFIGURED;
                } else if (trialRunning) {
                    state = LobbyState.SPECTATING;
                } else {
                    state = S24TrialAdapter.currentLobbyState(player);
                }
                int ping = player.connection == null ? -1 : Math.max(0, player.connection.latency());
                out.add(new MemberIdentity(i, player.getUUID(), player.getScoreboardName(),
                        S24TrialAdapter.roleId(player), state.ordinal(),
                        JOIN_ORDER.getOrDefault(player.getUUID(), i), ping));
            }
            return List.copyOf(out);
        }

        @Override
        public TeamOverviewPayload.Result result() {
            S24TrialAdapter.FrozenResult frozen = S24TrialAdapter.activeResult(server.getTickCount());
            if (frozen == null) {
                return null;
            }
            int memberId = 0;
            for (MemberIdentity member : roster()) {
                if (member.uuid().equals(frozen.owner())) {
                    memberId = member.memberId();
                    break;
                }
            }
            return new TeamOverviewPayload.Result(frozen.victory(), frozen.failed(),
                    frozen.outcome(), frozen.reachedRoom(), frozen.totalRooms(),
                    frozen.durationTicks(),
                    List.of(new TeamOverviewPayload.PublicParticipant(memberId,
                            frozen.participantName(), frozen.roleId())));
        }

        @Override
        public List<MemberVitals> sampleVitals(List<MemberIdentity> roster) {
            List<MemberVitals> out = new ArrayList<>(roster.size());
            for (MemberIdentity member : roster) {
                ServerPlayer player = server.getPlayerList().getPlayer(member.uuid());
                if (player == null) {
                    int bits = MemberVitals.DISCONNECTED
                            | (member.lobbyState() == LobbyState.SPECTATING ? MemberVitals.SPECTATOR : 0);
                    out.add(new MemberVitals(member.memberId(), MemberVitals.UNKNOWN,
                            MemberVitals.UNKNOWN, MemberVitals.UNKNOWN, bits));
                    continue;
                }
                int hp = percent(player.getHealth(), player.getMaxHealth());
                int mp = percent(PlayerStats.mana(player), PlayerStats.maxMana(player));
                int san = percent(PlayerStats.sanity(player),
                        Math.max(1.0D, EWConfig.SANITY_MAX.get()));
                int bits = 0;
                if (hp != MemberVitals.UNKNOWN && hp <= 25) {
                    bits |= MemberVitals.CRITICAL_HP;
                }
                if (PlayerStats.sanity(player) <= EWConfig.SANITY_DECAY_BELOW.get()) {
                    bits |= MemberVitals.LOW_SANITY;
                }
                if (PlayerStats.isLocked(player)) {
                    bits |= MemberVitals.SANITY_LOCKED;
                }
                if (MonsterSystem.isLocked(player)) {
                    bits |= MemberVitals.MONSTER;
                }
                if (!player.isAlive()) {
                    bits |= MemberVitals.DEAD;
                }
                if (player.isSpectator()) {
                    bits |= MemberVitals.SPECTATOR;
                }
                out.add(new MemberVitals(member.memberId(), hp, mp, san, bits));
            }
            return List.copyOf(out);
        }

        @Override
        public PersonalOverviewPayload personal(UUID playerId) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player == null) {
                return null;
            }
            S24TrialAdapter.Observation observation = S24TrialAdapter.observe(player);
            LobbyState state = observation.lobbyState();
            if (state == LobbyState.READY || state == LobbyState.UNKNOWN) {
                state = LobbyState.CONFIGURED;
            }
            PersonalOverviewPayload.LobbyChoice lobby = new PersonalOverviewPayload.LobbyChoice(
                    observation.roleId(), observation.fateId(), observation.openingBlessing(), state);
            List<PersonalOverviewPayload.RouteRoom> route = observation.route().stream()
                    .map(room -> new PersonalOverviewPayload.RouteRoom(room.id(), room.title()))
                    .toList();
            PersonalOverviewPayload.TrialBuild build = observation.scene() == OverviewScene.LOBBY
                    ? PersonalOverviewPayload.TrialBuild.empty()
                    : new PersonalOverviewPayload.TrialBuild(route, observation.openingBlessing(),
                    observation.blessings(), observation.roomEffects());

            PersonalOverviewPayload.PrivateResult privateResult = null;
            S24TrialAdapter.FrozenResult frozen =
                    S24TrialAdapter.activeResult(server.getTickCount());
            if (observation.scene() == OverviewScene.RESULT && frozen != null
                    && playerId.equals(frozen.owner())) {
                List<PersonalOverviewPayload.RouteRoom> frozenRoute = frozen.route().stream()
                        .map(room -> new PersonalOverviewPayload.RouteRoom(room.id(), room.title()))
                        .toList();
                privateResult = new PersonalOverviewPayload.PrivateResult(frozen.victory(),
                        frozen.failed(), frozen.outcome(), frozen.roleId(), frozen.fateId(),
                        frozen.openingBlessing(), frozen.blessings(), frozen.roomEffects(),
                        frozenRoute);
            }
            return new PersonalOverviewPayload(
                    PlayerStats.maxMana(player),
                    EWConfig.SANITY_MAX.get(),
                    EWConfig.SANITY_LOCK_BELOW.get(),
                    EWConfig.SANITY_DECAY_BELOW.get(),
                    lobby, build, privateResult);
        }

        private static int percent(double value, double max) {
            if (!Double.isFinite(value) || !Double.isFinite(max) || max <= 0.0D) {
                return MemberVitals.UNKNOWN;
            }
            return Math.clamp((int) Math.round(value * 100.0D / max), 0, 100);
        }
    }
}
