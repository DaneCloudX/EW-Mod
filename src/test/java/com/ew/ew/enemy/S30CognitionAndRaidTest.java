package com.ew.ew.enemy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ew.ew.enemy.AdaptiveArmor.DamageCategory;
import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.EnemyProfile.Entry;
import com.ew.ew.trial.RunEventState;
import com.ew.ew.trial.RunEventState.AmbushKind;
import com.ew.ew.trial.RunEventState.EventKind;
import com.ew.ew.trial.RunEventState.Resolution;
import com.ew.ew.trial.TrialRun;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomDevices.DeviceState;
import com.ew.ew.trial.room.RoomDevices.DeviceType;
import com.ew.ew.trial.room.RoomDevices.DeviceView;
import com.ew.ew.trial.room.RoomDevices.Events;
import com.ew.ew.trial.room.RoomDevices.HiddenSwitchTrigger;
import com.ew.ew.trial.room.RoomDevices.PingKind;
import com.ew.ew.trial.room.RoomDevices.TickInput;
import com.ew.ew.trial.room.RoomPlan;
import com.ew.ew.trial.room.ThreatBudget;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * S30 0.30.0-alpha：M8 解析者、AdaptiveArmor 防大团瞬满、R6 认知回廊、8 事件与 ThreatBudget。
 */
class S30CognitionAndRaidTest {

    private static final double EPS = 1.0E-9D;
    private static final Path MAIN_SRC = Path.of("src/main/java/com/ew/ew");

    // ============================================================ AdaptiveArmor

    @Test
    void adaptiveArmorCooldownCapsEveryRaidSizeFromOneToSixtyFourPlayers() {
        assertEquals(80, AdaptiveArmor.WINDOW_TICKS);
        assertEquals(0.60D, AdaptiveArmor.DOMINANCE_THRESHOLD, EPS);
        assertEquals(20, AdaptiveArmor.GAIN_COOLDOWN_TICKS);
        assertEquals(60, AdaptiveArmor.DECAY_INTERVAL_TICKS);
        assertEquals(3, AdaptiveArmor.MAX_STACKS);
        assertEquals(0.25D, AdaptiveArmor.DR_PER_STACK, EPS);

        for (int teamSize : List.of(1, 4, 8, 16, 32, 64)) {
            AdaptiveArmor armor = new AdaptiveArmor();
            for (int tick : List.of(0, 19, 20, 39, 40, 60)) {
                for (int attacker = 0; attacker < teamSize; attacker++) {
                    armor.recordAndScaleDamage(tick, DamageCategory.MELEE, 10.0D);
                }
                int expected = tick == 0 ? 1 : tick == 19 ? 1 : tick == 20 ? 2
                        : tick == 39 ? 2 : 3;
                assertEquals(expected, armor.stacks(),
                        "teamSize=" + teamSize + " tick=" + tick
                                + " must obey the single 20t gain cooldown");
                assertEquals(DamageCategory.MELEE, armor.adaptedCategory());
                assertTrue(armor.stacks() <= AdaptiveArmor.MAX_STACKS);
            }
            assertEquals(0.25D, armor.damageMultiplier(DamageCategory.MELEE), EPS);
            assertEquals(1.0D, armor.damageMultiplier(DamageCategory.MAGIC), EPS);
            assertEquals(1.0D, armor.damageMultiplier(DamageCategory.NONE), EPS);
            double scaled = armor.recordAndScaleDamage(60, DamageCategory.MELEE, 100.0D);
            assertEquals(25.0D, scaled, EPS, "3 stacks are 75% reduction (0.25x), never immunity");
            assertEquals(3, armor.stacks(), "64 players cannot exceed MAX_STACKS");
        }
    }

    @Test
    void adaptiveArmorSwitchesOnlyAfterDecayAndResetsImmediately() {
        AdaptiveArmor armor = new AdaptiveArmor();
        assertEquals(100.0D, armor.recordAndScaleDamage(0, DamageCategory.MELEE, 100.0D), EPS);
        assertEquals(1, armor.stacks());
        assertEquals(75.0D, armor.recordAndScaleDamage(0, DamageCategory.MELEE, 100.0D), EPS,
                "same-tick extra allies use the already-active stack but cannot gain another");
        assertEquals(1, armor.stacks());

        // Flood MAGIC so MELEE share drops below 60%; the category must not instant-switch.
        armor.recordAndScaleDamage(10, DamageCategory.MAGIC, 2000.0D);
        assertEquals(1, armor.stacks());
        assertEquals(DamageCategory.MELEE, armor.adaptedCategory());
        for (int tick = 11; tick <= 69; tick++) {
            armor.tick(tick);
        }
        assertEquals(1, armor.stacks(), "59 below-threshold ticks is not yet 3 seconds");
        armor.tick(70);
        assertEquals(0, armor.stacks());
        assertEquals(DamageCategory.NONE, armor.adaptedCategory());

        armor.recordAndScaleDamage(110, DamageCategory.MAGIC, 100.0D);
        assertEquals(1, armor.stacks());
        assertEquals(DamageCategory.MAGIC, armor.adaptedCategory(),
                "after full decay the new dominant category can be parsed");
        assertEquals(0.75D, armor.damageMultiplier(DamageCategory.MAGIC), EPS);

        // A two-stack MELEE adaptation must decay twice (never instant-switch) before MAGIC parses.
        AdaptiveArmor deep = new AdaptiveArmor();
        deep.recordAndScaleDamage(0, DamageCategory.MELEE, 100.0D);
        deep.recordAndScaleDamage(20, DamageCategory.MELEE, 100.0D);
        assertEquals(2, deep.stacks());
        deep.recordAndScaleDamage(50, DamageCategory.MAGIC, 5000.0D);
        for (int tick = 51; tick <= 109; tick++) {
            deep.tick(tick);
        }
        assertEquals(2, deep.stacks(), "first 3 seconds only prepares the first decay");
        deep.tick(110);
        assertEquals(1, deep.stacks());
        assertEquals(DamageCategory.MELEE, deep.adaptedCategory(),
                "dominant-category switch waits until stacks reach zero");
        for (int tick = 111; tick <= 170; tick++) {
            deep.tick(tick);
        }
        assertEquals(0, deep.stacks());
        assertEquals(DamageCategory.NONE, deep.adaptedCategory());

        armor.reset();
        assertEquals(0, armor.stacks());
        assertEquals(DamageCategory.NONE, armor.adaptedCategory());
        assertEquals(1.0D, armor.damageMultiplier(DamageCategory.MAGIC), EPS);

        AdaptiveArmor pack = new AdaptiveArmor();
        for (DamageCategory category : DamageCategory.values()) {
            for (int stacks = 0; stacks <= 3; stacks++) {
                int code = ((category.ordinal() & 0x3) << 2) | (stacks & 0x3);
                assertEquals(category, AdaptiveArmor.unpackCategory(code));
                assertEquals(stacks, AdaptiveArmor.unpackStacks(code));
                assertTrue(code >= 0 && code <= 15);
            }
        }
        assertEquals(0, pack.packSyncCode());
    }

    // ============================================================ M8 analyzer

    @Test
    void analyzerProfilePoseAndEntityHooksAreFrozen() throws IOException {
        assertEquals(20, EnemyKind.values().length);
        Entry e = EnemyProfile.of(EnemyKind.M8_ANALYZER);
        assertEquals(EnemyKind.M8_ANALYZER, e.kind());
        assertEquals(56.0D, e.maxHealth(), EPS);
        assertEquals(0.22D, e.moveSpeed(), EPS);
        assertEquals(0.0D, e.attackDamage(), EPS);
        assertEquals(5.0D, e.spellDamage(), EPS);
        assertEquals(120.0D, e.manaMax(), EPS);
        assertEquals(120.0D, e.manaStart(), EPS);
        assertEquals(100.0D, e.sanityMax(), EPS);
        assertEquals(2, e.tierCap(), "M8 is a purple tier-2 caster");
        assertEquals(20, e.windupTicks());
        assertEquals(24, e.cooldownTicks());
        assertEquals(0.0D, e.reach(), EPS);
        assertEquals(0.0D, e.triggerRange(), EPS);
        assertEquals(30.0D, e.castManaCost(), EPS);
        assertEquals(16.0D, e.castRange(), EPS);
        assertEquals(0.6D, e.manaRegenPerTick(), EPS);
        assertTrue(e.zeroMana() == false);
        assertFalse(EnemyKind.M8_ANALYZER.isRelcAutomaton());
        assertFalse(EnemyKind.M8_ANALYZER.isPassive());
        assertFalse(EnemyKind.M8_ANALYZER.isZeroManaAutomaton());
        assertFalse(EnemyKind.M8_ANALYZER.isCaster(), "S26/S27 isCaster assertions must stay M4-only");
        assertEquals(EnemyKind.M8_ANALYZER, EnemyProfile.variantOf(EnemyKind.M8_ANALYZER));
        assertEquals("m8_analyzer", EnemyKind.M8_ANALYZER.id());

        assertTrue(CombatPose.ANALYZER_CAST.isCast());
        assertEquals(CombatPose.ANALYZER_CAST, CombatPose.byName("ANALYZER_CAST"));
        assertTrue(EnemyProfile.playableIds().contains("m8_analyzer"));

        String entity = Files.readString(MAIN_SRC.resolve("enemy/TrialHumanoid.java"),
                StandardCharsets.UTF_8);
        assertTrue(entity.contains("DATA_ADAPT_CODE"));
        assertTrue(entity.contains("private final AdaptiveArmor adaptiveArmor = new AdaptiveArmor()"));
        assertTrue(entity.contains("public AdaptiveArmor.DamageCategory getAdaptCategory()"));
        assertTrue(entity.contains("public int getAdaptStacks()"));
        assertTrue(entity.contains("public AdaptiveArmor adaptiveArmor()"));
        assertTrue(entity.contains("public void resetAdaptiveArmor()"));
        assertTrue(entity.contains("case M8_ANALYZER -> new ItemStack(Items.AMETHYST_SHARD)"));
        assertTrue(entity.contains("this.adaptiveArmor.recordAndScaleDamage("));
        assertTrue(entity.contains("source.is(DamageTypes.MAGIC)"));
        assertTrue(entity.contains("source.is(DamageTypes.INDIRECT_MAGIC)"));
        assertTrue(entity.contains("source.getDirectEntity() instanceof AbstractArrow"));
        assertTrue(entity.contains("source.getDirectEntity() instanceof Projectile"));
        assertTrue(entity.contains("this.adaptiveArmor.tick(this.tickCount)"));
        assertTrue(entity.contains("this.vitals.addMana(EnemyProfile.of(kind).manaRegenPerTick())"));
        assertTrue(entity.contains("getKind() == EnemyKind.M8_ANALYZER"));
        assertTrue(entity.contains("purpleTier"));
    }

    @Test
    void analyzerAiKeepsSevenToThirteenAndWiresCastAndRegenHooks() throws IOException {
        String goals = Files.readString(MAIN_SRC.resolve("enemy/EnemyGoals.java"),
                StandardCharsets.UTF_8);
        assertTrue(goals.contains("private void tickAnalyzer(LivingEntity target)"));
        assertTrue(goals.contains("case M8_ANALYZER -> tickAnalyzer(target)"));
        assertTrue(goals.contains("d < 7.0D"));
        assertTrue(goals.contains("d > 13.0D"));
        assertTrue(goals.contains("CombatPose.ANALYZER_CAST"));
        assertTrue(goals.contains("p.castManaCost(), p.tierCap(), false"));
        assertTrue(goals.contains("this.mob.castBoltAt(target)"));
        assertTrue(goals.contains("new Vec3"));
    }

    // ============================================================ R6 plan / devices

    @Test
    void r6PlanRotatesRelayWithoutBreakingForSiteAndFreezesAnchors() {
        assertEquals(RoomPlan.RoomKind.R1_OBSERVATION,
                RoomPlan.forSite(TrialRun.Room.RELAY), "S26 regression contract");
        assertTrue(RoomPlan.usesDevices(RoomPlan.RoomKind.R6_COGNITION_CORRIDOR));
        boolean sawR1 = false;
        boolean sawR6 = false;
        for (long seed = 0; seed < 128; seed++) {
            boolean r6 = RoomPlan.relayUsesCognitionCorridor(seed);
            assertEquals(r6, RoomPlan.relayUsesCognitionCorridor(seed));
            assertEquals(r6 ? RoomPlan.RoomKind.R6_COGNITION_CORRIDOR
                    : RoomPlan.RoomKind.R1_OBSERVATION,
                    RoomPlan.resolveSiteKind(TrialRun.Room.RELAY, seed));
            sawR1 |= !r6;
            sawR6 |= r6;
        }
        assertTrue(sawR1 && sawR6, "deterministic 50/50 RELAY rotation");
        assertTrue(RoomPlan.relayUsesCognitionCorridor(RoomPlan.r6DebugSeed()));
        RoomPlan.Spec spec = RoomPlan.cognitionSpec(RoomPlan.r6DebugSeed());
        assertEquals(RoomPlan.RoomKind.R6_COGNITION_CORRIDOR, spec.kind());
        assertEquals(TrialRun.Room.RELAY, spec.site());

        assertAnchor(RoomPlan.R6_SWITCH_WEST, -11, 65, -2, 1);
        assertAnchor(RoomPlan.R6_SWITCH_EAST, 11, 65, -2, 3);
        assertEquals(2, RoomPlan.R6_SWITCHES.size());
        assertPoint(RoomPlan.R6_ANALYZER, 0.5D, 65.0D, -5.5D);
        assertPoint(RoomPlan.R6_WARDEN, -3.5D, 65.0D, -1.5D);
        assertPoint(RoomPlan.R6_CASTER, 4.5D, 65.0D, -6.5D);
        assertPoint(RoomPlan.R6_ERODER, -4.5D, 65.0D, 3.5D);

        List<RoomPlan.Spawn> base = RoomPlan.spawns(RoomPlan.RoomKind.R6_COGNITION_CORRIDOR);
        assertEquals(List.of(EnemyKind.M8_ANALYZER, EnemyKind.M13_WARDEN,
                EnemyKind.M4_CASTER, EnemyKind.M6_ERODER),
                base.stream().map(RoomPlan.Spawn::kind).toList());
        boolean sawOverdraft = false;
        boolean sawHollow = false;
        for (long seed = 0; seed < 256; seed++) {
            List<RoomPlan.Spawn> scaled = RoomPlan.r6Spawns(seed, 0.75D);
            assertEquals(EnemyKind.M8_ANALYZER, scaled.get(0).kind());
            assertEquals(EnemyKind.M13_WARDEN, scaled.get(1).kind());
            assertTrue(scaled.get(2).kind() == EnemyKind.M4_CASTER
                    || scaled.get(2).kind() == EnemyKind.M4_OVERDRAFT);
            assertTrue(scaled.get(3).kind() == EnemyKind.M6_ERODER
                    || scaled.get(3).kind() == EnemyKind.M6_HOLLOW);
            sawOverdraft |= scaled.get(2).kind() == EnemyKind.M4_OVERDRAFT;
            sawHollow |= scaled.get(3).kind() == EnemyKind.M6_HOLLOW;
        }
        assertTrue(sawOverdraft, "R6 CASTER slot uses the S27 variant curve");
        assertTrue(sawHollow, "R6 ERODER slot uses the S27 variant curve");
    }

    @Test
    void r6GateBlocksAreFrozenNineCellTriplesAndStayInsideRoom() {
        for (int switchIndex = 0; switchIndex <= 1; switchIndex++) {
            List<int[]> blocks = RoomPlan.r6GateBlocks(switchIndex);
            assertEquals(9, blocks.size());
            int x = switchIndex == 0 ? -9 : 9;
            for (int[] block : blocks) {
                assertEquals(x, block[0]);
                assertTrue(block[1] >= 65 && block[1] <= 67);
                assertTrue(block[2] >= -3 && block[2] <= -1);
                assertTrue(RoomPlan.inside(block[0], block[1], block[2]));
            }
        }
        assertTrue(RoomPlan.r6GateBlocks(-1).isEmpty());
        assertTrue(RoomPlan.r6GateBlocks(2).isEmpty());
    }

    @Test
    void r6HiddenSwitchesAreSharedIdempotentAndResetIsRecorded() {
        RoomDevices devices = RoomDevices.r6();
        assertEquals(2, devices.size());
        for (int i = 0; i < 2; i++) {
            DeviceView view = devices.view(i);
            assertEquals(DeviceType.R6_HIDDEN_SWITCH, view.type());
            assertEquals(DeviceState.SWITCH_CONCEALED, view.state());
            assertEquals(i, view.visualFlags());
            assertEquals(RoomPlan.R6_SWITCHES.get(i).x(), view.x());
        }
        Events far = devices.use(0, 7, 3.81D, 0.0D, 1L);
        assertTrue(far.hiddenSwitchTriggers().isEmpty());
        assertEquals(DeviceState.SWITCH_CONCEALED, devices.view(0).state());

        Events hit = devices.use(0, 7, 3.80D, 0.0D, 2L);
        assertEquals(1, hit.hiddenSwitchTriggers().size());
        HiddenSwitchTrigger trigger = hit.hiddenSwitchTriggers().get(0);
        assertEquals(0, trigger.deviceId());
        assertEquals(0, trigger.switchIndex());
        assertEquals(7, trigger.playerId());
        assertEquals(DeviceState.SWITCH_TRIGGERED, devices.view(0).state());
        assertEquals(DeviceState.SWITCH_CONCEALED, devices.view(1).state(),
                "west switch does not silently trigger east");
        assertFalse(hit.isEmpty());
        assertTrue(devices.use(0, 7, 1.0D, 0.0D, 3L).hiddenSwitchTriggers().isEmpty());
        assertTrue(devices.use(1, 8, 1.0D, 0.0D, 4L).hiddenSwitchTriggers().size() == 1);
        assertEquals(DeviceState.SWITCH_TRIGGERED, devices.view(1).state());
        assertEquals(RoomDevices.HIDDEN_SWITCH_MANA, 30.0D, EPS);
    }

    @Test
    void scoutPingThresholdPerSenderCapAndAutomaticExpiryWork() {
        assertEquals(160, RoomDevices.SCOUT_PING_DURATION_TICKS);
        assertEquals(3, RoomDevices.MAX_SCOUT_PINGS_PER_SENDER);
        assertEquals(0.70D, RoomDevices.SCOUT_SANITY_THRESHOLD, EPS);
        assertEquals(PingKind.SUSPICIOUS_TARGET, PingKind.byId("target"));
        assertEquals(PingKind.IMMINENT_MUTATION, PingKind.byId("mutation"));
        assertEquals(PingKind.ANOMALOUS_DEVICE, PingKind.byId("device"));
        assertNull(PingKind.byId("unknown"));
        assertEquals("可疑目标", PingKind.SUSPICIOUS_TARGET.title());

        RoomDevices devices = RoomDevices.r6();
        assertFalse(devices.addScoutPing(41, PingKind.SUSPICIOUS_TARGET, 1, 65, 1, 0.70D),
                "exactly 70% sanity is not a low-sanity scout");
        assertFalse(devices.addScoutPing(41, PingKind.SUSPICIOUS_TARGET, 1, 65, 1, 0.71D));
        assertFalse(devices.addScoutPing(41, PingKind.SUSPICIOUS_TARGET, 1, 65, 1, Double.NaN));
        assertFalse(devices.addScoutPing(41, PingKind.SUSPICIOUS_TARGET, 1, 65, 1,
                Double.POSITIVE_INFINITY));
        assertFalse(devices.addScoutPing(41, null, 1, 65, 1, 0.20D));
        assertTrue(devices.addScoutPing(41, PingKind.SUSPICIOUS_TARGET, 1, 65, 1, 0.699D));
        assertEquals(1, devices.scoutPingCountForSender(41));

        for (int i = 1; i <= 3; i++) {
            assertTrue(devices.addScoutPing(41, PingKind.ANOMALOUS_DEVICE,
                    2 + i, 65, 2, 0.30D));
        }
        assertEquals(3, devices.scoutPingCountForSender(41),
                "4th ping evicts this sender's oldest, never exceeding 3");
        List<DeviceView> pings = devices.views().stream()
                .filter(v -> v.type() == DeviceType.SCOUT_PING).toList();
        assertEquals(3, pings.size());
        assertEquals(3, pings.get(0).x(), "oldest x=1 ping was evicted");
        DeviceView firstPing = pings.get(0);
        assertEquals(DeviceState.PING_ACTIVE, firstPing.state());
        assertEquals(PingKind.ANOMALOUS_DEVICE.ordinal(), firstPing.visualFlags());
        assertEquals(160, firstPing.durationTicks());
        assertEquals(160, firstPing.interactionTicks());
        assertEquals(41, firstPing.targetEntityId());
        assertEquals(firstPing, devices.view(firstPing.id()),
                "dynamic scout ping ids must remain addressable by view(id)");

        for (int tick = 0; tick < 159; tick++) {
            devices.tick(tick, TickInput.NONE);
        }
        assertEquals(3, devices.scoutPingCountForSender(41));
        assertEquals(1, devices.views().stream().filter(v -> v.type() == DeviceType.SCOUT_PING)
                .findFirst().orElseThrow().interactionTicks());
        devices.tick(159L, TickInput.NONE);
        assertEquals(0, devices.scoutPingCountForSender(41),
                "160t expiry removes every ping for this sender");
        assertNull(devices.view(firstPing.id()), "expired ping id is no longer addressable");

        // A second scout has an independent cap.
        for (int i = 0; i < 3; i++) {
            assertTrue(devices.addScoutPing(42, PingKind.IMMINENT_MUTATION, i, 65, 1, 0.20D));
        }
        assertEquals(3, devices.scoutPingCountForSender(42));
        assertEquals(0, devices.scoutPingCountForSender(41));
    }

    // ============================================================ all eight events

    @Test
    void eventKindsNowCoverEightOrdinalsAndAllOptionCounts() {
        assertEquals(8, EventKind.values().length);
        for (int ordinal = 0; ordinal < 8; ordinal++) {
            EventKind kind = EventKind.byOrdinal(ordinal);
            assertNotNull(kind);
            assertEquals(ordinal, kind.ordinal());
            assertEquals(kind, EventKind.byId(kind.id()));
            assertTrue(kind.optionCount() == 2 || kind.optionCount() == 3);
        }
        assertNull(EventKind.byOrdinal(-1));
        assertNull(EventKind.byOrdinal(8));
        assertEquals("containment", EventKind.CONTAINMENT_TEST.id());
        assertEquals("redirect", EventKind.RESOURCE_REDIRECT.id());
        assertEquals("record", EventKind.INCOMPLETE_RECORD.id());
        assertEquals("supply", EventKind.FAULTY_SUPPLY.id());
        assertEquals(3, EventKind.INCOMPLETE_RECORD.optionCount());
        assertEquals(3, EventKind.FAULTY_SUPPLY.optionCount());
    }

    @Test
    void containmentAndResourceRedirectOptionsMatchAllRewards() {
        RunEventState containment = new RunEventState();
        containment.startEvent(EventKind.CONTAINMENT_TEST);
        Resolution open = containment.resolveOption(EventKind.CONTAINMENT_TEST, 0);
        assertTrue(open.ambushFeralPending());
        assertEquals(AmbushKind.FULL_FERAL, open.ambushKind());
        assertEquals(AmbushKind.FULL_FERAL, containment.ambushKind());
        assertEquals(0, open.buildRankGain());
        assertFalse(containment.hasPendingModifiers(), "ambush rewards arrive only after the kill");
        // Keep the API surface pure: no direct RunBuildState dependency here; reward rank is in completion.
        Resolution fullKill = containment.completeAmbush();
        assertFalse(fullKill.alreadyResolved());
        assertEquals(EventKind.CONTAINMENT_TEST, fullKill.kind());
        assertEquals(40.0D, fullKill.manaGain(), EPS);
        assertEquals(8.0D, fullKill.healthGain(), EPS);
        assertEquals(1, fullKill.buildRankGain());
        assertEquals(AmbushKind.NONE, containment.ambushKind());
        assertTrue(containment.activateForNextCombat());
        assertEquals(1.35F, containment.outgoingDamageMultiplier(false), 1.0E-6F);
        assertEquals(1.35F, containment.outgoingDamageMultiplier(true), 1.0E-6F);
        containment.onCombatCleared();
        assertEquals(1.0F, containment.outgoingDamageMultiplier(false), 1.0E-6F);
        assertTrue(containment.completeAmbush().alreadyResolved(),
                "killing the same ambush twice cannot re-grant rewards");

        RunEventState keep = new RunEventState();
        keep.startEvent(EventKind.CONTAINMENT_TEST);
        Resolution sealed = keep.resolveOption(EventKind.CONTAINMENT_TEST, 1);
        assertEquals(1.12D, sealed.sanityMultiplier(), EPS);
        assertFalse(sealed.ambushFeralPending());
        assertFalse(keep.hasPendingModifiers());

        RunEventState personal = new RunEventState();
        personal.startEvent(EventKind.RESOURCE_REDIRECT);
        Resolution heal = personal.resolveOption(EventKind.RESOURCE_REDIRECT, 0);
        assertEquals(10.0D, heal.healthGain(), EPS);
        assertEquals(50.0D, heal.manaGain(), EPS);
        assertEquals(1.15D, heal.sanityMultiplier(), EPS);
        assertFalse(personal.hasPendingModifiers());

        RunEventState team = new RunEventState();
        team.startEvent(EventKind.RESOURCE_REDIRECT);
        team.resolveOption(EventKind.RESOURCE_REDIRECT, 1);
        assertTrue(team.activateForNextCombat());
        assertEquals(1.20F, team.outgoingDamageMultiplier(false), 1.0E-6F);
        assertEquals(0.85F, team.incomingDamageMultiplier(), 1.0E-6F);
        assertEquals(2.0D, team.extraManaRegenPerSecond(), EPS);
        team.onCombatCleared();
        assertEquals(1.0F, team.outgoingDamageMultiplier(false), 1.0E-6F);
        assertEquals(0.0D, team.extraManaRegenPerSecond(), EPS);
    }

    @Test
    void incompleteRecordAndFaultySupplyOptionsMatchAllRewards() {
        RunEventState record = new RunEventState();
        record.startEvent(EventKind.INCOMPLETE_RECORD);
        Resolution correct = record.resolveOption(EventKind.INCOMPLETE_RECORD, 0);
        assertEquals(35.0D, correct.manaGain(), EPS);
        assertEquals(1.15D, correct.sanityMultiplier(), EPS);
        assertEquals(1, correct.buildRankGain());
        assertFalse(correct.ambushFeralPending());
        assertTrue(record.activateForNextCombat());
        assertTrue(record.forcedAnomalyReveal());

        RunEventState wrong = new RunEventState();
        wrong.startEvent(EventKind.INCOMPLETE_RECORD);
        Resolution misread = wrong.resolveOption(EventKind.INCOMPLETE_RECORD, 1);
        assertEquals(0.90D, misread.sanityMultiplier(), EPS);
        assertEquals(0, misread.buildRankGain());
        assertEquals(0.0D, misread.manaGain(), EPS);

        RunEventState archive = new RunEventState();
        archive.startEvent(EventKind.INCOMPLETE_RECORD);
        Resolution retained = archive.resolveOption(EventKind.INCOMPLETE_RECORD, 2);
        assertEquals(20.0D, retained.manaGain(), EPS);
        assertEquals(1.0D, retained.sanityMultiplier(), EPS);

        RunEventState fake = new RunEventState();
        fake.startEvent(EventKind.FAULTY_SUPPLY);
        Resolution mimic = fake.resolveOption(EventKind.FAULTY_SUPPLY, 0);
        assertFalse(mimic.ambushFeralPending());
        assertEquals(AmbushKind.ENRAGED_DISGUISED, mimic.ambushKind());
        assertEquals(AmbushKind.ENRAGED_DISGUISED, fake.ambushKind());
        assertFalse(fake.spawnAmbushFeral(), "disguised ambush is not a FERAL flag");
        Resolution killed = fake.completeAmbush();
        assertEquals(EventKind.FAULTY_SUPPLY, killed.kind());
        assertEquals(40.0D, killed.manaGain(), EPS);
        assertEquals(0.0D, killed.healthGain(), EPS);
        assertEquals(0, killed.buildRankGain());
        assertTrue(fake.activateForNextCombat());
        assertEquals(1.25F, fake.outgoingDamageMultiplier(false), 1.0E-6F);
        assertEquals(1.25F, fake.outgoingDamageMultiplier(true), 1.0E-6F);
        fake.onCombatCleared();
        assertEquals(1.0F, fake.outgoingDamageMultiplier(false), 1.0E-6F);

        RunEventState real = new RunEventState();
        real.startEvent(EventKind.FAULTY_SUPPLY);
        Resolution b = real.resolveOption(EventKind.FAULTY_SUPPLY, 1);
        assertEquals(45.0D, b.manaGain(), EPS);
        assertEquals(6.0D, b.healthGain(), EPS);
        assertEquals(1.10D, b.sanityMultiplier(), EPS);
        assertFalse(real.hasPendingModifiers());

        RunEventState battery = new RunEventState();
        battery.startEvent(EventKind.FAULTY_SUPPLY);
        Resolution c = battery.resolveOption(EventKind.FAULTY_SUPPLY, 2);
        assertEquals(25.0D, c.manaGain(), EPS);
        assertTrue(battery.activateForNextCombat());
        assertEquals(2.0D, battery.extraManaRegenPerSecond(), EPS);
    }

    @Test
    void newEventSubmissionIsIdempotentAndResetClearsAllEight() {
        RunEventState state = new RunEventState();
        state.startEvent(EventKind.INCOMPLETE_RECORD);
        Resolution first = state.resolveOption(EventKind.INCOMPLETE_RECORD, 0);
        assertEquals(1, first.buildRankGain());
        Resolution again = state.resolveOption(EventKind.INCOMPLETE_RECORD, 0);
        assertTrue(again.alreadyResolved());
        assertEquals(0, again.buildRankGain());
        assertEquals(0.0D, again.manaGain(), EPS);
        assertEquals(1.0D, again.sanityMultiplier(), EPS);
        assertTrue(state.hasPendingModifiers());
        assertTrue(state.activateForNextCombat());
        assertTrue(state.forcedAnomalyReveal());
        state.onCombatCleared();
        assertFalse(state.forcedAnomalyReveal());
        assertFalse(state.activateForNextCombat());

        for (EventKind kind : EventKind.values()) {
            state.startEvent(kind);
            state.resolveOption(kind, 0);
        }
        for (EventKind kind : EventKind.values()) {
            assertTrue(state.isResolved(kind));
        }
        state.reset();
        for (EventKind kind : EventKind.values()) {
            assertFalse(state.isResolved(kind));
        }
        assertEquals(AmbushKind.NONE, state.ambushKind());
        assertFalse(state.spawnAmbushFeral());
        assertEquals(0, state.completeAmbush().buildRankGain());
    }

    // ============================================================ ThreatBudget

    @Test
    void threatBudgetCoversOneThroughSixtyFourWithHardConcurrencyCap() {
        int[] sizes = {1, 4, 8, 16, 32, 64};
        int previousMax = 0;
        int previousWaves = -1;
        float previousHealth = 0.0F;
        for (int size : sizes) {
            ThreatBudget.Plan plan = ThreatBudget.forTeamSize(size);
            assertEquals(size, plan.teamSize());
            assertTrue(plan.minConcurrent() >= 1);
            assertTrue(plan.minConcurrent() <= plan.maxConcurrent());
            assertTrue(plan.maxConcurrent() <= 32, "same-screen hard cap must never exceed 32");
            assertTrue(plan.maxConcurrent() >= previousMax, "concurrency never collapses with team size");
            assertTrue(plan.initialWaveSize() >= plan.minConcurrent());
            assertTrue(plan.initialWaveSize() <= plan.maxConcurrent());
            assertTrue(plan.reinforcementWaves() >= previousWaves);
            assertTrue(plan.enemyHealthScale() >= previousHealth);
            assertTrue(plan.enemyHealthScale() <= 3.2F);
            assertEquals(2, plan.maxSpecialFamilies());
            assertTrue(plan.parallelObjectives() >= 1);
            assertTrue(plan.totalThreatUnits() >= plan.initialWaveSize());
            previousMax = plan.maxConcurrent();
            previousWaves = plan.reinforcementWaves();
            previousHealth = plan.enemyHealthScale();
        }
        ThreatBudget.Plan one = ThreatBudget.forTeamSize(1);
        assertEquals(2, one.minConcurrent());
        assertEquals(5, one.maxConcurrent());
        assertTrue(one.initialWaveSize() <= 5);
        assertEquals(0, one.reinforcementWaves());
        assertEquals(1.0F, one.enemyHealthScale(), 1.0E-6F);
        assertEquals(2, one.maxSpecialFamilies());
        assertEquals(1, one.parallelObjectives());

        ThreatBudget.Plan four = ThreatBudget.forTeamSize(4);
        assertEquals(5, four.minConcurrent());
        assertEquals(10, four.maxConcurrent());
        assertEquals(1, four.reinforcementWaves());
        assertEquals(1.35F, four.enemyHealthScale(), 1.0E-6F);
        ThreatBudget.Plan sixteen = ThreatBudget.forTeamSize(16);
        assertEquals(12, sixteen.minConcurrent());
        assertEquals(22, sixteen.maxConcurrent());
        assertEquals(2, sixteen.reinforcementWaves());
        assertEquals(2, sixteen.maxSpecialFamilies());
        ThreatBudget.Plan thirtyTwo = ThreatBudget.forTeamSize(32);
        assertEquals(18, thirtyTwo.minConcurrent());
        assertEquals(32, thirtyTwo.maxConcurrent());
        assertEquals(3, thirtyTwo.reinforcementWaves());
        ThreatBudget.Plan sixtyFour = ThreatBudget.forTeamSize(64);
        assertEquals(32, sixtyFour.maxConcurrent());
        assertEquals(4, sixtyFour.reinforcementWaves());
        assertEquals(3.2F, sixtyFour.enemyHealthScale(), 1.0E-6F);
        assertTrue(sixtyFour.parallelObjectives() > one.parallelObjectives());

        assertEquals(ThreatBudget.forTeamSize(1), ThreatBudget.forTeamSize(0));
        assertTrue(ThreatBudget.forTeamSize(100).maxConcurrent() <= 32);
    }

    @Test
    void capSpecialFamiliesKeepsAtMostTwoAndFallsBackToWardenRuler() {
        List<EnemyKind> mixed = List.of(EnemyKind.M8_ANALYZER, EnemyKind.M9_SUFFERER,
                EnemyKind.M10_BREAKER, EnemyKind.M11_SCAVENGER);
        assertEquals(List.of(EnemyKind.M8_ANALYZER, EnemyKind.M9_SUFFERER,
                        EnemyKind.M13_WARDEN, EnemyKind.M13_WARDEN),
                ThreatBudget.capSpecialFamilies(mixed, 2));
        assertEquals(mixed.size(), ThreatBudget.capSpecialFamilies(mixed, 99).size(),
                "method never drops slots");
        assertEquals(List.of(EnemyKind.M13_WARDEN, EnemyKind.M8_ANALYZER,
                        EnemyKind.M9_SUFFERER, EnemyKind.M13_WARDEN),
                ThreatBudget.capSpecialFamilies(List.of(EnemyKind.M13_WARDEN,
                        EnemyKind.M8_ANALYZER, EnemyKind.M9_SUFFERER,
                        EnemyKind.M10_BREAKER), 2),
                "M13_WARDEN baseline does not consume the special-family budget");
        assertEquals(List.of(EnemyKind.M7_ARCHER, EnemyKind.M7_EMPTY_STRING,
                        EnemyKind.M8_ANALYZER, EnemyKind.M13_WARDEN),
                ThreatBudget.capSpecialFamilies(List.of(EnemyKind.M7_ARCHER,
                        EnemyKind.M7_EMPTY_STRING, EnemyKind.M8_ANALYZER,
                        EnemyKind.M10_BREAKER), 2),
                "M7 variants share one family slot");
        assertEquals(List.of(EnemyKind.M13_WARDEN, EnemyKind.M13_WARDEN),
                ThreatBudget.capSpecialFamilies(List.of(EnemyKind.M8_ANALYZER,
                        EnemyKind.M9_SUFFERER), 0));
        assertTrue(ThreatBudget.capSpecialFamilies(List.of(), 2).isEmpty());
        assertTrue(ThreatBudget.capSpecialFamilies(null, 2).isEmpty());
    }

    // ============================================================ wiring / guards

    @Test
    void s30RuntimeTrialsAndCommandsWireR6PingsAndSharedAmbush() throws IOException {
        String runtime = Files.readString(MAIN_SRC.resolve("trial/room/RoomRuntime.java"),
                StandardCharsets.UTF_8);
        String trials = Files.readString(MAIN_SRC.resolve("trial/Trials.java"),
                StandardCharsets.UTF_8);
        String debug = Files.readString(MAIN_SRC.resolve("command/TrialDebug.java"),
                StandardCharsets.UTF_8);
        String commands = Files.readString(MAIN_SRC.resolve("command/EWCommands.java"),
                StandardCharsets.UTF_8);

        assertTrue(runtime.contains("events.hiddenSwitchTriggers()"));
        assertTrue(runtime.contains("resetAdaptiveArmor()"));
        assertTrue(runtime.contains("RoomDevices.HIDDEN_SWITCH_MANA"));
        assertTrue(runtime.contains("completeAmbush()"));
        assertTrue(runtime.contains("resolution.ambushKind()"));
        assertTrue(runtime.contains("resolution.buildRankGain()"));
        assertTrue(runtime.contains("public boolean addScoutPing("));
        assertTrue(runtime.contains("outcome != Outcome.ONGOING && !allowPostClearInteract"));
        assertTrue(runtime.contains("case R6_COGNITION_CORRIDOR -> waveEmpty;"));
        assertTrue(runtime.contains("AmbushKind.ENRAGED_DISGUISED"));
        assertTrue(runtime.contains("AmbushKind.FULL_FERAL"));
        assertTrue(runtime.contains("mob.brain().provoke()"));
        assertTrue(runtime.contains("mob.brain().startBurst()"));
        assertTrue(trials.contains("public static RoomRuntime roomRuntimeFor(ServerPlayer p)"));
        assertTrue(trials.contains("R6_COGNITION_CORRIDOR"));
        assertTrue(debug.contains("Commands.literal(\"pair10\")"));
        assertTrue(debug.contains("Commands.literal(\"r6\")"));
        assertTrue(debug.contains("public static LiteralArgumentBuilder<CommandSourceStack> pingNode()"));
        assertTrue(debug.contains("public static LiteralArgumentBuilder<CommandSourceStack> budgetNode()"));
        assertTrue(debug.contains("debugBuildState"));
        assertTrue(debug.contains("private static int scoutPing("));
        assertTrue(debug.contains("Trials.roomRuntimeFor(player)"));
        assertTrue(debug.contains("room.addScoutPing("));
        assertTrue(debug.contains("\"m8\".equals(raw)"));
        assertTrue(debug.contains("ThreatBudget.forTeamSize(size)"));
        assertTrue(commands.contains("TrialDebug.pingNode()"));
        assertTrue(commands.contains("TrialDebug.budgetNode()"));
        int rootStart = commands.indexOf("Commands.literal(\"ew\")");
        int firstChild = commands.indexOf(".then(", rootStart);
        assertTrue(rootStart >= 0 && firstChild > rootStart);
        assertFalse(commands.substring(rootStart, firstChild).contains(".requires("),
                "/ew ping must be reachable by ordinary players; GM is applied to each admin child");
        for (String admin : List.of("status", "mana", "sanity", "monster", "debug",
                "spell", "staff", "judge", "quality", "config")) {
            assertTrue(commands.contains("Commands.literal(\"" + admin
                            + "\").requires(EWCommands::gamemaster)"),
                    "existing admin node " + admin + " must keep GM permission");
        }
        assertFalse(runtime.contains("level.explode"));
    }

    @Test
    void pureS30HelpersHaveNoMinecraftDependencyAndProtocolStaysEighteen() throws IOException {
        String adaptive = Files.readString(MAIN_SRC.resolve("enemy/AdaptiveArmor.java"),
                StandardCharsets.UTF_8);
        String budget = Files.readString(MAIN_SRC.resolve("trial/room/ThreatBudget.java"),
                StandardCharsets.UTF_8);
        for (String source : List.of(adaptive, budget)) {
            assertFalse(source.contains("net.minecraft"));
            assertFalse(source.contains("com.ew.ew.client"));
            for (String line : source.split("\\R")) {
                if (line.trim().startsWith("import ")) {
                    assertTrue(line.trim().startsWith("import java.")
                                    || line.trim().startsWith("import com.ew.ew.enemy."),
                            "pure S30 helper import leaked: " + line.trim());
                }
            }
        }
        assertTrue(adaptive.contains("public enum DamageCategory"));
        assertTrue(adaptive.contains("public double recordAndScaleDamage("));
        assertTrue(adaptive.contains("public int packSyncCode()"));
        assertTrue(budget.contains("public record Plan("));
        assertTrue(budget.contains("public static Plan forTeamSize(int teamSize)"));
        assertTrue(budget.contains("public static List<EnemyKind> capSpecialFamilies("));

        String network = Files.readString(MAIN_SRC.resolve("net/EWNetwork.java"),
                StandardCharsets.UTF_8);
        assertTrue(network.contains("public static final String VERSION = \"18\""));
        String trialRun = Files.readString(MAIN_SRC.resolve("trial/TrialRun.java"),
                StandardCharsets.UTF_8);
        assertFalse(trialRun.contains("AdaptiveArmor"));
        assertFalse(trialRun.contains("ThreatBudget"));
        assertFalse(trialRun.contains("RunEventState"));
    }

    private static void assertAnchor(RoomPlan.Anchor anchor, int x, int y, int z, int facing) {
        assertEquals(x, anchor.x());
        assertEquals(y, anchor.y());
        assertEquals(z, anchor.z());
        assertEquals(facing, anchor.facingOrdinal());
    }

    private static void assertPoint(RoomPlan.Point p, double x, double y, double z) {
        assertEquals(x, p.x(), EPS);
        assertEquals(y, p.y(), EPS);
        assertEquals(z, p.z(), EPS);
    }
}
