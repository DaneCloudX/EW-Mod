package com.ew.ew.enemy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ew.ew.enemy.EnemyLinks.Board;
import com.ew.ew.enemy.EnemyLinks.Candidate;
import com.ew.ew.enemy.EnemyLinks.Link;
import com.ew.ew.enemy.EnemyLinks.LinkType;
import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.EnemyProfile.Entry;
import com.ew.ew.trial.RunEventState;
import com.ew.ew.trial.RunEventState.EventKind;
import com.ew.ew.trial.RunEventState.Resolution;
import com.ew.ew.trial.TrialRun;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomDevices.BasinGrant;
import com.ew.ew.trial.room.RoomDevices.DeviceState;
import com.ew.ew.trial.room.RoomDevices.DeviceType;
import com.ew.ew.trial.room.RoomDevices.DeviceView;
import com.ew.ew.trial.room.RoomDevices.EventSelection;
import com.ew.ew.trial.room.RoomDevices.Events;
import com.ew.ew.trial.room.RoomDevices.TickInput;
import com.ew.ew.trial.room.RoomPlan;
import com.ew.ew.trial.room.RoomRuntime;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * S28 0.28.0-alpha：M6/M6_HOLLOW/M9、R5 环形祷告厅、EVENT_CHAMBER 与独立跨房事件状态机。
 */
class S28PrayerAndEventsTest {

    private static final double EPS = 1.0E-9D;
    private static final Path MAIN_SRC = Path.of("src/main/java/com/ew/ew");

    // ============================================================ S28 三名敌人

    @Test
    void s28EnemyProfilesPosesVariantAndPerceptionAreFrozen() {
        assertEquals(20, EnemyKind.values().length);
        assertEquals(List.of("m6_eroder", "m6_hollow", "m9_sufferer"),
                List.of(EnemyKind.M6_ERODER.id(), EnemyKind.M6_HOLLOW.id(),
                        EnemyKind.M9_SUFFERER.id()));

        assertEntry(EnemyKind.M6_ERODER, 26.0D, 0.26D, 3.0D, 100.0D, 0,
                14, 20, 2.8D, 2.45D, 0.0D, 0.0D, 0.0D);
        assertEntry(EnemyKind.M6_HOLLOW, 32.0D, 0.28D, 11.0D, 100.0D, 0,
                16, 26, 3.2D, 2.75D, 0.0D, 0.0D, 0.0D);
        assertEntry(EnemyKind.M9_SUFFERER, 34.0D, 0.19D, 0.0D, 100.0D,
                1, 20, 40, 0.0D, 0.0D, 0.0D, 14.0D, 0.5D);

        for (EnemyKind kind : List.of(EnemyKind.M6_ERODER, EnemyKind.M6_HOLLOW)) {
            assertFalse(kind.isZeroManaAutomaton(), kind + " is an Erodian cultist, not a Relc automaton");
            assertFalse(kind.isRelcAutomaton());
            assertFalse(kind.isPassive());
            assertTrue(EnemyProfile.of(kind).zeroMana());
        }
        assertFalse(EnemyKind.M9_SUFFERER.isZeroManaAutomaton());
        assertFalse(EnemyKind.M9_SUFFERER.isRelcAutomaton());
        assertFalse(EnemyKind.M9_SUFFERER.isPassive());
        assertFalse(EnemyProfile.of(EnemyKind.M9_SUFFERER).zeroMana());
        assertEquals(100.0D, EnemyProfile.of(EnemyKind.M9_SUFFERER).manaStart(), EPS);
        assertEquals(100.0D, EnemyProfile.of(EnemyKind.M9_SUFFERER).manaMax(), EPS);
        assertEquals(0.5D, EnemyProfile.of(EnemyKind.M9_SUFFERER).manaRegenPerTick(), EPS);

        assertEquals(EnemyKind.M6_HOLLOW, EnemyProfile.variantOf(EnemyKind.M6_ERODER));
        assertEquals(EnemyKind.M6_HOLLOW, EnemyProfile.variantOf(EnemyKind.M6_HOLLOW));
        assertEquals(EnemyKind.M9_SUFFERER, EnemyProfile.variantOf(EnemyKind.M9_SUFFERER));

        for (CombatPose pose : List.of(CombatPose.ERODER_STALK, CombatPose.ERODER_SLASH,
                CombatPose.HOLLOW_CARRY, CombatPose.HOLLOW_CLEAVE,
                CombatPose.SUFFERER_CHANNEL)) {
            assertEquals(pose, CombatPose.byName(pose.name()));
            assertFalse(pose.isCast(), pose + " must be non-casting");
        }
        assertTrue(new Perception.Candidate(1, EnemyKind.M6_HOLLOW, 5.0D,
                false, false).abnormal());
        assertFalse(new Perception.Candidate(1, EnemyKind.M6_ERODER, 5.0D,
                false, false).abnormal(), "only the hollow variant is an anomaly target");
        assertTrue(EnemyProfile.playableIds().containsAll(List.of(
                "m6_eroder", "m6_hollow", "m9_sufferer")));
    }

    private static void assertEntry(EnemyKind kind, double hp, double speed, double attack,
                                    double sanity, int tier, int windup, int cooldown,
                                    double reach, double trigger, double castCost,
                                    double castRange, double regen) {
        Entry e = EnemyProfile.of(kind);
        assertEquals(kind, e.kind());
        assertEquals(hp, e.maxHealth(), EPS);
        assertEquals(speed, e.moveSpeed(), EPS);
        assertEquals(attack, e.attackDamage(), EPS);
        assertEquals(0.0D, e.spellDamage(), EPS);
        assertEquals(sanity, e.sanityMax(), EPS);
        assertEquals(tier, e.tierCap());
        assertEquals(windup, e.windupTicks());
        assertEquals(cooldown, e.cooldownTicks());
        assertEquals(reach, e.reach(), EPS);
        assertEquals(trigger, e.triggerRange(), EPS);
        assertEquals(castCost, e.castManaCost(), EPS);
        assertEquals(castRange, e.castRange(), EPS);
        assertEquals(regen, e.manaRegenPerTick(), EPS);
    }

    @Test
    void hollowDisplayNamePretendsToBeEroderAndEntityHooksAreWired() throws IOException {
        assertEquals(EnemyKind.M6_ERODER, EnemyProfile.displayKind(EnemyKind.M6_HOLLOW),
                "M6_HOLLOW must not spoil itself through the overhead nameplate");
        assertEquals(EnemyKind.M6_ERODER, EnemyProfile.displayKind(EnemyKind.M6_ERODER),
                "the prototype still shows its real name");

        String entity = Files.readString(MAIN_SRC.resolve("enemy/TrialHumanoid.java"),
                StandardCharsets.UTF_8);
        assertTrue(entity.contains("EnemyProfile.displayKind(kind)"));
        assertTrue(entity.contains("case M6_ERODER, M6_HOLLOW -> new ItemStack(Items.IRON_HOE)"));
        assertTrue(entity.contains("case M9_SUFFERER -> ItemStack.EMPTY"));
        assertTrue(entity.contains("kind == EnemyKind.M9_SUFFERER\n"
                + "                    ? EnemyLinks.Board.suffererBoard() : new EnemyLinks.Board()"));
        assertTrue(entity.contains("public boolean applySuffererBacklash()"));
        assertTrue(entity.contains("this.vitals.drainMana(this.vitals.mana())"));
        assertTrue(entity.contains("applyBacklashSanityLoss("));
        assertTrue(entity.contains("SoundEvents.RESPAWN_ANCHOR_DEPLETE.value()"));
        assertTrue(entity.contains("public void die(DamageSource source)"));
        assertTrue(entity.contains("target.applySuffererBacklash()"));
        int backlashStart = entity.indexOf("public boolean applySuffererBacklash()");
        int backlashEnd = entity.indexOf("@Override\n    public void die", backlashStart);
        assertTrue(backlashStart >= 0 && backlashEnd > backlashStart);
        String backlash = entity.substring(backlashStart, backlashEnd);
        assertTrue(backlash.contains("mutateToFeralInPlace()"));
        assertFalse(backlash.contains("setKind("),
                "death backlash must mutate in place, never setKind");
        assertTrue(entity.contains("tickSuffererLinks(level)"));
        assertTrue(entity.contains("receiveSuffererMana(now, grant)"));
    }

    @Test
    void enemyGoalsWiresM6AndM9MovementAndSanityFloor() throws IOException {
        String goals = Files.readString(MAIN_SRC.resolve("enemy/EnemyGoals.java"),
                StandardCharsets.UTF_8);
        assertTrue(goals.contains("private void tickEroder(LivingEntity target)"));
        assertTrue(goals.contains("private void tickHollow(LivingEntity target)"));
        assertTrue(goals.contains("private void tickSufferer(LivingEntity target)"));
        assertTrue(goals.contains("case M6_ERODER -> tickEroder(target)"));
        assertTrue(goals.contains("case M6_HOLLOW -> tickHollow(target)"));
        assertTrue(goals.contains("case M9_SUFFERER -> tickSufferer(target)"));
        assertTrue(goals.contains("PlayerStats.addSanity(player, -8.0D)"));
        assertTrue(goals.contains("SoundEvents.SOUL_ESCAPE.value()"));
        assertTrue(goals.contains("SoundEvents.GLASS_BREAK, 0.85F, 1.45F"));
        assertTrue(goals.contains("CombatPose.SUFFERER_CHANNEL"));
        assertTrue(goals.contains("p.reach(), Math.toRadians(80.0D)"));
        assertTrue(goals.contains("Math.toRadians(60.0D)"));
    }

    // ============================================================ 资源 / 光丝 pure logic

    @Test
    void vitalsDrainBacklashPreservesMutationRatioAndNeverUsesCast() {
        EnemyVitals vitals = new EnemyVitals(100.0D, 100.0D, 1, 80.0D);
        assertEquals(30.0D, vitals.drainMana(30.0D), EPS);
        assertEquals(50.0D, vitals.mana(), EPS);
        assertEquals(50.0D, vitals.drainMana(999.0D), EPS);
        assertEquals(0.0D, vitals.mana(), EPS);
        assertEquals(0.0D, vitals.drainMana(10.0D), EPS);
        assertEquals(0.0D, vitals.drainMana(-5.0D), EPS);

        EnemyVitals low = new EnemyVitals(100.0D, 100.0D, 1, 30.0D);
        low.restore(30.0D, 30.0D, false);
        assertTrue(low.applyBacklashSanityLoss(EnemyLinks.SUFFERER_BACKLASH_SANITY_LOSS),
                "30 - 35 collapses the caster");
        assertEquals(0.0D, low.sanity(), EPS);
        assertTrue(low.isMutated());
        assertFalse(low.applyBacklashSanityLoss(35.0D), "already collapsed -> no second mutation");

        EnemyVitals mid = new EnemyVitals(100.0D, 100.0D, 1, 30.0D);
        mid.restore(30.0D, 80.0D, false);
        assertFalse(mid.applyBacklashSanityLoss(35.0D));
        assertEquals(45.0D, mid.sanity(), EPS);
        assertFalse(mid.isMutated());
        // At exactly 35 the accumulated backlash is complete; applyMutation keeps the health ratio.
        EnemyVitals exact = new EnemyVitals(100.0D, 100.0D, 1, 30.0D);
        exact.restore(45.0D, 35.0D, false);
        assertTrue(exact.applyBacklashSanityLoss(35.0D));
        EnemyVitals.Mutation mutation = exact.applyMutation(10.0F, 32.0F, 32.0F);
        assertTrue(mutation.applied());
        assertEquals(10.0F, mutation.health(), 1.0E-6F);
        assertEquals(10.0F / 32.0F, mutation.ratio(), 1.0E-6F);
    }

    @Test
    void suffererBoardIsOneFourteenBlockManaLinkWithNoShieldAndNoM5Recovery() {
        assertEquals(14.0D, EnemyLinks.SUFFERER_MAX_DISTANCE, EPS);
        assertEquals(50.0D, EnemyLinks.SUFFERER_MANA_PER_SECOND, EPS);
        assertEquals(2.5D, EnemyLinks.SUFFERER_MANA_PER_TICK, EPS);
        assertEquals(35.0D, EnemyLinks.SUFFERER_BACKLASH_SANITY_LOSS, EPS);
        assertEquals(0.0D, EnemyLinks.suffererManaPerTick(0), EPS);
        assertEquals(2.5D, EnemyLinks.suffererManaPerTick(1), EPS);
        assertEquals(2.5D, EnemyLinks.suffererManaPerTick(4), EPS, "same-type never stacks");

        Board board = Board.suffererBoard();
        Candidate caster = cand(10, EnemyKind.M4_OVERDRAFT, 13.9D, true, 100.0D, false);
        Candidate second = cand(11, EnemyKind.M4_CASTER, 10.0D, true, 100.0D, false);
        Candidate shield = cand(12, EnemyKind.M2_HEAVY, 3.0D, true, 0.0D, false);
        board.tick(List.of(caster, second, shield));
        List<Link> links = board.links();
        assertEquals(1, links.size(), "sufferer board maxLinks = 1");
        assertEquals(LinkType.MANA, links.get(0).type());
        assertEquals(11, links.get(0).entityId(), "within the same maxLinks the nearest caster wins");
        assertEquals(0, board.recoveryTicks());

        // M9 is not the M5 support: being hit does not clear the link or start 40t recovery.
        assertTrue(board.onDamaged());
        assertEquals(1, board.links().size());
        assertEquals(0, board.recoveryTicks());
        assertFalse(board.coolingDown());
        board.onDamaged(); // idempotent mode, still no recovery timer
        assertEquals(0, board.recoveryTicks());

        // Exactly 14.0 is inclusive; 14.01 is already out of range.
        Board edge = Board.suffererBoard();
        edge.tick(List.of(cand(20, EnemyKind.M4_CASTER, 14.0D, true, 100.0D, false)));
        assertEquals(1, edge.links().size());
        Board far = Board.suffererBoard();
        far.tick(List.of(cand(20, EnemyKind.M4_CASTER, 14.0001D, true, 100.0D, false)));
        assertTrue(far.links().isEmpty());

        // One tick without line of sight drops the independent sufferer link immediately.
        board.tick(List.of(cand(11, EnemyKind.M4_CASTER, 10.0D, false, 100.0D, false)));
        assertTrue(board.links().isEmpty(), "M9 keeps supplying only while LOS exists");

        // Shield eligibility is disabled, and zero-mana M2 can never become a MANA target.
        Board noShield = Board.suffererBoard();
        noShield.tick(List.of(shield, cand(13, EnemyKind.M2_HEAVY, 4.0D, true, 0.0D, false)));
        assertTrue(noShield.links().isEmpty());
    }

    private static Candidate cand(int id, EnemyKind kind, double distance, boolean los,
                                  double manaMax, boolean mutated) {
        return new Candidate(id, kind, distance, los, manaMax, mutated);
    }

    // ============================================================ R5 rooms / devices

    @Test
    void r5PlanFreezesRadiusAltarsBasinsAndWave() {
        assertEquals(RoomPlan.RoomKind.R5_PRAYER_HALL,
                RoomPlan.forSite(TrialRun.Room.NEST));
        assertTrue(RoomPlan.usesDevices(RoomPlan.RoomKind.R5_PRAYER_HALL));
        assertTrue(RoomPlan.usesDevices(RoomPlan.RoomKind.EVENT_CHAMBER));
        assertEquals(8.5D, RoomPlan.R5_INNER_RADIUS, EPS);
        assertEquals(20, RoomPlan.R5_EROSION_INTERVAL_TICKS);
        assertEquals(1.5D, RoomPlan.R5_EROSION_SANITY_STEP, EPS);

        assertAnchor(RoomPlan.R5_ALTAR_NORTH, 0, 66, -6, 2);
        assertAnchor(RoomPlan.R5_ALTAR_WEST, -5, 66, 3, 1);
        assertAnchor(RoomPlan.R5_ALTAR_EAST, 5, 66, 3, 3);
        assertEquals(List.of(RoomPlan.R5_ALTAR_NORTH, RoomPlan.R5_ALTAR_WEST,
                RoomPlan.R5_ALTAR_EAST), RoomPlan.R5_ALTARS);
        assertAnchor(RoomPlan.R5_BASIN_WEST, -3, 66, -2, 1);
        assertAnchor(RoomPlan.R5_BASIN_EAST, 3, 66, -2, 3);
        assertEquals(List.of(RoomPlan.R5_BASIN_WEST, RoomPlan.R5_BASIN_EAST), RoomPlan.R5_BASINS);
        assertPoint(RoomPlan.R5_SUFFERER, 0.5D, 66.0D, -2.5D);
        assertPoint(RoomPlan.R5_OVERDRAFT, -3.5D, 66.0D, -4.5D);
        assertPoint(RoomPlan.R5_ERODER_A, 4.5D, 66.0D, -1.5D);
        assertPoint(RoomPlan.R5_ERODER_B, -4.5D, 65.0D, 6.5D);

        assertAnchor(RoomPlan.EVENT_OPTION_2A, -4, 65, -2, 2);
        assertAnchor(RoomPlan.EVENT_OPTION_2B, 4, 65, -2, 2);
        assertAnchor(RoomPlan.EVENT_OPTION_3A, -5, 65, -2, 2);
        assertAnchor(RoomPlan.EVENT_OPTION_3B, 0, 65, -3, 2);
        assertAnchor(RoomPlan.EVENT_OPTION_3C, 5, 65, -2, 2);
        assertPoint(RoomPlan.EVENT_AMBUSH_POINT, 0.5D, 65.0D, -6.5D);

        List<RoomPlan.Spawn> r5 = RoomPlan.spawns(RoomPlan.RoomKind.R5_PRAYER_HALL);
        assertEquals(List.of(EnemyKind.M9_SUFFERER, EnemyKind.M4_OVERDRAFT,
                EnemyKind.M6_ERODER, EnemyKind.M6_ERODER),
                r5.stream().map(RoomPlan.Spawn::kind).toList());
        assertEquals(RoomPlan.Point.class, r5.get(0).at().getClass());
        assertTrue(RoomPlan.eventSpawns().isEmpty());
        assertEquals(RoomPlan.RoomKind.EVENT_CHAMBER, RoomPlan.eventSpec(7L).kind());

        boolean sawHollow = false;
        for (long seed = 0; seed < 256; seed++) {
            List<RoomPlan.Spawn> resolved = RoomPlan.r5Spawns(seed, 0.75D);
            long hollows = resolved.stream().filter(s -> s.kind() == EnemyKind.M6_HOLLOW).count();
            long eroders = resolved.stream().filter(s -> s.kind() == EnemyKind.M6_ERODER).count();
            assertEquals(2L, hollows + eroders, "two-eroder teaching family remains intact");
            assertTrue(eroders >= 1L, "at least one original ERODER teaching sample is preserved");
            if (hollows > 0) {
                sawHollow = true;
            }
        }
        assertTrue(sawHollow, "10%/18% curve must be reachable for some seeds");
        assertTrue(RoomPlan.r5Spawns(RoomPlan.r5DebugSeed(), 0.75D).stream()
                .anyMatch(s -> s.kind() == EnemyKind.M6_HOLLOW));
    }

    @Test
    void r5AltarsTakeTwentyTicksLockForeverAndInterruptBackToActive() {
        RoomDevices devices = RoomDevices.r5();
        assertEquals(5, devices.size());
        assertEquals(3, devices.totalPrayerAltars());
        assertEquals(0, devices.disruptedPrayerAltars());
        assertFalse(devices.allPrayerAltarsDisrupted());
        for (int id = 0; id < 3; id++) {
            DeviceView altar = devices.view(id);
            assertEquals(DeviceType.R5_PRAYER_ALTAR, altar.type());
            assertEquals(DeviceState.ACTIVE, altar.state());
            assertEquals(66, altar.y());
        }
        assertEquals(DeviceType.R5_INNER_BASIN, devices.view(3).type());
        assertEquals(DeviceState.BASIN_READY, devices.view(3).state());
        assertEquals(DeviceState.BASIN_READY, devices.view(4).state());

        devices.use(0, 21, 3.81D, 0.0D, 100L);
        assertEquals(DeviceState.ACTIVE, devices.view(0).state(), "3.81 > 3.8 cannot start");
        devices.use(0, 21, 3.8D, 0.0D, 101L);
        assertEquals(DeviceState.CHANNELING, devices.view(0).state());
        for (int i = 1; i <= 19; i++) {
            devices.tick(101L + i, channel(2.0D));
            assertEquals(DeviceState.CHANNELING, devices.view(0).state(), "tick " + i);
            assertFalse(devices.allPrayerAltarsDisrupted());
        }
        devices.tick(121L, channel(2.0D));
        assertEquals(DeviceState.DISABLED, devices.view(0).state());
        assertEquals(1, devices.disruptedPrayerAltars());
        devices.use(0, 21, 1.0D, 0.0D, 122L);
        devices.tick(123L, channel(2.0D));
        assertEquals(DeviceState.DISABLED, devices.view(0).state(), "DISABLED is permanent");

        // Channeling altar is interrupted by hurt / distance and returns to ACTIVE.
        devices.use(1, 22, 3.0D, 0.0D, 200L);
        assertEquals(DeviceState.CHANNELING, devices.view(1).state());
        devices.tick(201L, channel(2.0D));
        assertEquals(1, devices.interruptChannel(22));
        assertEquals(DeviceState.ACTIVE, devices.view(1).state());
        devices.use(1, 22, 3.0D, 0.0D, 202L);
        devices.tick(203L, channel(4.01D));
        assertEquals(DeviceState.ACTIVE, devices.view(1).state(),
                "leaving keep range resets channel progress to zero");

        devices.use(1, 22, 1.0D, 0.0D, 300L);
        devices.use(2, 23, 1.0D, 0.0D, 300L);
        for (int i = 1; i <= 20; i++) {
            devices.tick(300L + i, channel(1.0D));
        }
        assertEquals(3, devices.disruptedPrayerAltars());
        assertTrue(devices.allPrayerAltarsDisrupted());
        devices.tick(400L, TickInput.NONE);
        assertTrue(devices.allPrayerAltarsDisrupted(), "three altars stay permanently locked");
    }

    @Test
    void r5BasinsAreOneShotAndGrantExactlyOneEvent() {
        RoomDevices devices = RoomDevices.r5();
        Events tooFar = devices.use(3, 31, 3.81D, 0.0D, 10L);
        assertTrue(tooFar.basinGrants().isEmpty());
        assertEquals(DeviceState.BASIN_READY, devices.view(3).state());

        Events first = devices.use(3, 31, 3.8D, 0.0D, 11L);
        assertEquals(1, first.basinGrants().size());
        BasinGrant grant = first.basinGrants().get(0);
        assertEquals(3, grant.deviceId());
        assertEquals(31, grant.playerId());
        assertEquals(DeviceState.BASIN_USED, devices.view(3).state());
        Events second = devices.use(3, 31, 1.0D, 0.0D, 12L);
        assertTrue(second.basinGrants().isEmpty(), "BASIN_USED is idempotent");
        assertEquals(1, devices.view(3).interactionTicks());

        assertTrue(devices.use(4, 32, 1.0D, 0.0D, 13L).basinGrants().size() == 1);
        assertTrue(devices.use(4, 33, 1.0D, 0.0D, 14L).basinGrants().isEmpty());
        assertEquals(25.0D, RoomDevices.BASIN_MANA, EPS);
        assertEquals(12.0D, RoomDevices.BASIN_SANITY, EPS);
    }

    @Test
    void eventOptionsEncodeOrdinAndOptionIntoExistingFlagsAndResolveOnce() {
        for (EventKind kind : EventKind.values()) {
            RoomDevices devices = RoomDevices.event(kind);
            assertEquals(kind.optionCount(), devices.size());
            for (int i = 0; i < kind.optionCount(); i++) {
                DeviceView option = devices.view(i);
                assertEquals(DeviceType.EVENT_OPTION, option.type());
                assertEquals(DeviceState.EVENT_AVAILABLE, option.state());
                assertEquals(kind.ordinal(), RoomDevices.decodeEventOrdinal(option.visualFlags()));
                assertEquals(i, RoomDevices.decodeEventOptionIndex(option.visualFlags()));
                assertEquals(RoomDevices.encodeEventOptionFlags(kind.ordinal(), i),
                        option.visualFlags());
            }
        }
        assertEquals(0x12, RoomDevices.encodeEventOptionFlags(1, 2));
        assertEquals(0xF, RoomDevices.decodeEventOrdinal(0xF0));
        assertEquals(0xF, RoomDevices.decodeEventOptionIndex(0xFF));

        RoomDevices devices = RoomDevices.event(EventKind.OBSERVATION_EXPERIMENT);
        Events wrongDistance = devices.use(1, 41, 4.21D, 0.0D, 100L);
        assertTrue(wrongDistance.eventSelections().isEmpty());
        assertEquals(DeviceState.EVENT_AVAILABLE, devices.view(1).state());
        Events chosen = devices.use(1, 41, 4.20D, 0.0D, 101L);
        assertEquals(1, chosen.eventSelections().size());
        EventSelection selection = chosen.eventSelections().get(0);
        assertEquals(1, selection.deviceId());
        assertEquals(EventKind.OBSERVATION_EXPERIMENT.ordinal(), selection.eventOrdinal());
        assertEquals(1, selection.optionIndex());
        assertEquals(41, selection.playerId());
        assertEquals(DeviceState.EVENT_CHOSEN, devices.view(1).state());
        assertEquals(DeviceState.EVENT_LOCKED, devices.view(0).state());
        assertEquals(DeviceState.EVENT_LOCKED, devices.view(2).state());
        assertTrue(devices.eventResolved());

        Events again = devices.use(1, 41, 1.0D, 0.0D, 102L);
        assertTrue(again.eventSelections().isEmpty());
        assertTrue(devices.use(0, 41, 1.0D, 0.0D, 103L).eventSelections().isEmpty());
        assertEquals(DeviceState.EVENT_CHOSEN, devices.view(1).state());
        assertFalse(chosen.isEmpty());
    }

    // ============================================================ R5 clear / erosion

    @Test
    void r5ClearIgnoresWaveEmptyAndRequiresAllThreeAltarsExactlyOnce() {
        assertEquals(RoomPlan.RoomKind.R5_PRAYER_HALL,
                RoomPlan.forSite(TrialRun.Room.NEST));
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R5_PRAYER_HALL,
                false, false, false, false, false, true, false),
                "killing every enemy must NOT auto-clear R5 while altars remain");
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R5_PRAYER_HALL,
                false, false, false, false, false, false, false));
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R5_PRAYER_HALL,
                true, false, true, false, false, false, false),
                "all three altars clear even with hostiles alive");
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R5_PRAYER_HALL,
                false, false, true, false, false, true, false));
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R5_PRAYER_HALL,
                false, false, true, false, false, false, true),
                "already cleared -> no second signal");

        // Old 4 / 5 arg overloads remain usable: R5 only accepts the altar objective.
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R5_PRAYER_HALL,
                true, false, false));
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R5_PRAYER_HALL,
                false, true, false));
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R5_PRAYER_HALL,
                true, false, false, false));
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R5_PRAYER_HALL,
                false, true, false, false),
                "5-arg compatibility accepts the altar objective in either target slot");
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R5_PRAYER_HALL,
                false, false, true, false));

        boolean cleared = false;
        int signals = 0;
        for (int tick = 0; tick < 10; tick++) {
            if (RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R5_PRAYER_HALL,
                    false, false, true, false, false, true, cleared)) {
                signals++;
                cleared = true;
            }
        }
        assertEquals(1, signals, "R5 altar clear is one-shot");
    }

    @Test
    void r5ErosionOnlyOuterRingWithHostilesAndUnfinishedAltars() {
        RoomPlan.RoomKind r5 = RoomPlan.RoomKind.R5_PRAYER_HALL;
        assertFalse(RoomRuntime.shouldApplyR5Erosion(r5, false, false, true, 8.5D),
                "8.5 is inclusive inner safe radius");
        assertTrue(RoomRuntime.shouldApplyR5Erosion(r5, false, false, true, 8.5001D));
        assertFalse(RoomRuntime.shouldApplyR5Erosion(r5, false, true, true, 9.0D),
                "wave-empty stops erosion");
        assertFalse(RoomRuntime.shouldApplyR5Erosion(r5, true, false, true, 9.0D),
                "all altars disrupted stops erosion");
        assertFalse(RoomRuntime.shouldApplyR5Erosion(r5, false, false, false, 9.0D),
                "outside room bounds does not erode");
        assertFalse(RoomRuntime.shouldApplyR5Erosion(RoomPlan.RoomKind.R1_OBSERVATION,
                false, false, true, 9.0D));
    }

    @Test
    void eventChamberClearWaitsForResolvedEventAndAmbush() {
        RoomPlan.RoomKind event = RoomPlan.RoomKind.EVENT_CHAMBER;
        assertFalse(RoomRuntime.shouldSignalClear(event,
                false, false, false, false, false, true, false),
                "no event resolved -> no clear even if wave is already empty");
        assertTrue(RoomRuntime.shouldSignalClear(event,
                false, false, false, true, false, false, false),
                "non-ambush option clears immediately after selection");
        assertFalse(RoomRuntime.shouldSignalClear(event,
                false, false, false, true, true, false, false),
                "LAST_CAST A ambush still alive -> no clear");
        assertTrue(RoomRuntime.shouldSignalClear(event,
                false, false, false, true, true, true, false),
                "ambush successfully spawned then killed -> clear");
        assertFalse(RoomRuntime.shouldSignalClear(event,
                false, false, false, true, false, false, true));
        assertFalse(RoomRuntime.shouldSignalClear(event, false, false, false));
        assertTrue(RoomRuntime.shouldSignalClear(event, true, true, false));
        assertTrue(RoomRuntime.shouldSignalClear(event, true, false, false, false),
                "5-arg compatibility: resolved + no ambush flag");
        assertFalse(RoomRuntime.shouldSignalClear(event, true, true, false, false),
                "5-arg compatibility: ambush flag set and wave still non-empty");
        assertTrue(RoomRuntime.shouldSignalClear(event, true, true, true, false),
                "5-arg compatibility: ambush flag set but wave empty");
    }

    // ============================================================ RunEventState

    @Test
    void eventKindsAreDeterministicAndAllFourAreReachable() {
        for (EventKind kind : EventKind.values()) {
            assertEquals(kind, EventKind.byId(kind.id()));
            assertEquals(kind, EventKind.byOrdinal(kind.ordinal()));
            assertNotNull(kind.id());
            assertEquals(2 + (kind == EventKind.OBSERVATION_EXPERIMENT
                            || kind == EventKind.INCOMPLETE_RECORD
                            || kind == EventKind.FAULTY_SUPPLY ? 1 : 0),
                    kind.optionCount());
        }
        assertNull(EventKind.byId("unknown"));
        assertNull(EventKind.byId(null));
        assertNull(EventKind.byOrdinal(-1));
        assertNull(EventKind.byOrdinal(8));
        boolean[] seen = new boolean[EventKind.values().length];
        for (long seed = 0; seed < 256; seed++) {
            EventKind picked = EventKind.pickForSeed(seed);
            assertEquals(picked, EventKind.pickForSeed(seed));
            seen[picked.ordinal()] = true;
        }
        for (boolean hit : seen) {
            assertTrue(hit, "all eight event kinds should be reachable across seeds");
        }
    }

    @Test
    void overdraftAndAnomalyImmediateEffectsAndNextCombatBonusesAreExact() {
        RunEventState s = new RunEventState();
        assertFalse(s.interludeOffered());
        assertFalse(s.interludeActive());
        s.startEvent(EventKind.OVERDRAFT_CREDIT);
        assertTrue(s.interludeOffered());
        assertTrue(s.interludeActive());
        Resolution credit = s.resolveOption(EventKind.OVERDRAFT_CREDIT, 0);
        assertFalse(credit.alreadyResolved());
        assertEquals(60.0D, credit.manaGain(), EPS);
        assertEquals(0.0D, credit.healthGain(), EPS);
        assertEquals(0.82D, credit.sanityMultiplier(), EPS);
        assertEquals(82.0D, credit.sanityAfter(100.0D), EPS);
        assertFalse(s.interludeActive());
        assertTrue(s.hasPendingModifiers());
        assertFalse(s.hasActiveModifiers());
        assertEquals(1.0F, s.outgoingDamageMultiplier(false), 1.0E-6F,
                "resolving in the event room must not activate the next-room bonus");
        assertEquals(1.0F, s.outgoingDamageMultiplier(true), 1.0E-6F);
        assertTrue(s.activateForNextCombat());
        assertEquals(1.20F, s.outgoingDamageMultiplier(false), 1.0E-6F);
        assertEquals(1.20F, s.outgoingDamageMultiplier(true), 1.0E-6F);
        assertEquals(1.0F, s.incomingDamageMultiplier(), 1.0E-6F);
        assertEquals(0.0D, s.onCombatCleared(), EPS);
        assertEquals(1.0F, s.outgoingDamageMultiplier(false), 1.0E-6F,
                "bonus expires after exactly one combat room");
        assertFalse(s.hasActiveModifiers());
        assertFalse(s.activateForNextCombat(), "pending was already consumed once");

        RunEventState decline = new RunEventState();
        decline.startEvent(EventKind.OVERDRAFT_CREDIT);
        Resolution health = decline.resolveOption(EventKind.OVERDRAFT_CREDIT, 1);
        assertEquals(4.0D, health.healthGain(), EPS);
        assertEquals(0.0D, health.manaGain(), EPS);
        assertEquals(1.0D, health.sanityMultiplier(), EPS);
        assertFalse(decline.hasPendingModifiers());
        assertFalse(decline.activateForNextCombat());

        RunEventState observe = new RunEventState();
        observe.startEvent(EventKind.ANOMALY_OBSERVATION);
        Resolution obs = observe.resolveOption(EventKind.ANOMALY_OBSERVATION, 0);
        assertEquals(0.75D, obs.sanityMultiplier(), EPS);
        assertEquals(65.0D, obs.sanityAfter(100.0D), EPS, "forced below the 70% perception gate");
        assertEquals(65.0D, obs.sanityAfter(90.0D), EPS);
        assertEquals(60.0D, obs.sanityAfter(80.0D), EPS);
        assertEquals(37.5D, obs.sanityAfter(50.0D), EPS);
        assertEquals(65.0D, RunEventState.targetSanityAfterObserve(90.0D), EPS);
        assertEquals(60.0D, RunEventState.targetSanityAfterObserve(80.0D), EPS);
        assertEquals(37.5D, RunEventState.targetSanityAfterObserve(50.0D), EPS);
        assertTrue(observe.activateForNextCombat());
        assertTrue(observe.forcedAnomalyReveal());
        assertEquals(1.0F, observe.outgoingDamageMultiplier(false), 1.0E-6F);
        assertEquals(35.0D, observe.onCombatCleared(), EPS,
                "ANOMALY option 0 grants +35 clear MP on the next combat clear");
        assertFalse(observe.forcedAnomalyReveal(), "forced reveal is exactly one combat room");

        RunEventState rational = new RunEventState();
        rational.startEvent(EventKind.ANOMALY_OBSERVATION);
        Resolution rationalR = rational.resolveOption(EventKind.ANOMALY_OBSERVATION, 1);
        assertEquals(1.15D, rationalR.sanityMultiplier(), EPS);
        assertEquals(115.0D, rationalR.sanityAfter(100.0D), EPS);
        assertFalse(rational.hasPendingModifiers());
        assertFalse(rational.forcedAnomalyReveal());
    }

    @Test
    void lastCastAmbushAndExperimentModifiersAreExactAndSingleUse() {
        RunEventState ambush = new RunEventState();
        ambush.startEvent(EventKind.LAST_CAST);
        Resolution spawn = ambush.resolveOption(EventKind.LAST_CAST, 0);
        assertTrue(spawn.ambushFeralPending());
        assertFalse(spawn.hasImmediateEffect());
        assertTrue(ambush.spawnAmbushFeral());
        assertFalse(ambush.hasPendingModifiers(), "1.30 buff waits for the ambush kill");
        assertFalse(ambush.activateForNextCombat());
        ambush.startEvent(EventKind.LAST_CAST); // idempotent re-entry must not erase the pending ambush
        assertTrue(ambush.spawnAmbushFeral());
        assertTrue(ambush.resolveOption(EventKind.LAST_CAST, 0).alreadyResolved());

        Resolution completion = ambush.completeLastCastAmbush();
        assertFalse(completion.alreadyResolved());
        assertEquals(6.0D, completion.healthGain(), EPS);
        assertFalse(completion.ambushFeralPending());
        assertFalse(ambush.spawnAmbushFeral());
        assertTrue(ambush.hasPendingModifiers());
        assertTrue(ambush.activateForNextCombat());
        assertEquals(1.30F, ambush.outgoingDamageMultiplier(false), 1.0E-6F);
        assertEquals(1.30F, ambush.outgoingDamageMultiplier(true), 1.0E-6F);
        assertEquals(0.0D, ambush.onCombatCleared(), EPS);
        assertEquals(1.0F, ambush.outgoingDamageMultiplier(false), 1.0E-6F);
        Resolution duplicate = ambush.completeLastCastAmbush();
        assertTrue(duplicate.alreadyResolved());
        assertEquals(0.0D, duplicate.healthGain(), EPS);
        assertFalse(ambush.hasPendingModifiers());

        RunEventState extinguish = new RunEventState();
        extinguish.startEvent(EventKind.LAST_CAST);
        Resolution ext = extinguish.resolveOption(EventKind.LAST_CAST, 1);
        assertEquals(30.0D, ext.manaGain(), EPS);
        assertEquals(1.10D, ext.sanityMultiplier(), EPS);
        assertFalse(ext.ambushFeralPending());
        assertFalse(extinguish.spawnAmbushFeral());

        RunEventState melee = new RunEventState();
        melee.startEvent(EventKind.OBSERVATION_EXPERIMENT);
        Resolution meleeData = melee.resolveOption(EventKind.OBSERVATION_EXPERIMENT, 0);
        assertFalse(meleeData.alreadyResolved());
        assertTrue(melee.activateForNextCombat());
        assertEquals(0.85F, melee.outgoingDamageMultiplier(false), 1.0E-6F);
        assertEquals(1.35F, melee.outgoingDamageMultiplier(true), 1.0E-6F);
        assertEquals(1.0F, melee.incomingDamageMultiplier(), 1.0E-6F);
        assertEquals(2.0D, melee.extraManaRegenPerSecond(), EPS);
        melee.onCombatCleared();
        assertEquals(1.0F, melee.outgoingDamageMultiplier(false), 1.0E-6F);
        assertEquals(0.0D, melee.extraManaRegenPerSecond(), EPS);

        RunEventState spell = new RunEventState();
        spell.startEvent(EventKind.OBSERVATION_EXPERIMENT);
        spell.resolveOption(EventKind.OBSERVATION_EXPERIMENT, 1);
        assertTrue(spell.activateForNextCombat());
        assertEquals(1.35F, spell.outgoingDamageMultiplier(false), 1.0E-6F);
        assertEquals(0.85F, spell.outgoingDamageMultiplier(true), 1.0E-6F);
        assertEquals(0.85F, spell.incomingDamageMultiplier(), 1.0E-6F);
        assertEquals(0.0D, spell.extraManaRegenPerSecond(), EPS);

        RunEventState refuse = new RunEventState();
        refuse.startEvent(EventKind.OBSERVATION_EXPERIMENT);
        Resolution refused = refuse.resolveOption(EventKind.OBSERVATION_EXPERIMENT, 2);
        assertEquals(4.0D, refused.healthGain(), EPS);
        assertFalse(refuse.hasPendingModifiers());
        assertFalse(refuse.activateForNextCombat());
    }

    @Test
    void repeatedResolveIsIdempotentAndResetClearsEverything() {
        RunEventState s = new RunEventState();
        s.startEvent(EventKind.OBSERVATION_EXPERIMENT);
        Resolution first = s.resolveOption(EventKind.OBSERVATION_EXPERIMENT, 0);
        assertFalse(first.alreadyResolved());
        Resolution second = s.resolveOption(EventKind.OBSERVATION_EXPERIMENT, 0);
        assertTrue(second.alreadyResolved());
        assertEquals(0.0D, second.manaGain(), EPS);
        assertEquals(0.0D, second.healthGain(), EPS);
        assertEquals(1.0D, second.sanityMultiplier(), EPS);
        s.startEvent(EventKind.OBSERVATION_EXPERIMENT); // reopening the same resolved event is inert
        assertFalse(s.interludeActive());
        Resolution reopened = s.resolveOption(EventKind.OBSERVATION_EXPERIMENT, 0);
        assertTrue(reopened.alreadyResolved());
        assertFalse(reopened.hasImmediateEffect());
        assertTrue(s.hasPendingModifiers(), "reopening must not double/clear the one pending modifier set");
        assertTrue(s.activateForNextCombat());
        assertEquals(1.35F, s.outgoingDamageMultiplier(true), 1.0E-6F,
                "second submission must not stack 1.35 * 1.35");
        assertEquals(0.0D, s.onCombatCleared(), EPS);
        Resolution afterClear = s.resolveOption(EventKind.OBSERVATION_EXPERIMENT, 0);
        assertTrue(afterClear.alreadyResolved());
        assertFalse(s.hasActiveModifiers());

        RunEventState reset = new RunEventState();
        reset.startInterlude(77L);
        EventKind kind = reset.offeredKind();
        assertNotNull(kind);
        reset.resolveOption(kind, 0);
        reset.activateForNextCombat();
        assertTrue(reset.interludeOffered());
        reset.reset();
        assertFalse(reset.interludeOffered());
        assertFalse(reset.interludeActive());
        assertNull(reset.offeredKind());
        assertFalse(reset.isResolved(kind));
        assertFalse(reset.hasPendingModifiers());
        assertFalse(reset.hasActiveModifiers());
        assertFalse(reset.spawnAmbushFeral());
        assertFalse(reset.forcedAnomalyReveal());
        assertEquals(1.0F, reset.outgoingDamageMultiplier(false), 1.0E-6F);
        assertEquals(1.0F, reset.incomingDamageMultiplier(), 1.0E-6F);
        assertEquals(0.0D, reset.extraManaRegenPerSecond(), EPS);
        assertFalse(reset.activateForNextCombat());
    }

    // ============================================================ wiring / source gates

    @Test
    void runtimeAndTrialsWireR5EventsErosionAndCrossRoomMultipliers() throws IOException {
        String runtime = Files.readString(MAIN_SRC.resolve("trial/room/RoomRuntime.java"),
                StandardCharsets.UTF_8);
        String trials = Files.readString(MAIN_SRC.resolve("trial/Trials.java"),
                StandardCharsets.UTF_8);
        String debug = Files.readString(MAIN_SRC.resolve("command/TrialDebug.java"),
                StandardCharsets.UTF_8);
        String commands = Files.readString(MAIN_SRC.resolve("command/EWCommands.java"),
                StandardCharsets.UTF_8);

        assertTrue(runtime.contains("public static boolean shouldApplyR5Erosion("));
        assertTrue(runtime.contains("tickR5Erosion()"));
        assertTrue(runtime.contains("completeEventAmbush()"));
        assertTrue(runtime.contains("eventAmbushPending"));
        assertTrue(runtime.contains("mob.brain().resetToFeral()"),
                "LAST_CAST ambush must explicitly be enraged and target the player");
        assertTrue(runtime.contains("events.basinGrants()"));
        assertTrue(runtime.contains("events.eventSelections()"));
        assertTrue(runtime.contains("resolution.sanityAfter(PlayerStats.sanity(player))"));
        assertTrue(runtime.contains("R5_PRAYER_HALL"));
        assertTrue(runtime.contains("EVENT_CHAMBER"));
        assertTrue(runtime.contains("PlayerStats.addSanity(attacker, -PASSIVE_HURT_SANITY_PENALTY)"));
        assertTrue(runtime.contains("enforceForcedAnomalyReveal()"));
        assertTrue(runtime.contains("PlayerStats.setSanity(owner, 65.0D)"));

        assertTrue(trials.contains("private final RunEventState eventState = new RunEventState()"));
        assertTrue(trials.contains("run.room()==3 && !eventState.interludeOffered()"));
        assertTrue(trials.contains("private void enterEventInterlude()"));
        assertTrue(trials.contains("eventState.activateForNextCombat()"));
        assertTrue(trials.contains("eventState.onCombatCleared()"));
        assertTrue(trials.contains("t.eventState.outgoingDamageMultiplier(spell)"));
        assertTrue(trials.contains("eventState.incomingDamageMultiplier()"));
        assertTrue(trials.contains("eventState.extraManaRegenPerSecond()"));
        assertTrue(trials.contains("eventState.reset()"));
        assertTrue(trials.contains("roomRuntime.setEventState(eventState)"));
        assertTrue(trials.contains("RoomRuntime.createEvent"));
        assertTrue(trials.contains("TrialDebug.debugIncomingDamageMultiplier"));
        assertTrue(trials.contains("TrialDebug.debugOutgoingDamageMultiplier"));

        assertTrue(debug.contains("private static final RunEventState debugEventState"));
        assertTrue(debug.contains("Commands.literal(\"pair7\")"));
        assertTrue(debug.contains("Commands.literal(\"pair8\")"));
        assertTrue(debug.contains("Commands.literal(\"r5\")"));
        assertTrue(debug.contains("eventNode()"));
        assertTrue(debug.contains("private static int startEventRoom("));
        assertTrue(debug.contains("EnemyKind.M6_ERODER, EnemyKind.M6_HOLLOW"));
        assertTrue(debug.contains("EnemyKind.M9_SUFFERER, EnemyKind.M4_OVERDRAFT"));
        assertTrue(debug.contains("debugEventState.activateForNextCombat()"));
        assertTrue(debug.contains("debugEventState.onCombatCleared()"));
        int startRoom = debug.indexOf("private static int startRoom(");
        int startEventRoom = debug.indexOf("private static int startEventRoom(");
        assertTrue(startRoom >= 0 && startEventRoom > startRoom);
        assertFalse(debug.substring(startRoom, startEventRoom).contains("debugEventState.reset()"),
                "starting the follow-up combat room must preserve the chosen event's pending modifiers");
        assertTrue(commands.contains("TrialDebug.eventNode()"),
                "/ew debug event must be registered under the existing debug root");
    }

    @Test
    void pureEventStateHasNoMinecraftOrForbiddenMutableDependencies() throws IOException {
        Path file = MAIN_SRC.resolve("trial/RunEventState.java");
        String source = Files.readString(file, StandardCharsets.UTF_8);
        assertFalse(source.contains("import net.minecraft"));
        assertFalse(source.contains("net.minecraft."));
        assertFalse(source.contains("com.ew.ew.client"));
        assertFalse(source.contains("import com.ew.ew.trial.TrialRun"));
        for (String line : source.split("\\R")) {
            if (line.trim().startsWith("import ")) {
                assertTrue(line.trim().startsWith("import java."),
                        "RunEventState imports only JDK java.* types: " + line.trim());
            }
        }
        assertTrue(source.contains("public record Resolution("));
        assertTrue(source.contains("public boolean activateForNextCombat()"));
        assertTrue(source.contains("public double onCombatCleared()"));
        assertTrue(source.contains("public void reset()"));
        assertTrue(source.contains("enum EventKind"));
        assertTrue(source.contains("OVERDRAFT_CREDIT(\"overdraft\", 2)"));
        assertTrue(source.contains("ANOMALY_OBSERVATION(\"observe\", 2)"));
        assertTrue(source.contains("LAST_CAST(\"last_cast\", 2)"));
        assertTrue(source.contains("OBSERVATION_EXPERIMENT(\"experiment\", 3)"));

        String network = Files.readString(MAIN_SRC.resolve("net/EWNetwork.java"),
                StandardCharsets.UTF_8);
        assertTrue(network.contains("public static final String VERSION = \"18\""));
        String trialRun = Files.readString(MAIN_SRC.resolve("trial/TrialRun.java"),
                StandardCharsets.UTF_8);
        assertFalse(trialRun.contains("RunEventState"));
    }

    private static TickInput channel(double distance) {
        return new TickInput() {
            @Override
            public double channelDistance(int deviceId, int playerId) {
                return distance;
            }
        };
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
