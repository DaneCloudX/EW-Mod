package com.ew.ew.trial.room;

import com.ew.ew.enemy.EnemyProfile.EnemyKind;

import java.util.ArrayList;
import java.util.List;

/**
 * S30 1~32+ 人遭遇威胁预算（100% 纯 Java，零 Minecraft 依赖）。
 *
 * <p>单房同屏上限永远 <=32；人数继续上升时，优先增加增援波次、温和血量缩放与
 * 并行目标，绝不让百怪在单格门 / 出生点堆死。特殊机制家族限定 <=2，超出的回落
 * 到 M13_WARDEN 标尺怪。
 */
public final class ThreatBudget {

    public record Plan(
            int teamSize,
            int minConcurrent,
            int maxConcurrent,
            int totalThreatUnits,
            int initialWaveSize,
            int reinforcementWaves,
            float enemyHealthScale,
            int maxSpecialFamilies,
            int parallelObjectives
    ) {
    }

    private static final int[] TEAM_ANCHORS = {1, 4, 8, 16, 32, 64};
    private static final int[] MIN_CONCURRENT = {2, 5, 7, 12, 18, 24};
    private static final int[] MAX_CONCURRENT = {5, 10, 14, 22, 32, 32};
    private static final int[] REINFORCEMENT_WAVES = {0, 1, 1, 2, 3, 4};
    private static final float[] HEALTH_SCALE = {1.0F, 1.35F, 1.55F, 1.90F, 2.40F, 3.20F};
    private static final int[] PARALLEL_OBJECTIVES = {1, 2, 2, 3, 4, 6};

    private ThreatBudget() {
    }

    /**
     * 按团队人数给出温和线性插值的预算。人数下限夹到 1；>64 人仍保持同屏硬上限32，
     * 用最高档增援波次 / 血量 / 并行目标扩展，不继续增加同时渲染怪物数。
     */
    public static Plan forTeamSize(int teamSize) {
        int size = Math.max(1, teamSize);
        int index = 0;
        while (index < TEAM_ANCHORS.length - 2 && size > TEAM_ANCHORS[index + 1]) {
            index++;
        }
        if (size >= TEAM_ANCHORS[TEAM_ANCHORS.length - 1]) {
            index = TEAM_ANCHORS.length - 2;
            double ratio = 1.0D;
            return plan(size, index, ratio);
        }
        double ratio = (size - TEAM_ANCHORS[index])
                / (double) (TEAM_ANCHORS[index + 1] - TEAM_ANCHORS[index]);
        return plan(size, index, ratio);
    }

    private static Plan plan(int size, int index, double ratio) {
        int minConcurrent = lerpInt(MIN_CONCURRENT[index], MIN_CONCURRENT[index + 1], ratio);
        int maxConcurrent = Math.min(32, lerpInt(
                MAX_CONCURRENT[index], MAX_CONCURRENT[index + 1], ratio));
        int waves = lerpInt(REINFORCEMENT_WAVES[index],
                REINFORCEMENT_WAVES[index + 1], ratio);
        float health = (float) (HEALTH_SCALE[index]
                + (HEALTH_SCALE[index + 1] - HEALTH_SCALE[index]) * ratio);
        if (size >= 64) {
            health = Math.min(3.2F, health);
            waves = Math.max(waves, 4);
        }
        int parallel = Math.max(1, lerpInt(PARALLEL_OBJECTIVES[index],
                PARALLEL_OBJECTIVES[index + 1], ratio));
        int initialWave = Math.max(minConcurrent,
                Math.min(maxConcurrent, (minConcurrent + maxConcurrent + 1) / 2));
        int total = initialWave * (1 + waves);
        return new Plan(size, minConcurrent, maxConcurrent, total, initialWave,
                waves, health, 2, parallel);
    }

    private static int lerpInt(int a, int b, double ratio) {
        return (int) Math.round(a + (b - a) * ratio);
    }

    /**
     * 单房最多保留 maxSpecial（再被强制夹到 <=2）种特殊敌对家族；重复家族只占一份。
     * 超出家族预算的个体回落为 M13_WARDEN 标尺怪；M13 本身不占特殊预算。
     */
    public static List<EnemyKind> capSpecialFamilies(List<EnemyKind> candidates, int maxSpecial) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        int limit = Math.max(0, Math.min(2, maxSpecial));
        List<EnemyKind> out = new ArrayList<>(candidates.size());
        List<String> keptFamilies = new ArrayList<>();
        for (EnemyKind kind : candidates) {
            if (kind == null) {
                out.add(EnemyKind.M13_WARDEN);
                continue;
            }
            String family = specialFamily(kind);
            if (family == null) {
                out.add(kind);
            } else if (keptFamilies.contains(family)) {
                out.add(kind);
            } else if (keptFamilies.size() < limit) {
                keptFamilies.add(family);
                out.add(kind);
            } else {
                out.add(EnemyKind.M13_WARDEN);
            }
        }
        return List.copyOf(out);
    }

    /** 变体与同族原型共享一个“家族”名额；M13_WARDEN 是标尺基线，不占特殊预算。 */
    private static String specialFamily(EnemyKind kind) {
        return switch (kind) {
            case M13_WARDEN -> null;
            case M1_FERAL, M1_DISGUISED -> "M1";
            case M2_HEAVY, M2_OPPORTUNIST -> "M2";
            case M4_CASTER, M4_OVERDRAFT -> "M4";
            case M5_SUPPORT -> "M5";
            case M6_ERODER, M6_HOLLOW -> "M6";
            case M7_ARCHER, M7_EMPTY_STRING -> "M7";
            case M8_ANALYZER -> "M8";
            case M9_SUFFERER -> "M9";
            case M10_BREAKER -> "M10";
            case M11_SCAVENGER -> "M11";
            case M3_STRIKER -> "M3";
            case PASSIVE_PATIENT -> "PASSIVE";
            case B1_ARBITER -> "B1";
            case B2_PRAYER -> "B2";
        };
    }
}
