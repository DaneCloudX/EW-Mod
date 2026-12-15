package com.ew.ew.overview;

import com.ew.ew.net.OverviewSubscribePayload;
import com.ew.ew.net.PersonalOverviewPayload;
import com.ew.ew.net.TeamOverviewPayload;
import com.ew.ew.overview.OverviewModel.LobbyState;
import com.ew.ew.overview.OverviewModel.MemberIdentity;
import com.ew.ew.overview.OverviewModel.MemberVitals;
import com.ew.ew.overview.OverviewModel.OverviewFeature;
import com.ew.ew.overview.OverviewModel.OverviewScene;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OverviewCodecTest {

    private static final UUID U1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID U2 = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void subscribeAllActionsRoundTripAndUnknownActionRejected() {
        for (OverviewSubscribePayload.Action action : OverviewSubscribePayload.Action.values()) {
            OverviewSubscribePayload original = new OverviewSubscribePayload(action);
            assertEquals(original, roundTrip(OverviewSubscribePayload.STREAM_CODEC, original));
        }
        byte[] bad = raw(buf -> buf.writeVarInt(99));
        assertThrows(DecoderException.class,
                () -> decode(OverviewSubscribePayload.STREAM_CODEC, bad));
    }

    @Test
    void teamAllKindsRoundTrip() {
        TeamOverviewPayload.Context context = new TeamOverviewPayload.Context(
                OverviewScene.TRIAL, OverviewFeature.maskOf(OverviewFeature.TRIAL_ROOM,
                OverviewFeature.TRIAL_ROUTE, OverviewFeature.BLESSINGS),
                3, "vault", "封存库", "FIGHT", 123456L, true);
        List<MemberIdentity> roster = List.of(
                new MemberIdentity(0, U1, "甲", 2, LobbyState.CONFIGURED.ordinal(), 7, 31),
                new MemberIdentity(1, U2, "乙", -1, LobbyState.SPECTATING.ordinal(), 9, -1));
        List<MemberVitals> vitals = List.of(
                new MemberVitals(0, 100, 0, 255, MemberVitals.MONSTER | MemberVitals.CRITICAL_HP),
                new MemberVitals(1, 255, 255, 255, MemberVitals.SPECTATOR));
        TeamOverviewPayload.Result result = new TeamOverviewPayload.Result(false, true,
                "试炼失败", 2, 5, 4321L,
                List.of(new TeamOverviewPayload.PublicParticipant(0, "甲", 2)));

        List<TeamOverviewPayload> samples = List.of(
                TeamOverviewPayload.context(12, 1, context),
                TeamOverviewPayload.roster(12, 2, roster),
                TeamOverviewPayload.vitals(12, 3, vitals),
                TeamOverviewPayload.result(12, 4, result));
        for (TeamOverviewPayload sample : samples) {
            assertEquals(sample, roundTrip(TeamOverviewPayload.STREAM_CODEC, sample));
        }
    }

    @Test
    void personalAllSectionsRoundTrip() {
        PersonalOverviewPayload original = new PersonalOverviewPayload(
                120.5D, 100.0D, 70.0D, 30.0D,
                new PersonalOverviewPayload.LobbyChoice(3, "GIFTED",
                        "烈日 · 增伤 15%", LobbyState.CONFIGURED),
                new PersonalOverviewPayload.TrialBuild(
                        List.of(new PersonalOverviewPayload.RouteRoom("entry", "接入大厅"),
                                new PersonalOverviewPayload.RouteRoom("vault", "封存库")),
                        "磐石 · 减伤 12%", List.of("血契 · 伤害 +50%"),
                        List.of("封存库 · 本局增伤 20%")),
                new PersonalOverviewPayload.PrivateResult(true, false, "通关", 3,
                        "GIFTED", "烈日 · 增伤 15%", List.of("血契 · 伤害 +50%"),
                        List.of("封存库 · 本局增伤 20%"),
                        List.of(new PersonalOverviewPayload.RouteRoom("entry", "接入大厅"))));
        assertEquals(original, roundTrip(PersonalOverviewPayload.STREAM_CODEC, original));
    }

    @Test
    void vitalsPreserveUnknownAndZero() {
        TeamOverviewPayload payload = TeamOverviewPayload.vitals(1, 2, List.of(
                new MemberVitals(0, 255, 255, 255, 0),
                new MemberVitals(1, 0, 0, 0, 0),
                new MemberVitals(2, 100, 1, 99, MemberVitals.SANITY_LOCKED)));
        TeamOverviewPayload decoded = roundTrip(TeamOverviewPayload.STREAM_CODEC, payload);
        assertEquals(payload, decoded);
        assertEquals(255, decoded.vitals().get(0).hpPct());
        assertEquals(0, decoded.vitals().get(1).hpPct());
        assertFalse(decoded.vitals().get(0).hpKnown());
        assertTrue(decoded.vitals().get(1).hpKnown());
    }

    @Test
    void ninetySixRosterAndVitalsEncodingIsCompact() {
        List<MemberIdentity> roster = new ArrayList<>();
        List<MemberVitals> vitals = new ArrayList<>();
        for (int i = 0; i < 96; i++) {
            UUID uuid = new UUID(0xE25L, i + 1L);
            roster.add(new MemberIdentity(i, uuid, "玩家" + i, i % 5, i % 6, i,
                    10 + i));
            int bits = switch (i % 8) {
                case 1 -> MemberVitals.CRITICAL_HP;
                case 2 -> MemberVitals.LOW_SANITY;
                case 3 -> MemberVitals.MONSTER;
                case 4 -> MemberVitals.DOWNED;
                case 5 -> MemberVitals.SPECTATOR;
                case 6 -> MemberVitals.DISCONNECTED;
                case 7 -> MemberVitals.SANITY_LOCKED;
                default -> 0;
            };
            int pct = i % 13 == 0 ? MemberVitals.UNKNOWN : (i * 7) % 101;
            vitals.add(new MemberVitals(i, pct, (i * 3) % 101, (i * 5) % 101, bits));
        }
        byte[] rosterBytes = encode(TeamOverviewPayload.STREAM_CODEC,
                TeamOverviewPayload.roster(77, 1, roster));
        byte[] vitalsBytes = encode(TeamOverviewPayload.STREAM_CODEC,
                TeamOverviewPayload.vitals(77, 2, vitals));
        System.out.println("VITALS_96_BYTES=" + vitalsBytes.length
                + " ROSTER_96_BYTES=" + rosterBytes.length);
        assertTrue(vitalsBytes.length <= 1200,
                "96 人 VITALS 必须 <= 1200 bytes，实际 " + vitalsBytes.length);
        assertTrue(vitalsBytes.length * 3 < rosterBytes.length,
                "VITALS 不得重发 UUID/姓名/名册");

        TeamOverviewPayload decoded = decode(TeamOverviewPayload.STREAM_CODEC, vitalsBytes);
        assertEquals(96, decoded.vitals().size());
        assertEquals(vitals, decoded.vitals());
    }

    @Test
    void oversizedRosterAndNameRejectedOnEncodeAndDecode() {
        List<MemberIdentity> tooMany = new ArrayList<>();
        for (int i = 0; i <= TeamOverviewPayload.MAX_ROSTER; i++) {
            tooMany.add(new MemberIdentity(i, new UUID(0L, i + 1L), "x", -1, 0, i, 0));
        }
        assertThrows(IllegalArgumentException.class, () -> encode(
                TeamOverviewPayload.STREAM_CODEC,
                TeamOverviewPayload.roster(1, 1, tooMany)));

        MemberIdentity longName = new MemberIdentity(0, U1, "x".repeat(
                TeamOverviewPayload.MAX_NAME_LENGTH + 1), -1, 0, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> encode(
                TeamOverviewPayload.STREAM_CODEC,
                TeamOverviewPayload.roster(1, 1, List.of(longName))));

        byte[] badCount = raw(buf -> {
            buf.writeVarInt(1);
            buf.writeVarInt(1);
            buf.writeVarInt(TeamOverviewPayload.Kind.ROSTER.ordinal());
            buf.writeVarInt(TeamOverviewPayload.MAX_ROSTER + 1);
        });
        assertThrows(DecoderException.class,
                () -> decode(TeamOverviewPayload.STREAM_CODEC, badCount));

        byte[] badName = raw(buf -> {
            buf.writeVarInt(1);
            buf.writeVarInt(1);
            buf.writeVarInt(TeamOverviewPayload.Kind.ROSTER.ordinal());
            buf.writeVarInt(1);
            buf.writeVarInt(0);
            buf.writeUUID(U1);
            buf.writeUtf("x".repeat(TeamOverviewPayload.MAX_NAME_LENGTH + 1), 512);
            buf.writeVarInt(-1);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
        });
        assertThrows(DecoderException.class,
                () -> decode(TeamOverviewPayload.STREAM_CODEC, badName));
    }

    @Test
    void unknownEnumsAndInvalidWireValuesRejected() {
        byte[] unknownKind = raw(buf -> {
            buf.writeVarInt(1);
            buf.writeVarInt(1);
            buf.writeVarInt(99);
        });
        assertThrows(DecoderException.class,
                () -> decode(TeamOverviewPayload.STREAM_CODEC, unknownKind));

        byte[] unknownScene = raw(buf -> {
            buf.writeVarInt(1);
            buf.writeVarInt(1);
            buf.writeVarInt(TeamOverviewPayload.Kind.CONTEXT.ordinal());
            buf.writeVarInt(0); // roomNumber
            buf.writeUtf("", 192); // roomId
            buf.writeUtf("", 384); // roomName
            buf.writeUtf("", 192); // phase
            buf.writeVarInt(99); // unknown scene
            buf.writeVarInt(0);
            buf.writeVarLong(0L);
            buf.writeBoolean(false);
        });
        assertThrows(DecoderException.class,
                () -> decode(TeamOverviewPayload.STREAM_CODEC, unknownScene));

        byte[] invalidPercent = raw(buf -> {
            buf.writeVarInt(1);
            buf.writeVarInt(1);
            buf.writeVarInt(TeamOverviewPayload.Kind.VITALS.ordinal());
            buf.writeVarInt(1);
            buf.writeVarInt(0);
            buf.writeByte(200); // invalid hp percent
            buf.writeByte(0);
            buf.writeByte(0);
            buf.writeVarInt(0);
        });
        assertThrows(DecoderException.class,
                () -> decode(TeamOverviewPayload.STREAM_CODEC, invalidPercent));

        byte[] unknownPersonalState = raw(buf -> {
            buf.writeDouble(100.0D);
            buf.writeDouble(100.0D);
            buf.writeDouble(70.0D);
            buf.writeDouble(30.0D);
            buf.writeVarInt(99);
        });
        assertThrows(DecoderException.class,
                () -> decode(PersonalOverviewPayload.STREAM_CODEC, unknownPersonalState));

        assertThrows(IllegalArgumentException.class,
                () -> new PersonalOverviewPayload.LobbyChoice(0, "COMMON", "",
                        LobbyState.READY));
    }

    @Test
    void publicPackageAndPayloadClassesHaveNoClientReferences() throws IOException {
        Path classes = Path.of("build", "classes", "java", "main");
        Path overview = classes.resolve("com").resolve("ew").resolve("ew").resolve("overview");
        assertTrue(Files.isDirectory(overview));
        List<Path> publicClasses;
        try (Stream<Path> walk = Files.walk(overview)) {
            publicClasses = walk.filter(path -> path.toString().endsWith(".class")).toList();
        }
        assertFalse(publicClasses.isEmpty());
        for (Path classFile : publicClasses) {
            assertNoClientReferences(classFile);
        }
        String[] payloadNames = {"OverviewSubscribePayload", "TeamOverviewPayload",
                "PersonalOverviewPayload"};
        for (String name : payloadNames) {
            Path directory = classes.resolve("com").resolve("ew").resolve("ew").resolve("net");
            List<Path> files;
            try (Stream<Path> list = Files.list(directory)) {
                files = list.filter(path -> path.getFileName().toString().startsWith(name + ".class")
                        || path.getFileName().toString().startsWith(name + "$")).toList();
            }
            assertFalse(files.isEmpty());
            for (Path classFile : files) {
                assertNoClientReferences(classFile);
            }
        }
    }

    private static void assertNoClientReferences(Path classFile) throws IOException {
        byte[] bytes = Files.readAllBytes(classFile);
        String constantPool = new String(bytes, StandardCharsets.ISO_8859_1);
        assertFalse(constantPool.contains("net/minecraft/client/"),
                classFile + " references Minecraft client classes");
        assertFalse(constantPool.contains("com/ew/ew/client/"),
                classFile + " references EW client classes");
    }

    @Test
    void teamPacketStructureContainsNoPrivateData() {
        assertNoPrivateComponents(TeamOverviewPayload.class);
        assertNoPrivateComponents(TeamOverviewPayload.Context.class);
        assertNoPrivateComponents(TeamOverviewPayload.Result.class);
        assertNoPrivateComponents(TeamOverviewPayload.PublicParticipant.class);
        assertNoPrivateComponents(TeamOverviewPayload.Kind.class);
    }

    private static void assertNoPrivateComponents(Class<?> type) {
        if (!type.isRecord()) {
            return;
        }
        for (RecordComponent component : type.getRecordComponents()) {
            String name = component.getName().toLowerCase();
            assertFalse(name.contains("fate") || name.contains("bless")
                            || name.contains("inventory") || name.contains("nbt")
                            || name.contains("private"),
                    type.getSimpleName() + "." + component.getName() + " leaks private data");
            assertNoPrivateComponents(component.getType());
        }
    }

    // ------------------------------------------------------------ codec helpers

    private static <T> T roundTrip(StreamCodec<RegistryFriendlyByteBuf, T> codec, T value) {
        return decode(codec, encode(codec, value));
    }

    private static <T> byte[] encode(StreamCodec<RegistryFriendlyByteBuf, T> codec, T value) {
        ByteBuf raw = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(raw, RegistryAccess.EMPTY);
            codec.encode(buf, value);
            byte[] out = new byte[buf.readableBytes()];
            buf.getBytes(buf.readerIndex(), out);
            return out;
        } finally {
            raw.release();
        }
    }

    private static <T> T decode(StreamCodec<RegistryFriendlyByteBuf, T> codec, byte[] bytes) {
        ByteBuf raw = Unpooled.wrappedBuffer(bytes);
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(raw, RegistryAccess.EMPTY);
            T value = codec.decode(buf);
            assertFalse(buf.isReadable(), "decoder did not consume all bytes");
            assertNotNull(value);
            return value;
        } finally {
            raw.release();
        }
    }

    private static byte[] raw(Consumer<RegistryFriendlyByteBuf> writer) {
        ByteBuf raw = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(raw, RegistryAccess.EMPTY);
            writer.accept(buf);
            byte[] out = new byte[buf.readableBytes()];
            buf.getBytes(buf.readerIndex(), out);
            return out;
        } finally {
            raw.release();
        }
    }
}
