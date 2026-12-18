package com.ew.ew.enemy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.EnemyVitals.CastOutcome;
import com.ew.ew.enemy.EnemyVitals.CastQuote;
import com.ew.ew.enemy.EnemyVitals.SanityStage;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * S26.1 纯逻辑门禁：透支公式 / 阶位 / 理智 / 异化 / 假重刃 / 伪装体 / 敌我不分。
 *
 * <p>整份测试不启动 Minecraft，只测 {@code com.ew.ew.enemy} 的纯 Java 层。
 */
class EnemyVitalsBrainTest {

    // ------------------------------------------------------------ 资源与阶位

    @Test
    void zeroManaAutomatonCannotCastOrOverdraft() {
        EnemyVitals relc = EnemyVitals.forProfile(EnemyProfile.of(EnemyKind.M2_HEAVY));
        assertEquals(0.0D, relc.manaMax(), 1.0E-9D);
        assertTrue(EnemyProfile.of(EnemyKind.M2_HEAVY).zeroMana());
        assertTrue(EnemyProfile.of(EnemyKind.M2_OPPORTUNIST).zeroMana());

        CastQuote quote = relc.quote(10.0D, 0, true);
        assertEquals(CastOutcome.NO_MANA_STAT, quote.outcome());
        assertFalse(quote.allowed());
        assertFalse(relc.cast(10.0D, 0, true).allowed());

        assertEquals(0.0D, relc.mana(), 1.0E-9D);
        assertEquals(100.0D, relc.sanity(), 1.0E-9D);
        assertFalse(relc.isMutated());
    }

    @Test
    void overTierCastIsRejectedEvenWhenSanityIsFull() {
        EnemyVitals caster = new EnemyVitals(100.0D, 100.0D, 1, 100.0D);
        CastQuote quote = caster.quote(10.0D, 2, true);
        assertEquals(CastOutcome.TIER_EXCEEDED, quote.outcome());
        assertFalse(quote.allowed());
        assertFalse(caster.cast(10.0D, 2, true).allowed());
        assertEquals(100.0D, caster.mana(), 1.0E-9D);
        assertEquals(100.0D, caster.sanity(), 1.0E-9D);
    }

    @Test
    void normalCasterNeedsEnoughManaWhenOverdraftIsForbidden() {
        EnemyVitals normal = EnemyVitals.forProfile(EnemyProfile.of(EnemyKind.M4_CASTER));
        CastQuote first = normal.cast(25.0D, 1, false);
        assertTrue(first.allowed());
        assertFalse(first.overdraft());
        assertEquals(75.0D, normal.mana(), 1.0E-9D);
        assertEquals(100.0D, normal.sanity(), 1.0E-9D);

        EnemyVitals poor = new EnemyVitals(100.0D, 100.0D, 1, 10.0D);
        CastQuote denied = poor.cast(25.0D, 1, false);
        assertEquals(CastOutcome.INSUFFICIENT_MANA, denied.outcome());
        assertEquals(10.0D, poor.mana(), 1.0E-9D);
        assertEquals(100.0D, poor.sanity(), 1.0E-9D);
    }

    // ------------------------------------------------------------ 严格透支公式

    @Test
    void overdraftUsesUnifiedPercentageFormula() {
        // (缺口 / 上限) × (理智上限 / 10)
        assertEquals(3.0D, EnemyVitals.overdraftSanityCost(30.0D, 100.0D, 100.0D), 1.0E-9D);
        assertEquals(1.5D, EnemyVitals.overdraftSanityCost(15.0D, 100.0D, 100.0D), 1.0E-9D);
        assertEquals(1.0D, EnemyVitals.overdraftSanityCost(20.0D, 100.0D, 50.0D), 1.0E-9D);
        assertEquals(0.0D, EnemyVitals.overdraftSanityCost(0.0D, 100.0D, 100.0D), 1.0E-9D);

        EnemyVitals v = new EnemyVitals(100.0D, 100.0D, 1, 70.0D);
        CastQuote quote = v.quote(100.0D, 1, true);
        assertTrue(quote.allowed());
        assertTrue(quote.overdraft());
        assertEquals(30.0D, quote.gap(), 1.0E-9D);
        assertEquals(3.0D, quote.sanityCost(), 1.0E-9D);
        assertEquals(70.0D, quote.manaSpent(), 1.0E-9D);
        assertFalse(quote.mutationDue());
    }

    @Test
    void insufficientSanityRejectsWholeCastWithoutPartialSpend() {
        EnemyVitals v = new EnemyVitals(100.0D, 100.0D, 1, 0.0D);
        v.restore(0.0D, 5.0D, false);
        // gap 100 → cost 10，理智 5 付不起。
        CastQuote quote = v.quote(100.0D, 1, true);
        assertEquals(CastOutcome.INSUFFICIENT_SANITY, quote.outcome());
        assertFalse(quote.allowed());
        assertFalse(v.cast(100.0D, 1, true).allowed());
        assertEquals(0.0D, v.mana(), 1.0E-9D);
        assertEquals(5.0D, v.sanity(), 1.0E-9D);
        assertFalse(v.isMutated());
    }

    @Test
    void exactZeroSettlesCastThenMutatesInPlacePreservingHealthRatio() {
        EnemyVitals v = new EnemyVitals(100.0D, 100.0D, 1, 75.0D);
        v.restore(75.0D, 2.5D, false);
        // gap 25 → (25/100)×(100/10) = 2.5，恰好把理智烧到 0。
        CastQuote quote = v.cast(100.0D, 1, true);
        assertTrue(quote.allowed(), "恰好归零的这一次施法必须先结算");
        assertTrue(quote.mutationDue());
        assertEquals(2.5D, quote.sanityCost(), 1.0E-9D);
        assertEquals(0.0D, v.sanity(), 1.0E-9D);
        assertTrue(v.isMutated());

        // 原地异化：18/30 = 60% → FERAL 的 60% (32 → 19.2)，不是回满血。
        EnemyVitals.Mutation mutation = v.applyMutation(18.0F, 30.0F, 32.0F);
        assertTrue(mutation.applied());
        assertEquals(0.6F, mutation.ratio(), 1.0E-5F);
        assertEquals(19.2F, mutation.health(), 0.001F);
        assertTrue(mutation.health() < 32.0F);

        // 防重复异化：第二次调用不改血量、也不再返回 applied。
        EnemyVitals.Mutation again = v.applyMutation(mutation.health(), 32.0F, 32.0F);
        assertFalse(again.applied());
        assertEquals(mutation.health(), again.health(), 1.0E-5F);

        // 已经异化后不再能施法。
        assertEquals(CastOutcome.ALREADY_MUTATED, v.cast(1.0D, 1, true).outcome());
    }

    @Test
    void overdraftBurnsFromInitialManaUntilCollapse() {
        EnemyProfile.Entry prof = EnemyProfile.of(EnemyKind.M4_OVERDRAFT);
        EnemyVitals v = EnemyVitals.forProfile(prof);
        assertEquals(30.0D, v.mana(), 1.0E-9D);
        assertEquals(100.0D, v.sanity(), 1.0E-9D);

        int casts = 0;
        boolean due = false;
        while (!due && casts < 100) {
            double effectiveCost = v.collapseManaCost(prof.castManaCost());
            CastQuote quote = v.cast(effectiveCost, 1, true);
            assertTrue(quote.allowed(), "cast #" + casts + " should be payable");
            due = quote.mutationDue();
            casts++;
        }
        assertTrue(due, "overdraft caster must eventually hit exactly 0 sanity");
        assertEquals(15, casts, "30/100 start, 70 cost → 1 partial (4.0) + 13 full (7.0) + 1 collapse (5.0) = 100");
        assertTrue(v.isMutated());
        assertEquals(0.0D, v.sanity(), 1.0E-9D);
        assertEquals(0.0D, v.mana(), 1.0E-9D);
        assertEquals(CastOutcome.ALREADY_MUTATED, v.cast(40.0D, 1, true).outcome());

        assertEquals(19.2F, v.applyMutation(18.0F, 30.0F, 32.0F).health(), 0.001F);
        // 透支施法体应比纯施法体伤害更高，体现以理智换爆发的实战差距。
        assertTrue(prof.spellDamage() > EnemyProfile.of(EnemyKind.M4_CASTER).spellDamage());
    }

    @Test
    void supportManaDramaticallyDelaysOverdraftAndNeverStallsAtLowSanity() {
        EnemyProfile.Entry prof = EnemyProfile.of(EnemyKind.M4_OVERDRAFT);
        EnemyVitals supported = EnemyVitals.forProfile(prof);
        // M5 在 40 tick 施法周期内每 tick 供能 1.5 MP → 共 +60 MP，让每发缺口从 70 压到 10（仅扣 1.0% 理智）。
        supported.cast(prof.castManaCost(), 1, true); // 首发缺口 40 → 理智 96
        supported.addMana(EnemyLinks.MANA_PER_TICK * 40.0D);
        CastQuote slowed = supported.cast(prof.castManaCost(), 1, true);
        assertTrue(slowed.allowed());
        assertEquals(1.0D, slowed.sanityCost(), 1.0E-9D, "M5 存活时每发透支理智代价应下降 7 倍");

        // 模拟 M5 中途被打掉，透支体剩下无法整除常规价格的残余理智（例如 4.3）与 0 蓝：
        // 常规 quote 仍拒绝部分扣除，但 collapseManaCost 必须让最终绝境施法按统一公式烧到 0 并触发异化，绝不卡死。
        EnemyVitals residual = new EnemyVitals(100.0D, 100.0D, 1, 0.0D);
        residual.restore(0.0D, 4.3D, false);
        assertEquals(CastOutcome.INSUFFICIENT_SANITY, residual.quote(prof.castManaCost(), 1, true).outcome());
        double collapseCost = residual.collapseManaCost(prof.castManaCost());
        assertEquals(43.0D, collapseCost, 1.0E-9D);
        CastQuote finalCast = residual.cast(collapseCost, 1, true);
        assertTrue(finalCast.allowed(), "绝境最终发必须允许施放");
        assertTrue(finalCast.mutationDue(), "绝境最终发必须恰好将理智烧到 0 并触发原地异化");
        assertEquals(0.0D, residual.sanity(), 1.0E-9D);
        assertTrue(residual.isMutated());
    }

    @Test
    void sharedGeometryHitboxesMatchGroundTelegraphs() {
        // 朝向 yaw = 0 → 正前方为 +Z
        assertTrue(EnemyBrain.inSector(0.0D, 3.4D, 0.0D, 3.5D, Math.toRadians(55.0D)));
        assertFalse(EnemyBrain.inSector(0.0D, 3.6D, 0.0D, 3.5D, Math.toRadians(55.0D)), "走出扇形半径外必不挨打");
        assertFalse(EnemyBrain.inSector(0.0D, -1.0D, 0.0D, 3.5D, Math.toRadians(55.0D)), "绕背必不挨打");

        assertTrue(EnemyBrain.inLane(0.0D, 2.0D, 0.0D, 0.25D, 3.2D, 0.85D));
        assertFalse(EnemyBrain.inLane(0.95D, 2.0D, 0.0D, 0.25D, 3.2D, 0.85D), "侧步跨出矩形边线必不挨打");
        assertFalse(EnemyBrain.inLane(0.0D, 3.3D, 0.0D, 0.25D, 3.2D, 0.85D), "超出通道前端必不挨打");
    }

    @Test
    void sanityStagesTrackTheSeventyPercentBarThreshold() {
        assertEquals(SanityStage.STABLE, EnemyVitals.stageOf(100.0D, 100.0D));
        assertEquals(SanityStage.STABLE, EnemyVitals.stageOf(70.0D, 100.0D));
        assertEquals(SanityStage.STRAINED, EnemyVitals.stageOf(69.9D, 100.0D));
        assertEquals(SanityStage.STRAINED, EnemyVitals.stageOf(40.0D, 100.0D));
        assertEquals(SanityStage.CRITICAL, EnemyVitals.stageOf(39.9D, 100.0D));
        assertEquals(SanityStage.CRITICAL, EnemyVitals.stageOf(0.1D, 100.0D));
        assertEquals(SanityStage.COLLAPSED, EnemyVitals.stageOf(0.0D, 100.0D));
        assertEquals(SanityStage.COLLAPSED, EnemyVitals.stageOf(0.0D, 0.0D));
    }

    // ------------------------------------------------------------ 动作状态机

    @Test
    void heavyWindupIsTwentyTicksThenSlamRestartsThePoseClock() {
        EnemyBrain brain = new EnemyBrain(EnemyKind.M2_HEAVY);
        brain.setPose(CombatPose.HEAVY_WINDUP);
        assertEquals(0, brain.poseTicks());
        assertFalse(brain.windupFinished(20));
        for (int i = 0; i < 19; i++) {
            brain.tick();
        }
        assertFalse(brain.windupFinished(20), "19 ticks is not a full 1.0s windup");
        brain.tick();
        assertEquals(20, brain.poseTicks());
        assertTrue(brain.windupFinished(20));

        brain.setPose(CombatPose.HEAVY_SLAM);
        assertEquals(CombatPose.HEAVY_SLAM, brain.pose());
        assertEquals(0, brain.poseTicks());
    }

    @Test
    void opportunistCountersFlankOncePerCooldown() {
        EnemyBrain brain = new EnemyBrain(EnemyKind.M2_OPPORTUNIST);
        assertFalse(brain.tryFlankCounter(false, true, 30));
        assertTrue(brain.tryFlankCounter(true, true, 30));
        assertEquals(CombatPose.OPPORTUNIST_SWEEP, brain.pose());
        assertFalse(brain.tryFlankCounter(true, true, 30), "反手冷却期间不能连发");

        brain.setPose(CombatPose.OPPORTUNIST_READY);
        for (int i = 0; i < 29; i++) {
            brain.tick();
        }
        assertFalse(brain.tryFlankCounter(true, true, 30));
        brain.tick();
        assertTrue(brain.tryFlankCounter(true, true, 30), "冷却结束后应能再次反手");

        // 真重刃没有反手套路。
        EnemyBrain heavy = new EnemyBrain(EnemyKind.M2_HEAVY);
        assertFalse(heavy.tryFlankCounter(true, true, 30));
    }

    @Test
    void disguisedBurstTriggersAtFourPointFiveOrWhenHurt() {
        EnemyBrain brain = new EnemyBrain(EnemyKind.M1_DISGUISED);
        assertFalse(brain.shouldBurst(4.6D, 4.5D));
        assertTrue(brain.shouldBurst(4.5D, 4.5D), "≤ 4.5 格触发暴走");
        assertTrue(brain.startBurst());
        assertTrue(brain.isEnraged());
        assertEquals(CombatPose.FERAL_CHARGE, brain.pose());
        assertFalse(brain.shouldBurst(1.0D, 4.5D), "暴走后不会再触发第二次");
        assertFalse(brain.startBurst());

        EnemyBrain hurt = new EnemyBrain(EnemyKind.M1_DISGUISED);
        hurt.provoke();
        assertTrue(hurt.shouldBurst(10.0D, 4.5D), "远处被打也要立刻暴走");
        assertTrue(hurt.startBurst());
    }

    @Test
    void feralTargetingIgnoresAllegianceAndUsesDistancePlusRecency() {
        int none = Integer.MAX_VALUE;
        List<EnemyBrain.FeralCandidate> nearest = List.of(
                new EnemyBrain.FeralCandidate(11, 3.0D, none, true, true),
                new EnemyBrain.FeralCandidate(22, 2.0D, none, false, true),
                new EnemyBrain.FeralCandidate(33, 0.5D, 0, true, false));
        assertEquals(22, EnemyBrain.selectFeralTarget(nearest), "活着的最近目标优先；死人排除");

        // 刚刚打过自己的候选（无论玩家还是怪）获得最多 4 格抵扣。
        List<EnemyBrain.FeralCandidate> recent = List.of(
                new EnemyBrain.FeralCandidate(101, 2.0D, none, true, true),
                new EnemyBrain.FeralCandidate(202, 5.0D, 0, false, true),
                new EnemyBrain.FeralCandidate(303, 7.0D, 60, true, true));
        assertEquals(202, EnemyBrain.selectFeralTarget(recent));
        assertEquals(EnemyBrain.RECENT_ATTACK_BONUS, EnemyBrain.recencyBonus(0), 1.0E-9D);
        assertEquals(0.0D, EnemyBrain.recencyBonus(EnemyBrain.RECENT_ATTACK_WINDOW_TICKS + 1),
                1.0E-9D);
        assertEquals(-1, EnemyBrain.selectFeralTarget(List.of()));

        List<EnemyBrain.FeralCandidate> playersAndMobs = new ArrayList<>();
        playersAndMobs.add(new EnemyBrain.FeralCandidate(1, 4.0D, none, true, true));
        playersAndMobs.add(new EnemyBrain.FeralCandidate(2, 3.0D, none, false, true));
        assertEquals(2, EnemyBrain.selectFeralTarget(playersAndMobs),
                "玩家没有额外偏袒：同为活体就按距离 + 受击");
    }

    @Test
    void allKindsAndPosesArePresentWithProfiles() {
        List<String> ids = EnemyProfile.playableIds();
        assertEquals(List.of("m1_feral", "m1_disguised", "m2_heavy", "m2_opportunist",
                "m4_caster", "m4_overdraft", "m5_support", "m7_archer",
                "m13_warden", "m3_striker", "m7_empty_string", "passive_patient",
                "m6_eroder", "m6_hollow", "m9_sufferer",
                "m10_breaker", "m11_scavenger", "m8_analyzer",
                "b1_arbiter", "b2_prayer"), ids);
        for (String id : ids) {
            EnemyKind kind = EnemyKind.byId(id);
            assertNotNull(EnemyProfile.of(kind), "profile for " + id);
            assertTrue(kind.implemented());
        }
        for (String pose : List.of("IDLE", "FERAL_CHARGE", "DISGUISED_STALK", "HEAVY_DRAG",
                "HEAVY_WINDUP", "HEAVY_SLAM", "OPPORTUNIST_READY", "OPPORTUNIST_SWEEP",
                "CAST_NORMAL", "CAST_OVERDRAFT", "SUPPORT_CHANT", "ARCHER_AIM",
                "WARDEN_GUARD", "WARDEN_SLASH", "STRIKER_SIDESTEP", "STRIKER_FLURRY",
                "ARCHER_AIM_UPRIGHT", "PATIENT_IDLE",
                "ERODER_STALK", "ERODER_SLASH", "HOLLOW_CARRY", "HOLLOW_CLEAVE",
                "SUFFERER_CHANNEL", "BREAKER_STOMP", "BREAKER_SLAM",
                "SCAVENGER_SPRINT", "SCAVENGER_STRIKE", "ANALYZER_CAST",
                "ARBITER_HEAVY_SWEEP", "ARBITER_STRIKER_DASH", "ARBITER_BOW_LOCK",
                "ARBITER_FEINT_SHIFT", "PRAYER_FERAL_RAMPAGE", "PRAYER_CHANT",
                "PRAYER_RING", "PRAYER_SACRIFICE")) {
            assertNotNull(CombatPose.byName(pose));
            assertEquals(pose, CombatPose.byName(pose).name());
        }
        // 两只术士的真实阶位相同（蓝档），透支体不得靠改阶位/颜色伪装成别档。
        assertEquals(EnemyProfile.of(EnemyKind.M4_CASTER).tierCap(),
                EnemyProfile.of(EnemyKind.M4_OVERDRAFT).tierCap());
        assertEquals(1, EnemyProfile.of(EnemyKind.M4_OVERDRAFT).tierCap());
    }

    // ------------------------------------------------------------ 双端安全红线

    @Test
    void enemyPackageHasNoClientReferences() throws IOException {
        Path root = Path.of("src/main/java/com/ew/ew/enemy");
        assertTrue(Files.isDirectory(root), "enemy source dir missing: " + root.toAbsolutePath());
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    if (line.contains("net.minecraft.client") || line.contains("com.ew.ew.client")) {
                        violations.add(file + ":" + (i + 1) + " -> " + line.trim());
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "com.ew.ew.enemy.* must not reference client classes:\n" + String.join("\n", violations));
    }
}
