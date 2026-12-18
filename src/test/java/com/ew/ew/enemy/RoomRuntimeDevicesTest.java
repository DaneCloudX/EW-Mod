package com.ew.ew.enemy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.trial.TrialRun;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomDevices.Action;
import com.ew.ew.trial.room.RoomDevices.Ambush;
import com.ew.ew.trial.room.RoomDevices.DeviceState;
import com.ew.ew.trial.room.RoomDevices.DeviceType;
import com.ew.ew.trial.room.RoomDevices.DeviceView;
import com.ew.ew.trial.room.RoomDevices.Events;
import com.ew.ew.trial.room.RoomDevices.SupplyGrant;
import com.ew.ew.trial.room.RoomDevices.TickInput;
import com.ew.ew.trial.room.RoomPlan;
import com.ew.ew.trial.room.RoomRuntime;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * S26.3 房间逻辑全套单测（纯 Java，不需要 Minecraft 服务器）：
 * <ul>
 *   <li>{@link RoomPlan} 空间常数 / 站点映射 / 冻结锚点 / 种子布局；</li>
 *   <li>R1 两处观测装置 20 tick 读条、受伤 / 远离打断归零、双装置关闭触发一次性非清敌通关信号；</li>
 *   <li>R2 四态供能：HOLD 真回蓝延缓透支、CUT 归零、TRANSFER 有限储能归零自动 CUT、
 *       DESTROYED 二次确认 / 永久失效 / 一次性清空 MP 绝不动理智 / M2·M7 零蓝上限天然免疫；</li>
 *   <li>M12 真终端一次性补给；拟态正面触发 M1_DISGUISED 不重复；背面 ARM_BACK 后敌怪靠近触发 M1_FERAL。</li>
 * </ul>
 */
class RoomRuntimeDevicesTest {

    private static final long START = 10_000L;
    private static final double EPS = 1.0E-9D;

    // ============================================================ RoomPlan

    @Test
    void roomPlanFreezesSpaceBoundariesAndDefaultSpawn() {
        assertEquals(-15, RoomPlan.MIN_X);
        assertEquals(15, RoomPlan.MAX_X);
        assertEquals(-15, RoomPlan.MIN_Z);
        assertEquals(15, RoomPlan.MAX_Z);
        assertEquals(64, RoomPlan.FLOOR_Y);
        assertEquals(78, RoomPlan.CEILING_Y);
        assertEquals(-15, RoomPlan.NORTH_WALL_Z);
        assertEquals(15, RoomPlan.SOUTH_WALL_Z);

        assertEquals(31, RoomPlan.MAX_X - RoomPlan.MIN_X + 1, "31 blocks wide");
        assertEquals(31, RoomPlan.MAX_Z - RoomPlan.MIN_Z + 1, "31 blocks deep");
        assertEquals(15, RoomPlan.CEILING_Y - RoomPlan.FLOOR_Y + 1, "15 blocks tall");

        AABB clear = RoomPlan.clearBounds();
        assertEquals(new AABB(-16.0D, 63.0D, -16.0D, 17.0D, 80.0D, 17.0D), clear);
        assertEquals(-16.0D, clear.minX, 0.0D);
        assertEquals(63.0D, clear.minY, 0.0D);
        assertEquals(-16.0D, clear.minZ, 0.0D);
        assertEquals(17.0D, clear.maxX, 0.0D);
        assertEquals(80.0D, clear.maxY, 0.0D);
        assertEquals(17.0D, clear.maxZ, 0.0D);
        assertTrue(clear.contains(0.5D, 65.0D, 12.5D), "default spawn must be inside clear bounds");

        assertEquals(0.5D, RoomPlan.SPAWN_X, 0.0D);
        assertEquals(65.0D, RoomPlan.SPAWN_Y, 0.0D);
        assertEquals(12.5D, RoomPlan.SPAWN_Z, 0.0D);
        assertEquals(180.0F, RoomPlan.SPAWN_YAW, 0.0F);
        assertEquals(new AABB(-15.0D, 63.0D, -15.0D, 16.0D, 79.0D, 16.0D), RoomPlan.roomBounds(),
                "room body is nested inside clear bounds");
    }

    @Test
    void siteMappingFollowsTheS263Contract() {
        assertEquals(RoomPlan.RoomKind.R1_OBSERVATION, RoomPlan.forSite(TrialRun.Room.RELAY));
        assertEquals(RoomPlan.RoomKind.R2_POWER, RoomPlan.forSite(TrialRun.Room.VAULT));
        assertEquals(RoomPlan.RoomKind.R3_SILENT_WARD, RoomPlan.forSite(TrialRun.Room.INFIRMARY));
        assertEquals(RoomPlan.RoomKind.R5_PRAYER_HALL, RoomPlan.forSite(TrialRun.Room.NEST));
        for (TrialRun.Room legacy : List.of(TrialRun.Room.ENTRY,
                TrialRun.Room.CORE)) {
            assertEquals(RoomPlan.RoomKind.LEGACY, RoomPlan.forSite(legacy), legacy.name());
        }
        assertEquals(RoomPlan.RoomKind.R1_OBSERVATION, new RoomPlan.Spec(TrialRun.Room.RELAY, 7L).kind());
        assertEquals(RoomPlan.RoomKind.R2_POWER, new RoomPlan.Spec(TrialRun.Room.VAULT, 7L).kind());
        assertTrue(RoomPlan.usesDevices(RoomPlan.RoomKind.R1_OBSERVATION));
        assertTrue(RoomPlan.usesDevices(RoomPlan.RoomKind.R2_POWER));
        assertTrue(RoomPlan.usesDevices(RoomPlan.RoomKind.R3_SILENT_WARD));
        assertTrue(RoomPlan.usesDevices(RoomPlan.RoomKind.R5_PRAYER_HALL));
        assertTrue(RoomPlan.usesDevices(RoomPlan.RoomKind.EVENT_CHAMBER));
        assertFalse(RoomPlan.usesDevices(RoomPlan.RoomKind.LEGACY));
    }

    @Test
    void r1FrozenAnchorsMatchTheSpecification() {
        assertAnchor(RoomPlan.R1_OBSERVATION_A, -11, 69, -10, 2);
        assertAnchor(RoomPlan.R1_OBSERVATION_B, 11, 70, -10, 2);
        assertAnchor(RoomPlan.R1_TERMINAL, -7, 65, 5, 1);
        assertEquals(List.of(RoomPlan.R1_OBSERVATION_A, RoomPlan.R1_OBSERVATION_B), RoomPlan.R1_OBSERVATIONS);

        assertPlatform(RoomPlan.R1_LEFT_PLATFORM, -14, -7, -13, -6, 68);
        assertPlatform(RoomPlan.R1_RIGHT_PLATFORM, 7, 14, -13, -6, 69);

        assertPoint(RoomPlan.R1_ARCHER_LEFT, -9.5D, 69.0D, -7.5D);
        assertPoint(RoomPlan.R1_ARCHER_RIGHT, 9.5D, 70.0D, -7.5D);
        assertPoint(RoomPlan.R1_HEAVY, -2.5D, 65.0D, -2.5D);
        assertPoint(RoomPlan.R1_OPPORTUNIST, 3.5D, 65.0D, 1.5D);
        assertPoint(RoomPlan.R1_COVER_FRONT, 3.0D, 65.0D, 7.0D);
        assertPoint(RoomPlan.R1_COVER_MID, -3.0D, 65.0D, 1.0D);
        assertPoint(RoomPlan.R1_COVER_REAR, 1.0D, 65.0D, -5.0D);
        assertEquals(3, RoomPlan.R1_COVERS.size());
        assertTrue(RoomPlan.R1_LEFT_PLATFORM.contains(-11, -10), "observation A sits on the left platform");
        assertEquals(RoomPlan.R1_LEFT_PLATFORM.floorY() + 1, RoomPlan.R1_OBSERVATION_A.y());
        assertTrue(RoomPlan.R1_RIGHT_PLATFORM.contains(11, -10), "observation B sits on the right platform");
        assertEquals(RoomPlan.R1_RIGHT_PLATFORM.floorY() + 1, RoomPlan.R1_OBSERVATION_B.y());
    }

    @Test
    void r2FrozenAnchorsAndSpawnPointsMatchTheSpecification() {
        assertPoint(RoomPlan.R2_PEDESTAL_CENTER, 0.0D, 65.0D, 0.0D);
        assertAnchor(RoomPlan.R2_POWER_ARRAY, 0, 66, 0, 2);
        assertAnchor(RoomPlan.R2_TERMINAL_WEST, -9, 65, 2, 1);
        assertAnchor(RoomPlan.R2_TERMINAL_EAST, 9, 65, 2, 3);
        assertEquals(Set.of(RoomPlan.R2_PILLARS.get(0), RoomPlan.R2_PILLARS.get(1),
                        RoomPlan.R2_PILLARS.get(2), RoomPlan.R2_PILLARS.get(3)),
                Set.of(new RoomPlan.Point(8, 65, 8), new RoomPlan.Point(8, 65, -8),
                        new RoomPlan.Point(-8, 65, 8), new RoomPlan.Point(-8, 65, -8)));
        assertPoint(RoomPlan.R2_OVERDRAFT, -4.5D, 65.0D, -6.5D);
        assertPoint(RoomPlan.R2_CASTER, 4.5D, 65.0D, -6.5D);
        assertPoint(RoomPlan.R2_SUPPORT, 0.5D, 65.0D, -9.5D);

        List<RoomPlan.Spawn> r2 = RoomPlan.spawns(RoomPlan.RoomKind.R2_POWER);
        assertEquals(3, r2.size());
        assertEquals(Set.of(EnemyKind.M4_OVERDRAFT, EnemyKind.M4_CASTER, EnemyKind.M5_SUPPORT),
                Set.of(r2.get(0).kind(), r2.get(1).kind(), r2.get(2).kind()));
        assertEquals(new RoomPlan.Point(-4.5D, 65.0D, -6.5D), spawnOf(r2, EnemyKind.M4_OVERDRAFT).at());
        assertEquals(new RoomPlan.Point(4.5D, 65.0D, -6.5D), spawnOf(r2, EnemyKind.M4_CASTER).at());
        assertEquals(new RoomPlan.Point(0.5D, 65.0D, -9.5D), spawnOf(r2, EnemyKind.M5_SUPPORT).at());
    }

    @Test
    void r1SpawnPointsAreTheFrozenM7AndM2Layout() {
        List<RoomPlan.Spawn> r1 = RoomPlan.spawns(RoomPlan.RoomKind.R1_OBSERVATION);
        assertEquals(4, r1.size());
        long archers = r1.stream().filter(s -> s.kind() == EnemyKind.M7_ARCHER).count();
        assertEquals(2, archers, "two M7 archers (left / right platforms)");
        assertEquals(new RoomPlan.Point(-9.5D, 69.0D, -7.5D),
                spawnOf(r1, EnemyKind.M7_ARCHER).at());
        assertEquals(new RoomPlan.Point(-2.5D, 65.0D, -2.5D), spawnOf(r1, EnemyKind.M2_HEAVY).at());
        assertEquals(new RoomPlan.Point(3.5D, 65.0D, 1.5D), spawnOf(r1, EnemyKind.M2_OPPORTUNIST).at());
        // the second M7 is at (9.5, 70.0, -7.5) – right platform top.
        List<RoomPlan.Point> m7 = r1.stream().filter(s -> s.kind() == EnemyKind.M7_ARCHER)
                .map(RoomPlan.Spawn::at).toList();
        assertTrue(m7.contains(new RoomPlan.Point(9.5D, 70.0D, -7.5D)));
    }

    @Test
    void terminalSeedsAlwaysGiveExactlyOneRealAndOneMimicInR2() {
        boolean anyWestMimic = false;
        boolean anyEastMimic = false;
        for (long seed = 0; seed < 128; seed++) {
            List<RoomPlan.TerminalAnchor> ts = RoomPlan.terminals(RoomPlan.RoomKind.R2_POWER, seed);
            assertEquals(2, ts.size());
            assertTrue(ts.get(0).mimic() ^ ts.get(1).mimic(), "seed " + seed + " must be 1 real + 1 mimic");
            assertEquals(-9, ts.get(0).x());
            assertEquals(1, ts.get(0).facingOrdinal());
            assertEquals(9, ts.get(1).x());
            assertEquals(3, ts.get(1).facingOrdinal());
            if (ts.get(0).mimic()) {
                anyWestMimic = true;
            } else {
                anyEastMimic = true;
            }
            // deterministic: same seed -> same layout
            assertEquals(ts, RoomPlan.terminals(RoomPlan.RoomKind.R2_POWER, seed));
        }
        assertTrue(anyWestMimic && anyEastMimic, "both sides can be the mimic depending on the seed");

        List<RoomPlan.TerminalAnchor> r1 = RoomPlan.terminals(RoomPlan.RoomKind.R1_OBSERVATION, 42L);
        assertEquals(1, r1.size());
        assertEquals(-7, r1.get(0).x());
        assertEquals(65, r1.get(0).y());
        assertEquals(5, r1.get(0).z());
        assertEquals(1, r1.get(0).facingOrdinal());
        assertEquals(RoomPlan.r1TerminalIsMimic(42L), r1.get(0).mimic());
        assertTrue(RoomPlan.terminals(RoomPlan.RoomKind.LEGACY, 42L).isEmpty());
    }

    @Test
    void legacySpawnPointsStayInsideTheSharedRoom() {
        for (TrialRun.Room site : TrialRun.Room.values()) {
            for (RoomPlan.Point p : RoomPlan.legacySpawnPoints(site)) {
                assertTrue(RoomPlan.inside((int) Math.floor(p.x()), (int) p.y(), (int) Math.floor(p.z())),
                        site + " spawn " + p + " must be inside the 31x31x15 room");
            }
        }
        assertTrue(RoomPlan.legacySpawnPoints(TrialRun.Room.RELAY).isEmpty(),
                "RELAY is now handled by RoomRuntime");
        assertTrue(RoomPlan.legacySpawnPoints(TrialRun.Room.VAULT).isEmpty(),
                "VAULT is now handled by RoomRuntime");
        for (RoomPlan.Point p : RoomPlan.coreRoarSpawns()) {
            assertTrue(RoomPlan.inside((int) Math.floor(p.x()), (int) p.y(), (int) Math.floor(p.z())));
        }
    }

    // ============================================================ R1 observation

    @Test
    void observationTakesExactlyTwentyTicksThenDisables() {
        RoomDevices devices = RoomDevices.r1(false);
        assertEquals(DeviceState.ACTIVE, devices.view(0).state());
        assertEquals(RoomDevices.CHANNEL_TICKS, devices.view(0).durationTicks());
        assertNotNull(devices.view(0));
        assertEquals(DeviceType.R1_OBSERVATION, devices.view(0).type());

        Events start = devices.use(0, 7, 3.0D, 1.0D, START);
        assertTrue(start.isEmpty(), "starting a channel has no external effect yet");
        assertEquals(DeviceState.CHANNELING, devices.view(0).state());
        assertEquals(7, devices.view(0).targetEntityId());
        assertEquals(0, devices.view(0).interactionTicks());
        assertEquals(START, devices.view(0).stateStartTick());

        for (int i = 1; i <= 19; i++) {
            Events tick = devices.tick(START + i, TickInput.NONE);
            assertEquals(DeviceState.CHANNELING, devices.view(0).state(), "still channelling at tick " + i);
            assertEquals(i, devices.view(0).interactionTicks());
            assertTrue(tick.observationsCompleted().isEmpty());
            assertTrue(tick.allObservationDisabled() == false);
        }
        Events last = devices.tick(START + 20, TickInput.NONE);
        assertEquals(DeviceState.DISABLED, devices.view(0).state());
        assertEquals(RoomDevices.CHANNEL_TICKS, devices.view(0).interactionTicks());
        assertEquals(List.of(0), last.observationsCompleted());
        assertFalse(devices.allObservationDisabled(), "one of two devices is still ACTIVE");
        assertFalse(last.allObservationDisabled());

        // DISABLED is terminal: interaction is ignored and progress never restarts.
        assertTrue(devices.use(0, 7, 1.0D, 1.0D, START + 21).isEmpty());
        assertEquals(DeviceState.DISABLED, devices.view(0).state());
        devices.tick(START + 22, TickInput.NONE);
        assertEquals(DeviceState.DISABLED, devices.view(0).state());
    }

    @Test
    void observationRejectsInteractionBeyondStartRange() {
        RoomDevices devices = RoomDevices.r1(false);
        devices.use(0, 7, 3.81D, 0.0D, START);
        assertEquals(DeviceState.ACTIVE, devices.view(0).state(), "3.81 > 3.8 must be rejected");
        devices.use(0, 7, Double.NaN, 0.0D, START);
        assertEquals(DeviceState.ACTIVE, devices.view(0).state(), "NaN distance must be rejected");
        devices.use(0, 7, -1.0D, 0.0D, START);
        assertEquals(DeviceState.ACTIVE, devices.view(0).state(), "negative distance must be rejected");

        devices.use(0, 7, 3.8D, 0.0D, START);
        assertEquals(DeviceState.CHANNELING, devices.view(0).state(), "3.8 is inclusive");
    }

    @Test
    void takingDamageInterruptsChannelAndResetsProgressToZero() {
        RoomDevices devices = RoomDevices.r1(false);
        devices.use(0, 11, 1.0D, 0.0D, START);
        for (int i = 1; i <= 5; i++) {
            devices.tick(START + i, TickInput.NONE);
        }
        assertEquals(5, devices.view(0).interactionTicks());

        assertEquals(1, devices.interruptChannel(11));
        assertEquals(DeviceState.ACTIVE, devices.view(0).state());
        assertEquals(0, devices.view(0).interactionTicks(), "progress must reset to zero");
        assertEquals(0, devices.view(0).targetEntityId());
        assertEquals(0, devices.interruptChannel(11), "second interrupt has nothing to do");

        for (int i = 0; i < 30; i++) {
            devices.tick(START + 6 + i, TickInput.NONE);
        }
        assertEquals(DeviceState.ACTIVE, devices.view(0).state(), "no progress without a fresh interaction");
        assertEquals(0, devices.view(0).interactionTicks());

        // A fresh channel after the interruption still takes the full 20 ticks again.
        devices.use(0, 11, 1.0D, 0.0D, START + 100);
        assertEquals(DeviceState.CHANNELING, devices.view(0).state());
        for (int i = 1; i <= 19; i++) {
            devices.tick(START + 100 + i, TickInput.NONE);
        }
        assertEquals(DeviceState.CHANNELING, devices.view(0).state());
        devices.tick(START + 120, TickInput.NONE);
        assertEquals(DeviceState.DISABLED, devices.view(0).state());
    }

    @Test
    void damageOnlyInterruptsTheHurtPlayersChannel() {
        RoomDevices devices = RoomDevices.r1(false);
        devices.use(0, 5, 1.0D, 0.0D, START);
        devices.use(1, 6, 1.0D, 0.0D, START);
        devices.tick(START + 1, TickInput.NONE);

        assertEquals(1, devices.interruptChannel(5));
        assertEquals(DeviceState.ACTIVE, devices.view(0).state());
        assertEquals(DeviceState.CHANNELING, devices.view(1).state(), "other player's channel is untouched");
        assertEquals(1, devices.view(1).interactionTicks());
    }

    @Test
    void leavingKeepRangeOrDisappearingInterruptsAndResets() {
        RoomDevices devices = RoomDevices.r1(false);
        devices.use(0, 3, 3.0D, 0.0D, START);
        // <= 4.0 is allowed while channelling.
        devices.tick(START + 1, channelInput(4.0D));
        assertEquals(DeviceState.CHANNELING, devices.view(0).state());
        assertEquals(1, devices.view(0).interactionTicks());
        // > 4.0 immediately aborts and zeroes progress.
        devices.tick(START + 2, channelInput(4.001D));
        assertEquals(DeviceState.ACTIVE, devices.view(0).state());
        assertEquals(0, devices.view(0).interactionTicks());
        assertEquals(0, devices.view(0).targetEntityId());

        // Player gone (NaN) aborts as well.
        devices.use(0, 3, 3.0D, 0.0D, START + 3);
        devices.tick(START + 4, channelInput(Double.NaN));
        assertEquals(DeviceState.ACTIVE, devices.view(0).state());
        assertEquals(0, devices.view(0).interactionTicks());
    }

    @Test
    void bothObservationsDisabledSignalsOneShotAndStaysGloballyDisabled() {
        RoomDevices devices = RoomDevices.r1(false);
        devices.use(0, 20, 2.0D, 0.0D, START);
        devices.use(1, 21, 2.0D, 0.0D, START);

        for (int i = 1; i <= 19; i++) {
            Events e = devices.tick(START + i, TickInput.NONE);
            assertTrue(e.observationsCompleted().isEmpty());
            assertFalse(e.allObservationDisabled());
            assertFalse(devices.allObservationDisabled());
        }
        Events both = devices.tick(START + 20, TickInput.NONE);
        assertEquals(List.of(0, 1), both.observationsCompleted());
        assertTrue(both.allObservationDisabled(), "the all-disabled signal fires exactly on the transition tick");
        assertTrue(devices.allObservationDisabled());

        Events after = devices.tick(START + 21, TickInput.NONE);
        assertFalse(after.allObservationDisabled(), "the signal is one-shot");
        assertTrue(devices.allObservationDisabled(), "but the query stays true forever");
        assertTrue(after.isEmpty());
    }

    @Test
    void nonKillClearSignalIsOneShot() {
        // R1: both observations disabled -> clear even though enemies are still alive.
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R1_OBSERVATION,
                true, false, false), "all observations disabled clears without killing");
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R1_OBSERVATION,
                true, false, true), "already cleared -> no second signal");
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R1_OBSERVATION,
                false, false, false), "observation still active and enemies alive -> no clear");
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R1_OBSERVATION,
                false, true, false), "R1 can also clear by killing everything");

        // R2 ignores the observation flag entirely; it clears by killing the wave.
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R2_POWER, true, false, false));
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R2_POWER, false, true, false));
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R2_POWER, false, true, true));

        // Simulate a runtime-style latch loop: signal is returned exactly once.
        boolean cleared = false;
        int signals = 0;
        for (int tick = 0; tick < 6; tick++) {
            if (RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R1_OBSERVATION, true, false, cleared)) {
                signals++;
                cleared = true;
            }
        }
        assertEquals(1, signals);
        assertTrue(cleared);
    }

    @Test
    void hitBoxSizesAreTwoByTwoByThreeAndThreeByThreeByFour() {
        RoomDevices r1 = RoomDevices.r1(false);
        AABB observation = RoomRuntime.hitBox(r1.view(0));
        assertEquals(2.0D, observation.getXsize(), EPS);
        assertEquals(3.0D, observation.getYsize(), EPS);
        assertEquals(2.0D, observation.getZsize(), EPS);
        assertEquals(-12.0D, observation.minX, EPS);
        assertEquals(68.0D, observation.minY, EPS);
        assertEquals(-11.0D, observation.minZ, EPS);
        assertTrue(observation.contains(-11.5D, 69.5D, -10.5D), "anchor block centre is inside");
        assertFalse(observation.contains(-9.5D, 69.5D, -10.5D), "block to the east is outside");

        AABB terminal = RoomRuntime.hitBox(r1.view(2));
        assertEquals(2.0D, terminal.getXsize(), EPS);
        assertEquals(3.0D, terminal.getYsize(), EPS);
        assertEquals(2.0D, terminal.getZsize(), EPS);

        RoomDevices r2 = RoomDevices.r2(false);
        AABB power = RoomRuntime.hitBox(r2.view(0));
        assertEquals(3.0D, power.getXsize(), EPS);
        assertEquals(4.0D, power.getYsize(), EPS);
        assertEquals(3.0D, power.getZsize(), EPS);
        assertEquals(-1.0D, power.minX, EPS);
        assertEquals(65.0D, power.minY, EPS);
        assertEquals(-1.0D, power.minZ, EPS);
        assertTrue(power.contains(0.5D, 66.5D, 0.5D));
    }

    // ============================================================ R2 power array

    @Test
    void powerArrayStartsHoldWithFullReserveAndGrantsManaEveryTick() {
        RoomDevices devices = RoomDevices.r2(false);
        DeviceView power = devices.view(0);
        assertEquals(DeviceType.R2_POWER_ARRAY, power.type());
        assertEquals(DeviceState.POWER_HOLD, power.state());
        assertEquals(1.0F, power.energyRatio(), 1.0E-6F);
        assertEquals(0, power.interactionTicks());
        assertEquals(0, power.durationTicks());
        assertEquals(0, power.targetEntityId());

        Events first = devices.tick(START, TickInput.NONE);
        assertEquals(RoomDevices.ENEMY_MANA_PER_TICK, first.enemyManaPerEnemy(), EPS);
        assertEquals(1.5D, first.enemyManaPerEnemy(), EPS, "30 MP/s = 1.5 per tick");
        assertEquals(0.0D, first.playerManaGrant(), 0.0D);
        assertEquals(0, first.observationsCompleted().size());
        assertFalse(first.shatterDrainEnemyMana());

        Events second = devices.tick(START + 1, TickInput.NONE);
        assertEquals(1.5D, second.enemyManaPerEnemy(), EPS, "HOLD keeps producing every tick");
        assertEquals(1.0F, devices.view(0).energyRatio(), 1.0E-6F, "HOLD does not drain the reserve");
    }

    @Test
    void holdSupplyReallyDelaysOverdraftUsingTheEnemyVitalsFormula() {
        EnemyProfile.Entry profile = EnemyProfile.of(EnemyKind.M4_OVERDRAFT);
        // Baseline: 30 MP start, a 70-MP cast leaves a 40 gap -> 4.0 sanity.
        EnemyVitals baseline = EnemyVitals.forProfile(profile);
        EnemyVitals.CastQuote baselineQuote = baseline.quote(profile.castManaCost(), 1, true);
        assertTrue(baselineQuote.allowed());
        assertEquals(40.0D, baselineQuote.gap(), EPS);
        assertEquals(4.0D, baselineQuote.sanityCost(), EPS);

        // With POWER_HOLD the runtime calls vitals().addMana(1.5) each tick: 20 ticks = +30 MP.
        EnemyVitals supplied = EnemyVitals.forProfile(profile);
        for (int tick = 0; tick < 20; tick++) {
            supplied.addMana(RoomDevices.ENEMY_MANA_PER_TICK);
        }
        assertEquals(60.0D, supplied.mana(), EPS);
        EnemyVitals.CastQuote suppliedQuote = supplied.quote(profile.castManaCost(), 1, true);
        assertTrue(suppliedQuote.allowed());
        assertEquals(10.0D, suppliedQuote.gap(), EPS, "the 30 MP supply shrinks the overdraft gap");
        assertEquals(1.0D, suppliedQuote.sanityCost(), EPS);
        assertTrue(suppliedQuote.sanityCost() < baselineQuote.sanityCost());
    }

    @Test
    void setCutStopsAllEnemyManaAndReturnsToBaselineConsumption() {
        RoomDevices devices = RoomDevices.r2(false);
        devices.act(0, Action.SET_CUT, 5, 0.0D, 0.0D, START);
        assertEquals(DeviceState.POWER_CUT, devices.view(0).state());
        for (int i = 0; i < 20; i++) {
            Events e = devices.tick(START + 1 + i, TickInput.NONE);
            assertEquals(0.0D, e.enemyManaPerEnemy(), 0.0D, "CUT supplies 0 MP/tick");
            assertEquals(0.0D, e.playerManaGrant(), 0.0D);
        }
        assertEquals(DeviceState.POWER_CUT, devices.view(0).state());
        assertEquals(1.0F, devices.view(0).energyRatio(), 1.0E-6F, "CUT does not touch the reserve");

        // Baseline consumption: without supply the same 70-MP cast still costs 4.0 sanity.
        EnemyProfile.Entry profile = EnemyProfile.of(EnemyKind.M4_OVERDRAFT);
        EnemyVitals vitals = EnemyVitals.forProfile(profile);
        EnemyVitals.CastQuote quote = vitals.quote(profile.castManaCost(), 1, true);
        assertEquals(4.0D, quote.sanityCost(), EPS);
    }

    @Test
    void setTransferDrainsLimitedReserveThenAutoSwitchesToCut() {
        RoomDevices devices = RoomDevices.r2(false);
        devices.act(0, Action.SET_TRANSFER, 42, 0.0D, 0.0D, START);
        assertEquals(DeviceState.POWER_TRANSFER, devices.view(0).state());
        assertEquals(42, devices.view(0).targetEntityId(), "targetEntityId = beneficiary player id");
        assertEquals(1.0F, devices.view(0).energyRatio(), 1.0E-6F);
        assertEquals(RoomDevices.RESERVE_MAX, 120.0D, 0.0D);

        double total = 0.0D;
        for (int i = 0; i < 80; i++) {
            Events e = devices.tick(START + 1 + i, TickInput.NONE);
            assertEquals(1.5D, e.playerManaGrant(), EPS, "transfer tick " + i);
            assertEquals(42, e.playerManaTargetId());
            assertEquals(0.0D, e.enemyManaPerEnemy(), 0.0D, "TRANSFER does not also feed enemies");
            if (i < 79) {
                assertEquals(DeviceState.POWER_TRANSFER, devices.view(0).state());
            }
            total += e.playerManaGrant();
            if (i == 39) {
                assertEquals(0.5F, devices.view(0).energyRatio(), 1.0E-5F, "half of 120 remains after 40 ticks");
            }
        }
        assertEquals(RoomDevices.RESERVE_MAX, total, EPS, "exactly the full finite reserve is transferred");
        assertEquals(0.0F, devices.view(0).energyRatio(), 1.0E-6F);
        assertEquals(DeviceState.POWER_CUT, devices.view(0).state(), "reserve == 0 auto-switches to CUT");

        Events after = devices.tick(START + 100, TickInput.NONE);
        assertEquals(0.0D, after.playerManaGrant(), 0.0D);
        assertEquals(-1, after.playerManaTargetId(), "no beneficiary when nothing is granted");
        assertEquals(DeviceState.POWER_CUT, devices.view(0).state());
    }

    @Test
    void settingTransferWithEmptyReserveFallsIntoCutAndGrantsNothing() {
        RoomDevices devices = RoomDevices.r2(false);
        devices.act(0, Action.SET_TRANSFER, 9, 0.0D, 0.0D, START);
        for (int i = 0; i < 80; i++) {
            devices.tick(START + 1 + i, TickInput.NONE);
        }
        assertEquals(DeviceState.POWER_CUT, devices.view(0).state());

        devices.act(0, Action.SET_TRANSFER, 9, 0.0D, 0.0D, START + 200);
        assertEquals(DeviceState.POWER_CUT, devices.view(0).state(), "no reserve -> straight back to CUT");
        Events e = devices.tick(START + 201, TickInput.NONE);
        assertEquals(0.0D, e.playerManaGrant(), 0.0D);
    }

    @Test
    void plainInteractCyclesHoldCutTransferHold() {
        RoomDevices devices = RoomDevices.r2(false);
        assertEquals(DeviceState.POWER_HOLD, devices.view(0).state());

        devices.use(0, 50, 1.0D, 0.0D, START);
        assertEquals(DeviceState.POWER_CUT, devices.view(0).state());
        devices.use(0, 50, 1.0D, 0.0D, START);
        assertEquals(DeviceState.POWER_TRANSFER, devices.view(0).state());
        assertEquals(50, devices.view(0).targetEntityId());
        devices.use(0, 50, 1.0D, 0.0D, START);
        assertEquals(DeviceState.POWER_HOLD, devices.view(0).state(), "HOLD -> CUT -> TRANSFER -> HOLD");
        assertEquals(0, devices.view(0).targetEntityId());
        assertEquals(1.0F, devices.view(0).energyRatio(), 1.0E-6F, "cycling without ticks never drains reserve");
    }

    @Test
    void nonPowerDevicesIgnorePowerActions() {
        RoomDevices devices = RoomDevices.r1(false);
        devices.act(0, Action.SET_DESTROY, 1, 0.0D, 0.0D, START);
        devices.act(0, Action.SET_CUT, 1, 0.0D, 0.0D, START + 1);
        devices.act(0, Action.SET_TRANSFER, 1, 0.0D, 0.0D, START + 2);
        devices.act(0, Action.SET_HOLD, 1, 0.0D, 0.0D, START + 3);
        assertEquals(DeviceState.ACTIVE, devices.view(0).state(), "observation devices ignore power actions");
        assertFalse(devices.view(0).hasFlag(RoomDevices.FLAG_DESTROY_CONFIRM));
    }

    @Test
    void setDestroyNeedsASecondCallWithinSixtyTicks() {
        RoomDevices devices = RoomDevices.r2(false);
        Events first = devices.act(0, Action.SET_DESTROY, 1, 0.0D, 0.0D, START);
        assertTrue(first.isEmpty());
        assertEquals(DeviceState.POWER_HOLD, devices.view(0).state(), "first SET_DESTROY only arms the confirmation");
        assertTrue(devices.view(0).hasFlag(RoomDevices.FLAG_DESTROY_CONFIRM));

        // While confirmed, the array still runs normally.
        Events during = devices.tick(START + 1, TickInput.NONE);
        assertEquals(1.5D, during.enemyManaPerEnemy(), EPS);
        assertFalse(during.shatterDrainEnemyMana());

        // Second SET_DESTROY at +60 is still inside the window (inclusive).
        Events second = devices.act(0, Action.SET_DESTROY, 1, 0.0D, 0.0D, START + 60);
        assertTrue(second.isEmpty(), "the shatter is reported by the next tick, not by the action call");
        assertEquals(DeviceState.POWER_DESTROYED, devices.view(0).state());
        assertFalse(devices.view(0).hasFlag(RoomDevices.FLAG_DESTROY_CONFIRM));
        assertEquals(0.0F, devices.view(0).energyRatio(), 1.0E-6F);

        Events shatter = devices.tick(START + 61, TickInput.NONE);
        assertTrue(shatter.shatterDrainEnemyMana(), "entering POWER_DESTROYED drains enemy mana once on the next tick");
        assertEquals(0.0D, shatter.enemyManaPerEnemy(), 0.0D);
        assertFalse(devices.tick(START + 62, TickInput.NONE).shatterDrainEnemyMana(), "shatter is one-shot");
        assertFalse(devices.tick(START + 63, TickInput.NONE).shatterDrainEnemyMana());
    }

    @Test
    void destroyConfirmationExpiresAfterSixtyTicksAndMustBeRepeated() {
        RoomDevices devices = RoomDevices.r2(false);
        devices.act(0, Action.SET_DESTROY, 1, 0.0D, 0.0D, START);
        assertTrue(devices.view(0).hasFlag(RoomDevices.FLAG_DESTROY_CONFIRM));

        // At +61 ticks the confirmation has expired (the tick clears the flag).
        devices.tick(START + 61, TickInput.NONE);
        assertFalse(devices.view(0).hasFlag(RoomDevices.FLAG_DESTROY_CONFIRM));
        assertEquals(DeviceState.POWER_HOLD, devices.view(0).state());

        // A late SET_DESTROY only re-arms confirmation, never destroys immediately.
        devices.act(0, Action.SET_DESTROY, 1, 0.0D, 0.0D, START + 61);
        assertEquals(DeviceState.POWER_HOLD, devices.view(0).state());
        assertTrue(devices.view(0).hasFlag(RoomDevices.FLAG_DESTROY_CONFIRM));

        // A different action cancels the pending confirmation.
        devices.act(0, Action.SET_CUT, 1, 0.0D, 0.0D, START + 62);
        assertFalse(devices.view(0).hasFlag(RoomDevices.FLAG_DESTROY_CONFIRM));
        devices.act(0, Action.SET_DESTROY, 1, 0.0D, 0.0D, START + 63);
        assertEquals(DeviceState.POWER_CUT, devices.view(0).state(), "first destroy after a state change is only confirmation");
        devices.act(0, Action.SET_DESTROY, 1, 0.0D, 0.0D, START + 80);
        assertEquals(DeviceState.POWER_DESTROYED, devices.view(0).state());
    }

    @Test
    void destroyedArrayIsPermanentAndDisablesEverything() {
        RoomDevices devices = RoomDevices.r2(false);
        devices.act(0, Action.SET_DESTROY, 1, 0.0D, 0.0D, START);
        devices.act(0, Action.SET_DESTROY, 1, 0.0D, 0.0D, START + 1);
        assertEquals(DeviceState.POWER_DESTROYED, devices.view(0).state());
        assertTrue(devices.tick(START + 2, TickInput.NONE).shatterDrainEnemyMana());

        long now = START + 10;
        devices.use(0, 3, 1.0D, 0.0D, now);
        devices.act(0, Action.SET_HOLD, 3, 1.0D, 0.0D, now + 1);
        devices.act(0, Action.SET_CUT, 3, 1.0D, 0.0D, now + 2);
        devices.act(0, Action.SET_TRANSFER, 3, 1.0D, 0.0D, now + 3);
        devices.act(0, Action.SET_DESTROY, 3, 1.0D, 0.0D, now + 4);
        devices.act(0, Action.SET_DESTROY, 3, 1.0D, 0.0D, now + 5);
        assertEquals(DeviceState.POWER_DESTROYED, devices.view(0).state(), "cannot ever leave POWER_DESTROYED");
        assertEquals(0.0F, devices.view(0).energyRatio(), 1.0E-6F);
        assertEquals(0, devices.view(0).targetEntityId());

        for (int i = 0; i < 10; i++) {
            Events e = devices.tick(now + 10 + i, TickInput.NONE);
            assertEquals(0.0D, e.enemyManaPerEnemy(), 0.0D, "destroyed array never supplies mana again");
            assertEquals(0.0D, e.playerManaGrant(), 0.0D);
            assertFalse(e.shatterDrainEnemyMana(), "shatter only once");
        }
        assertEquals(DeviceState.POWER_DESTROYED, devices.view(0).state());
    }

    @Test
    void shatterZeroesCurrentManaViaRestoreWithoutTouchingSanityOrMutation() {
        EnemyProfile.Entry profile = EnemyProfile.of(EnemyKind.M4_OVERDRAFT);
        EnemyVitals vitals = EnemyVitals.forProfile(profile);
        // Spend 70 from 30 MP: overdraft gap 40 -> sanity 100 - 4 = 96 (still not mutated).
        EnemyVitals.CastQuote quote = vitals.cast(profile.castManaCost(), 1, true);
        assertTrue(quote.allowed());
        assertEquals(0.0D, vitals.mana(), EPS);
        assertEquals(96.0D, vitals.sanity(), EPS);
        assertFalse(vitals.isMutated());

        // HOLD refills some MP again.
        for (int i = 0; i < 10; i++) {
            vitals.addMana(RoomDevices.ENEMY_MANA_PER_TICK);
        }
        assertEquals(15.0D, vitals.mana(), EPS);

        double sanityBefore = vitals.sanity();
        boolean mutatedBefore = vitals.isMutated();
        // The runtime's one-time shatter payload: exactly this restore call.
        vitals.restore(0.0D, vitals.sanity(), vitals.isMutated());
        assertEquals(0.0D, vitals.mana(), EPS, "current MP is zeroed once");
        assertEquals(sanityBefore, vitals.sanity(), 0.0D, "sanity must be bit-for-bit untouched");
        assertEquals(mutatedBefore, vitals.isMutated(), "mutation flag must be untouched");
        assertEquals(96.0D, vitals.sanity(), EPS);

        // And a zero-mana automaton has no MP to drain, while its sanity also stays intact.
        for (EnemyKind kind : List.of(EnemyKind.M2_HEAVY, EnemyKind.M2_OPPORTUNIST, EnemyKind.M7_ARCHER)) {
            EnemyVitals automaton = EnemyVitals.forProfile(EnemyProfile.of(kind));
            assertEquals(0.0D, automaton.manaMax(), EPS, kind.name());
            for (int i = 0; i < 100; i++) {
                automaton.addMana(RoomDevices.ENEMY_MANA_PER_TICK);
            }
            assertEquals(0.0D, automaton.mana(), EPS, kind.name() + " must ignore addMana (manaMax = 0)");
            double s = automaton.sanity();
            automaton.restore(0.0D, automaton.sanity(), automaton.isMutated());
            assertEquals(0.0D, automaton.mana(), EPS);
            assertEquals(s, automaton.sanity(), 0.0D);
            assertEquals(100.0D, s, EPS);
        }
    }

    @Test
    void M4CasterAndOverdraftProfilesHavePositiveManaWhileM2AndM7StayZero() {
        assertTrue(EnemyProfile.of(EnemyKind.M4_CASTER).manaMax() > 0.0D);
        assertTrue(EnemyProfile.of(EnemyKind.M4_OVERDRAFT).manaMax() > 0.0D);
        for (EnemyKind kind : List.of(EnemyKind.M2_HEAVY, EnemyKind.M2_OPPORTUNIST, EnemyKind.M7_ARCHER)) {
            assertEquals(0.0D, EnemyProfile.of(kind).manaMax(), EPS, kind.name());
        }
    }

    // ============================================================ M12 terminals

    @Test
    void realTerminalGivesSupplyExactlyOnce() {
        RoomDevices devices = RoomDevices.r1(false); // terminal = real
        DeviceView terminal = devices.view(2);
        assertEquals(DeviceType.M12_TERMINAL, terminal.type());
        assertEquals(DeviceState.TERMINAL_IDLE, terminal.state());
        assertEquals(0, terminal.visualFlags(), "a real terminal exposes no anomaly cue");

        Events first = devices.use(2, 77, 1.0D, 1.0D, START);
        assertEquals(List.of(new SupplyGrant(2, 77)), first.supplies());
        assertEquals(DeviceState.TERMINAL_USED, devices.view(2).state());
        assertEquals(RoomDevices.SUPPLY_MANA, 25.0D, 0.0D);
        assertEquals(RoomDevices.SUPPLY_HEALTH, 4.0F, 0.0F);

        Events second = devices.use(2, 77, 1.0D, 1.0D, START + 1);
        assertTrue(second.isEmpty(), "a used terminal can never be farmed again");
        assertEquals(DeviceState.TERMINAL_USED, devices.view(2).state());
        // Clicking from the back does nothing further either.
        assertTrue(devices.use(2, 78, 1.0D, -1.0D, START + 2).isEmpty());

        // A real terminal is usable from the back the first time too.
        RoomDevices fresh = RoomDevices.r1(false);
        Events fromBack = fresh.use(2, 78, 1.0D, -1.0D, START);
        assertEquals(1, fromBack.supplies().size());
        assertEquals(DeviceState.TERMINAL_USED, fresh.view(2).state());
    }

    @Test
    void mimicFrontImmediatelyTriggersOneDisguisedAmbush() {
        RoomDevices devices = RoomDevices.r2(true); // west terminal (id 1) is the mimic
        DeviceView mimic = devices.view(1);
        assertEquals(DeviceType.M12_TERMINAL, mimic.type());
        assertEquals(DeviceState.TERMINAL_IDLE, mimic.state());
        assertEquals(RoomDevices.FLAG_ANOMALY_CUE, mimic.visualFlags(),
                "the view exposes only the public anomaly cue");
        assertEquals(0, devices.view(2).visualFlags(), "the real east terminal has no cue");

        Events trigger = devices.use(1, 99, 1.0D, 1.0D, START);
        assertTrue(trigger.supplies().isEmpty(), "a mimic never gives supply");
        assertEquals(1, trigger.ambushes().size());
        Ambush ambush = trigger.ambushes().get(0);
        assertEquals(1, ambush.deviceId());
        assertEquals(EnemyKind.M1_DISGUISED, ambush.kind());
        assertEquals(-9, ambush.x());
        assertEquals(65, ambush.y());
        assertEquals(2, ambush.z());
        assertTrue(ambush.provoked(), "SpawnAmbush(..., M1_DISGUISED, provoked=true)");
        assertEquals(DeviceState.TERMINAL_TRIGGERED, devices.view(1).state());

        Events again = devices.use(1, 99, 1.0D, 1.0D, START + 1);
        assertTrue(again.isEmpty(), "the mimic ambush must never repeat");
        assertTrue(devices.tick(START + 2, TickInput.NONE).ambushes().isEmpty());
    }

    @Test
    void mimicBackArmsThenNearbyEnemyTriggersOneFeralAmbush() {
        RoomDevices devices = RoomDevices.r2(true);
        Events armed = devices.use(1, 99, 1.0D, -0.5D, START);
        assertTrue(armed.isEmpty(), "arming must not attack the player");
        assertEquals(DeviceState.TERMINAL_ARMED, devices.view(1).state());

        // An enemy at 3.21 blocks is still outside the 3.2 trigger radius.
        Events notYet = devices.tick(START + 1, enemyDistanceInput(1, 3.21D));
        assertTrue(notYet.ambushes().isEmpty());
        assertEquals(DeviceState.TERMINAL_ARMED, devices.view(1).state());

        // Exactly 3.2 blocks triggers the feral ambush, once.
        Events boom = devices.tick(START + 2, enemyDistanceInput(1, 3.2D));
        assertEquals(1, boom.ambushes().size());
        Ambush ambush = boom.ambushes().get(0);
        assertEquals(EnemyKind.M1_FERAL, ambush.kind());
        assertTrue(ambush.provoked());
        assertEquals(1, ambush.deviceId());
        assertEquals(DeviceState.TERMINAL_TRIGGERED, devices.view(1).state());

        Events later = devices.tick(START + 3, enemyDistanceInput(1, 0.0D));
        assertTrue(later.ambushes().isEmpty(), "armed trap triggers exactly once");
        assertEquals(DeviceState.TERMINAL_TRIGGERED, devices.view(1).state());

        // A front click on an already armed terminal does nothing (and does not attack the player).
        assertTrue(devices.use(1, 99, 1.0D, 1.0D, START + 4).isEmpty());
        assertEquals(DeviceState.TERMINAL_TRIGGERED, devices.view(1).state());
    }

    @Test
    void armBackRequiresBackSideAndOnlyWorksOnAnIdleMimic() {
        RoomDevices devices = RoomDevices.r2(true);
        // Front / side (dot >= -0.25) cannot arm — but a front interact would trigger,
        // so use the explicit ARM_BACK action for the side test.
        devices.act(1, Action.ARM_BACK, 99, 1.0D, 0.0D, START);
        assertEquals(DeviceState.TERMINAL_IDLE, devices.view(1).state(), "dot 0 is not the back");
        devices.act(1, Action.ARM_BACK, 99, 1.0D, -0.25D, START);
        assertEquals(DeviceState.TERMINAL_IDLE, devices.view(1).state(), "-0.25 is the boundary, not < -0.25");
        devices.act(1, Action.ARM_BACK, 99, 1.0D, -0.26D, START);
        assertEquals(DeviceState.TERMINAL_ARMED, devices.view(1).state());

        // The explicit ARM_BACK action is also accepted through the unified act() entry.
        RoomDevices devices2 = RoomDevices.r2(false); // id 2 is the mimic here
        devices2.act(2, Action.ARM_BACK, 5, 1.0D, -0.9D, START + 9);
        assertEquals(DeviceState.TERMINAL_ARMED, devices2.view(2).state());
        assertEquals(START + 9, devices2.view(2).stateStartTick());

        // A real terminal can never be armed.
        RoomDevices real = RoomDevices.r2(false);
        real.act(1, Action.ARM_BACK, 5, 1.0D, -1.0D, START);
        assertEquals(DeviceState.TERMINAL_IDLE, real.view(1).state());
        // Nor can a real terminal be armed through a back-side use.
        real.use(1, 5, 1.0D, -1.0D, START);
        assertEquals(DeviceState.TERMINAL_USED, real.view(1).state(), "real terminal back click = supply");
    }

    @Test
    void terminalAlarmOnlyFiresAtOrBelowThreePointTwoForAnArmedMimic() {
        RoomDevices devices = RoomDevices.r1(true); // R1 terminal (id 2) is mimic
        assertEquals(DeviceState.TERMINAL_IDLE, devices.view(2).state());
        // While IDLE, proximity does nothing at all.
        assertTrue(devices.tick(START, enemyDistanceInput(2, 0.0D)).ambushes().isEmpty());
        assertEquals(DeviceState.TERMINAL_IDLE, devices.view(2).state());

        devices.use(2, 9, 1.0D, -1.0D, START + 1);
        assertEquals(DeviceState.TERMINAL_ARMED, devices.view(2).state());
        assertTrue(devices.tick(START + 2, enemyDistanceInput(2, Double.POSITIVE_INFINITY)).ambushes().isEmpty());
        assertEquals(DeviceState.TERMINAL_ARMED, devices.view(2).state());
        assertTrue(devices.tick(START + 3, enemyDistanceInput(2, 3.2001D)).ambushes().isEmpty());
        assertEquals(DeviceState.TERMINAL_ARMED, devices.view(2).state());
        Events atRange = devices.tick(START + 4, enemyDistanceInput(2, RoomDevices.TRAP_RANGE));
        assertEquals(1, atRange.ambushes().size());
        assertEquals(EnemyKind.M1_FERAL, atRange.ambushes().get(0).kind());
    }

    // ============================================================ View / contract

    @Test
    void deviceViewExposesTheFrozenContractWithoutLeakingMimicTruth() {
        assertEquals(List.of("id", "type", "x", "y", "z", "facingOrdinal", "state", "stateStartTick",
                        "interactionTicks", "durationTicks", "targetEntityId", "visualFlags", "energyRatio"),
                Arrays.stream(DeviceView.class.getRecordComponents()).map(c -> c.getName()).toList());
        assertEquals(List.of("R1_OBSERVATION", "R2_POWER_ARRAY", "M12_TERMINAL",
                        "R3_RECORD_TERMINAL", "R5_PRAYER_ALTAR", "R5_INNER_BASIN",
                        "EVENT_OPTION", "R4_BREAKABLE", "R4_TEMP_CACHE",
                        "R6_HIDDEN_SWITCH", "SCOUT_PING",
                        "B1_MODULE_TERMINAL", "B1_COVER_PILLAR", "B2_MANA_NODE"),
                Arrays.stream(DeviceType.values()).map(Enum::name).toList());
        assertEquals(List.of("ACTIVE", "CHANNELING", "DISABLED",
                        "POWER_HOLD", "POWER_CUT", "POWER_TRANSFER", "POWER_DESTROYED",
                        "TERMINAL_IDLE", "TERMINAL_ARMED", "TERMINAL_TRIGGERED", "TERMINAL_USED",
                        "RECORD_UNREAD", "RECORD_COLLECTED",
                        "BASIN_READY", "BASIN_USED", "EVENT_AVAILABLE", "EVENT_CHOSEN",
                        "EVENT_LOCKED", "STRUCTURE_INTACT", "STRUCTURE_BROKEN",
                        "CACHE_SEALED", "CACHE_AVAILABLE", "CACHE_COLLECTED",
                        "CACHE_CONSUMED_BY_MOB", "SWITCH_CONCEALED", "SWITCH_TRIGGERED",
                        "PING_ACTIVE", "LOCK_AVAILABLE", "LOCK_ACTIVE",
                        "NODE_ACTIVE", "NODE_DISRUPTED"),
                Arrays.stream(DeviceState.values()).map(Enum::name).toList());
        assertEquals(List.of("INTERACT", "SET_HOLD", "SET_CUT", "SET_TRANSFER", "SET_DESTROY", "ARM_BACK"),
                Arrays.stream(Action.values()).map(Enum::name).toList());
        assertEquals(1, RoomDevices.FLAG_ANOMALY_CUE);
        assertEquals(2, RoomDevices.FLAG_DESTROY_CONFIRM);
        assertNull(Action.byOrdinal(-1));
        assertNull(Action.byOrdinal(6));
        assertEquals(Action.ARM_BACK, Action.byOrdinal(5));
    }

    @Test
    void bothMimicLayoutsAreBuiltWithOnlyTheCueVisible() {
        RoomDevices westMimic = RoomDevices.r2(true);
        RoomDevices eastMimic = RoomDevices.r2(false);
        assertEquals(RoomDevices.FLAG_ANOMALY_CUE, westMimic.view(1).visualFlags());
        assertEquals(0, westMimic.view(2).visualFlags());
        assertEquals(0, eastMimic.view(1).visualFlags());
        assertEquals(RoomDevices.FLAG_ANOMALY_CUE, eastMimic.view(2).visualFlags());

        // IDs / anchors / facing match RoomPlan in both layouts.
        for (RoomDevices devices : List.of(westMimic, eastMimic)) {
            assertEquals(3, devices.size());
            DeviceView power = devices.view(0);
            assertEquals(DeviceType.R2_POWER_ARRAY, power.type());
            assertEquals(0, power.x());
            assertEquals(66, power.y());
            assertEquals(0, power.z());
            assertEquals(2, power.facingOrdinal(), "power array faces SOUTH");
            assertEquals(-9, devices.view(1).x());
            assertEquals(1, devices.view(1).facingOrdinal(), "west terminal faces EAST");
            assertEquals(9, devices.view(2).x());
            assertEquals(3, devices.view(2).facingOrdinal(), "east terminal faces WEST");
        }

        RoomDevices r1 = RoomDevices.r1(false);
        assertEquals(3, r1.size());
        assertEquals(DeviceType.R1_OBSERVATION, r1.view(0).type());
        assertEquals(DeviceType.R1_OBSERVATION, r1.view(1).type());
        assertEquals(DeviceType.M12_TERMINAL, r1.view(2).type());
        assertEquals(-11, r1.view(0).x());
        assertEquals(69, r1.view(0).y());
        assertEquals(-10, r1.view(0).z());
        assertEquals(11, r1.view(1).x());
        assertEquals(70, r1.view(1).y());
        assertEquals(-10, r1.view(1).z());
        assertEquals(-7, r1.view(2).x());
        assertEquals(65, r1.view(2).y());
        assertEquals(5, r1.view(2).z());
        assertEquals(1, r1.view(2).facingOrdinal());
        assertFalse(r1.view(2).type() == DeviceType.M12_TERMINAL && r1.view(2).visualFlags() == RoomDevices.FLAG_ANOMALY_CUE,
                "r1(false) uses a real terminal");
        assertEquals(RoomDevices.FLAG_ANOMALY_CUE, RoomDevices.r1(true).view(2).visualFlags());
    }

    @Test
    void devicesCreatedFromSpecSeedMatchThePlanDecisions() {
        for (long seed : new long[]{0L, 1L, 2L, 3L, 42L, -9L, Long.MIN_VALUE, Long.MAX_VALUE}) {
            RoomDevices r1 = RoomDevices.create(new RoomPlan.Spec(TrialRun.Room.RELAY, seed));
            assertEquals(3, r1.size());
            assertEquals(RoomPlan.r1TerminalIsMimic(seed) ? RoomDevices.FLAG_ANOMALY_CUE : 0,
                    r1.view(2).visualFlags());
            RoomDevices r2 = RoomDevices.create(new RoomPlan.Spec(TrialRun.Room.VAULT, seed));
            assertEquals(3, r2.size());
            boolean westMimic = RoomPlan.r2WestTerminalIsMimic(seed);
            assertEquals(westMimic ? RoomDevices.FLAG_ANOMALY_CUE : 0, r2.view(1).visualFlags());
            assertEquals(westMimic ? 0 : RoomDevices.FLAG_ANOMALY_CUE, r2.view(2).visualFlags());
            assertTrue(r2.view(1).hasFlag(RoomDevices.FLAG_ANOMALY_CUE) ^ r2.view(2).hasFlag(RoomDevices.FLAG_ANOMALY_CUE));
        }
        RoomDevices legacy = RoomDevices.create(new RoomPlan.Spec(TrialRun.Room.ENTRY, 5L));
        assertEquals(0, legacy.size());
        assertTrue(legacy.views().isEmpty());
        assertFalse(legacy.allObservationDisabled(), "no observation devices must not vacuously count as cleared");
        assertFalse(legacy.hasObservations());
    }

    @Test
    void deviceViewNeverExposesInternalMimicOrRewardFields() {
        String[] names = Arrays.stream(DeviceView.class.getRecordComponents()).map(c -> c.getName()).toArray(String[]::new);
        for (String forbidden : List.of("mimic", "reward", "loot", "trigger", "ambush")) {
            assertFalse(Arrays.asList(names).contains(forbidden), "DeviceView must not expose " + forbidden);
        }
        assertEquals(13, names.length, "exactly the frozen DeviceView record components");
    }

    // ============================================================ helpers

    private static void assertAnchor(RoomPlan.Anchor a, int x, int y, int z, int facing) {
        assertEquals(x, a.x(), "anchor x");
        assertEquals(y, a.y(), "anchor y");
        assertEquals(z, a.z(), "anchor z");
        assertEquals(facing, a.facingOrdinal(), "facing ordinal");
    }

    private static void assertPoint(RoomPlan.Point p, double x, double y, double z) {
        assertEquals(x, p.x(), 0.0D, "point x");
        assertEquals(y, p.y(), 0.0D, "point y");
        assertEquals(z, p.z(), 0.0D, "point z");
    }

    private static void assertPlatform(RoomPlan.Platform p, int minX, int maxX, int minZ, int maxZ, int floorY) {
        assertEquals(minX, p.minX());
        assertEquals(maxX, p.maxX());
        assertEquals(minZ, p.minZ());
        assertEquals(maxZ, p.maxZ());
        assertEquals(floorY, p.floorY());
    }

    private static RoomPlan.Spawn spawnOf(List<RoomPlan.Spawn> spawns, EnemyKind kind) {
        for (RoomPlan.Spawn spawn : spawns) {
            if (spawn.kind() == kind) {
                return spawn;
            }
        }
        throw new AssertionError("missing spawn for " + kind);
    }

    private static TickInput channelInput(double distance) {
        return new TickInput() {
            @Override
            public double channelDistance(int deviceId, int playerId) {
                return distance;
            }
        };
    }

    private static TickInput enemyDistanceInput(int terminalId, double distance) {
        return new TickInput() {
            @Override
            public double nearestEnemyDistance(int deviceId) {
                return deviceId == terminalId ? distance : Double.POSITIVE_INFINITY;
            }
        };
    }
}
