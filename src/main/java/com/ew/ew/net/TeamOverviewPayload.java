package com.ew.ew.net;

import com.ew.ew.EWMod;
import com.ew.ew.overview.OverviewModel.LobbyState;
import com.ew.ew.overview.OverviewModel.MemberIdentity;
import com.ew.ew.overview.OverviewModel.MemberVitals;
import com.ew.ew.overview.OverviewModel.OverviewScene;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 团队总览的公共只读快照（S2C）。
 *
 * <p>这个包是团队可见数据：只有场景、公开名册、量化生命/精神/理智/状态位与公共结算摘要。
 * 玩家命运、祝福、构筑、背包、NBT 等私人数据只进入定向的
 * {@link PersonalOverviewPayload}，绝不放进本包任何 Kind。
 *
 * <p>{@link Kind#VITALS} 批次只写 memberId 与量化值，不重复 UUID/姓名/名册，保证上行
 * 名册变化时服务端可以先发 ROSTER、再发紧凑 VITALS。解码器在分配列表/字符串前检查
 * 上限，避免恶意大数造成 OOM。
 */
public record TeamOverviewPayload(
        int sessionId,
        int revision,
        Kind kind,
        Context context,
        List<MemberIdentity> roster,
        List<MemberVitals> vitals,
        Result result) implements CustomPacketPayload {

    public enum Kind {
        CONTEXT, ROSTER, VITALS, RESULT
    }

    public static final int MAX_ROSTER = 256;
    public static final int MAX_VITALS = 256;
    public static final int MAX_NAME_LENGTH = 64;
    public static final int MAX_TEXT_LENGTH = 128;
    public static final int MAX_PARTICIPANTS = 256;

    public static final Identifier ID = Identifier.fromNamespaceAndPath(EWMod.MODID, "team_overview");
    public static final Type<TeamOverviewPayload> TYPE = new Type<>(ID);

    /**
     * 场景与公共进度。时间由服务端 tick 计数给出，不携带任何私人文本。
     */
    public record Context(
            OverviewScene scene,
            int featureFlags,
            int roomNumber,
            String roomId,
            String roomName,
            String phase,
            long serverTicks,
            boolean running) {
        public Context {
            scene = scene == null ? OverviewScene.NONE : scene;
            roomId = roomId == null ? "" : roomId;
            roomName = roomName == null ? "" : roomName;
            phase = phase == null ? "" : phase;
        }
    }

    /** 公共结算摘要；participants 只含 memberId/姓名/古职业序号。 */
    public record Result(
            boolean victory,
            boolean failed,
            String reason,
            int reachedRoom,
            int totalRooms,
            long durationTicks,
            List<PublicParticipant> participants) {
        public Result {
            reason = reason == null ? "" : reason;
            participants = participants == null ? List.of() : List.copyOf(participants);
        }

        public static Result empty() {
            return new Result(false, false, "", 0, 0, 0L, List.of());
        }
    }

    /** 结算里的公共参与者；绝无天命、祝福或构筑字段。 */
    public record PublicParticipant(int memberId, String name, int roleId) {
        public PublicParticipant {
            name = name == null ? "" : name;
        }
    }

    public TeamOverviewPayload {
        kind = Objects.requireNonNull(kind, "kind");
        roster = roster == null ? List.of() : List.copyOf(roster);
        vitals = vitals == null ? List.of() : List.copyOf(vitals);
    }

    public static TeamOverviewPayload context(int sessionId, int revision, Context context) {
        return new TeamOverviewPayload(sessionId, revision, Kind.CONTEXT, context,
                List.of(), List.of(), null);
    }

    public static TeamOverviewPayload roster(int sessionId, int revision, List<MemberIdentity> roster) {
        return new TeamOverviewPayload(sessionId, revision, Kind.ROSTER, null,
                roster, List.of(), null);
    }

    public static TeamOverviewPayload vitals(int sessionId, int revision, List<MemberVitals> vitals) {
        return new TeamOverviewPayload(sessionId, revision, Kind.VITALS, null,
                List.of(), vitals, null);
    }

    public static TeamOverviewPayload result(int sessionId, int revision, Result result) {
        return new TeamOverviewPayload(sessionId, revision, Kind.RESULT, null,
                List.of(), List.of(), result);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, TeamOverviewPayload> STREAM_CODEC =
            StreamCodec.of(TeamOverviewPayload::encode,
                    TeamOverviewPayload::decode);

    @Override
    public Type<TeamOverviewPayload> type() {
        return TYPE;
    }

    public static void encode(RegistryFriendlyByteBuf buf, TeamOverviewPayload payload) {
        if (buf == null || payload == null) {
            throw new IllegalArgumentException("null overview payload");
        }
        writeNonNegativeVarInt(buf, payload.sessionId, "sessionId");
        writeNonNegativeVarInt(buf, payload.revision, "revision");
        buf.writeVarInt(payload.kind.ordinal());
        switch (payload.kind) {
            case CONTEXT -> encodeContext(buf, payload.context);
            case ROSTER -> encodeRoster(buf, payload.roster);
            case VITALS -> encodeVitals(buf, payload.vitals);
            case RESULT -> encodeResult(buf, payload.result);
        }
    }

    public static TeamOverviewPayload decode(RegistryFriendlyByteBuf buf) {
        if (buf == null) {
            throw new DecoderException("null overview buffer");
        }
        int sessionId = readNonNegativeVarInt(buf, "sessionId");
        int revision = readNonNegativeVarInt(buf, "revision");
        int kindId = buf.readVarInt();
        Kind[] kinds = Kind.values();
        if (kindId < 0 || kindId >= kinds.length) {
            throw new DecoderException("Unknown TeamOverviewPayload kind: " + kindId);
        }
        Kind kind = kinds[kindId];
        return switch (kind) {
            case CONTEXT -> new TeamOverviewPayload(sessionId, revision, kind,
                    decodeContext(buf), List.of(), List.of(), null);
            case ROSTER -> new TeamOverviewPayload(sessionId, revision, kind, null,
                    decodeRoster(buf), List.of(), null);
            case VITALS -> new TeamOverviewPayload(sessionId, revision, kind, null,
                    List.of(), decodeVitals(buf), null);
            case RESULT -> new TeamOverviewPayload(sessionId, revision, kind, null,
                    List.of(), List.of(), decodeResult(buf));
        };
    }

    private static void encodeContext(RegistryFriendlyByteBuf buf, Context context) {
        if (context == null) {
            throw new IllegalArgumentException("CONTEXT payload missing context");
        }
        OverviewScene[] scenes = OverviewScene.values();
        if (context.scene() == null || context.scene().ordinal() < 0
                || context.scene().ordinal() >= scenes.length) {
            throw new IllegalArgumentException("invalid overview scene");
        }
        if (context.featureFlags() < 0) {
            throw new IllegalArgumentException("negative featureFlags");
        }
        writeNonNegativeVarInt(buf, context.roomNumber(), "roomNumber");
        writeText(buf, context.roomId(), MAX_NAME_LENGTH);
        writeText(buf, context.roomName(), MAX_TEXT_LENGTH);
        writeText(buf, context.phase(), MAX_NAME_LENGTH);
        if (context.serverTicks() < 0L) {
            throw new IllegalArgumentException("negative serverTicks");
        }
        buf.writeVarInt(context.scene().ordinal());
        buf.writeVarInt(context.featureFlags());
        buf.writeVarLong(context.serverTicks());
        buf.writeBoolean(context.running());
    }

    private static Context decodeContext(RegistryFriendlyByteBuf buf) {
        int roomNumber = readNonNegativeVarInt(buf, "roomNumber");
        String roomId = readText(buf, MAX_NAME_LENGTH);
        String roomName = readText(buf, MAX_TEXT_LENGTH);
        String phase = readText(buf, MAX_NAME_LENGTH);
        int sceneId = buf.readVarInt();
        OverviewScene[] scenes = OverviewScene.values();
        if (sceneId < 0 || sceneId >= scenes.length) {
            throw new DecoderException("Unknown overview scene: " + sceneId);
        }
        int featureFlags = readNonNegativeVarInt(buf, "featureFlags");
        long ticks = buf.readVarLong();
        if (ticks < 0L) {
            throw new DecoderException("negative serverTicks");
        }
        boolean running = buf.readBoolean();
        return new Context(scenes[sceneId], featureFlags, roomNumber, roomId, roomName, phase,
                ticks, running);
    }

    private static void encodeRoster(RegistryFriendlyByteBuf buf, List<MemberIdentity> roster) {
        writeCount(buf, roster.size(), MAX_ROSTER, "roster");
        LobbyState[] states = LobbyState.values();
        for (MemberIdentity member : roster) {
            if (member == null) {
                throw new IllegalArgumentException("null roster member");
            }
            if (member.memberId() < 0) {
                throw new IllegalArgumentException("negative memberId");
            }
            if (member.participationState() < 0
                    || member.participationState() >= states.length) {
                throw new IllegalArgumentException("invalid participationState");
            }
            if (member.joinOrder() < 0) {
                throw new IllegalArgumentException("negative joinOrder");
            }
            if (member.ping() < -1) {
                throw new IllegalArgumentException("invalid ping: " + member.ping());
            }
            writeNonNegativeVarInt(buf, member.memberId(), "memberId");
            buf.writeUUID(member.uuid() == null ? new UUID(0L, 0L) : member.uuid());
            writeText(buf, member.name(), MAX_NAME_LENGTH);
            buf.writeVarInt(member.roleId());
            buf.writeVarInt(member.participationState());
            buf.writeVarInt(member.joinOrder());
            buf.writeVarInt(member.ping());
        }
    }

    private static List<MemberIdentity> decodeRoster(RegistryFriendlyByteBuf buf) {
        int count = readCount(buf, MAX_ROSTER, "roster");
        LobbyState[] states = LobbyState.values();
        List<MemberIdentity> out = new ArrayList<>(Math.min(count, 32));
        for (int i = 0; i < count; i++) {
            int memberId = readNonNegativeVarInt(buf, "memberId");
            UUID uuid = buf.readUUID();
            String name = readText(buf, MAX_NAME_LENGTH);
            int roleId = buf.readVarInt();
            int participation = buf.readVarInt();
            if (participation < 0 || participation >= states.length) {
                throw new DecoderException("Unknown participationState: " + participation);
            }
            int joinOrder = readNonNegativeVarInt(buf, "joinOrder");
            int ping = buf.readVarInt();
            if (ping < -1) {
                throw new DecoderException("invalid ping: " + ping);
            }
            out.add(new MemberIdentity(memberId, uuid, name, roleId, participation, joinOrder, ping));
        }
        return List.copyOf(out);
    }

    private static void encodeVitals(RegistryFriendlyByteBuf buf, List<MemberVitals> vitals) {
        writeCount(buf, vitals.size(), MAX_VITALS, "vitals");
        for (MemberVitals values : vitals) {
            if (values == null) {
                throw new IllegalArgumentException("null vitals entry");
            }
            validatePercent(values.hpPct(), "hpPct");
            validatePercent(values.mpPct(), "mpPct");
            validatePercent(values.sanPct(), "sanPct");
            if (values.statusBits() < 0 || (values.statusBits() & ~MemberVitals.ALL_STATUS) != 0) {
                throw new IllegalArgumentException("invalid vitals status bits");
            }
            writeNonNegativeVarInt(buf, values.memberId(), "memberId");
            buf.writeByte(values.hpPct());
            buf.writeByte(values.mpPct());
            buf.writeByte(values.sanPct());
            buf.writeVarInt(values.statusBits());
        }
    }

    private static List<MemberVitals> decodeVitals(RegistryFriendlyByteBuf buf) {
        int count = readCount(buf, MAX_VITALS, "vitals");
        List<MemberVitals> out = new ArrayList<>(Math.min(count, 32));
        for (int i = 0; i < count; i++) {
            int memberId = readNonNegativeVarInt(buf, "memberId");
            int hp = readPercent(buf, "hpPct");
            int mp = readPercent(buf, "mpPct");
            int san = readPercent(buf, "sanPct");
            int bits = buf.readVarInt();
            if (bits < 0 || (bits & ~MemberVitals.ALL_STATUS) != 0) {
                throw new DecoderException("Unknown vitals status bits: " + bits);
            }
            out.add(new MemberVitals(memberId, hp, mp, san, bits));
        }
        return List.copyOf(out);
    }

    private static void encodeResult(RegistryFriendlyByteBuf buf, Result result) {
        if (result == null) {
            throw new IllegalArgumentException("RESULT payload missing result");
        }
        if (result.reachedRoom() < 0 || result.totalRooms() < 0 || result.durationTicks() < 0L) {
            throw new IllegalArgumentException("negative result value");
        }
        writeText(buf, result.reason(), MAX_TEXT_LENGTH);
        buf.writeBoolean(result.victory());
        buf.writeBoolean(result.failed());
        buf.writeVarInt(result.reachedRoom());
        buf.writeVarInt(result.totalRooms());
        buf.writeVarLong(result.durationTicks());
        writeCount(buf, result.participants().size(), MAX_PARTICIPANTS, "participants");
        for (PublicParticipant participant : result.participants()) {
            if (participant == null) {
                throw new IllegalArgumentException("null participant");
            }
            writeNonNegativeVarInt(buf, participant.memberId(), "participant memberId");
            writeText(buf, participant.name(), MAX_NAME_LENGTH);
            buf.writeVarInt(participant.roleId());
        }
    }

    private static Result decodeResult(RegistryFriendlyByteBuf buf) {
        String reason = readText(buf, MAX_TEXT_LENGTH);
        boolean victory = buf.readBoolean();
        boolean failed = buf.readBoolean();
        int reached = readNonNegativeVarInt(buf, "reachedRoom");
        int total = readNonNegativeVarInt(buf, "totalRooms");
        long duration = buf.readVarLong();
        if (duration < 0L) {
            throw new DecoderException("negative durationTicks");
        }
        int count = readCount(buf, MAX_PARTICIPANTS, "participants");
        List<PublicParticipant> participants = new ArrayList<>(Math.min(count, 32));
        for (int i = 0; i < count; i++) {
            int memberId = readNonNegativeVarInt(buf, "participant memberId");
            String name = readText(buf, MAX_NAME_LENGTH);
            int roleId = buf.readVarInt();
            participants.add(new PublicParticipant(memberId, name, roleId));
        }
        return new Result(victory, failed, reason, reached, total, duration,
                List.copyOf(participants));
    }

    // ------------------------------------------------------------ bounded codec helpers

    static void writeText(RegistryFriendlyByteBuf buf, String text, int maxChars) {
        String value = text == null ? "" : text;
        if (value.length() > maxChars) {
            throw new IllegalArgumentException("text exceeds " + maxChars + " chars");
        }
        buf.writeUtf(value, Math.multiplyExact(maxChars, 3));
    }

    static String readText(RegistryFriendlyByteBuf buf, int maxChars) {
        String value = buf.readUtf(Math.multiplyExact(maxChars, 3));
        if (value.length() > maxChars) {
            throw new DecoderException("text exceeds " + maxChars + " chars");
        }
        return value;
    }

    static void writeCount(RegistryFriendlyByteBuf buf, int count, int max, String label) {
        if (count < 0 || count > max) {
            throw new IllegalArgumentException(label + " count out of range: " + count);
        }
        buf.writeVarInt(count);
    }

    static int readCount(RegistryFriendlyByteBuf buf, int max, String label) {
        int count = buf.readVarInt();
        if (count < 0 || count > max) {
            throw new DecoderException(label + " count out of range: " + count);
        }
        return count;
    }

    static void writeNonNegativeVarInt(RegistryFriendlyByteBuf buf, int value, String label) {
        if (value < 0) {
            throw new IllegalArgumentException(label + " must be non-negative");
        }
        buf.writeVarInt(value);
    }

    static int readNonNegativeVarInt(RegistryFriendlyByteBuf buf, String label) {
        int value = buf.readVarInt();
        if (value < 0) {
            throw new DecoderException(label + " must be non-negative");
        }
        return value;
    }

    static int readPercent(RegistryFriendlyByteBuf buf, String label) {
        int value = buf.readUnsignedByte();
        if (value != MemberVitals.UNKNOWN && value > 100) {
            throw new DecoderException(label + " out of range: " + value);
        }
        return value;
    }

    static void validatePercent(int value, String label) {
        if (value != MemberVitals.UNKNOWN && (value < 0 || value > 100)) {
            throw new IllegalArgumentException(label + " out of range: " + value);
        }
    }
}
