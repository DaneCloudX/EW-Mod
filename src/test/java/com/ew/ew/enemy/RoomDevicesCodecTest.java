package com.ew.ew.enemy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ew.ew.net.RoomActionPayload;
import com.ew.ew.net.RoomDevicesPayload;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomPlan;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** S26.3 房间网络层：两个新 Payload 的流编解码往返 + 协议版本不被改动。 */
class RoomDevicesCodecTest {

    @Test
    void devicesPayloadRoundTripsAllFieldsIncludingFlagsAndEnergy() {
        RoomDevices r1 = RoomDevices.r1(true);
        r1.use(0, 12, 1.0D, 0.0D, 100L);
        r1.tick(101L, RoomDevices.TickInput.NONE);
        r1.act(0, RoomDevices.Action.SET_DESTROY, 1, 1.0D, 0.0D, 102L); // not a power array -> no-op
        RoomDevicesPayload one = new RoomDevicesPayload(RoomPlan.RoomKind.R1_OBSERVATION, r1.views());
        assertEquals(one, roundTrip(RoomDevicesPayload.STREAM_CODEC, one));
        assertEquals(RoomDevices.DeviceState.CHANNELING, one.devices().get(0).state());
        assertEquals(1, one.devices().get(0).interactionTicks());
        assertEquals(RoomDevices.FLAG_ANOMALY_CUE, one.devices().get(2).visualFlags());

        RoomDevices r2 = RoomDevices.r2(false);
        r2.act(0, RoomDevices.Action.SET_TRANSFER, 44, 0.0D, 0.0D, 200L);
        r2.tick(201L, RoomDevices.TickInput.NONE);
        r2.act(0, RoomDevices.Action.SET_DESTROY, 1, 0.0D, 0.0D, 202L);
        RoomDevicesPayload two = new RoomDevicesPayload(RoomPlan.RoomKind.R2_POWER, r2.views());
        RoomDevicesPayload back = roundTrip(RoomDevicesPayload.STREAM_CODEC, two);
        assertEquals(two, back);
        assertEquals(RoomDevices.DeviceState.POWER_TRANSFER, back.devices().get(0).state());
        assertEquals(44, back.devices().get(0).targetEntityId());
        assertTrue(back.devices().get(0).energyRatio() < 1.0F);
        assertTrue(back.devices().get(0).hasFlag(RoomDevices.FLAG_DESTROY_CONFIRM));
        assertEquals(RoomDevices.Action.SET_DESTROY.ordinal(), 4, "wire action ordinal stays frozen");
    }

    @Test
    void clearedPayloadIsAnEmptyLegacySnapshot() {
        RoomDevicesPayload cleared = RoomDevicesPayload.cleared();
        assertEquals(RoomPlan.RoomKind.LEGACY, cleared.roomKind());
        assertTrue(cleared.devices().isEmpty());
        assertEquals(cleared, roundTrip(RoomDevicesPayload.STREAM_CODEC, cleared));
        assertTrue(new RoomDevicesPayload(RoomPlan.RoomKind.R2_POWER, null).devices().isEmpty());
    }

    @Test
    void actionPayloadRoundTripsAndActionOrdinalLooksUpFrozenEnum() {
        for (RoomDevices.Action action : RoomDevices.Action.values()) {
            RoomActionPayload payload = new RoomActionPayload(2, action.ordinal());
            RoomActionPayload back = roundTrip(RoomActionPayload.STREAM_CODEC, payload);
            assertEquals(payload, back);
            assertEquals(action, back.action());
        }
        assertNull(new RoomActionPayload(0, -1).action());
        assertNull(new RoomActionPayload(0, 6).action());
        assertEquals(1, new RoomActionPayload(0, 1).actionOrdinal());
    }

    @Test
    void networkVersionStaysEighteenAndRegistersBothNewPayloadsAtTheEnd() throws IOException {
        String source = Files.readString(Path.of("src/main/java/com/ew/ew/net/EWNetwork.java"),
                StandardCharsets.UTF_8);
        assertTrue(source.contains("public static final String VERSION = \"18\""),
                "S26.3 must not bump EWNetwork.VERSION away from 18");
        assertTrue(source.contains("RoomDevicesPayload.TYPE"), "S2C room devices payload must be registered");
        assertTrue(source.contains("RoomActionPayload.TYPE"), "C2S room action payload must be registered");
        int overview = source.indexOf("PersonalOverviewPayload.TYPE");
        int roomDevices = source.indexOf("RoomDevicesPayload.TYPE");
        int roomAction = source.indexOf("RoomActionPayload.TYPE");
        assertTrue(overview >= 0 && roomDevices > overview && roomAction > overview,
                "new payloads are appended after the untouched S25 overview registrations");
    }

    // ------------------------------------------------------------ codec helpers

    private static <T> T roundTrip(StreamCodec<RegistryFriendlyByteBuf, T> codec, T value) {
        ByteBuf raw = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf out = new RegistryFriendlyByteBuf(raw, RegistryAccess.EMPTY);
            codec.encode(out, value);
            byte[] bytes = new byte[out.readableBytes()];
            out.getBytes(out.readerIndex(), bytes);

            ByteBuf in = Unpooled.wrappedBuffer(bytes);
            try {
                RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(in, RegistryAccess.EMPTY);
                T decoded = codec.decode(buf);
                assertNotNull(decoded);
                assertFalse(buf.isReadable(), "decoder did not consume every byte");
                return decoded;
            } finally {
                in.release();
            }
        } finally {
            raw.release();
        }
    }
}
