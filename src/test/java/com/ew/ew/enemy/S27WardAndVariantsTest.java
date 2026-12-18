package com.ew.ew.enemy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.ew.ew.enemy.EnemyLock.LockConfig;
import com.ew.ew.enemy.EnemyLock.Shot;
import com.ew.ew.enemy.EnemyLock.Stage;
import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.EnemyProfile.Entry;
import com.ew.ew.trial.TrialRun;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomDevices.DeviceState;
import com.ew.ew.trial.room.RoomDevices.DeviceType;
import com.ew.ew.trial.room.RoomDevices.DeviceView;
import com.ew.ew.trial.room.RoomPlan;
import com.ew.ew.trial.room.RoomRuntime;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * S27（0.27.0-alpha）静默病房「谁才是敌人」的纯逻辑门禁：
 * <ul>
 *   <li>四种新 {@link EnemyKind} 冻结数值与 0 MP 世界观约束；</li>
 *   <li>{@link EnemyLock} 空弦首轮假锁 → 干响 → 10t 停顿 → 二段 10/5 快真锁 → 24t 恢复；</li>
 *   <li>渐进变体曲线：前 20% 绝对 0%、前中期每房最多 1 只、教学样本保护、同 seed 确定；</li>
 *   <li>R3 三份记录的幂等收集、M12 不占名额、非清敌单次 clear 与被动人形独立托管；</li>
 *   <li>{@code EnemyCodecServerSafetyTest} 仍负责全包零客户端引用与 12 种总表校验。</li>
 * </ul>
 */
class S27WardAndVariantsTest {

    private static final double EPS = 1.0E-9D;
    private static final Path MAIN_SRC = Path.of("src/main/java/com/ew/ew");

    // ============================================================ S27 profiles / poses

    @Test
    void s27ProfilesMatchFrozenNumbersAndZeroManaRules() {
        assertEquals(18, EnemyKind.values().length, "S30 total public enemy kinds");
        for (EnemyKind kind : List.of(EnemyKind.M13_WARDEN, EnemyKind.M3_STRIKER,
                EnemyKind.M7_EMPTY_STRING, EnemyKind.PASSIVE_PATIENT)) {
            assertTrue(kind.implemented(), kind + " must be spawnable in S27");
            assertNotNull(EnemyProfile.of(kind), "profile for " + kind);
        }

        assertEntry(EnemyKind.M13_WARDEN, 36.0D, 0.24D, 5.5D, 0.0D, 0.0D, 100.0D,
                0, 10, 20, 2.9D, 2.55D, 0.0D);
        assertEntry(EnemyKind.M3_STRIKER, 26.0D, 0.33D, 4.5D, 0.0D, 0.0D, 100.0D,
                0, 12, 15, 2.65D, 3.6D, 0.0D);
        assertEntry(EnemyKind.M7_EMPTY_STRING, 28.0D, 0.27D, 10.0D, 0.0D, 0.0D, 100.0D,
                0, 15, 24, 2.0D, 0.0D, 22.0D);
        assertEntry(EnemyKind.PASSIVE_PATIENT, 24.0D, 0.14D, 0.0D, 0.0D, 0.0D, 100.0D,
                0, 20, 40, 0.0D, 0.0D, 0.0D);

        for (EnemyKind kind : List.of(EnemyKind.M13_WARDEN, EnemyKind.M3_STRIKER,
                EnemyKind.M7_EMPTY_STRING, EnemyKind.PASSIVE_PATIENT)) {
            Entry entry = EnemyProfile.of(kind);
            assertTrue(entry.zeroMana(), kind + " manaMax must be 0");
            assertEquals(0.0D, entry.manaStart(), EPS, kind + " must start with 0 mana");
            assertEquals(0.0D, entry.manaRegenPerTick(), EPS, kind + " must never regen mana");
            assertEquals(0.0D, entry.spellDamage(), EPS, kind + " must not cast spells");
            assertEquals(0, entry.tierCap(), kind + " has no spell tier");
        }

        // M2 重刃 / 投机者继续负责 1.22x 放大；纤瘦 M3 不能误入旧 isRelcAutomaton。
        assertTrue(EnemyKind.M2_HEAVY.isRelcAutomaton());
        assertTrue(EnemyKind.M2_OPPORTUNIST.isRelcAutomaton());
        for (EnemyKind kind : List.of(EnemyKind.M3_STRIKER, EnemyKind.M7_ARCHER,
                EnemyKind.M7_EMPTY_STRING, EnemyKind.M13_WARDEN, EnemyKind.PASSIVE_PATIENT)) {
            assertFalse(kind.isRelcAutomaton(), kind + " must keep 1.0x scale");
        }
        for (EnemyKind kind : List.of(EnemyKind.M2_HEAVY, EnemyKind.M2_OPPORTUNIST,
                EnemyKind.M3_STRIKER, EnemyKind.M7_ARCHER, EnemyKind.M7_EMPTY_STRING)) {
            assertTrue(kind.isZeroManaAutomaton(), kind + " belongs to the 0 MP automaton family");
        }
        assertFalse(EnemyKind.M13_WARDEN.isZeroManaAutomaton());
        assertFalse(EnemyKind.PASSIVE_PATIENT.isZeroManaAutomaton());
        assertTrue(EnemyKind.PASSIVE_PATIENT.isPassive());
        assertFalse(EnemyKind.M1_DISGUISED.isPassive());
        assertFalse(EnemyKind.M13_WARDEN.isPassive());

        // 0 MP 的人造人不可能被任何 MP 数值（包括免费透支）骗进施法。
        for (EnemyKind kind : List.of(EnemyKind.M3_STRIKER, EnemyKind.M7_EMPTY_STRING,
                EnemyKind.PASSIVE_PATIENT)) {
            EnemyVitals vitals = EnemyVitals.forProfile(EnemyProfile.of(kind));
            assertEquals(EnemyVitals.CastOutcome.NO_MANA_STAT,
                    vitals.quote(0.0D, 0, true).outcome(), kind + " cannot cast or overdraft");
            vitals.addMana(100.0D);
            assertEquals(0.0D, vitals.mana(), EPS, kind + " ignores incoming mana");
        }

        for (CombatPose pose : List.of(CombatPose.WARDEN_GUARD, CombatPose.WARDEN_SLASH,
                CombatPose.STRIKER_SIDESTEP, CombatPose.STRIKER_FLURRY,
                CombatPose.ARCHER_AIM_UPRIGHT, CombatPose.PATIENT_IDLE)) {
            assertEquals(pose, CombatPose.byName(pose.name()));
            assertFalse(pose.isCast(), pose + " is a physical / idle pose");
        }

        // Perception 必须把空弦当作异常目标；这与真假锁定无关。
        assertTrue(new Perception.Candidate(7, EnemyKind.M7_EMPTY_STRING, 5.0D,
                false, false).abnormal());
        List<Perception.Candidate> selected = Perception.selectTargets(List.of(
                new Perception.Candidate(7, EnemyKind.M7_EMPTY_STRING, 5.0D, false, false),
                new Perception.Candidate(8, EnemyKind.M7_ARCHER, 4.0D, false, false)));
        assertEquals(List.of(7), selected.stream().map(Perception.Candidate::entityId).toList());
    }

    private static void assertEntry(EnemyKind kind, double health, double speed, double damage,
                                    double spellDamage, double manaStart, double sanity,
                                    int tier, int windup, int cooldown, double reach,
                                    double trigger, double castRange) {
        Entry e = EnemyProfile.of(kind);
        assertEquals(kind, e.kind());
        assertEquals(health, e.maxHealth(), EPS, kind + " maxHealth");
        assertEquals(speed, e.moveSpeed(), EPS, kind + " moveSpeed");
        assertEquals(damage, e.attackDamage(), EPS, kind + " attackDamage");
        assertEquals(spellDamage, e.spellDamage(), EPS, kind + " spellDamage");
        assertEquals(0.0D, e.manaMax(), EPS, kind + " manaMax");
        assertEquals(manaStart, e.manaStart(), EPS, kind + " manaStart");
        assertEquals(sanity, e.sanityMax(), EPS, kind + " sanityMax");
        assertEquals(tier, e.tierCap(), kind + " tierCap");
        assertEquals(windup, e.windupTicks(), kind + " windupTicks");
        assertEquals(cooldown, e.cooldownTicks(), kind + " cooldownTicks");
        assertEquals(reach, e.reach(), EPS, kind + " reach");
        assertEquals(trigger, e.triggerRange(), EPS, kind + " triggerRange");
        assertEquals(castRange, e.castRange(), EPS, kind + " castRange");
        assertEquals(0.0D, e.castManaCost(), EPS, kind + " castManaCost");
        assertEquals(0.0D, e.manaRegenPerTick(), EPS, kind + " manaRegenPerTick");
    }

    // ============================================================ S27 empty-string lock

    @Test
    void emptyStringLockRunsFeintFiveFourteenFiveDryShotThenImmediateSnapFiveFourTrueShotAndRecovers() {
        LockConfig cfg = EnemyLock.DEFAULT_CONFIG.withEmptyStringVariant(true);
        assertTrue(cfg.emptyStringVariant());
        assertEquals(5, cfg.detectTicks());
        assertEquals(18, cfg.lockingTicks());
        assertEquals(6, cfg.confirmedTicks());
        assertEquals(24, cfg.recoverTicks());
        assertEquals(0, EnemyLock.FEINT_PAUSE_TICKS);

        EnemyLock lock = new EnemyLock(cfg);
        assertFalse(lock.isFeintRound(), "IDLE is not yet inside the first feint round");
        assertFalse(lock.isSecondLock());

        // DETECT 5: first call acquires and advances to ticks=1.
        for (int i = 0; i < 4; i++) {
            tick(lock, 7, 10.0D, true, false);
            assertEquals(Stage.DETECT, lock.stage());
            assertEquals(i + 1, lock.ticks());
            assertTrue(lock.isFeintRound());
            assertFalse(lock.isSecondLock());
        }
        tick(lock, 7, 10.0D, true, false); // 5th
        assertEquals(Stage.LOCKING, lock.stage(), "feint DETECT ends on tick 5");
        assertEquals(0, lock.ticks());

        // Feint LOCKING 14.
        for (int i = 0; i < 13; i++) {
            tick(lock, 7, 10.0D, true, false);
            assertEquals(Stage.LOCKING, lock.stage());
            assertEquals(i + 1, lock.ticks());
            assertTrue(lock.isFeintRound());
        }
        tick(lock, 7, 10.0D, true, false);
        assertEquals(Stage.CONFIRMED, lock.stage(), "feint LOCKING ends on tick 14");
        assertEquals(0, lock.ticks());
        assertTrue(lock.isFeintRound());
        assertFalse(lock.isSecondLock());

        // Feint CONFIRMED 5.
        for (int i = 0; i < 4; i++) {
            tick(lock, 7, 10.0D, true, false, 1.0D, 0.0D, 0.0D);
            assertEquals(Stage.CONFIRMED, lock.stage());
            assertEquals(i + 1, lock.ticks());
            assertNull(lock.takeShot(), "no feint shot before CONFIRMED tick 5");
        }
        tick(lock, 7, 10.0D, true, false, 1.0D, 0.0D, 0.0D);
        Shot feint = lock.takeShot();
        assertNotNull(feint, "feint round settles exactly on CONFIRMED tick 5");
        assertTrue(feint.feint());
        assertTrue(feint.isFeint());
        assertFalse(feint.blocked());
        assertEquals(7, feint.targetId());
        assertEquals(0.0D, feint.dirX(), EPS, "direction frozen at feint CONFIRMED entry");
        assertEquals(-1.0D, feint.dirZ(), EPS);
        assertEquals(Stage.LOCKING, lock.stage(), "dry shot snaps straight into 5t tight follow-up re-aim");
        assertEquals(0, lock.ticks());
        assertFalse(lock.isFeintRound());
        assertTrue(lock.isSecondLock(), "follow-up snap is marked as secondLock");
        assertTrue(lock.progress01() >= 0.79F, "follow-up snap keeps lock arc taut (>=80%) instead of re-reading from 0");
        assertNull(lock.takeShot(), "dry shot can only be consumed once");

        // Tight live follow-up snap: LOCKING 5 (no slow pause, progress stays taut in 0.80..1.00).
        for (int i = 0; i < 4; i++) {
            tick(lock, 7, 10.0D, true, false);
            assertEquals(Stage.LOCKING, lock.stage());
            assertEquals(i + 1, lock.ticks());
            assertTrue(lock.isSecondLock());
            assertFalse(lock.isFeintRound());
            assertTrue(lock.progress01() >= 0.80F);
        }
        tick(lock, 7, 10.0D, true, false);
        assertEquals(Stage.CONFIRMED, lock.stage(), "follow-up snap LOCKING ends on tick 5");
        assertTrue(lock.isSecondLock());
        assertEquals(0, lock.ticks());

        // Follow-up CONFIRMED 4 (total 9t = 0.45s crisp double-beat after dry snap).
        for (int i = 0; i < 3; i++) {
            tick(lock, 7, 10.0D, true, false, 0.0D, 0.0D, 1.0D);
            assertEquals(Stage.CONFIRMED, lock.stage());
            assertNull(lock.takeShot());
        }
        tick(lock, 7, 10.0D, true, false, 0.0D, 0.0D, 1.0D);
        Shot real = lock.takeShot();
        assertNotNull(real, "follow-up snap settles the real shot on tick 4");
        assertFalse(real.feint(), "follow-up shot must be a real arrow");
        assertFalse(real.isFeint());
        assertFalse(real.blocked());
        assertEquals(0.0D, real.dirX(), EPS);
        assertEquals(-1.0D, real.dirZ(), EPS);
        assertEquals(Stage.RECOVER, lock.stage());
        assertEquals(0, lock.ticks());
        assertFalse(lock.isSecondLock(), "RECOVER is no longer a lock window");
        assertFalse(lock.isFeintRound());
        assertNull(lock.takeShot());

        // RECOVER 24 then reset to the first feint round.
        for (int i = 0; i < 23; i++) {
            tick(lock, 7, 10.0D, true, false);
            assertEquals(Stage.RECOVER, lock.stage());
            assertFalse(lock.isFeintRound());
            assertFalse(lock.isSecondLock());
        }
        tick(lock, 7, 10.0D, true, false); // 24th
        assertEquals(Stage.IDLE, lock.stage());
        assertEquals(0, lock.targetId());
        assertEquals(0, lock.ticks());

        // New target starts from the FIRST feint round again, not from the real lock.
        tick(lock, 9, 10.0D, true, false);
        assertEquals(Stage.DETECT, lock.stage());
        assertEquals(9, lock.targetId());
        assertTrue(lock.isFeintRound());
        assertFalse(lock.isSecondLock());
        Shot nextFeint = tickUntilShot(lock, 9, 10.0D, true);
        assertTrue(nextFeint.feint(), "after RECOVER reset the cycle starts with another feint");
    }

    @Test
    void emptyStringCoverDecayRetreatFreezeTargetSwitchAndBlockedRealShotMatchTrueM7() {
        // --- cover decay in the first feint LOCKING: -2 per occluded tick, <=0 -> IDLE / first round.
        EnemyLock covered = variantLock();
        advanceDetect(covered, 7);
        assertEquals(Stage.LOCKING, covered.stage());
        for (int i = 0; i < 10; i++) {
            tick(covered, 7, 10.0D, true, false);
        }
        assertEquals(10, covered.ticks());
        tick(covered, 7, 10.0D, false, false);
        assertEquals(Stage.LOCKING, covered.stage());
        assertEquals(8, covered.ticks(), "cover decays exactly 2 ticks per occluded tick");
        for (int i = 0; i < 4; i++) {
            tick(covered, 7, 10.0D, false, false);
        }
        assertEquals(Stage.IDLE, covered.stage(), "cover decay below zero drops to IDLE");
        assertEquals(0, covered.targetId());
        assertFalse(covered.isFeintRound());
        assertFalse(covered.isSecondLock());

        // --- close approach freezes DETECT / first LOCKING exactly like the real M7.
        EnemyLock close = variantLock();
        advanceDetect(close, 7);
        for (int i = 0; i < 6; i++) {
            tick(close, 7, 10.0D, true, false);
        }
        assertEquals(6, close.ticks());
        for (int i = 0; i < 8; i++) {
            tick(close, 7, 5.0D, true, true);
        }
        assertEquals(Stage.LOCKING, close.stage());
        assertEquals(6, close.ticks(), "retreat freezes first feint LOCKING without resetting");
        assertTrue(close.isRetreating());
        assertTrue(close.isFeintRound());
        tick(close, 7, 10.0D, true, false);
        assertEquals(7, close.ticks(), "progress resumes after retreat ends");

        // --- target switch resets even during the 10t pause back to first DETECT.
        EnemyLock pauseSwitch = variantLock();
        Shot feint = tickUntilShot(pauseSwitch, 7, 10.0D, true);
        assertTrue(feint.feint());
        assertTrue(pauseSwitch.isSecondLock());
        tick(pauseSwitch, 9, 10.0D, true, false);
        assertEquals(Stage.DETECT, pauseSwitch.stage());
        assertEquals(9, pauseSwitch.targetId());
        assertEquals(1, pauseSwitch.ticks());
        assertTrue(pauseSwitch.isFeintRound());
        assertFalse(pauseSwitch.isSecondLock());

        // --- cover during the pause immediately drops the second phase; next target starts feint.
        EnemyLock pauseCover = variantLock();
        assertTrue(tickUntilShot(pauseCover, 7, 10.0D, true).feint());
        tick(pauseCover, 7, 10.0D, false, false);
        assertEquals(Stage.IDLE, pauseCover.stage());
        assertFalse(pauseCover.isSecondLock());
        assertFalse(pauseCover.isFeintRound());
        tick(pauseCover, 7, 10.0D, true, false);
        assertEquals(Stage.DETECT, pauseCover.stage());
        assertTrue(pauseCover.isFeintRound());

        // --- blocked release of the follow-up (real) shot: still feint=false, no arrow may be created.
        EnemyLock blocked = variantLock();
        assertTrue(tickUntilShot(blocked, 7, 10.0D, true).feint());
        for (int i = 0; i < 200; i++) {
            tick(blocked, 7, 10.0D, true, false);
            if (blocked.stage() == Stage.CONFIRMED && blocked.ticks() == 3) {
                break;
            }
        }
        assertTrue(blocked.isSecondLock());
        assertEquals(Stage.CONFIRMED, blocked.stage());
        assertEquals(3, blocked.ticks());
        tick(blocked, 7, 10.0D, false, false); // fourth confirmed tick loses LOS
        Shot real = blocked.takeShot();
        assertNotNull(real);
        assertFalse(real.feint(), "blocked second shot is still the real (non-feint) shot");
        assertTrue(real.blocked(), "release tick revalidates cover");
        assertEquals(Stage.RECOVER, blocked.stage());
    }

    private static EnemyLock variantLock() {
        return new EnemyLock(EnemyLock.DEFAULT_CONFIG.withEmptyStringVariant(true));
    }

    private static void advanceDetect(EnemyLock lock, int targetId) {
        for (int i = 0; i < EnemyLock.DEFAULT_CONFIG.detectTicks(); i++) {
            tick(lock, targetId, 10.0D, true, false);
        }
    }

    private static Shot tickUntilShot(EnemyLock lock, int targetId, double distance, boolean los) {
        for (int i = 0; i < 200; i++) {
            tick(lock, targetId, distance, los, false, 0.0D, 0.0D, -1.0D);
            Shot shot = lock.takeShot();
            if (shot != null) {
                return shot;
            }
        }
        fail("lock did not settle a shot within 200 ticks");
        return null;
    }

    private static void tick(EnemyLock lock, int targetId, double distance, boolean los,
                             boolean retreat) {
        tick(lock, targetId, distance, los, retreat, 0.0D, 0.0D, -1.0D);
    }

    private static void tick(EnemyLock lock, int targetId, double distance, boolean los,
                             boolean retreat, double aimX, double aimY, double aimZ) {
        lock.tick(targetId, distance, los, retreat, aimX, aimY, aimZ);
    }

    // ============================================================ S27 variant curve

    @Test
    void variantChanceAndVariantOfFollowTheFrozenCurve() {
        assertEquals(0.0D, EnemyProfile.variantChance(-0.5D), EPS);
        assertEquals(0.0D, EnemyProfile.variantChance(0.0D), EPS);
        assertEquals(0.0D, EnemyProfile.variantChance(0.199999D), EPS);
        assertEquals(0.05D, EnemyProfile.variantChance(0.20D), EPS);
        assertEquals(0.05D, EnemyProfile.variantChance(0.399999D), EPS);
        assertEquals(0.10D, EnemyProfile.variantChance(0.40D), EPS);
        assertEquals(0.10D, EnemyProfile.variantChance(0.699999D), EPS);
        assertEquals(0.18D, EnemyProfile.variantChance(0.70D), EPS);
        assertEquals(0.18D, EnemyProfile.variantChance(1.0D), EPS);
        assertEquals(0.0D, EnemyProfile.variantChance(Double.NaN), EPS, "NaN fails safe to 0%");

        assertEquals(EnemyKind.M1_DISGUISED, EnemyProfile.variantOf(EnemyKind.M1_FERAL));
        assertEquals(EnemyKind.M2_OPPORTUNIST, EnemyProfile.variantOf(EnemyKind.M2_HEAVY));
        assertEquals(EnemyKind.M4_OVERDRAFT, EnemyProfile.variantOf(EnemyKind.M4_CASTER));
        assertEquals(EnemyKind.M7_EMPTY_STRING, EnemyProfile.variantOf(EnemyKind.M7_ARCHER));
        for (EnemyKind fixed : List.of(EnemyKind.M1_DISGUISED, EnemyKind.M2_OPPORTUNIST,
                EnemyKind.M4_OVERDRAFT, EnemyKind.M5_SUPPORT,
                EnemyKind.M7_EMPTY_STRING, EnemyKind.M13_WARDEN, EnemyKind.M3_STRIKER,
                EnemyKind.PASSIVE_PATIENT)) {
            assertEquals(fixed, EnemyProfile.variantOf(fixed), fixed + " has no higher variant");
        }
        assertNull(EnemyProfile.variantOf(null));
    }

    @Test
    void variantCurveIsZeroForFirstTwentyPercentAndNeverReplacesTeachingSamples() {
        List<EnemyKind> r1Base = List.of(EnemyKind.M7_ARCHER, EnemyKind.M7_ARCHER,
                EnemyKind.M2_HEAVY, EnemyKind.M2_OPPORTUNIST);
        for (long seed = 0; seed < 256; seed++) {
            assertEquals(r1Base, EnemyProfile.applyVariantCurve(r1Base, 0.0D, seed));
            assertEquals(r1Base, EnemyProfile.applyVariantCurve(r1Base, 0.1999D, seed));
        }

        int changedSeeds = 0;
        for (long seed = 0; seed < 2048; seed++) {
            List<EnemyKind> result = EnemyProfile.applyVariantCurve(r1Base, 0.25D, seed);
            assertEquals(r1Base.size(), result.size(), "curve only replaces, never adds / drops");
            int changed = 0;
            for (int i = 0; i < r1Base.size(); i++) {
                if (result.get(i) != r1Base.get(i)) {
                    changed++;
                    assertEquals(EnemyProfile.variantOf(r1Base.get(i)), result.get(i),
                            "replacement must be that prototype's legal variant");
                }
            }
            assertTrue(changed <= 1, "first/mid act stage replaces at most one per room");
            assertEquals(2L, result.stream().filter(k -> k == EnemyKind.M7_ARCHER).count()
                    + result.stream().filter(k -> k == EnemyKind.M7_EMPTY_STRING).count(),
                    "both M7 slots still belong to the M7 family");
            assertTrue(result.contains(EnemyKind.M7_ARCHER),
                    "two-archer prototype must retain at least one original teaching sample");
            if (changed > 0) {
                changedSeeds++;
            }
        }
        assertTrue(changedSeeds > 0, "5% curve must actually be reachable for some seeds");
        assertTrue(changedSeeds < 2048, "5% is a chance, not a guarantee");

        // Late stage may replace more than one, but never all copies of the same prototype.
        boolean sawMultiple = false;
        for (long seed = 0; seed < 4096; seed++) {
            List<EnemyKind> result = EnemyProfile.applyVariantCurve(r1Base, 0.75D, seed);
            long m7Originals = result.stream().filter(k -> k == EnemyKind.M7_ARCHER).count();
            long m7Total = result.stream().filter(k -> k == EnemyKind.M7_ARCHER
                    || k == EnemyKind.M7_EMPTY_STRING).count();
            assertEquals(2L, m7Total);
            assertTrue(m7Originals >= 1L, "2 archers -> at most 1 may become empty string");
            int changed = 0;
            for (int i = 0; i < r1Base.size(); i++) {
                if (result.get(i) != r1Base.get(i)) {
                    changed++;
                    assertEquals(EnemyProfile.variantOf(r1Base.get(i)), result.get(i));
                }
            }
            if (changed >= 2) {
                sawMultiple = true;
            }
        }
        assertTrue(sawMultiple, "after 70% the curve permits multiple replacements per room");

        // A singleton prototype is protected below 40%, then becomes eligible.
        List<EnemyKind> single = List.of(EnemyKind.M1_FERAL);
        for (long seed = 0; seed < 512; seed++) {
            assertEquals(single, EnemyProfile.applyVariantCurve(single, 0.39D, seed));
        }
        int singletonChanges = 0;
        for (long seed = 0; seed < 4096; seed++) {
            List<EnemyKind> result = EnemyProfile.applyVariantCurve(single, 0.40D, seed);
            assertEquals(1, result.size());
            assertTrue(result.get(0) == EnemyKind.M1_FERAL
                    || result.get(0) == EnemyKind.M1_DISGUISED);
            if (result.get(0) == EnemyKind.M1_DISGUISED) {
                singletonChanges++;
            }
        }
        assertTrue(singletonChanges > 0 && singletonChanges < 4096,
                "singleton becomes eligible at the 40% boundary with a 10% chance");
    }

    @Test
    void variantCurveIsDeterministicSplitMix64AndDoesNotMutateInput() {
        List<EnemyKind> base = List.of(EnemyKind.M1_FERAL, EnemyKind.M2_HEAVY,
                EnemyKind.M4_CASTER, EnemyKind.M7_ARCHER);
        List<EnemyKind> snapshot = List.copyOf(base);
        List<EnemyKind> first = EnemyProfile.applyVariantCurve(base, 0.82D, 0x5A17C0DEL);
        for (int i = 0; i < 50; i++) {
            assertEquals(first, EnemyProfile.applyVariantCurve(base, 0.82D, 0x5A17C0DEL),
                    "same seed / progress / input must return the exact same result");
        }
        assertEquals(snapshot, base, "input list untouched");
        assertTrue(EnemyProfile.applyVariantCurve(List.of(), 0.82D, 1L).isEmpty());
        assertTrue(EnemyProfile.applyVariantCurve(null, 0.82D, 1L).isEmpty());
        assertNotNull(first);
    }

    // ============================================================ S27 R3 silent ward

    @Test
    void r3PlanFreezesAnchorsSpawnsAndKeepsPassivesOutOfHostileWave() {
        assertEquals(RoomPlan.RoomKind.R3_SILENT_WARD,
                RoomPlan.forSite(TrialRun.Room.INFIRMARY));
        assertTrue(RoomPlan.usesDevices(RoomPlan.RoomKind.R3_SILENT_WARD));
        assertEquals(RoomPlan.RoomKind.LEGACY, RoomPlan.forSite(TrialRun.Room.ENTRY));

        assertAnchor(RoomPlan.R3_RECORD_ONE, -11, 65, -10, 2);
        assertAnchor(RoomPlan.R3_RECORD_TWO, 0, 65, 0, 2);
        assertAnchor(RoomPlan.R3_RECORD_THREE, 11, 65, -3, 3);
        assertEquals(List.of(RoomPlan.R3_RECORD_ONE, RoomPlan.R3_RECORD_TWO,
                RoomPlan.R3_RECORD_THREE), RoomPlan.R3_RECORDS);
        assertAnchor(RoomPlan.R3_M12_TERMINAL, 10, 65, 2, 3);
        assertEquals(List.of(new RoomPlan.Point(-10.5D, 65.0D, 3.5D),
                        new RoomPlan.Point(8.5D, 65.0D, -10.5D)),
                RoomPlan.r3PassiveSpawns());

        List<RoomPlan.Spawn> spawns = RoomPlan.spawns(RoomPlan.RoomKind.R3_SILENT_WARD);
        assertEquals(List.of(
                        new RoomPlan.Spawn(EnemyKind.M13_WARDEN,
                                new RoomPlan.Point(0.5D, 65.0D, 7.5D)),
                        new RoomPlan.Spawn(EnemyKind.M1_DISGUISED,
                                new RoomPlan.Point(-10.5D, 65.0D, -2.5D)),
                        new RoomPlan.Spawn(EnemyKind.M3_STRIKER,
                                new RoomPlan.Point(-3.5D, 65.0D, -7.5D)),
                        new RoomPlan.Spawn(EnemyKind.M7_EMPTY_STRING,
                                new RoomPlan.Point(11.5D, 65.0D, -9.5D))),
                spawns);
        assertTrue(spawns.stream().noneMatch(s -> s.kind().isPassive()),
                "passive patients must never be mixed into hostile spawns()");
        assertTrue(RoomPlan.r3PassiveSpawns().stream().noneMatch(p -> spawns.stream()
                        .anyMatch(s -> s.at().equals(p))),
                "passive birth points are a separate, non-overlapping list");
        for (RoomPlan.Spawn spawn : spawns) {
            assertTrue(RoomPlan.inside((int) Math.floor(spawn.at().x()), (int) spawn.at().y(),
                    (int) Math.floor(spawn.at().z())), spawn + " must remain in the 31x31x15 room");
        }

        for (long seed = 0; seed < 64; seed++) {
            List<RoomPlan.TerminalAnchor> terminals =
                    RoomPlan.terminals(RoomPlan.RoomKind.R3_SILENT_WARD, seed);
            assertEquals(1, terminals.size(), "R3 has exactly one M12 (records are not M12)");
            RoomPlan.TerminalAnchor terminal = terminals.get(0);
            assertEquals(10, terminal.x());
            assertEquals(65, terminal.y());
            assertEquals(2, terminal.z());
            assertEquals(3, terminal.facingOrdinal());
            assertEquals(RoomPlan.r3TerminalIsMimic(seed), terminal.mimic());
        }
        assertTrue(RoomPlan.r3TerminalIsMimic(RoomPlan.r3DebugSeed()),
                "debug room r3 without a seed must default to a mimic M12");
    }

    @Test
    void r3RecordsCollectIdempotentlyWithinThreePointEightAndM12NeverCounts() {
        RoomDevices devices = RoomDevices.r3(false);
        assertEquals(4, devices.size());
        for (int id = 0; id < 3; id++) {
            DeviceView record = devices.view(id);
            assertEquals(DeviceType.R3_RECORD_TERMINAL, record.type());
            assertEquals(DeviceState.RECORD_UNREAD, record.state());
            RoomPlan.Anchor expected = RoomPlan.R3_RECORDS.get(id);
            assertEquals(expected.x(), record.x());
            assertEquals(expected.y(), record.y());
            assertEquals(expected.z(), record.z());
            assertEquals(expected.facingOrdinal(), record.facingOrdinal());
        }
        DeviceView m12 = devices.view(3);
        assertEquals(DeviceType.M12_TERMINAL, m12.type());
        assertEquals(10, m12.x());
        assertEquals(65, m12.y());
        assertEquals(2, m12.z());
        assertEquals(3, m12.facingOrdinal());
        assertEquals(DeviceState.TERMINAL_IDLE, m12.state());
        assertEquals(0, devices.collectedRecordCount());
        assertFalse(devices.allRecordsCollected());

        devices.use(0, 12, 3.81D, 0.0D, 100L);
        assertEquals(DeviceState.RECORD_UNREAD, devices.view(0).state(),
                "3.81 > 3.8 must not collect");
        devices.use(0, 12, 3.80D, 0.0D, 101L);
        assertEquals(DeviceState.RECORD_COLLECTED, devices.view(0).state());
        assertEquals(1, devices.collectedRecordCount());
        devices.use(0, 12, 1.0D, 0.0D, 102L);
        devices.use(0, 13, 1.0D, 0.0D, 103L);
        assertEquals(1, devices.collectedRecordCount(),
                "repeated right-clicks are idempotent and never double-count");
        assertEquals(12, devices.view(0).targetEntityId(), "first collector remains recorded");

        devices.use(1, 12, 3.0D, 0.0D, 104L);
        assertFalse(devices.allRecordsCollected(), "two of three is not enough");
        devices.act(2, RoomDevices.Action.INTERACT, 12, 2.0D, 0.0D, 105L);
        assertEquals(3, devices.collectedRecordCount());
        assertTrue(devices.allRecordsCollected());
        devices.use(2, 12, 2.0D, 0.0D, 106L);
        assertEquals(3, devices.collectedRecordCount());

        // Using the M12 / its mimic cue never occupies a fourth record slot.
        devices.use(3, 12, 1.0D, 0.0D, 107L);
        assertEquals(3, devices.collectedRecordCount());
        assertTrue(devices.allRecordsCollected());
        assertFalse(devices.view(3).type() == DeviceType.R3_RECORD_TERMINAL);

        RoomDevices mimic = RoomDevices.r3(true);
        assertEquals(0, mimic.collectedRecordCount());
        assertFalse(mimic.allRecordsCollected());
        assertTrue(mimic.view(3).hasFlag(RoomDevices.FLAG_ANOMALY_CUE));
        assertEquals(0, mimic.view(0).visualFlags(),
                "records never leak the M12 mimic truth through flags");

        for (long seed = 0; seed < 32; seed++) {
            RoomDevices generated = RoomDevices.create(
                    new RoomPlan.Spec(TrialRun.Room.INFIRMARY, seed));
            assertEquals(4, generated.size());
            assertEquals(RoomPlan.r3TerminalIsMimic(seed), generated.view(3).hasFlag(
                    RoomDevices.FLAG_ANOMALY_CUE));
            assertEquals(3, generated.views().stream()
                    .filter(v -> v.type() == DeviceType.R3_RECORD_TERMINAL).count());
        }
    }

    @Test
    void r3ClearIsOneShotByRecordsOrWaveEmptyAndPassivesNeverGateIt() {
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R3_SILENT_WARD,
                false, true, false, false), "3 records clear even with hostile wave still alive");
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R3_SILENT_WARD,
                false, false, false, false), "records incomplete and wave alive -> no clear");
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R3_SILENT_WARD,
                false, false, true, false), "killing all hostiles also clears R3");
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R3_SILENT_WARD,
                true, false, false, false), "R3 ignores R1 observation flags");
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R3_SILENT_WARD,
                false, true, false, true), "already cleared -> never signal twice");

        // A latch loop behaves like the runtime safeclear: one and only one signal.
        boolean cleared = false;
        int signals = 0;
        for (int tick = 0; tick < 8; tick++) {
            if (RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R3_SILENT_WARD,
                    false, true, false, cleared)) {
                signals++;
                cleared = true;
            }
        }
        assertEquals(1, signals, "R3 non-kill clear is a one-shot signal");
        assertTrue(cleared);

        // 4-arg S26-compatible overload treats its single objective bit as records for R3.
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R3_SILENT_WARD,
                true, false, false));
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R3_SILENT_WARD,
                true, false, true));
        assertFalse(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R3_SILENT_WARD,
                false, false, false));

        // Passives are deliberately absent from plan.spawns and from the clear predicate's
        // wave-empty input: even an alive passives list cannot make R3 uncleareable.
        assertEquals(2, RoomPlan.r3PassiveSpawns().size());
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R3_SILENT_WARD,
                false, true, false, false));
    }

    @Test
    void passiveFriendlyFirePenaltyIsFiniteCooldownAndNeverBlocksProgression() {
        assertEquals(8.0D, RoomRuntime.PASSIVE_HURT_SANITY_PENALTY, EPS);
        assertEquals(40, RoomRuntime.PASSIVE_HURT_COOLDOWN_TICKS);
        assertTrue(RoomRuntime.passivePenaltyAllowed(1000L, Long.MIN_VALUE),
                "first friendly-fire hit always settles");
        assertFalse(RoomRuntime.passivePenaltyAllowed(1000L, 1000L),
                "same-tick follow-up hits are deduped");
        assertFalse(RoomRuntime.passivePenaltyAllowed(1039L, 1000L),
                "39 ticks is still inside the 40-tick cooldown");
        assertTrue(RoomRuntime.passivePenaltyAllowed(1040L, 1000L),
                "the 40th tick starts a fresh finite penalty");
        assertTrue(RoomRuntime.passivePenaltyAllowed(500L, 1000L),
                "gameTime regression must not permanently block the penalty");

        // Multi-hit simulation: only the first (and then the 40th tick) may deduct sanity.
        long last = Long.MIN_VALUE;
        int penalties = 0;
        for (long now = 1000L; now < 1085L; now++) {
            if (RoomRuntime.passivePenaltyAllowed(now, last)) {
                last = now;
                penalties++;
            }
        }
        assertEquals(3, penalties, "1000 / 1040 / 1080 -> three finite penalties, never one per hit tick");

        // The penalty path is deliberately not an input to clear: R3 remains clearable by records
        // while hostile wave is alive, and by wave-empty even if passives are alive.
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R3_SILENT_WARD,
                false, true, false, false));
        assertTrue(RoomRuntime.shouldSignalClear(RoomPlan.RoomKind.R3_SILENT_WARD,
                false, false, true, false));
    }

    // ============================================================ S27 wiring / source gates

    @Test
    void emptyStringEntityPathDrySoundsBeforeAnyRealArrowAndSyncsOnlyAfterFeintShot()
            throws IOException {
        String entity = Files.readString(MAIN_SRC.resolve("enemy/TrialHumanoid.java"),
                StandardCharsets.UTF_8);
        int feintBranch = entity.indexOf("if (shot != null && shot.feint())");
        int realBranch = entity.indexOf("else if (shot != null && !shot.blocked())");
        assertTrue(feintBranch >= 0 && realBranch > feintBranch,
                "feint branch must exist before the real-arrow branch");
        String dry = entity.substring(feintBranch, realBranch);
        assertTrue(dry.contains("lastLockFeintPulseTick = this.tickCount"));
        assertTrue(dry.contains("CROSSBOW_QUICK_CHARGE_1.value()"),
                "empty-string dry fire uses the low-pitched crossbow quick charge sound");
        assertTrue(dry.contains("ARROW_HIT_PLAYER"));
        assertFalse(dry.contains("fireLockedArrow"),
                "feint settlement must never call the arrow-creation helper");
        assertFalse(dry.contains("new Arrow"), "no Arrow object may be constructed for a feint");
        assertTrue(entity.contains("DATA_LOCK_FEINT_PULSE"));
        assertTrue(entity.contains("withEmptyStringVariant(true)"),
                "M7_EMPTY_STRING must initialize its lock with the variant enabled");
        assertTrue(entity.contains("ARCHER_AIM_UPRIGHT"),
                "empty string aims upright instead of reusing M7's backward-lean pose");
        assertTrue(entity.contains("getLockFeintPulseTick()"));
    }

    @Test
    void s27EntityAndAiHooksForWardenStrikerPassiveAreWired() throws IOException {
        String entity = Files.readString(MAIN_SRC.resolve("enemy/TrialHumanoid.java"),
                StandardCharsets.UTF_8);
        String goals = Files.readString(MAIN_SRC.resolve("enemy/EnemyGoals.java"),
                StandardCharsets.UTF_8);
        assertTrue(entity.contains("FLAG_GUARDING = 1 << 5"));
        assertTrue(entity.contains("public boolean isGuarding()"));
        assertTrue(entity.contains("SHIELD_BLOCK.value()"));
        assertTrue(entity.contains("0.20F"), "M13 frontal guard blocks 80% damage (0.20x)");
        assertTrue(entity.contains("public void revealDisguise()"),
                "M1_DISGUISED stays empty-handed like PASSIVE_PATIENT until bursting");
        assertTrue(entity.contains("case M13_WARDEN, M3_STRIKER -> new ItemStack(Items.IRON_SWORD)"));
        assertTrue(entity.contains("case M7_ARCHER, M7_EMPTY_STRING -> new ItemStack(Items.BOW)"));
        assertTrue(entity.contains("case PASSIVE_PATIENT -> ItemStack.EMPTY"));
        assertTrue(entity.contains("EquipmentSlot.OFFHAND, new ItemStack(Items.IRON_SWORD)"),
                "M3_STRIKER equips a second short blade in the offhand");
        assertTrue(entity.contains("getKind() == EnemyKind.PASSIVE_PATIENT"));
        assertTrue(entity.contains("passiveHarmedHandler.accept(attacker, this)"));
        assertTrue(entity.contains("EnemyProfile.of(kind).cooldownTicks()"),
                "M3 knockback / damage interrupt starts the 18t cooldown");

        assertTrue(goals.contains("private void tickWarden"));
        assertTrue(goals.contains("private void tickStriker"));
        assertTrue(goals.contains("private void tickPatient"));
        assertTrue(goals.contains("WARDEN_SLASH_RECOVERY_TICKS = 18"));
        assertTrue(goals.contains("WARDEN_GUARD_TICKS = 18"));
        assertTrue(goals.contains("WARDEN_GUARD_RECOVERY_TICKS = 16"));
        assertTrue(goals.contains("WARDEN_SLASH_HALF_ANGLE_DEG = 65.0D"));
        assertTrue(goals.contains("STRIKER_SIDESTEP_TRIGGER = 5.5D"));
        assertTrue(goals.contains("SoundEvents.NOTE_BLOCK_HAT.value()"));
        assertTrue(goals.contains("SoundEvents.IRON_DOOR_OPEN"),
                "the 26.1.2 SoundEvents table exposes IRON_DOOR_OPEN / IRON_DOOR_CLOSE, not IRON_DOOR");
        assertTrue(goals.contains("CombatPose.STRIKER_SIDESTEP"));
        assertTrue(goals.contains("CombatPose.STRIKER_FLURRY"));
        assertTrue(goals.contains("CombatPose.PATIENT_IDLE"));
        assertTrue(goals.contains("case M7_ARCHER, M7_EMPTY_STRING -> tickArcher(target)"));
    }

    @Test
    void trialsAndTrialDebugAreExplicitlyWiredForR3AndNewDebugPairs() throws IOException {
        String trials = Files.readString(MAIN_SRC.resolve("trial/Trials.java"),
                StandardCharsets.UTF_8);
        String debug = Files.readString(MAIN_SRC.resolve("command/TrialDebug.java"),
                StandardCharsets.UTF_8);
        String runtime = Files.readString(MAIN_SRC.resolve("trial/room/RoomRuntime.java"),
                StandardCharsets.UTF_8);

        assertTrue(trials.contains("roomRuntime.setActProgress01(roomProgress01())"),
                "formal room runtime receives current act progress before spawnWave");
        assertTrue(trials.contains("EnemyProfile.applyVariantCurve("),
                "ENTRY uses the same variant curve as device rooms");
        assertTrue(trials.contains("EnemyKind.M13_WARDEN,EnemyKind.M2_HEAVY"),
                "ENTRY wave is the two S27 humanoid prototypes");
        assertFalse(trials.contains("add(EntityType.HUSK,spawns.get(0),20,\"沙影\")"),
                "ENTRY must no longer spawn old husks");
        assertTrue(trials.contains("LivingDamageEvent.Pre") || trials.contains("damage(LivingDamageEvent.Pre"),
                "S27 passive hurt forwarding is on the damage event path");
        assertTrue(trials.contains("debugOnPassiveHarmed(attacker,patient)"));
        assertTrue(trials.contains("roomRuntime.onPassiveHarmed(attacker,patient)"));

        assertTrue(debug.contains("Commands.literal(\"r3\")"));
        assertTrue(debug.contains("LongArgumentType.getLong(ctx, \"seed\")"));
        assertTrue(debug.contains("case R3_SILENT_WARD -> TrialRun.Room.INFIRMARY"),
                "debug room kind is mapped explicitly to its trial site");
        assertTrue(debug.contains("RoomPlan.r3DebugSeed()"));
        assertTrue(debug.contains("Commands.literal(\"pair5\")"));
        assertTrue(debug.contains("Commands.literal(\"pair6\")"));
        assertTrue(debug.contains("Commands.literal(\"ward\")"));
        assertTrue(debug.contains("EnemyKind.M13_WARDEN, EnemyKind.M3_STRIKER"));
        assertTrue(debug.contains("EnemyKind.M7_ARCHER, EnemyKind.M7_EMPTY_STRING"));
        assertTrue(debug.contains("EnemyKind.PASSIVE_PATIENT, EnemyKind.M1_DISGUISED"));

        assertTrue(runtime.contains("private final List<Mob> passives = new ArrayList<>()"),
                "passives have their own list, not the hostile wave");
        assertTrue(runtime.contains("passives.add(patient)"));
        assertTrue(runtime.contains("discardAll(wave);\n        discardAll(passives);"),
                "stop clears both hostiles and passives");
        assertTrue(runtime.contains("public boolean onPassiveHarmed(ServerPlayer attacker, Mob patient)"));
        assertTrue(runtime.contains("PlayerStats.addSanity(attacker, -PASSIVE_HURT_SANITY_PENALTY)"));
        assertTrue(runtime.contains("humanoid.brain().provoke()"));
        assertTrue(runtime.contains("allRecordsCollected"));
    }

    // ============================================================ helpers

    private static void assertAnchor(RoomPlan.Anchor anchor, int x, int y, int z, int facing) {
        assertEquals(x, anchor.x());
        assertEquals(y, anchor.y());
        assertEquals(z, anchor.z());
        assertEquals(facing, anchor.facingOrdinal());
    }
}
