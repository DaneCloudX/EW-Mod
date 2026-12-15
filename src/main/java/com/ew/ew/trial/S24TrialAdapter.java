package com.ew.ew.trial;

import com.ew.ew.overview.OverviewModel.LobbyState;
import com.ew.ew.overview.OverviewModel.OverviewScene;
import com.ew.ew.player.Fate;
import com.ew.ew.player.PathRole;
import com.ew.ew.registry.EWAttachments;
import com.ew.ew.system.Tale;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * S24 试炼 / 大厅状态的只读隔离适配层。
 *
 * <p>本类位于 trial 包，只通过包级只读访问器读取 Gallery、Trials 与 TrialRun；它不修改
 * RunProfile、试炼生命周期或随机规则。唯一的写侧钩子由 Trials 在进入试炼和 finish 的
 * 明确时点调用：新试炼清旧结算；finish 在清理场地 / RunProfile.restore 之前冻结一份
 * 不可变快照，保留 600 tick（30 秒）。
 *
 * <p>{@code roleId} 与 {@code taleModel} 在快照中始终是两个独立输入字段；本类没有从
 * 古职业推导 Tale 模型（或反向）的代码。
 */
public final class S24TrialAdapter {

    public static final int RESULT_RETENTION_TICKS = 600;

    private static volatile FrozenResult frozen;
    private static volatile long frozenAtTick;

    private S24TrialAdapter() {
    }

    public record RouteRoomView(String id, String title) {
        public RouteRoomView {
            id = id == null ? "" : id;
            title = title == null ? "" : title;
        }
    }

    /**
     * 发给 OverviewSync 的只读观察结果。古职业与 Tale 称谓分别保存在独立字段。
     */
    public record Observation(
            OverviewScene scene,
            LobbyState lobbyState,
            int roleId,
            String fateId,
            String openingBlessing,
            String taleModel,
            List<RouteRoomView> route,
            List<String> blessings,
            List<String> roomEffects,
            int roomNumber,
            String roomId,
            String roomName,
            String phase,
            int elapsedTicks,
            boolean running) {
        public Observation {
            scene = scene == null ? OverviewScene.NONE : scene;
            lobbyState = lobbyState == null ? LobbyState.PRESENT : lobbyState;
            fateId = fateId == null ? "" : fateId;
            openingBlessing = openingBlessing == null ? "" : openingBlessing;
            taleModel = taleModel == null ? "" : taleModel;
            route = route == null ? List.of() : List.copyOf(route);
            blessings = blessings == null ? List.of() : List.copyOf(blessings);
            roomEffects = roomEffects == null ? List.of() : List.copyOf(roomEffects);
            roomId = roomId == null ? "" : roomId;
            roomName = roomName == null ? "" : roomName;
            phase = phase == null ? "" : phase;
            elapsedTicks = Math.max(0, elapsedTicks);
        }
    }

    /**
     * 在 trial finish 清理前冻结的不可变结算。列表均复制，不引用 TrialRun 的可变字段；
     * 私人天命/祝福在这里只供定向的 PersonalOverviewPayload 使用。
     */
    public record FrozenResult(
            UUID owner,
            String participantName,
            boolean victory,
            boolean failed,
            String outcome,
            int reachedRoom,
            int totalRooms,
            long durationTicks,
            String routeText,
            List<RouteRoomView> route,
            int roleId,
            String fateId,
            String taleModel,
            String openingBlessing,
            List<String> blessings,
            List<String> roomEffects,
            LobbyState lobbyState,
            String roomId,
            String roomName) {
        public FrozenResult {
            owner = owner == null ? new UUID(0L, 0L) : owner;
            participantName = participantName == null ? "" : participantName;
            outcome = outcome == null ? "" : outcome;
            routeText = routeText == null ? "" : routeText;
            route = route == null ? List.of() : List.copyOf(route);
            fateId = fateId == null ? "" : fateId;
            taleModel = taleModel == null ? "" : taleModel;
            openingBlessing = openingBlessing == null ? "" : openingBlessing;
            blessings = blessings == null ? List.of() : List.copyOf(blessings);
            roomEffects = roomEffects == null ? List.of() : List.copyOf(roomEffects);
            lobbyState = lobbyState == null ? LobbyState.CONFIGURED : lobbyState;
            roomId = roomId == null ? "" : roomId;
            roomName = roomName == null ? "" : roomName;
        }
    }

    // ------------------------------------------------------------ S25.2 lifecycle hooks

    /** Trials.start 在创建新试炼时调用：旧结算必须立即消失。 */
    public static void onTrialStarted(ServerPlayer player) {
        clearResult();
    }

    /**
     * Trials.finish 在 discard / RunProfile.restore 之前调用；此时 trial 的 run、玩家
     * 当前试炼天命/古职业/祝福仍完整，冻结后即使 restore 改写现场数据也不影响结算。
     */
    public static void onTrialFinished(Trials trial, String reason) {
        if (trial == null) {
            return;
        }
        ServerPlayer player = trial.player();
        TrialRun run = trial.run();
        if (player == null || run == null) {
            return;
        }
        int roleId = roleId(player);
        String fateId = fateId(player);
        String taleModel = Tale.model(player);
        Observation observation = fromTrialRun(run, LobbyState.CONFIGURED, roleId, fateId,
                taleModel, trial.ticks());
        long now = player.level().getServer().getTickCount();
        boolean victory = run.phase() == TrialRun.Phase.WON;
        freezeFromObservation(now, player.getUUID(), player.getScoreboardName(), observation,
                reason == null ? "" : reason, victory, !victory);
    }

    /**
     * 冻结纯数据入口。S24 回调与单测使用同一段逻辑：只复制传入的不可变观察，不读活体玩家。
     */
    public static FrozenResult freezeFromObservation(
            long nowTick, UUID owner, String participantName, Observation observation,
            String outcome, boolean victory, boolean failed) {
        Objects.requireNonNull(observation, "observation");
        String routeText = String.join(" → ",
                observation.route().stream().map(RouteRoomView::title).toList());
        FrozenResult snapshot = new FrozenResult(owner, participantName, victory, failed,
                outcome, observation.roomNumber(), TrialRun.LAST, observation.elapsedTicks(),
                routeText, observation.route(), observation.roleId(), observation.fateId(),
                observation.taleModel(), observation.openingBlessing(), observation.blessings(),
                observation.roomEffects(), observation.lobbyState(), observation.roomId(),
                observation.roomName());
        synchronized (S24TrialAdapter.class) {
            frozen = snapshot;
            frozenAtTick = nowTick;
        }
        return snapshot;
    }

    /** 30 秒（600 tick）窗口到期自动清理；返回是否发生清理。 */
    public static synchronized boolean expireIfDue(long nowTick) {
        FrozenResult value = frozen;
        if (value != null && (nowTick < frozenAtTick
                || nowTick - frozenAtTick >= RESULT_RETENTION_TICKS)) {
            frozen = null;
            return true;
        }
        return false;
    }

    /** 未过期的冻结结果；调用方传入当前 tick（服务端用 MinecraftServer#getTickCount）。 */
    public static synchronized FrozenResult activeResult(long nowTick) {
        expireIfDue(nowTick);
        return frozen;
    }

    public static synchronized void clearResult() {
        frozen = null;
        frozenAtTick = 0L;
    }

    // ------------------------------------------------------------ live read-only observations

    /** 本人观察：优先当前试炼，其次未过期私人结算，否则大厅配置。 */
    public static Observation observe(ServerPlayer player) {
        long now = player.level().getServer().getTickCount();
        activeResult(now);
        Trials active = Trials.activeFor(player);
        if (active != null) {
            return fromTrialRun(active.run(), LobbyState.CONFIGURED, roleId(player),
                    fateId(player), Tale.model(player), active.ticks());
        }
        FrozenResult result = activeResult(now);
        if (result != null && player.getUUID().equals(result.owner())) {
            return resultObservation(result);
        }
        return lobbyObservation(player);
    }

    /** 团队公共场景观察：有活跃试炼用其进度；结算保留期用公共结果；否则大厅。 */
    public static Observation globalObservation(MinecraftServer server) {
        long now = server.getTickCount();
        activeResult(now);
        Trials active = Trials.active();
        if (active != null) {
            ServerPlayer player = active.player();
            return fromTrialRun(active.run(), LobbyState.CONFIGURED, roleId(player),
                    fateId(player), Tale.model(player), active.ticks());
        }
        FrozenResult result = activeResult(now);
        if (result != null) {
            return resultObservation(result);
        }
        return lobbyObservation(-1, "", "", "", LobbyState.PRESENT);
    }

    /**
     * 纯映射：大厅状态永远不会产生正式多人 READY。配置齐全也只到 CONFIGURED。
     */
    public static LobbyState lobbyState(boolean spectator, boolean hasRole,
                                        boolean hasFate, boolean hasBlessing) {
        if (spectator) {
            return LobbyState.SPECTATING;
        }
        if (hasRole && hasFate && hasBlessing) {
            return LobbyState.CONFIGURED;
        }
        if (hasRole || hasFate || hasBlessing) {
            return LobbyState.SELECTING;
        }
        return LobbyState.PRESENT;
    }

    /** 当前玩家在大厅语境下的状态；正在参与试炼者由调用方另行映射。 */
    public static LobbyState currentLobbyState(ServerPlayer player) {
        if (player.isSpectator()) {
            return LobbyState.SPECTATING;
        }
        int roleId = roleId(player);
        String fate = fateId(player);
        return lobbyState(false, roleId >= 0, fate != null && !fate.isBlank(),
                Gallery.gift(player) > 0);
    }

    public static boolean inTrial(ServerPlayer player) {
        return Trials.activeFor(player) != null;
    }

    public static String openingBlessing(int openingId) {
        return openingId >= 1 && openingId <= 3 ? Gallery.boon(openingId) : "";
    }

    /**
     * 纯映射：把 TrialRun 的当前房间、阶段、结构化历史和祝福转成只读观察。
     * roleId 与 taleModel 按原值分别传递，不做任何互相推导。
     */
    public static Observation fromTrialRun(
            TrialRun run, LobbyState lobbyState, int roleId, String fateId,
            String taleModel, int elapsedTicks) {
        Objects.requireNonNull(run, "run");
        List<RouteRoomView> route = run.historyRooms().stream()
                .map(room -> new RouteRoomView(room.name().toLowerCase(Locale.ROOT), room.title))
                .toList();
        List<String> blessings = run.acquiredGifts().stream().map(gift -> gift.text).toList();
        List<String> roomEffects = run.site().detail.isBlank()
                ? List.of() : List.of(run.site().detail);
        return new Observation(OverviewScene.TRIAL, lobbyState, roleId,
                fateId == null ? "" : fateId, openingBlessing(run.openingValue()),
                taleModel == null ? "" : taleModel, route, blessings, roomEffects,
                run.room(), run.site().name().toLowerCase(Locale.ROOT), run.site().title,
                run.phase().name(), elapsedTicks, true);
    }

    /** 冻结结果转回个人观察时只读冻结字段，不再读玩家当前局内/恢复后数值。 */
    public static Observation resultObservation(FrozenResult result) {
        Objects.requireNonNull(result, "result");
        return new Observation(OverviewScene.RESULT, result.lobbyState(), result.roleId(),
                result.fateId(), result.openingBlessing(), result.taleModel(), result.route(),
                result.blessings(), result.roomEffects(), result.reachedRoom(), result.roomId(),
                result.roomName(), "RESULT",
                (int) Math.min(Integer.MAX_VALUE, result.durationTicks()), false);
    }

    public static Observation lobbyObservation(int roleId, String fateId,
                                               String openingBlessing, String taleModel,
                                               LobbyState state) {
        return new Observation(OverviewScene.LOBBY, state, roleId, fateId, openingBlessing,
                taleModel, List.of(), List.of(), List.of(), 0, "", "", "LOBBY", 0, false);
    }

    // ------------------------------------------------------------ live field readers

    private static Observation lobbyObservation(ServerPlayer player) {
        PathRole galleryRole = Gallery.role(player);
        Fate galleryFate = Gallery.fate(player);
        int gift = Gallery.gift(player);
        int roleId = galleryRole != null ? galleryRole.ordinal() : roleId(player);
        String fateId = galleryFate != null ? galleryFate.name() : fateId(player);
        String opening = openingBlessing(gift);
        LobbyState state = lobbyState(player.isSpectator(), roleId >= 0,
                !fateId.isBlank(), gift > 0);
        return lobbyObservation(roleId, fateId, opening, Tale.model(player), state);
    }

    /** 古职业序号：试炼中的 PATH 优先，其次大厅选择，再退回存档古职业。 */
    public static int roleId(ServerPlayer player) {
        PathRole role = Gallery.role(player);
        if (role == null) {
            role = Tale.role(player);
        }
        return role == null ? -1 : role.ordinal();
    }

    /** 天命原始 id：大厅选择优先，其次同步的 FATE Attachment；缺失为空串。 */
    public static String fateId(ServerPlayer player) {
        Fate galleryFate = Gallery.fate(player);
        if (galleryFate != null) {
            return galleryFate.name();
        }
        String raw = player.getData(EWAttachments.FATE);
        return raw == null ? "" : raw;
    }
}
