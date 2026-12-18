package com.ew.ew.enemy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ew.ew.enemy.BossBrain.Arbiter;
import com.ew.ew.enemy.BossBrain.Arbiter.Module;
import com.ew.ew.enemy.BossBrain.Phase;
import com.ew.ew.enemy.BossBrain.Prayer;
import com.ew.ew.enemy.BossBrain.Prayer.EndingRoute;
import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.EnemyProfile.Entry;
import com.ew.ew.trial.TrialRun;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomDevices.BrokenStructure;
import com.ew.ew.trial.room.RoomDevices.DeviceState;
import com.ew.ew.trial.room.RoomDevices.DeviceType;
import com.ew.ew.trial.room.RoomDevices.DeviceView;
import com.ew.ew.trial.room.RoomDevices.Events;
import com.ew.ew.trial.room.RoomDevices.ModuleLock;
import com.ew.ew.trial.room.RoomDevices.TickInput;
import com.ew.ew.trial.room.RoomPlan;
import com.ew.ew.trial.room.ThreatBudget;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * S31 0.31.0-beta：第一幕双多阶段 Boss、双专属场地与双路线结局。
 */
class S31Act1BossesTest {

    private static final double EPS = 1.0E-9D;
    private static final Path MAIN_SRC = Path.of("src/main/java/com/ew/ew");

    // ============================================================ BossBrain.Arbiter

    @Test
    void arbiterPhaseThresholdsAreMonotonicBothDirections() {
        Arbiter a = new Arbiter();
        assertEquals(Phase.PHASE_1, a.phase());
        a.tick(0.71D);
        assertEquals(Phase.PHASE_1, a.phase());
        a.tick(0.70D);
        assertEquals(Phase.PHASE_2, a.phase());
        a.tick(0.351D);
        assertEquals(Phase.PHASE_2, a.phase());
        a.tick(0.35D);
        assertEquals(Phase.PHASE_3, a.phase());
        a.tick(0.99D);
        assertEquals(Phase.PHASE_3, a.phase(), "phase can never regress");
        a.advancePhase(0.50D);
        assertEquals(Phase.PHASE_3, a.phase());
        a.tick(Double.NaN);
        assertEquals(Phase.PHASE_3, a.phase());
    }

    @Test
    void arbiterLocksAtMostTwoModulesFor240TicksAndIsConcurrencyIdempotent() {
        Arbiter a = new Arbiter();
        assertEquals(Module.HEAVY, a.activeModule());
        assertTrue(a.tryLockModule(Module.HEAVY));
        assertEquals(240, a.lockRemaining(Module.HEAVY));
        assertTrue(a.isLocked(Module.HEAVY));
        assertEquals(1, a.lockedCount());
        assertEquals(Module.STRIKER, a.activeModule(),
                "locking the active module immediately rotates to the next unlocked");

        assertFalse(a.tryLockModule(Module.HEAVY), "same module lock is idempotent");
        assertTrue(a.tryLockModule(Module.STRIKER));
        assertEquals(2, a.lockedCount());
        assertEquals(Module.BOW, a.activeModule());
        assertFalse(a.tryLockModule(Module.BOW),
                "a third simultaneous lock is rejected so the boss never deadlocks");
        assertFalse(a.tryLockModule(null));
        assertEquals(Module.BOW, a.activeModule());

        for (int i = 0; i < 239; i++) {
            a.tick(1.0D);
        }
        assertEquals(1, a.lockRemaining(Module.HEAVY));
        assertEquals(1, a.lockRemaining(Module.STRIKER));
        a.tick(1.0D);
        assertEquals(0, a.lockRemaining(Module.HEAVY));
        assertEquals(0, a.lockRemaining(Module.STRIKER));
        assertEquals(0, a.lockedCount());
        assertFalse(a.isLocked(Module.HEAVY));
        assertTrue(a.tryLockModule(Module.BOW), "expired lock can be re-used");
    }

    @Test
    void arbiterPackCodecAndP3FeintTrueTelegraphProtectionWork() {
        Arbiter a = new Arbiter();
        a.advancePhase(0.50D);
        assertTrue(a.tryLockModule(Module.HEAVY));
        assertTrue(a.tryLockModule(Module.STRIKER));
        int code = a.packState();
        assertEquals(Phase.PHASE_2, Arbiter.unpackPhase(code));
        assertEquals(Module.BOW, Arbiter.unpackModule(code));
        assertTrue(Arbiter.unpackLocked(code, Module.HEAVY));
        assertTrue(Arbiter.unpackLocked(code, Module.STRIKER));
        assertFalse(Arbiter.unpackLocked(code, Module.BOW));
        assertFalse(Arbiter.unpackLocked(code, null));

        Arbiter p1 = new Arbiter();
        assertNull(p1.beginP3FeintSwitch(Module.BOW),
                "P3 feint cannot begin before reaching PHASE_3");
        p1.advancePhase(0.34D);
        assertEquals(Module.BOW, p1.beginP3FeintSwitch(Module.BOW));
        assertTrue(p1.isP3Feinting());
        assertTrue(p1.pendingTrueTelegraphTicks() >= 12);
        assertEquals(Module.BOW, p1.activeModule());
        Module kept = p1.beginP3FeintSwitch(Module.HEAVY);
        assertEquals(Module.BOW, kept, "true telegraph target is immutable during protection");
        assertEquals(Module.BOW, p1.activeModule());
        for (int i = 0; i < 11; i++) {
            p1.tick(0.34D);
        }
        assertTrue(p1.isP3Feinting());
        assertTrue(p1.pendingTrueTelegraphTicks() >= 1);
        p1.tick(0.34D);
        assertFalse(p1.isP3Feinting());
        assertEquals(0, p1.pendingTrueTelegraphTicks());
        assertEquals(Module.HEAVY, p1.beginP3FeintSwitch(Module.HEAVY),
                "after the true telegraph protection expires, a new feint may switch");
    }

    @Test
    void arbiterP2P3AdaptiveArmorUsesTwentyFivePercentPerStackAndTwentyTickCooldown() {
        AdaptiveArmor armor = new AdaptiveArmor();
        assertEquals(0.25D, AdaptiveArmor.DR_PER_STACK, EPS);
        assertEquals(20, AdaptiveArmor.GAIN_COOLDOWN_TICKS);
        armor.recordAndScaleDamage(0, AdaptiveArmor.DamageCategory.MELEE, 100.0D);
        armor.recordAndScaleDamage(20, AdaptiveArmor.DamageCategory.MELEE, 100.0D);
        armor.recordAndScaleDamage(40, AdaptiveArmor.DamageCategory.MELEE, 100.0D);
        assertEquals(3, armor.stacks());
        assertEquals(0.25D, armor.damageMultiplier(AdaptiveArmor.DamageCategory.MELEE), EPS);
        assertEquals(25.0D, armor.recordAndScaleDamage(40, AdaptiveArmor.DamageCategory.MELEE,
                100.0D), EPS, "P3 B1 armor is 75% max reduction, never immunity");
    }

    // ============================================================ BossBrain.Prayer

    @Test
    void prayerPhaseThresholdsNodesAndPackCodecAreFrozen() {
        Prayer p = new Prayer();
        assertEquals(Phase.PHASE_1, p.phase());
        p.tick(0.70D, 160.0D, 100.0D);
        assertEquals(Phase.PHASE_2, p.phase());
        p.tick(0.351D, 160.0D, 100.0D);
        assertEquals(Phase.PHASE_2, p.phase());
        p.tick(0.35D, 160.0D, 100.0D);
        assertEquals(Phase.PHASE_3, p.phase());
        p.tick(1.0D, 160.0D, 100.0D);
        assertEquals(Phase.PHASE_3, p.phase());
        assertEquals(80, Prayer.SACRIFICE_INTERVAL_TICKS);
        assertEquals(1.2D, Prayer.NODE_MANA_PER_TICK, EPS);
        assertEquals(2, Prayer.MAX_ACOLYTES);
        p.setActiveNodes(9);
        assertEquals(3, p.activeNodes());
        p.setActiveNodes(-4);
        assertEquals(0, p.activeNodes());

        Prayer code = new Prayer();
        code.setActiveNodes(2);
        code.tick(0.50D, 100.0D, 100.0D);
        int packed = code.packState();
        assertEquals(Phase.PHASE_2, Prayer.unpackPrayerPhase(packed));
        assertEquals(2, Prayer.unpackPrayerNodes(packed));
        assertFalse(Prayer.unpackPrayerMutated(packed));
        assertFalse(Prayer.unpackPrayerOverdrafting(packed));
        Prayer overdraft = new Prayer();
        assertTrue(overdraft.shouldCastSacrifice(0.0D));
        assertTrue(overdraft.isOverdrafting());
        int od = overdraft.packState();
        assertEquals(Phase.PHASE_1, Prayer.unpackPrayerPhase(od));
        assertEquals(0, Prayer.unpackPrayerNodes(od));
        assertFalse(Prayer.unpackPrayerMutated(od));
        assertTrue(Prayer.unpackPrayerOverdrafting(od));
    }

    @Test
    void prayerSacrificeWalksUnifiedOverdraftFormulaAt80tAndZerosInAboutFortySeconds() {
        EnemyVitals vitals = EnemyVitals.forProfile(EnemyProfile.of(EnemyKind.B2_PRAYER));
        Prayer prayer = new Prayer();
        prayer.setActiveNodes(3);
        assertFalse(prayer.shouldCastSacrifice(0.0D), "nodes alive means no sacrifice");
        prayer.setActiveNodes(0);
        vitals.drainMana(vitals.mana() - 1.0D);
        assertTrue(prayer.shouldCastSacrifice(vitals.mana()));
        assertTrue(prayer.isOverdrafting());
        assertFalse(prayer.shouldCastSacrifice(0.0D), "80t cooldown is armed by the sacrifice");

        // Reset a fresh machine and simulate until atomic mutation.
        Prayer sim = new Prayer();
        sim.setActiveNodes(0);
        EnemyVitals v = EnemyVitals.forProfile(EnemyProfile.of(EnemyKind.B2_PRAYER));
        v.drainMana(v.mana() - 1.0D);
        int ticks = 0;
        int casts = 0;
        while (!sim.isMutated() && ticks < 1000) {
            sim.tick(1.0D, v.mana(), v.sanity());
            if (sim.isMutated()) {
                break;
            }
            if (sim.shouldCastSacrifice(v.mana())) {
                double cost = v.collapseManaCost(EnemyProfile.of(EnemyKind.B2_PRAYER).manaMax());
                EnemyVitals.CastQuote quote = v.cast(cost,
                        EnemyProfile.of(EnemyKind.B2_PRAYER).tierCap(), true);
                assertTrue(quote.allowed());
                casts++;
                if (quote.mutationDue() || v.sanity() <= 0.0D) {
                    assertEquals(0.0D, v.sanity(), EPS, "last sacrifice must hit exact zero");
                    assertTrue(sim.applyMutationOnce());
                    break;
                }
            }
            ticks++;
        }
        assertTrue(sim.isMutated());
        assertEquals(Phase.PHASE_3, sim.phase());
        assertEquals(0.0D, v.sanity(), EPS);
        assertTrue(casts >= 10 && casts <= 12, "roughly ten 10%-sanity sacrifices");
        assertTrue(ticks >= 700 && ticks <= 900,
                "about 35..40 seconds (700..800t) to empty sanity, got " + ticks);
        assertFalse(sim.applyMutationOnce(), "atomic single mutation");
        assertEquals(EndingRoute.FULL_MUTATION, sim.resolveOnDeath(v.sanity()));
    }

    @Test
    void prayerMutationAndEndingRoutesAreAtomicLockedAndDistinct() {
        Prayer lucid = new Prayer();
        assertEquals(EndingRoute.PENDING, lucid.ending());
        assertEquals(EndingRoute.LUCID_TERMINATION, lucid.resolveOnDeath(55.0D));
        assertEquals("止祷者", lucid.ending().title());
        assertEquals("静祷遗核", lucid.ending().core());
        assertTrue(lucid.applyMutationOnce());
        assertEquals(Phase.PHASE_3, lucid.phase());
        assertEquals(EndingRoute.LUCID_TERMINATION, lucid.resolveOnDeath(0.0D),
                "ending already locked at death cannot flip after post-death mutation");

        Prayer mutated = new Prayer();
        assertTrue(mutated.applyMutationOnce());
        assertFalse(mutated.applyMutationOnce());
        assertEquals(Phase.PHASE_3, mutated.phase());
        assertEquals(EndingRoute.FULL_MUTATION, mutated.resolveOnDeath(80.0D));
        assertEquals("弑信者", mutated.ending().title());
        assertEquals("裂信残核", mutated.ending().core());
        assertEquals(EndingRoute.FULL_MUTATION, mutated.resolveOnDeath(100.0D));

        Prayer zero = new Prayer();
        assertEquals(EndingRoute.FULL_MUTATION, zero.resolveOnDeath(0.0D),
                "zero sanity at death is full mutation even without flag");
        Prayer pending = new Prayer();
        assertEquals(EndingRoute.PENDING, pending.ending());
    }

    // ============================================================ profiles / poses / entity

    @Test
    void b1B2ProfilesAreFrozenWithBossFlagsAndZeroManaRules() {
        assertEquals(20, EnemyKind.values().length);
        Entry b1 = EnemyProfile.of(EnemyKind.B1_ARBITER);
        assertEquals(EnemyKind.B1_ARBITER, b1.kind());
        assertEquals(260.0D, b1.maxHealth(), EPS);
        assertEquals(0.23D, b1.moveSpeed(), EPS);
        assertEquals(14.0D, b1.attackDamage(), EPS);
        assertEquals(0.0D, b1.spellDamage(), EPS);
        assertEquals(0.0D, b1.manaMax(), EPS);
        assertEquals(0.0D, b1.manaStart(), EPS);
        assertEquals(100.0D, b1.sanityMax(), EPS);
        assertEquals(0, b1.tierCap());
        assertEquals(18, b1.windupTicks());
        assertEquals(28, b1.cooldownTicks());
        assertEquals(4.2D, b1.reach(), EPS);
        assertEquals(3.6D, b1.triggerRange(), EPS);
        assertEquals(0.0D, b1.castManaCost(), EPS);
        assertEquals(22.0D, b1.castRange(), EPS);
        assertEquals(0.0D, b1.manaRegenPerTick(), EPS);
        assertTrue(EnemyKind.B1_ARBITER.isBoss());
        assertTrue(EnemyKind.B1_ARBITER.isZeroManaAutomaton());
        assertFalse(EnemyKind.B1_ARBITER.isRelcAutomaton());
        assertFalse(EnemyKind.B1_ARBITER.isPassive());
        assertTrue(b1.zeroMana());
        assertEquals(EnemyKind.B1_ARBITER, EnemyProfile.variantOf(EnemyKind.B1_ARBITER));

        Entry b2 = EnemyProfile.of(EnemyKind.B2_PRAYER);
        assertEquals(240.0D, b2.maxHealth(), EPS);
        assertEquals(0.20D, b2.moveSpeed(), EPS);
        assertEquals(9.0D, b2.attackDamage(), EPS);
        assertEquals(6.5D, b2.spellDamage(), EPS);
        assertEquals(160.0D, b2.manaMax(), EPS);
        assertEquals(160.0D, b2.manaStart(), EPS);
        assertEquals(100.0D, b2.sanityMax(), EPS);
        assertEquals(2, b2.tierCap());
        assertEquals(20, b2.windupTicks());
        assertEquals(24, b2.cooldownTicks());
        assertEquals(3.2D, b2.reach(), EPS);
        assertEquals(2.8D, b2.triggerRange(), EPS);
        assertEquals(40.0D, b2.castManaCost(), EPS);
        assertEquals(18.0D, b2.castRange(), EPS);
        assertEquals(0.0D, b2.manaRegenPerTick(), EPS);
        assertTrue(EnemyKind.B2_PRAYER.isBoss());
        assertFalse(EnemyKind.B2_PRAYER.isZeroManaAutomaton());
        assertFalse(EnemyKind.B2_PRAYER.isRelcAutomaton());
        assertFalse(EnemyKind.B2_PRAYER.isPassive());
        assertFalse(b2.zeroMana());
        assertEquals(EnemyKind.B2_PRAYER, EnemyProfile.variantOf(EnemyKind.B2_PRAYER));
        assertFalse(EnemyKind.B1_ARBITER.isCaster());
        assertFalse(EnemyKind.B2_PRAYER.isCaster());
    }

    @Test
    void eightNewPosesHaveExactCastClassification() {
        for (CombatPose pose : List.of(CombatPose.ARBITER_HEAVY_SWEEP,
                CombatPose.ARBITER_STRIKER_DASH, CombatPose.ARBITER_BOW_LOCK,
                CombatPose.ARBITER_FEINT_SHIFT, CombatPose.PRAYER_FERAL_RAMPAGE)) {
            assertFalse(pose.isCast(), pose.name());
        }
        for (CombatPose pose : List.of(CombatPose.PRAYER_CHANT,
                CombatPose.PRAYER_RING, CombatPose.PRAYER_SACRIFICE)) {
            assertTrue(pose.isCast(), pose.name());
        }
        for (String pose : List.of("ARBITER_HEAVY_SWEEP", "ARBITER_STRIKER_DASH",
                "ARBITER_BOW_LOCK", "ARBITER_FEINT_SHIFT", "PRAYER_FERAL_RAMPAGE",
                "PRAYER_CHANT", "PRAYER_RING", "PRAYER_SACRIFICE")) {
            assertEquals(pose, CombatPose.byName(pose).name());
        }
    }

    @Test
    void bossEntityHooksWireStateSyncScaleWeaponAndAtomicPrayerMutation() throws IOException {
        String entity = Files.readString(MAIN_SRC.resolve("enemy/TrialHumanoid.java"),
                StandardCharsets.UTF_8);
        assertTrue(entity.contains("DATA_BOSS_STATE"));
        assertTrue(entity.contains("private BossBrain.Arbiter arbiterBrain"));
        assertTrue(entity.contains("private BossBrain.Prayer prayerBrain"));
        assertTrue(entity.contains("public int getBossStateCode()"));
        assertTrue(entity.contains("public boolean isBoss()"));
        assertTrue(entity.contains("public BossBrain.Phase getBossPhase()"));
        assertTrue(entity.contains("public BossBrain.Arbiter.Module getArbiterModule()"));
        assertTrue(entity.contains("public boolean isArbiterModuleLocked("));
        assertTrue(entity.contains("public int getPrayerActiveNodes()"));
        assertTrue(entity.contains("public boolean isPrayerMutated()"));
        assertTrue(entity.contains("public boolean isPrayerOverdrafting()"));
        assertTrue(entity.contains("case B1_ARBITER -> 0.90D"));
        assertTrue(entity.contains("case B2_PRAYER -> 0.65D"));
        assertTrue(entity.contains("scaleValue = 2.05D"));
        assertTrue(entity.contains("scaleValue = 1.32D"));
        assertTrue(entity.contains("case B1_ARBITER -> new ItemStack(Items.NETHERITE_SWORD)"));
        assertTrue(entity.contains("case B2_PRAYER -> ItemStack.EMPTY"));
        assertTrue(entity.contains("kind == EnemyKind.B1_ARBITER"));
        assertTrue(entity.contains("this.arbiterBrain.phase() != BossBrain.Phase.PHASE_1"));
        assertTrue(entity.contains("public boolean lockArbiterModule("));
        assertTrue(entity.contains("this.adaptiveArmor.reset()"));
        assertTrue(entity.contains("SoundEvents.BEACON_DEACTIVATE"));
        assertTrue(entity.contains("tickArbiterBowLock("));
        assertTrue(entity.contains("getKind() == EnemyKind.B2_PRAYER && this.mutated"));
        assertTrue(entity.contains("|| getKind() == EnemyKind.B2_PRAYER"));

        int start = entity.indexOf("public boolean mutatePrayerInPlace()");
        int end = entity.indexOf("// ------------------------------------------------------------ 受伤 / 死亡", start);
        assertTrue(start > 0 && end > start);
        String mutation = entity.substring(start, end);
        assertFalse(mutation.contains("setKind("), "B2 mutation must never switch to M1_FERAL");
        assertFalse(mutation.contains("applyKind("));
        assertFalse(mutation.contains("setHealth("), "B2 mutation must preserve residual health");
        assertTrue(mutation.contains("this.mutated = true"));
        assertTrue(mutation.contains("CombatPose.PRAYER_FERAL_RAMPAGE"));
        assertTrue(mutation.contains("SoundEvents.GLASS_BREAK"));
        assertTrue(mutation.contains("SoundEvents.WARDEN_SONIC_BOOM"));
        assertTrue(mutation.contains("selectFeralTarget(server)"));
        assertTrue(mutation.contains("getKind() != EnemyKind.B2_PRAYER"));
    }

    @Test
    void bossAiUsesModulesFeintBeaconPillarsRingAndUnifiedSacrifice() throws IOException {
        String goals = Files.readString(MAIN_SRC.resolve("enemy/EnemyGoals.java"),
                StandardCharsets.UTF_8);
        assertTrue(goals.contains("case B1_ARBITER -> tickArbiter(target)"));
        assertTrue(goals.contains("case B2_PRAYER -> tickPrayer(target)"));
        assertTrue(goals.contains("private void tickArbiter(LivingEntity target)"));
        assertTrue(goals.contains("private void tickPrayer(LivingEntity target)"));
        assertTrue(goals.contains("CombatPose.ARBITER_FEINT_SHIFT"));
        assertTrue(goals.contains("beginP3FeintSwitch("));
        assertTrue(goals.contains("SoundEvents.BEACON_ACTIVATE"));
        assertTrue(goals.contains("Math.toRadians(75.0D)"));
        assertTrue(goals.contains("notifyBreakerSlam("));
        assertTrue(goals.contains("arbiterModuleTicks == 8"));
        assertTrue(goals.contains("CombatPose.ARBITER_STRIKER_DASH"));
        assertTrue(goals.contains("CombatPose.ARBITER_BOW_LOCK"));
        assertTrue(goals.contains("CombatPose.PRAYER_SACRIFICE"));
        assertTrue(goals.contains("vitals().collapseManaCost(p.manaMax())"));
        assertTrue(goals.contains("vitals().cast(cost, p.tierCap(), true)"));
        assertTrue(goals.contains("4.8D * 4.8D"));
        assertTrue(goals.contains("12.0D"));
        assertTrue(goals.contains("CombatPose.PRAYER_FERAL_RAMPAGE"));
        assertTrue(goals.contains("private void resolvePrayerRingDamage()"));
        assertTrue(goals.contains("prayerRingNext"));
    }

    // ============================================================ RoomPlan

    @Test
    void coreForSiteStaysLegacyAndResolveSiteKindDeterministicallyRotatesBosses() {
        assertEquals(RoomPlan.RoomKind.LEGACY,
                RoomPlan.forSite(TrialRun.Room.CORE), "S24/S25 contract must stay");
        boolean sawB1 = false;
        boolean sawB2 = false;
        for (long seed = 0; seed < 256; seed++) {
            boolean prayer = RoomPlan.coreUsesPrayerBoss(seed);
            assertEquals(prayer, RoomPlan.coreUsesPrayerBoss(seed));
            assertEquals(prayer ? RoomPlan.RoomKind.BOSS_PRAYER : RoomPlan.RoomKind.BOSS_ARBITER,
                    RoomPlan.resolveSiteKind(TrialRun.Room.CORE, seed));
            sawB1 |= !prayer;
            sawB2 |= prayer;
        }
        assertTrue(sawB1 && sawB2, "deterministic 50/50 CORE boss rotation");
        assertFalse(RoomPlan.coreUsesPrayerBoss(RoomPlan.b1DebugSeed()));
        assertTrue(RoomPlan.coreUsesPrayerBoss(RoomPlan.b2DebugSeed()));
        assertTrue(RoomPlan.usesDevices(RoomPlan.RoomKind.BOSS_ARBITER));
        assertTrue(RoomPlan.usesDevices(RoomPlan.RoomKind.BOSS_PRAYER));

        RoomPlan.Spec b1 = RoomPlan.bossSpec(RoomPlan.RoomKind.BOSS_ARBITER, 11L);
        assertEquals(TrialRun.Room.CORE, b1.site());
        assertEquals(RoomPlan.RoomKind.BOSS_ARBITER, b1.kind());
        RoomPlan.Spec b2 = RoomPlan.bossSpec(RoomPlan.RoomKind.BOSS_PRAYER, 22L);
        assertEquals(TrialRun.Room.CORE, b2.site());
        assertEquals(RoomPlan.RoomKind.BOSS_PRAYER, b2.kind());
        assertThrows(IllegalArgumentException.class,
                () -> RoomPlan.bossSpec(RoomPlan.RoomKind.R6_COGNITION_CORRIDOR, 1L));
    }

    @Test
    void b1B2FrozenAnchorsPillarsNodesAndProtectedCellsHaveZeroOverlap() {
        assertAnchor(RoomPlan.B1_TERM_HEAVY, -11, 68, 0, 1);
        assertAnchor(RoomPlan.B1_TERM_STRIKER, 11, 68, 0, 3);
        assertAnchor(RoomPlan.B1_TERM_BOW, 0, 68, -11, 2);
        assertEquals(3, RoomPlan.B1_TERMINALS.size());
        assertPoint(RoomPlan.B1_SPAWN, 0.5D, 65.0D, -4.5D);
        assertAnchor(RoomPlan.B2_NODE_NORTH, 0, 66, -8, 2);
        assertAnchor(RoomPlan.B2_NODE_WEST, -7, 66, 3, 1);
        assertAnchor(RoomPlan.B2_NODE_EAST, 7, 66, 3, 3);
        assertEquals(3, RoomPlan.B2_NODES.size());
        assertPoint(RoomPlan.B2_SPAWN, 0.5D, 66.0D, -2.5D);
        assertPoint(RoomPlan.B2_ACOLYTE_WEST, -5.5D, 65.0D, -4.5D);
        assertPoint(RoomPlan.B2_ACOLYTE_EAST, 5.5D, 65.0D, -4.5D);

        assertEquals(6, RoomPlan.B1_PILLARS.size());
        int[][] pillars = {{-5, -4}, {5, -4}, {-6, 2}, {6, 2}, {-4, 7}, {4, 7}};
        Set<String> all = new HashSet<>();
        for (int i = 0; i < pillars.length; i++) {
            List<int[]> area = RoomPlan.b1PillarBlocks(i);
            assertEquals(3, area.size());
            int pillarX = pillars[i][0];
            int pillarZ = pillars[i][1];
            for (int y = 65; y <= 67; y++) {
                int row = y;
                assertTrue(area.stream().anyMatch(b -> b[0] == pillarX
                        && b[1] == row && b[2] == pillarZ));
            }
            for (int[] b : area) {
                assertTrue(RoomPlan.inside(b[0], b[1], b[2]));
                assertFalse(RoomPlan.isProtectedB1Cell(b[0], b[1], b[2]),
                        "pillar block overlaps B1 protected spawn/stairs/exit");
                assertTrue(all.add(b[0] + ":" + b[1] + ":" + b[2]));
            }
        }
        assertTrue(RoomPlan.b1PillarBlocks(-1).isEmpty());
        assertTrue(RoomPlan.b1PillarBlocks(6).isEmpty());
        assertTrue(RoomPlan.isProtectedB1Cell(0, 65, 8));
        assertTrue(RoomPlan.isProtectedB1Cell(-13, 65, 0));
    }

    // ============================================================ RoomDevices

    @Test
    void b1TerminalsLockTwoModulesFor240TicksAndThirdIsRejected() {
        RoomDevices devices = RoomDevices.b1();
        assertEquals(9, devices.size());
        for (int i = 0; i < 3; i++) {
            DeviceView v = devices.view(i);
            assertEquals(DeviceType.B1_MODULE_TERMINAL, v.type());
            assertEquals(DeviceState.LOCK_AVAILABLE, v.state());
            assertEquals(i, v.visualFlags());
        }
        for (int i = 0; i < 6; i++) {
            DeviceView v = devices.view(3 + i);
            assertEquals(DeviceType.B1_COVER_PILLAR, v.type());
            assertEquals(DeviceState.STRUCTURE_INTACT, v.state());
            assertEquals(i, v.visualFlags());
        }
        assertTrue(devices.use(0, 7, 4.01D, 0.0D, 1L).moduleLocks().isEmpty());
        Events first = devices.use(0, 7, 4.0D, 0.0D, 2L);
        assertEquals(1, first.moduleLocks().size());
        ModuleLock lock = first.moduleLocks().get(0);
        assertEquals(0, lock.deviceId());
        assertEquals(0, lock.moduleOrdinal());
        assertEquals(7, lock.playerId());
        assertEquals(DeviceState.LOCK_ACTIVE, devices.view(0).state());
        assertEquals(240, devices.view(0).durationTicks());
        assertEquals(240, devices.view(0).interactionTicks());
        assertEquals(1, devices.activeLockCount());
        assertTrue(devices.use(0, 8, 1.0D, 0.0D, 3L).moduleLocks().isEmpty(),
                "same terminal cannot be double-locked by a second player");
        assertEquals(1, devices.use(1, 9, 1.0D, 0.0D, 4L).moduleLocks().size());
        assertEquals(2, devices.activeLockCount());
        assertTrue(devices.use(2, 10, 1.0D, 0.0D, 5L).moduleLocks().isEmpty(),
                "third terminal is rejected while two locks are active");
        assertEquals(DeviceState.LOCK_AVAILABLE, devices.view(2).state());

        for (int i = 0; i < 239; i++) {
            devices.tick(100L + i, TickInput.NONE);
        }
        assertEquals(2, devices.activeLockCount());
        devices.tick(339L, TickInput.NONE);
        assertEquals(0, devices.activeLockCount());
        for (int i = 0; i < 3; i++) {
            assertEquals(DeviceState.LOCK_AVAILABLE, devices.view(i).state());
        }
    }

    @Test
    void b1HeavySlamBreaksOnlyWhitelistedPillarsInsideRadius() {
        RoomDevices devices = RoomDevices.b1();
        Events far = devices.onBreakerSlam(14.0D, 65.0D, 14.0D);
        assertTrue(far.brokenStructures().isEmpty());
        Events near = devices.onBreakerSlam(-4.5D, 65.0D, -3.5D);
        assertEquals(1, near.brokenStructures().size());
        BrokenStructure broken = near.brokenStructures().get(0);
        assertEquals(3, broken.deviceId());
        assertEquals(0, broken.breakableIndex());
        assertEquals(DeviceState.STRUCTURE_BROKEN, devices.view(3).state());
        assertEquals(DeviceState.STRUCTURE_INTACT, devices.view(4).state());
        assertTrue(devices.onBreakerSlam(-4.5D, 65.0D, -3.5D).brokenStructures().isEmpty(),
                "repeated slam is idempotent");
        Events other = devices.onBreakerSlam(4.5D, 65.0D, 6.5D);
        assertEquals(1, other.brokenStructures().size());
        assertEquals(8, other.brokenStructures().get(0).deviceId());
    }

    @Test
    void b2NodesAreUntouchableInP1ThenChannelTwentyTicksToPermanentDisruption() {
        RoomDevices devices = RoomDevices.b2();
        assertEquals(3, devices.size());
        for (int i = 0; i < 3; i++) {
            DeviceView v = devices.view(i);
            assertEquals(DeviceType.B2_MANA_NODE, v.type());
            assertEquals(DeviceState.NODE_ACTIVE, v.state());
            assertEquals(i, v.visualFlags());
        }
        assertEquals(3, devices.activeManaNodeCount());
        assertFalse(devices.bossNodesDisruptable());
        assertTrue(devices.use(0, 5, 1.0D, 0.0D, 1L).isEmpty());
        assertEquals(DeviceState.NODE_ACTIVE, devices.view(0).state(),
                "P1 nodes are supply-only and cannot be disrupted");

        devices.setBossNodesDisruptable(true);
        assertTrue(devices.bossNodesDisruptable());
        assertTrue(devices.use(0, 5, 3.81D, 0.0D, 2L).isEmpty());
        devices.use(0, 5, 3.80D, 0.0D, 3L);
        assertEquals(DeviceState.CHANNELING, devices.view(0).state());
        TickInput remote = new TickInput() {
            @Override
            public double channelDistance(int deviceId, int playerId) {
                return 1.0D;
            }

            @Override
            public double nearestEnemyDistance(int deviceId) {
                return 99.0D;
            }
        };
        for (int i = 0; i < 19; i++) {
            devices.tick(10L + i, remote);
        }
        assertEquals(DeviceState.CHANNELING, devices.view(0).state());
        assertEquals(3, devices.activeManaNodeCount());
        devices.tick(29L, remote);
        assertEquals(DeviceState.NODE_DISRUPTED, devices.view(0).state());
        assertEquals(2, devices.activeManaNodeCount());
        assertTrue(devices.use(0, 6, 1.0D, 0.0D, 30L).isEmpty());
        assertEquals(DeviceState.NODE_DISRUPTED, devices.view(0).state());
    }

    @Test
    void b2NodeChannelCancelsWhenPlayerLeavesOrP1Returns() {
        RoomDevices devices = RoomDevices.b2();
        devices.setBossNodesDisruptable(true);
        devices.use(1, 7, 1.0D, 0.0D, 1L);
        assertEquals(DeviceState.CHANNELING, devices.view(1).state());
        TickInput gone = new TickInput() {
            @Override
            public double channelDistance(int deviceId, int playerId) {
                return Double.NaN;
            }

            @Override
            public double nearestEnemyDistance(int deviceId) {
                return 99.0D;
            }
        };
        devices.tick(2L, gone);
        assertEquals(DeviceState.NODE_ACTIVE, devices.view(1).state());
        devices.use(2, 8, 1.0D, 0.0D, 3L);
        assertEquals(DeviceState.CHANNELING, devices.view(2).state());
        devices.setBossNodesDisruptable(false);
        assertEquals(DeviceState.NODE_ACTIVE, devices.view(2).state());
    }

    // ============================================================ wiring / endings / guards

    @Test
    void runtimeAndTrialsWireBossClearEndingRecordsAndRewards() throws IOException {
        String runtime = Files.readString(MAIN_SRC.resolve("trial/room/RoomRuntime.java"),
                StandardCharsets.UTF_8);
        String trials = Files.readString(MAIN_SRC.resolve("trial/Trials.java"),
                StandardCharsets.UTF_8);
        String debug = Files.readString(MAIN_SRC.resolve("command/TrialDebug.java"),
                StandardCharsets.UTF_8);
        String commands = Files.readString(MAIN_SRC.resolve("command/EWCommands.java"),
                StandardCharsets.UTF_8);

        assertTrue(runtime.contains("public boolean isBossRoom()"));
        assertTrue(runtime.contains("public BossBrain.Prayer.EndingRoute bossEndingRoute()"));
        assertTrue(runtime.contains("humanoid.prayerBrain().resolveOnDeath("));
        assertTrue(runtime.contains("if (bossDied)"));
        assertTrue(runtime.contains("return safeClear();"));
        assertTrue(runtime.contains("private void tickPrayerBossMechanics("));
        assertTrue(runtime.contains("nodes * BossBrain.Prayer.NODE_MANA_PER_TICK"));
        assertTrue(runtime.contains("BossBrain.Prayer.MAX_ACOLYTES"));
        assertTrue(runtime.contains("RoomPlan.B2_ACOLYTE_WEST"));
        assertTrue(runtime.contains("RoomPlan.B2_ACOLYTE_EAST"));
        assertTrue(runtime.contains("devices.setBossNodesDisruptable("));
        assertTrue(runtime.contains("mob.setBreakerSlamHandler(this::onBreakerSlam)"));
        assertTrue(runtime.contains("events.moduleLocks()"));
        assertTrue(runtime.contains("boss.lockArbiterModule("));
        assertTrue(runtime.contains("RoomPlan.RoomKind.BOSS_ARBITER"));
        assertTrue(runtime.contains("case BOSS_ARBITER, BOSS_PRAYER -> waveEmpty;"));
        assertFalse(runtime.contains("level.explode"));

        assertTrue(trials.contains("private String bossEndingReport"));
        assertTrue(trials.contains("roomRuntime.isBossRoom()"));
        assertTrue(trials.contains("private void settleBossEnding()"));
        assertTrue(trials.contains("第一幕终局 · 清醒终止（称号：止祷者）· 获静祷遗核"));
        assertTrue(trials.contains("第一幕终局 · 彻底异化（称号：弑信者）· 获裂信残核"));
        assertTrue(trials.contains("ew:last_trial"));
        assertTrue(trials.contains("bossEndingReport"));
        assertTrue(trials.contains("彻底异化／弑信者／裂信残核"));
        assertTrue(trials.contains("断供节点 "));
        assertTrue(trials.contains("buildState.grantBonusUpgrade(seed)"));
        assertFalse(trials.contains("EntityType.RAVAGER"),
                "legacy CORE Ravager path must be fully retired");
        assertFalse(trials.contains("coreRoarSpawns"),
                "legacy roar-spider path must be fully retired");
        assertTrue(trials.contains("RoomPlan.resolveSiteKind(run.site(),seed)"));
        assertTrue(debug.contains("public static LiteralArgumentBuilder<CommandSourceStack> bossNode()"));
        assertTrue(debug.contains("Commands.literal(\"boss\")"));
        assertTrue(debug.contains("RoomPlan.RoomKind.BOSS_ARBITER"));
        assertTrue(debug.contains("RoomPlan.RoomKind.BOSS_PRAYER"));
        assertTrue(debug.contains("RoomPlan.bossSpec(kind, seed)"));
        assertTrue(debug.contains("room.bossEndingRoute()"));
        assertTrue(debug.contains("ew:last_trial"));
        assertTrue(commands.contains("TrialDebug.bossNode()"));
        assertTrue(commands.contains("TrialDebug.pingNode()"));
        assertFalse(commands.contains("Commands.literal(\"boss\")"),
                "/ew debug boss must only be registered through TrialDebug.bossNode");
    }

    @Test
    void bossTurnAndEndingTextsMatchContract() throws IOException {
        String runtime = Files.readString(MAIN_SRC.resolve("trial/room/RoomRuntime.java"),
                StandardCharsets.UTF_8);
        String trials = Files.readString(MAIN_SRC.resolve("trial/Trials.java"),
                StandardCharsets.UTF_8);
        assertTrue(trials.contains("清醒终止"));
        assertTrue(trials.contains("止祷者"));
        assertTrue(trials.contains("静祷遗核"));
        assertTrue(trials.contains("彻底异化"));
        assertTrue(trials.contains("弑信者"));
        assertTrue(trials.contains("裂信残核"));
        assertTrue(trials.contains("剩余理智 "));
        assertTrue(trials.contains("节点 "));
    }

    @Test
    void protocolStaysEighteenAndPureBossBrainHasZeroMinecraftDependency() throws IOException {
        String brain = Files.readString(MAIN_SRC.resolve("enemy/BossBrain.java"),
                StandardCharsets.UTF_8);
        assertFalse(brain.contains("net.minecraft"));
        assertFalse(brain.contains("com.ew.ew.client"));
        for (String line : brain.split("\\R")) {
            if (line.trim().startsWith("import ")) {
                assertTrue(line.trim().startsWith("import java."),
                        "BossBrain leaked non-JDK import: " + line.trim());
            }
        }
        assertTrue(brain.contains("public static final class Arbiter"));
        assertTrue(brain.contains("public static final class Prayer"));
        assertTrue(brain.contains("public enum Phase"));
        assertTrue(brain.contains("public enum EndingRoute"));
        assertTrue(brain.contains("P3_MIN_TRUE_TELEGRAPH_TICKS = 12"));
        assertTrue(brain.contains("LOCKOUT_TICKS = 240"));
        assertTrue(brain.contains("MAX_SIMULTANEOUS_LOCKS = 2"));
        assertTrue(brain.contains("SACRIFICE_INTERVAL_TICKS = 80"));
        assertTrue(brain.contains("NODE_MANA_PER_TICK = 1.2D"));
        assertTrue(brain.contains("MAX_ACOLYTES = 2"));

        String network = Files.readString(MAIN_SRC.resolve("net/EWNetwork.java"),
                StandardCharsets.UTF_8);
        assertTrue(network.contains("public static final String VERSION = \"18\""));
        String trialRun = Files.readString(MAIN_SRC.resolve("trial/TrialRun.java"),
                StandardCharsets.UTF_8);
        assertFalse(trialRun.contains("BossBrain"));
        assertFalse(trialRun.contains("BOSS_ARBITER"));
        assertFalse(trialRun.contains("BOSS_PRAYER"));

        String budget = Files.readString(MAIN_SRC.resolve("trial/room/ThreatBudget.java"),
                StandardCharsets.UTF_8);
        assertTrue(budget.contains("case B1_ARBITER -> \"B1\""));
        assertTrue(budget.contains("case B2_PRAYER -> \"B2\""));
        assertEquals(2, ThreatBudget.capSpecialFamilies(List.of(
                EnemyKind.B1_ARBITER, EnemyKind.B2_PRAYER), 2).size());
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
