package com.ew.ew.net;

import com.ew.ew.EWMod;
import com.ew.ew.overview.OverviewModel.LobbyState;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * 定向发给玩家本人的个人总览快照（S2C）。
 *
 * <p>此包包含权威资源上限、大厅选择、试炼个人构筑与私人结算。服务端只会发给
 * connection 所属玩家本人，包内也没有查询标记；客户端不能指定其他 UUID。协议层面
 * 也把它和公共的 {@link TeamOverviewPayload} 分开，避免私人天命/祝福被团队广播。
 */
public record PersonalOverviewPayload(
        double maxMana,
        double maxSanity,
        double lockBelow,
        double decayBelow,
        LobbyChoice lobby,
        TrialBuild build,
        PrivateResult result) implements CustomPacketPayload {

    public static final int MAX_ROOMS = 64;
    public static final int MAX_BLESSINGS = 64;
    public static final int MAX_EFFECTS = 64;
    public static final int MAX_FATE_LENGTH = 64;
    public static final int MAX_BLESSING_LENGTH = 128;
    public static final int MAX_OUTCOME_LENGTH = 128;
    public static final int MAX_ROOM_ID_LENGTH = 64;
    public static final int MAX_ROOM_TITLE_LENGTH = 128;

    public static final Identifier ID = Identifier.fromNamespaceAndPath(EWMod.MODID,
            "personal_overview");
    public static final Type<PersonalOverviewPayload> TYPE = new Type<>(ID);

    /**
     * 大厅个人选择。
     *
     * <p>只允许 PRESENT / SELECTING / CONFIGURED / SPECTATING；S24 的配置完成绝不会
     * 被伪造成正式多人 READY。READY/UNKNOWN 在构造与解码时都会被拒绝。
     */
    public record LobbyChoice(int roleId, String fateId, String openingBlessing, LobbyState state) {
        public LobbyChoice {
            fateId = fateId == null ? "" : fateId;
            openingBlessing = openingBlessing == null ? "" : openingBlessing;
            if (state == null || state == LobbyState.READY || state == LobbyState.UNKNOWN) {
                throw new IllegalArgumentException("invalid lobby state: " + state);
            }
            if (roleId < -1 || roleId > 4) {
                throw new IllegalArgumentException("invalid roleId: " + roleId);
            }
        }

        public static LobbyChoice present() {
            return new LobbyChoice(-1, "", "", LobbyState.PRESENT);
        }
    }

    /** 结构化经过房间；顺序即路线顺序。 */
    public record RouteRoom(String id, String title) {
        public RouteRoom {
            id = id == null ? "" : id;
            title = title == null ? "" : title;
        }
    }

    /** 当前试炼的个人构筑：开局祝福、局内已获祝福、当前房间收益。 */
    public record TrialBuild(
            List<RouteRoom> route,
            String openingBlessing,
            List<String> blessings,
            List<String> roomEffects) {
        public TrialBuild {
            route = route == null ? List.of() : List.copyOf(route);
            openingBlessing = openingBlessing == null ? "" : openingBlessing;
            blessings = blessings == null ? List.of() : List.copyOf(blessings);
            roomEffects = roomEffects == null ? List.of() : List.copyOf(roomEffects);
        }

        public static TrialBuild empty() {
            return new TrialBuild(List.of(), "", List.of(), List.of());
        }
    }

    /**
     * 私人结算摘要；只在服务端冻结后的 30 秒窗口内随包发给所属玩家。
     * 包含本人天命、古职业、开局与局内祝福、收益与结构化路线。
     */
    public record PrivateResult(
            boolean victory,
            boolean failed,
            String outcome,
            int roleId,
            String fateId,
            String openingBlessing,
            List<String> blessings,
            List<String> roomEffects,
            List<RouteRoom> route) {
        public PrivateResult {
            outcome = outcome == null ? "" : outcome;
            fateId = fateId == null ? "" : fateId;
            openingBlessing = openingBlessing == null ? "" : openingBlessing;
            blessings = blessings == null ? List.of() : List.copyOf(blessings);
            roomEffects = roomEffects == null ? List.of() : List.copyOf(roomEffects);
            route = route == null ? List.of() : List.copyOf(route);
            if (roleId < -1 || roleId > 4) {
                throw new IllegalArgumentException("invalid result roleId: " + roleId);
            }
        }
    }

    public PersonalOverviewPayload {
        lobby = lobby == null ? LobbyChoice.present() : lobby;
        build = build == null ? TrialBuild.empty() : build;
    }

    public static PersonalOverviewPayload empty(LobbyState state) {
        LobbyState safe = state == null || state == LobbyState.READY || state == LobbyState.UNKNOWN
                ? LobbyState.PRESENT : state;
        return new PersonalOverviewPayload(0, 1, 0, 0,
                new LobbyChoice(-1, "", "", safe), TrialBuild.empty(), null);
    }

    // 扁平只读访问器：服务端/客户端代码与测试不必层层展开嵌套快照。
    public int roleId() {
        return lobby.roleId();
    }

    public String fateId() {
        return lobby.fateId();
    }

    public String openingBlessing() {
        return lobby.openingBlessing();
    }

    public LobbyState lobbyState() {
        return lobby.state();
    }

    public List<RouteRoom> route() {
        return build.route();
    }

    public List<String> blessings() {
        return build.blessings();
    }

    public List<String> roomEffects() {
        return build.roomEffects();
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, PersonalOverviewPayload> STREAM_CODEC =
            StreamCodec.of(PersonalOverviewPayload::encode, PersonalOverviewPayload::decode);

    @Override
    public Type<PersonalOverviewPayload> type() {
        return TYPE;
    }

    public static void encode(RegistryFriendlyByteBuf buf, PersonalOverviewPayload payload) {
        if (buf == null || payload == null) {
            throw new IllegalArgumentException("null personal payload");
        }
        validateCaps(payload.maxMana(), payload.maxSanity(), payload.lockBelow(), payload.decayBelow());
        buf.writeDouble(payload.maxMana());
        buf.writeDouble(payload.maxSanity());
        buf.writeDouble(payload.lockBelow());
        buf.writeDouble(payload.decayBelow());

        LobbyChoice lobby = payload.lobby();
        if (lobby == null) {
            throw new IllegalArgumentException("missing lobby choice");
        }
        encodeLobbyState(buf, lobby.state());
        buf.writeVarInt(lobby.roleId());
        TeamOverviewPayload.writeText(buf, lobby.fateId(), MAX_FATE_LENGTH);
        TeamOverviewPayload.writeText(buf, lobby.openingBlessing(), MAX_BLESSING_LENGTH);

        TrialBuild build = payload.build();
        encodeBuild(buf, build);

        if (payload.result() == null) {
            buf.writeBoolean(false);
        } else {
            buf.writeBoolean(true);
            encodePrivateResult(buf, payload.result());
        }
    }

    public static PersonalOverviewPayload decode(RegistryFriendlyByteBuf buf) {
        if (buf == null) {
            throw new DecoderException("null personal buffer");
        }
        double maxMana = buf.readDouble();
        double maxSanity = buf.readDouble();
        double lockBelow = buf.readDouble();
        double decayBelow = buf.readDouble();
        try {
            validateCaps(maxMana, maxSanity, lockBelow, decayBelow);
        } catch (IllegalArgumentException invalid) {
            throw new DecoderException(invalid.getMessage(), invalid);
        }

        LobbyState state = decodeLobbyState(buf);
        int roleId = readRole(buf);
        String fateId = TeamOverviewPayload.readText(buf, MAX_FATE_LENGTH);
        String opening = TeamOverviewPayload.readText(buf, MAX_BLESSING_LENGTH);
        LobbyChoice lobby;
        try {
            lobby = new LobbyChoice(roleId, fateId, opening, state);
        } catch (IllegalArgumentException invalid) {
            throw new DecoderException(invalid.getMessage(), invalid);
        }

        TrialBuild build = decodeBuild(buf);
        boolean hasResult = buf.readBoolean();
        PrivateResult result = hasResult ? decodePrivateResult(buf) : null;
        return new PersonalOverviewPayload(maxMana, maxSanity, lockBelow, decayBelow,
                lobby, build, result);
    }

    private static void encodeLobbyState(RegistryFriendlyByteBuf buf, LobbyState state) {
        buf.writeVarInt(switch (state) {
            case PRESENT -> 0;
            case SELECTING -> 1;
            case CONFIGURED -> 2;
            case SPECTATING -> 3;
            default -> throw new IllegalArgumentException("invalid lobby state: " + state);
        });
    }

    private static LobbyState decodeLobbyState(RegistryFriendlyByteBuf buf) {
        int id = buf.readVarInt();
        return switch (id) {
            case 0 -> LobbyState.PRESENT;
            case 1 -> LobbyState.SELECTING;
            case 2 -> LobbyState.CONFIGURED;
            case 3 -> LobbyState.SPECTATING;
            default -> throw new DecoderException("invalid lobby state id: " + id);
        };
    }

    private static void encodeBuild(RegistryFriendlyByteBuf buf, TrialBuild build) {
        if (build == null) {
            throw new IllegalArgumentException("missing trial build");
        }
        encodeRoute(buf, build.route());
        TeamOverviewPayload.writeText(buf, build.openingBlessing(), MAX_BLESSING_LENGTH);
        encodeTextList(buf, build.blessings(), MAX_BLESSINGS, "blessings");
        encodeTextList(buf, build.roomEffects(), MAX_EFFECTS, "roomEffects");
    }

    private static TrialBuild decodeBuild(RegistryFriendlyByteBuf buf) {
        List<RouteRoom> route = decodeRoute(buf);
        String opening = TeamOverviewPayload.readText(buf, MAX_BLESSING_LENGTH);
        List<String> blessings = decodeTextList(buf, MAX_BLESSINGS, "blessings");
        List<String> effects = decodeTextList(buf, MAX_EFFECTS, "roomEffects");
        return new TrialBuild(route, opening, blessings, effects);
    }

    private static void encodePrivateResult(RegistryFriendlyByteBuf buf, PrivateResult result) {
        buf.writeBoolean(result.victory());
        buf.writeBoolean(result.failed());
        TeamOverviewPayload.writeText(buf, result.outcome(), MAX_OUTCOME_LENGTH);
        buf.writeVarInt(result.roleId());
        TeamOverviewPayload.writeText(buf, result.fateId(), MAX_FATE_LENGTH);
        TeamOverviewPayload.writeText(buf, result.openingBlessing(), MAX_BLESSING_LENGTH);
        encodeTextList(buf, result.blessings(), MAX_BLESSINGS, "result blessings");
        encodeTextList(buf, result.roomEffects(), MAX_EFFECTS, "result roomEffects");
        encodeRoute(buf, result.route());
    }

    private static PrivateResult decodePrivateResult(RegistryFriendlyByteBuf buf) {
        boolean victory = buf.readBoolean();
        boolean failed = buf.readBoolean();
        String outcome = TeamOverviewPayload.readText(buf, MAX_OUTCOME_LENGTH);
        int roleId = readRole(buf);
        String fateId = TeamOverviewPayload.readText(buf, MAX_FATE_LENGTH);
        String opening = TeamOverviewPayload.readText(buf, MAX_BLESSING_LENGTH);
        List<String> blessings = decodeTextList(buf, MAX_BLESSINGS, "result blessings");
        List<String> effects = decodeTextList(buf, MAX_EFFECTS, "result roomEffects");
        List<RouteRoom> route = decodeRoute(buf);
        try {
            return new PrivateResult(victory, failed, outcome, roleId, fateId, opening,
                    blessings, effects, route);
        } catch (IllegalArgumentException invalid) {
            throw new DecoderException(invalid.getMessage(), invalid);
        }
    }

    private static void encodeRoute(RegistryFriendlyByteBuf buf, List<RouteRoom> route) {
        TeamOverviewPayload.writeCount(buf, route.size(), MAX_ROOMS, "route");
        for (RouteRoom room : route) {
            if (room == null) {
                throw new IllegalArgumentException("null route room");
            }
            TeamOverviewPayload.writeText(buf, room.id(), MAX_ROOM_ID_LENGTH);
            TeamOverviewPayload.writeText(buf, room.title(), MAX_ROOM_TITLE_LENGTH);
        }
    }

    private static List<RouteRoom> decodeRoute(RegistryFriendlyByteBuf buf) {
        int count = TeamOverviewPayload.readCount(buf, MAX_ROOMS, "route");
        List<RouteRoom> out = new ArrayList<>(Math.min(count, 16));
        for (int i = 0; i < count; i++) {
            String id = TeamOverviewPayload.readText(buf, MAX_ROOM_ID_LENGTH);
            String title = TeamOverviewPayload.readText(buf, MAX_ROOM_TITLE_LENGTH);
            out.add(new RouteRoom(id, title));
        }
        return List.copyOf(out);
    }

    private static void encodeTextList(RegistryFriendlyByteBuf buf, List<String> values,
                                       int max, String label) {
        TeamOverviewPayload.writeCount(buf, values.size(), max, label);
        for (String value : values) {
            TeamOverviewPayload.writeText(buf, value, MAX_BLESSING_LENGTH);
        }
    }

    private static List<String> decodeTextList(RegistryFriendlyByteBuf buf, int max, String label) {
        int count = TeamOverviewPayload.readCount(buf, max, label);
        List<String> out = new ArrayList<>(Math.min(count, 16));
        for (int i = 0; i < count; i++) {
            out.add(TeamOverviewPayload.readText(buf, MAX_BLESSING_LENGTH));
        }
        return List.copyOf(out);
    }

    private static int readRole(RegistryFriendlyByteBuf buf) {
        int role = buf.readVarInt();
        if (role < -1 || role > 4) {
            throw new DecoderException("invalid roleId: " + role);
        }
        return role;
    }

    private static void validateCaps(double maxMana, double maxSanity,
                                     double lockBelow, double decayBelow) {
        if (!Double.isFinite(maxMana) || maxMana <= 0.0D
                || !Double.isFinite(maxSanity) || maxSanity <= 0.0D
                || !Double.isFinite(lockBelow) || lockBelow < 0.0D
                || !Double.isFinite(decayBelow) || decayBelow < 0.0D) {
            throw new IllegalArgumentException("invalid authoritative resources");
        }
    }
}
