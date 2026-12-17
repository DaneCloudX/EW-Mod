package com.ew.ew.enemy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ew.ew.enemy.EnemyLinks.Candidate;
import com.ew.ew.enemy.EnemyLinks.Link;
import com.ew.ew.enemy.EnemyLinks.LinkType;
import com.ew.ew.enemy.EnemyLock.Shot;
import com.ew.ew.enemy.EnemyLock.Stage;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * S26.2 纯逻辑门禁：M7 观测长弓手锁定状态机（EnemyLock）、玩家低理智异常感知
 * （Perception）与 M5 圣典辅策体双光丝约束（EnemyLinks）。
 *
 * <p>整份测试不启动 Minecraft，只测 {@code com.ew.ew.enemy} 的纯 Java 层。
 */
class EnemyLockPerceptionTest {

    private static final double EPS = 1.0E-6D;

    // ------------------------------------------------------------ 小工具

    private static void tick(EnemyLock lock, int targetId, double distance, boolean los,
                             boolean retreat, double aimX, double aimY, double aimZ) {
        lock.tick(targetId, distance, los, retreat, aimX, aimY, aimZ);
    }

    /** 从 IDLE 走到 DETECT 并累计 detectTicks 个 tick（LOS 通畅、不撤离）。 */
    private static void acquire(EnemyLock lock, int targetId, double distance) {
        for (int i = 0; i < EnemyLock.DEFAULT_CONFIG.detectTicks(); i++) {
            tick(lock, targetId, distance, true, false, 0.0D, 0.0D, -1.0D);
        }
    }

    private static Candidate cand(int id, EnemyKind kind, double distance, boolean los,
                                  double manaMax, boolean mutated) {
        return new Candidate(id, kind, distance, los, manaMax, mutated);
    }

    private static boolean hasLink(List<Link> links, int entityId, LinkType type) {
        for (Link link : links) {
            if (link.entityId() == entityId && link.type() == type) {
                return true;
            }
        }
        return false;
    }

    // ============================================================ EnemyLock

    @Test
    void lockRunsExactFiveEighteenSixTwentyFourTickStages() {
        EnemyLock lock = new EnemyLock();
        assertEquals(Stage.IDLE, lock.stage());
        assertEquals(0, lock.targetId());

        // ---- DETECT: 5 tick
        tick(lock, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        assertEquals(Stage.DETECT, lock.stage(), "first tick acquires and starts DETECT");
        assertEquals(7, lock.targetId());
        assertEquals(1, lock.ticks());
        for (int i = 0; i < 3; i++) {
            tick(lock, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(Stage.DETECT, lock.stage(), "4 ticks is not enough for DETECT");
        assertEquals(4, lock.ticks());
        tick(lock, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D); // 5th
        assertEquals(Stage.LOCKING, lock.stage(), "DETECT completes exactly on tick 5");
        assertEquals(0, lock.ticks());

        // ---- LOCKING: 18 tick, progress 0..1 inside the stage
        for (int i = 0; i < 9; i++) {
            tick(lock, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(Stage.LOCKING, lock.stage());
        assertEquals(0.5F, lock.progress01(), 1.0E-5F, "half-way through LOCKING is 0.5");
        for (int i = 0; i < 8; i++) {
            tick(lock, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(Stage.LOCKING, lock.stage(), "17 ticks is not enough for LOCKING");
        assertEquals(17, lock.ticks());
        tick(lock, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D); // 18th
        assertEquals(Stage.CONFIRMED, lock.stage(), "LOCKING completes exactly on tick 18");
        assertEquals(0, lock.ticks());
        assertEquals(1.0F, lock.progress01(), 1.0E-5F);
        // 进入 CONFIRMED 瞬间固定方向 (0,0,-1)。
        assertEquals(0.0D, lock.fixedDirX(), EPS);
        assertEquals(0.0D, lock.fixedDirY(), EPS);
        assertEquals(-1.0D, lock.fixedDirZ(), EPS);
        assertNull(lock.takeShot(), "no shot before CONFIRMED finishes");

        // ---- CONFIRMED: 6 tick (即使瞄准方向改变也不能重新追踪)
        for (int i = 0; i < 5; i++) {
            tick(lock, 7, 10.0D, true, false, 1.0D, 0.0D, 0.0D);
        }
        assertEquals(Stage.CONFIRMED, lock.stage(), "5 ticks is not enough for CONFIRMED");
        assertEquals(5, lock.ticks());
        assertNull(lock.takeShot());
        tick(lock, 7, 10.0D, true, false, 1.0D, 0.0D, 0.0D); // 6th
        assertEquals(Stage.RECOVER, lock.stage(), "CONFIRMED completes exactly on tick 6");
        assertEquals(0, lock.ticks());
        Shot shot = lock.takeShot();
        assertNotNull(shot, "the 6th CONFIRMED tick settles the shot");
        assertEquals(7, shot.targetId());
        assertFalse(shot.blocked());
        assertEquals(0.0D, shot.dirX(), EPS, "direction stays fixed at CONFIRMED entry");
        assertEquals(-1.0D, shot.dirZ(), EPS, "must not follow the target's new aim point");
        assertNull(lock.takeShot(), "a settled shot can only be taken once");

        // ---- RECOVER: 24 tick
        for (int i = 0; i < 23; i++) {
            tick(lock, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(Stage.RECOVER, lock.stage(), "23 ticks is not enough for RECOVER");
        assertEquals(23, lock.ticks());
        tick(lock, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D); // 24th
        assertEquals(Stage.IDLE, lock.stage(), "RECOVER completes exactly on tick 24");
        assertEquals(0, lock.targetId());
        assertEquals(0, lock.ticks());
    }

    @Test
    void coverDecaysProgressTwiceAsFastAndDropsToIdle() {
        // DETECT: 4 ticks of progress -> two occluded ticks: 4 -> 2 -> 0 -> IDLE
        EnemyLock detect = new EnemyLock();
        for (int i = 0; i < 4; i++) {
            tick(detect, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(Stage.DETECT, detect.stage());
        assertEquals(4, detect.ticks());
        tick(detect, 7, 10.0D, false, false, 0.0D, 0.0D, -1.0D);
        assertEquals(Stage.DETECT, detect.stage(), "4 - 2 = 2, lock not lost yet");
        assertEquals(2, detect.ticks(), "cover decays by exactly 2 per tick");
        tick(detect, 7, 10.0D, false, false, 0.0D, 0.0D, -1.0D);
        assertEquals(Stage.IDLE, detect.stage(), "2 - 2 = 0 drops back to IDLE");
        assertEquals(0, detect.targetId());

        // LOCKING: 10 ticks of progress -> 4 occluded ticks leave 2, the 5th drops to IDLE
        EnemyLock locking = new EnemyLock();
        acquire(locking, 7, 10.0D);
        assertEquals(Stage.LOCKING, locking.stage());
        for (int i = 0; i < 10; i++) {
            tick(locking, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(10, locking.ticks());
        for (int i = 0; i < 4; i++) {
            tick(locking, 7, 10.0D, false, false, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(Stage.LOCKING, locking.stage());
        assertEquals(2, locking.ticks(), "10 - 4*2 = 2");
        tick(locking, 7, 10.0D, false, false, 0.0D, 0.0D, -1.0D);
        assertEquals(Stage.IDLE, locking.stage(), "progress <= 0 releases the lock");
        assertEquals(0, locking.ticks());
    }

    @Test
    void targetSwitchOrOutOfRangeResetsImmediately() {
        EnemyLock lock = new EnemyLock();
        acquire(lock, 7, 10.0D);
        for (int i = 0; i < 5; i++) {
            tick(lock, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(Stage.LOCKING, lock.stage());
        assertEquals(5, lock.ticks());

        // target switch: old progress discarded, new target starts at DETECT tick 1
        tick(lock, 8, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        assertEquals(Stage.DETECT, lock.stage());
        assertEquals(8, lock.targetId());
        assertEquals(1, lock.ticks(), "new target starts a brand-new DETECT");

        // out of range (> 22): immediate reset to IDLE
        tick(lock, 8, 22.01D, true, false, 0.0D, 0.0D, -1.0D);
        assertEquals(Stage.IDLE, lock.stage());
        assertEquals(0, lock.targetId());
        assertEquals(0, lock.ticks());

        // exactly 22 is still in range (上限 22 格)
        tick(lock, 8, 22.0D, true, false, 0.0D, 0.0D, -1.0D);
        assertEquals(Stage.DETECT, lock.stage(), "range boundary 22.0 is inclusive");
        assertEquals(8, lock.targetId());

        // a target switch inside CONFIRMED also restarts from DETECT
        EnemyLock confirmed = new EnemyLock();
        acquire(confirmed, 7, 10.0D);
        for (int i = 0; i < EnemyLock.DEFAULT_CONFIG.lockingTicks(); i++) {
            tick(confirmed, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(Stage.CONFIRMED, confirmed.stage());
        tick(confirmed, 9, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        assertEquals(Stage.DETECT, confirmed.stage());
        assertEquals(9, confirmed.targetId());
        assertEquals(1, confirmed.ticks());
        assertNull(confirmed.takeShot(), "switching target cancels the pending shot");
    }

    @Test
    void shotRevalidatesLineOfSightAtReleaseAndNeverTracks() {
        // --- blocked at release: LOS true during CONFIRMED, then lost on the last tick
        EnemyLock blocked = new EnemyLock();
        acquire(blocked, 7, 10.0D);
        for (int i = 0; i < EnemyLock.DEFAULT_CONFIG.lockingTicks(); i++) {
            tick(blocked, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(Stage.CONFIRMED, blocked.stage());
        for (int i = 0; i < EnemyLock.DEFAULT_CONFIG.confirmedTicks() - 1; i++) {
            tick(blocked, 7, 10.0D, true, false, 1.0D, 0.0D, 0.0D);
        }
        tick(blocked, 7, 10.0D, false, false, 1.0D, 0.0D, 0.0D); // final tick: cover
        Shot shot = blocked.takeShot();
        assertNotNull(shot, "the state still settles a shot, but flags it blocked");
        assertTrue(shot.blocked(), "LOS is re-checked on the exact release tick");
        assertEquals(0.0D, shot.dirX(), EPS, "fixed direction is still the CONFIRMED-entry aim");
        assertEquals(-1.0D, shot.dirZ(), EPS);
        assertEquals(Stage.RECOVER, blocked.stage());

        // --- clear at release: identical timeline with LOS true on the last tick
        EnemyLock clear = new EnemyLock();
        acquire(clear, 7, 10.0D);
        for (int i = 0; i < EnemyLock.DEFAULT_CONFIG.lockingTicks(); i++) {
            tick(clear, 7, 10.0D, true, false, 0.0D, 0.0D, -1.0D);
        }
        for (int i = 0; i < EnemyLock.DEFAULT_CONFIG.confirmedTicks(); i++) {
            tick(clear, 7, 10.0D, true, false, 1.0D, 0.0D, 0.0D);
        }
        Shot openShot = clear.takeShot();
        assertNotNull(openShot);
        assertFalse(openShot.blocked(), "unobstructed release fires");
        assertEquals(0.0D, openShot.dirX(), EPS);
        assertEquals(-1.0D, openShot.dirZ(), EPS, "direction never follows the moving aim");
    }

    @Test
    void closeApproachFreezesHuntAndConfigReservesEmptyStringVariant() {
        EnemyLock.LockConfig cfg = EnemyLock.DEFAULT_CONFIG;
        assertEquals(5, cfg.detectTicks());
        assertEquals(18, cfg.lockingTicks());
        assertEquals(6, cfg.confirmedTicks());
        assertEquals(24, cfg.recoverTicks());
        assertEquals(22.0D, cfg.range(), EPS);
        assertEquals(6.5D, cfg.retreatDistance(), EPS);
        assertEquals(2, cfg.coverDecayPerTick());
        assertFalse(cfg.emptyStringVariant(), "S26.2 must not enable the S26.3 empty-string variant");

        EnemyLock.LockConfig variant = cfg.withEmptyStringVariant(true);
        assertTrue(variant.emptyStringVariant(), "reserved behaviour bit is configurable");
        assertEquals(cfg.detectTicks(), variant.detectTicks());
        assertEquals(cfg.lockingTicks(), variant.lockingTicks());
        assertEquals(cfg.range(), variant.range(), EPS);

        // 玩家贴脸 (< 6.5)：DETECT / LOCKING 进度冻结，不会 0 帧瞬发。
        EnemyLock lock = new EnemyLock();
        for (int i = 0; i < 10; i++) {
            tick(lock, 7, 4.0D, true, true, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(Stage.DETECT, lock.stage());
        assertEquals(0, lock.ticks(), "retreating freezes DETECT at 0");
        assertTrue(lock.isRetreating());

        for (int i = 0; i < 4; i++) {
            tick(lock, 7, 8.0D, true, false, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(Stage.DETECT, lock.stage());
        assertEquals(4, lock.ticks());
        tick(lock, 7, 8.0D, true, false, 0.0D, 0.0D, -1.0D);
        assertEquals(Stage.LOCKING, lock.stage(), "after disengaging, DETECT resumes and finishes");

        // LOCKING 期间再次被逼近：进度同样冻结（不是瞬间归零，也不是继续推进）
        for (int i = 0; i < 6; i++) {
            tick(lock, 7, 8.0D, true, false, 0.0D, 0.0D, -1.0D);
        }
        int before = lock.ticks();
        for (int i = 0; i < 10; i++) {
            tick(lock, 7, 5.0D, true, true, 0.0D, 0.0D, -1.0D);
        }
        assertEquals(Stage.LOCKING, lock.stage());
        assertEquals(before, lock.ticks(), "LOCKING progress is frozen while retreating");
    }

    // ============================================================ Perception

    @Test
    void perceptionUsesSeventyEnterAndSeventyFiveExitHysteresis() {
        Perception perception = new Perception();
        assertFalse(perception.active());
        assertFalse(perception.update(0.70D), "exactly 70% does not turn on");
        assertFalse(Perception.nextActive(false, 0.72D));
        assertTrue(perception.update(0.6999D), "strictly below 70% turns on");
        assertTrue(perception.update(0.72D), "72% keeps the previous ON state");
        assertTrue(perception.update(0.75D), "exactly 75% keeps the previous ON state");
        assertTrue(perception.update(0.7501D - 0.0001D), "75.0% boundary is stable ON");
        assertFalse(perception.update(0.7501D), "strictly above 75% turns off");
        assertFalse(perception.update(0.73D), "73% keeps the previous OFF state");
        assertFalse(perception.update(0.70D));
        assertTrue(perception.update(0.699D), "re-enter only strictly below 70%");
        perception.reset();
        assertFalse(perception.active());
        // double.NaN fails safe (OFF)
        assertFalse(Perception.nextActive(true, Double.NaN));
    }

    @Test
    void perceptionPulsesEverySixtyTicksWithHoldAndScanWave() {
        assertEquals(60, Perception.PULSE_PERIOD_TICKS);
        assertEquals(26, Perception.PULSE_DURATION_TICKS);
        assertEquals(14, Perception.WAVE_DURATION_TICKS);
        assertTrue(Perception.inPulse(0));
        assertTrue(Perception.inPulse(25));
        assertFalse(Perception.inPulse(26));
        assertFalse(Perception.inPulse(59));
        assertTrue(Perception.inPulse(60), "second pulse starts at tick 60");
        assertTrue(Perception.inPulse(85));
        assertFalse(Perception.inPulse(86));
        assertTrue(Perception.inPulse(120));

        assertEquals(0.0F, Perception.pulseIntensity(0), 1.0E-6F, "fades in from 0");
        assertEquals(1.0F, Perception.pulseIntensity(3), 1.0E-6F, "fast ramp reaches full hold at tick 3");
        assertEquals(1.0F, Perception.pulseIntensity(15), 1.0E-6F, "steady hold through tick 15");
        assertTrue(Perception.pulseIntensity(20) > 0.0F && Perception.pulseIntensity(20) < 1.0F,
                "smooth fade-out between 15 and 26");
        assertEquals(0.0F, Perception.pulseIntensity(26), 1.0E-6F);
        assertEquals(0.0F, Perception.pulseIntensity(45), 1.0E-6F);
        for (int t = 0; t < 26; t++) {
            float intensity = Perception.pulseIntensity(t);
            assertTrue(intensity >= 0.0F && intensity <= 1.0F, "intensity in 0..1 at " + t);
        }
        for (int t = 1; t < 25; t++) {
            assertTrue(Perception.pulseIntensity(t) > 0.0F, "inside the window at " + t);
            assertEquals(Perception.pulseIntensity(t), Perception.pulseIntensity(t + 60), 1.0E-6F,
                    "pulse repeats with a 60-tick period at " + t);
        }
        for (int t = 26; t < 60; t++) {
            assertEquals(0.0F, Perception.pulseIntensity(t), 1.0E-6F, "outside the window at " + t);
        }
        // 扫描波进度：0..14 平滑扩到 1.0，停留期保持 1.0，窗口外归 0。
        assertEquals(0.0F, Perception.scanWaveProgress(0.0D), 1.0E-6F);
        assertEquals(0.5F, Perception.scanWaveProgress(7.0D), 1.0E-6F);
        assertEquals(1.0F, Perception.scanWaveProgress(14.0D), 1.0E-6F);
        assertEquals(1.0F, Perception.scanWaveProgress(20.0D), 1.0E-6F);
        assertEquals(0.0F, Perception.scanWaveProgress(30.0D), 1.0E-6F);
        // negative tick: still periodic & safe
        assertEquals(Perception.pulseIntensity(5), Perception.pulseIntensity(-55), 1.0E-6F);
    }

    @Test
    void perceptionSelectsAtMostSixNearestAbnormalTargetsWithinSixteenBlocks() {
        List<Perception.Candidate> candidates = new ArrayList<>();
        candidates.add(new Perception.Candidate(1, EnemyKind.M1_FERAL, 1.0D, true, true));
        candidates.add(new Perception.Candidate(2, EnemyKind.M1_DISGUISED, 2.0D, false, false));
        candidates.add(new Perception.Candidate(3, EnemyKind.M1_DISGUISED, 3.0D, false, false));
        candidates.add(new Perception.Candidate(4, EnemyKind.M2_OPPORTUNIST, 4.0D, false, false));
        candidates.add(new Perception.Candidate(5, EnemyKind.M4_OVERDRAFT, 5.0D, false, false));
        candidates.add(new Perception.Candidate(6, EnemyKind.M4_OVERDRAFT, 6.0D, false, true));
        candidates.add(new Perception.Candidate(7, EnemyKind.M4_CASTER, 7.0D, false, false));
        candidates.add(new Perception.Candidate(8, EnemyKind.M5_SUPPORT, 8.0D, false, false));
        candidates.add(new Perception.Candidate(9, EnemyKind.M7_ARCHER, 9.0D, false, false));
        // 6 abnormal inside 16 (ids 2,3,4,5 at 2..5 + two more)
        candidates.add(new Perception.Candidate(10, EnemyKind.M2_OPPORTUNIST, 10.0D, false, false));
        candidates.add(new Perception.Candidate(11, EnemyKind.M4_OVERDRAFT, 11.0D, false, false));
        candidates.add(new Perception.Candidate(12, EnemyKind.M2_OPPORTUNIST, 16.0D, false, false));
        candidates.add(new Perception.Candidate(13, EnemyKind.M2_OPPORTUNIST, 16.001D, false, false));
        candidates.add(new Perception.Candidate(14, EnemyKind.M1_DISGUISED, 0.5D, false, false));

        List<Perception.Candidate> selected = Perception.selectTargets(candidates);
        assertEquals(Perception.MAX_TARGETS, selected.size(), "at most 6 targets");
        assertEquals(16.0D, Perception.RADIUS, 1.0E-9D, "radius constant is 16");
        // nearest six abnormal: ids 14 (0.5), 2 (2), 3 (3), 4 (4), 5 (5), 10 (10)
        assertEquals(List.of(14, 2, 3, 4, 5, 10),
                selected.stream().map(Perception.Candidate::entityId).toList(),
                "sorted nearest-first; M1_FERAL / enraged / mutated / caster / M5 / M7 excluded");
        // exactly 16.0 is inside; 16.001 is outside
        List<Perception.Candidate> edge = Perception.selectTargets(List.of(
                new Perception.Candidate(12, EnemyKind.M2_OPPORTUNIST, 16.0D, false, false),
                new Perception.Candidate(13, EnemyKind.M2_OPPORTUNIST, 16.001D, false, false)));
        assertEquals(1, edge.size());
        assertEquals(12, edge.get(0).entityId());
        assertTrue(Perception.selectTargets(List.of()).isEmpty());
        assertTrue(Perception.selectTargets(null).isEmpty());
    }

    // ============================================================ EnemyLinks（M5 双光丝）

    @Test
    void linksPreferMeleeShieldAndCasterManaAtMostTwoDistinctTargets() {
        EnemyLinks.Board board = new EnemyLinks.Board();
        List<Candidate> candidates = List.of(
                cand(1, EnemyKind.M2_HEAVY, 4.0D, true, 0.0D, false),
                cand(2, EnemyKind.M1_DISGUISED, 3.0D, true, 0.0D, false),
                cand(3, EnemyKind.M4_CASTER, 5.0D, true, 100.0D, false),
                cand(4, EnemyKind.M4_OVERDRAFT, 6.0D, true, 100.0D, false),
                cand(5, EnemyKind.M4_CASTER, 7.0D, true, 100.0D, false));
        board.tick(candidates);
        List<Link> links = board.links();
        assertEquals(2, links.size(), "最多同时连接 2 名不同目标");
        assertEquals(2, links.stream().map(Link::entityId).distinct().count(), "targets are distinct");
        assertTrue(hasLink(links, 2, LinkType.SHIELD), "nearest front-line melee gets SHIELD");
        assertTrue(hasLink(links, 3, LinkType.MANA), "nearest caster (manaMax>0) gets MANA");
        assertFalse(board.hasLinkTo(4) || board.hasLinkTo(5), "third+ candidates are not linked");

        // stable: ticking again does not add duplicates nor churn the choices
        board.tick(candidates);
        assertEquals(links, board.links());

        // MAX_LINKS / constants
        assertEquals(2, EnemyLinks.MAX_LINKS);
        assertEquals(12.0D, EnemyLinks.MAX_DISTANCE, 1.0E-9D);
        assertEquals(12, EnemyLinks.HIDDEN_BREAK_TICKS);
        assertEquals(40, EnemyLinks.RECOVERY_TICKS);
        assertEquals(0.25D, EnemyLinks.SHIELD_DAMAGE_REDUCTION, 1.0E-9D);
        assertEquals(0.75D, EnemyLinks.SHIELD_DAMAGE_MULTIPLIER, 1.0E-9D);
        assertEquals(30.0D, EnemyLinks.MANA_PER_SECOND, 1.0E-9D);
        assertEquals(1.5D, EnemyLinks.MANA_PER_TICK, 1.0E-9D);

        // a duplicate candidate for the same entity never fills two slots
        EnemyLinks.Board dedupe = new EnemyLinks.Board();
        dedupe.tick(List.of(
                cand(9, EnemyKind.M2_HEAVY, 4.0D, true, 0.0D, false),
                cand(9, EnemyKind.M2_HEAVY, 4.5D, true, 0.0D, false)));
        assertEquals(1, dedupe.links().size());
        assertEquals(9, dedupe.links().get(0).entityId());
    }

    @Test
    void sameTypeEffectsNeverStackForMultipleLinks() {
        List<Candidate> heavy = List.of(cand(10, EnemyKind.M2_HEAVY, 5.0D, true, 0.0D, false));
        EnemyLinks.Board first = new EnemyLinks.Board();
        EnemyLinks.Board second = new EnemyLinks.Board();
        first.tick(heavy);
        second.tick(heavy);
        assertTrue(first.hasLinkTo(10));
        assertTrue(second.hasLinkTo(10), "two different M5s may both hold a SHIELD link");

        // two SHIELD links = still exactly one 25% reduction
        assertEquals(30.0D, EnemyLinks.shieldedDamage(40.0D, 1), 1.0E-9D);
        assertEquals(30.0D, EnemyLinks.shieldedDamage(40.0D, 2), 1.0E-9D);
        assertEquals(30.0D, EnemyLinks.shieldedDamage(40.0D, 5), 1.0E-9D);
        assertEquals(40.0D, EnemyLinks.shieldedDamage(40.0D, 0), 1.0E-9D);

        // two MANA links = still exactly one 1.5 MP/tick
        assertEquals(1.5D, EnemyLinks.manaPerTick(1), 1.0E-9D);
        assertEquals(1.5D, EnemyLinks.manaPerTick(2), 1.0E-9D);
        assertEquals(1.5D, EnemyLinks.manaPerTick(3), 1.0E-9D);
        assertEquals(0.0D, EnemyLinks.manaPerTick(0), 1.0E-9D);
    }

    @Test
    void forbiddenTargetsNeverGetManaLinks() {
        // assist never links another assist; zero-mana M2 / M7 automata never get MANA
        EnemyLinks.Board board = new EnemyLinks.Board();
        board.tick(List.of(
                cand(1, EnemyKind.M5_SUPPORT, 3.0D, true, 100.0D, false),
                cand(2, EnemyKind.M7_ARCHER, 4.0D, true, 0.0D, false),
                cand(3, EnemyKind.M2_HEAVY, 5.0D, true, 0.0D, false),
                cand(4, EnemyKind.M1_FERAL, 2.0D, true, 0.0D, true)));
        List<Link> links = board.links();
        assertEquals(2, links.size(), "only the two shield-eligible melee become linked");
        for (Link link : links) {
            assertEquals(LinkType.SHIELD, link.type(), "no MANA link may exist in this pool");
        }
        assertFalse(board.hasLinkTo(1), "M5 must never link another M5");
        assertFalse(board.hasLinkTo(2), "M7 has no melee shield eligibility and manaMax = 0");
        assertTrue(board.hasLinkTo(3), "M2 may receive SHIELD only");
        assertTrue(board.hasLinkTo(4), "FERAL may receive SHIELD only");

        // M5 + M7 alone: zero links (no support-to-support, no mana to zero-mana archer)
        EnemyLinks.Board onlyForbidden = new EnemyLinks.Board();
        onlyForbidden.tick(List.of(
                cand(1, EnemyKind.M5_SUPPORT, 3.0D, true, 100.0D, false),
                cand(2, EnemyKind.M7_ARCHER, 4.0D, true, 0.0D, false)));
        assertTrue(onlyForbidden.links().isEmpty());

        // last-line eligibility guards (even if a candidate lies about manaMax)
        assertFalse(EnemyLinks.manaEligible(cand(3, EnemyKind.M2_HEAVY, 5.0D, true, 0.0D, false)));
        assertFalse(EnemyLinks.manaEligible(cand(2, EnemyKind.M7_ARCHER, 4.0D, true, 0.0D, false)));
        assertFalse(EnemyLinks.manaEligible(cand(2, EnemyKind.M7_ARCHER, 4.0D, true, 100.0D, false)),
                "M7 is not a caster kind regardless of the snapshot");
        assertFalse(EnemyLinks.manaEligible(cand(6, EnemyKind.M1_FERAL, 4.0D, true, 100.0D, true)),
                "mutated / FERAL never get mana");
        assertFalse(EnemyLinks.manaEligible(cand(7, EnemyKind.M4_OVERDRAFT, 4.0D, true, 100.0D, true)),
                "an overdraft caster that already mutated is rejected");
        assertFalse(EnemyLinks.manaEligible(cand(8, EnemyKind.M5_SUPPORT, 4.0D, true, 100.0D, false)));
        assertTrue(EnemyLinks.manaEligible(cand(9, EnemyKind.M4_CASTER, 4.0D, true, 100.0D, false)));
        assertTrue(EnemyLinks.manaEligible(cand(10, EnemyKind.M4_OVERDRAFT, 4.0D, true, 100.0D, false)));

        // a mana caster alongside forbidden ones still gets its MANA link
        EnemyLinks.Board withCaster = new EnemyLinks.Board();
        withCaster.tick(List.of(
                cand(2, EnemyKind.M7_ARCHER, 2.0D, true, 0.0D, false),
                cand(5, EnemyKind.M4_CASTER, 4.0D, true, 100.0D, false)));
        assertEquals(1, withCaster.links().size());
        assertTrue(hasLink(withCaster.links(), 5, LinkType.MANA));
        assertFalse(withCaster.hasLinkTo(2));
    }

    @Test
    void damageInterruptsEveryLinkAndStartsFortyTickRecovery() {
        List<Candidate> candidates = List.of(
                cand(1, EnemyKind.M2_HEAVY, 4.0D, true, 0.0D, false),
                cand(2, EnemyKind.M4_CASTER, 5.0D, true, 100.0D, false));
        EnemyLinks.Board board = new EnemyLinks.Board();
        board.tick(candidates);
        assertEquals(2, board.links().size());
        assertEquals(0, board.recoveryTicks());

        assertTrue(board.onDamaged(), "had links before taking damage");
        assertTrue(board.links().isEmpty(), "all links break immediately on damage");
        assertEquals(40, board.recoveryTicks());
        assertTrue(board.coolingDown());

        // 39 ticks -> still cooling down (1 tick left), no reconnection
        for (int i = 0; i < 39; i++) {
            board.tick(candidates);
            assertTrue(board.links().isEmpty(), "no links during recovery tick " + (i + 1));
        }
        assertEquals(1, board.recoveryTicks());
        // 40th tick -> recovery reaches 0; connection resumes on the following tick
        board.tick(candidates);
        assertEquals(0, board.recoveryTicks());
        assertFalse(board.coolingDown());
        assertTrue(board.links().isEmpty(), "cooldown ends at the 40th tick without instant relink");
        board.tick(candidates);
        assertEquals(2, board.links().size(), "after the 40-tick cooldown the support may link again");

        // being hit again resets the full 40 ticks even while already cooling down
        board.onDamaged();
        for (int i = 0; i < 20; i++) {
            board.tick(candidates);
        }
        assertEquals(20, board.recoveryTicks());
        assertFalse(board.onDamaged(), "no links to lose -> onDamaged reports false but still sets cooldown");
        assertEquals(40, board.recoveryTicks(), "a fresh hit restarts the 40-tick recovery");
        assertTrue(board.links().isEmpty());
    }

    @Test
    void overTwelveBlocksBreaksInstantlyAndOcclusionTwelveTicksBreaks() {
        // ---- distance: > 12 breaks immediately, exactly 12 is allowed
        EnemyLinks.Board board = new EnemyLinks.Board();
        board.tick(List.of(cand(1, EnemyKind.M2_HEAVY, 10.0D, true, 0.0D, false)));
        assertEquals(1, board.links().size());
        board.tick(List.of(cand(1, EnemyKind.M2_HEAVY, 13.0D, true, 0.0D, false)));
        assertTrue(board.links().isEmpty(), "13 > 12 breaks the link immediately");
        board.tick(List.of(cand(1, EnemyKind.M2_HEAVY, 12.0D, true, 0.0D, false)));
        assertEquals(1, board.links().size(), "exactly 12.0 is the inclusive limit");
        board.tick(List.of(cand(1, EnemyKind.M2_HEAVY, 12.001D, true, 0.0D, false)));
        assertTrue(board.links().isEmpty(), "12.001 > 12 breaks immediately");

        // ---- occlusion: 11 consecutive hidden ticks keep the link, the 12th breaks it
        EnemyLinks.Board hidden = new EnemyLinks.Board();
        List<Candidate> visible = List.of(cand(1, EnemyKind.M2_HEAVY, 10.0D, true, 0.0D, false));
        List<Candidate> occluded = List.of(cand(1, EnemyKind.M2_HEAVY, 10.0D, false, 0.0D, false));
        hidden.tick(visible);
        for (int i = 1; i <= 11; i++) {
            hidden.tick(occluded);
            assertEquals(1, hidden.links().size(), "still linked after " + i + " hidden tick(s)");
            assertEquals(i, hidden.links().get(0).hiddenTicks());
        }
        hidden.tick(occluded); // 12th consecutive hidden tick
        assertTrue(hidden.links().isEmpty(), "12 consecutive occluded ticks break the link");
        // new links require LOS: a still-hidden candidate is not re-linked
        hidden.tick(occluded);
        assertTrue(hidden.links().isEmpty());
        hidden.tick(visible);
        assertEquals(1, hidden.links().size(), "LOS restored -> may link again");

        // ---- "consecutive": a LOS tick resets the hidden counter
        EnemyLinks.Board reset = new EnemyLinks.Board();
        reset.tick(visible);
        for (int i = 0; i < 8; i++) {
            reset.tick(occluded);
        }
        assertEquals(8, reset.links().get(0).hiddenTicks());
        reset.tick(visible);
        assertEquals(0, reset.links().get(0).hiddenTicks(), "LOS resets the consecutive counter");
        for (int i = 0; i < 11; i++) {
            reset.tick(occluded);
        }
        assertEquals(1, reset.links().size(), "11 hidden after reset is not enough");
        reset.tick(occluded);
        assertTrue(reset.links().isEmpty(), "12th consecutive hidden after reset breaks it");

        // ---- brand-new connections require LOS on that tick
        EnemyLinks.Board blockedAtStart = new EnemyLinks.Board();
        blockedAtStart.tick(List.of(
                cand(1, EnemyKind.M2_HEAVY, 5.0D, false, 0.0D, false),
                cand(2, EnemyKind.M4_CASTER, 5.0D, false, 100.0D, false)));
        assertTrue(blockedAtStart.links().isEmpty(), "no new link through solid cover");
    }
}
