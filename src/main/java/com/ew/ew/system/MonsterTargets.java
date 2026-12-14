package com.ew.ew.system;

import java.util.function.Predicate;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * 怪物态的索敌。客户端和服务端共用同一套规则，
 * 保证「客户端往哪走」和「服务端打谁」大体一致。
 */
public final class MonsterTargets {

    /** 玩家的优先权重：距离相同时优先打玩家。 */
    private static final double PLAYER_BIAS = 100.0D;

    public static @Nullable LivingEntity find(Level level, Player self, double range) {
        return find(level, self, range, null);
    }

    public static @Nullable LivingEntity find(Level level, Player self, double range,
            @Nullable Predicate<LivingEntity> filter) {
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;

        for (Entity entity : level.getEntities(self, self.getBoundingBox().inflate(range))) {
            if (!(entity instanceof LivingEntity living) || living == self) {
                continue;
            }
            if (!living.isAlive() || living.isSpectator() || living.isInvulnerable()) {
                continue;
            }
            if (living instanceof Player player && player.isCreative()) {
                continue;
            }
            if (filter != null && !filter.test(living)) {
                continue;
            }
            double score = self.distanceToSqr(living);
            if (living instanceof Player) {
                score -= PLAYER_BIAS;
            }
            if (score < bestScore) {
                bestScore = score;
                best = living;
            }
        }
        return best;
    }

    private MonsterTargets() {
    }
}
