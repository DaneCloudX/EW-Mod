package com.ew.ew.enemy;

import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.system.EWSounds;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * S26.1 六只试手小怪的动作循环。
 *
 * <p>只有一个 {@link CombatGoal}，按 {@link EnemyKind} 分派：
 * <ul>
 *   <li>FERAL：高速贴脸，断续扑杀；</li>
 *   <li>DISGUISED：慢步斜向接近（头锁目标）→ ≤4.5 格或被打 → 高速连斩；</li>
 *   <li>HEAVY：拖剑追人 → 停步高举 20 tick → 重劈（慢转身、只打正面扇形）；</li>
 *   <li>OPPORTUNIST：剑离地斜持 + 快速回头；被绕背 / 贴身 / 被打 → 反手横扫 + 后撤；</li>
 *   <li>CASTER：正常回蓝，蓄力 20 tick 后发射 SpellBolt；</li>
 *   <li>OVERDRAFT：不回蓝，25/100 起手 → 按公式烧理智 → 归零当 tick 原地异化。</li>
 * </ul>
 */
public final class EnemyGoals {

    private EnemyGoals() {
    }

    public static void register(TrialHumanoid mob) {
        mob.goalSelector.addGoal(1, new CombatGoal(mob));
    }

    static final class CombatGoal extends Goal {

        private final TrialHumanoid mob;
        /** 寻路重算冷却（不是动作前摇；前摇在 EnemyBrain.poseTicks 里）。 */
        private int repathIn;

        /** 异化体扑击前摇计时（0 = 未蓄力，1..windupTicks = 蓄力中）。 */
        private int feralWindup;
        /** 伪装体暴走单刀短前摇计时（0 = 未出刀，1..7 = 蓄力出刀中）。 */
        private int disguisedSlashWindup;
        /** 伪装体暴走二连计数（砍两刀后强制进入较长喘息窗）。 */
        private int burstStrikes;
        /** 纯施法体近身拉扯防卡死计时：连续后撤超过 22 tick（卡墙）才被迫原地还手。 */
        private int kiteTicks;

        CombatGoal(TrialHumanoid mob) {
            this.mob = mob;
            this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity target = this.mob.getTarget();
            return this.mob.isAlive() && target != null && target.isAlive();
        }

        @Override
        public boolean canContinueToUse() {
            return canUse();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            this.repathIn = 0;
            this.feralWindup = 0;
            this.disguisedSlashWindup = 0;
            this.burstStrikes = 0;
            this.kiteTicks = 0;
            this.mob.setTelegraphing(false);
            this.mob.setSlashWindup(false);
            this.mob.setHyperArmor(false);
            this.mob.getNavigation().stop();
        }

        @Override
        public void stop() {
            this.feralWindup = 0;
            this.disguisedSlashWindup = 0;
            this.kiteTicks = 0;
            this.mob.setTelegraphing(false);
            this.mob.setSlashWindup(false);
            this.mob.setHyperArmor(false);
            this.mob.getNavigation().stop();
        }

        @Override
        public void tick() {
            LivingEntity target = this.mob.getTarget();
            if (target == null || !target.isAlive()) {
                return;
            }
            EnemyKind kind = this.mob.getKind();
            if (kind == EnemyKind.M4_CASTER) {
                // 正常施法体有自然回蓝；透支体没有。
                this.mob.vitals().addMana(EnemyProfile.of(kind).manaRegenPerTick());
            }
            switch (kind) {
                case M1_FERAL -> tickFeral(target);
                case M1_DISGUISED -> tickDisguised(target);
                case M2_HEAVY -> tickHeavy(target);
                case M2_OPPORTUNIST -> tickOpportunist(target);
                case M4_CASTER -> tickCaster(target, false);
                case M4_OVERDRAFT -> tickCaster(target, true);
                case M5_SUPPORT -> tickSupport(target);
                case M7_ARCHER -> tickArcher(target);
                default -> {
                    // 无动作的种类会落到这里（目前八种都已覆盖）。
                }
            }
        }

        // -------------------------------------------------------- 共用小工具

        private EnemyProfile.Entry profile() {
            return EnemyProfile.of(this.mob.getKind());
        }

        private double dist(LivingEntity target) {
            return Math.sqrt(this.mob.distanceToSqr(target));
        }

        private void chase(LivingEntity target, double speed, int repathEvery) {
            if (this.repathIn > 0) {
                this.repathIn--;
                return;
            }
            this.repathIn = Math.max(1, repathEvery);
            this.mob.getNavigation().moveTo(target, speed);
        }

        private void maintainCastRange(LivingEntity target) {
            if (this.repathIn > 0) {
                this.repathIn--;
                return;
            }
            this.repathIn = 6;
            double d = dist(target);
            if (d > 10.0D) {
                this.mob.getNavigation().moveTo(target, 1.0D);
            } else if (d < 5.5D) {
                Vec3 away = this.mob.position().subtract(target.position());
                if (away.lengthSqr() < 1.0E-4D) {
                    away = new Vec3(1.0D, 0.0D, 0.0D);
                }
                away = away.normalize().scale(6.0D);
                this.mob.getNavigation().moveTo(this.mob.getX() + away.x, this.mob.getY(),
                        this.mob.getZ() + away.z, 1.15D);
            } else {
                this.mob.getNavigation().stop();
            }
        }

        /** 目标是否在自身朝向的正前方扇形里（±halfAngle 度）。 */
        private static boolean inFront(TrialHumanoid mob, LivingEntity target, double halfAngle) {
            double dx = target.getX() - mob.getX();
            double dz = target.getZ() - mob.getZ();
            double len = Math.hypot(dx, dz);
            if (len < 1.0E-4D) {
                return true;
            }
            // 非行走时躯干朝向是 yBodyRot（LookControl 只动 yHeadRot）；判定必须用玩家看到
            // 的那副躯干，而不是头部 / 旧行走朝向 yRot。
            double yaw = Math.toRadians(mob.yBodyRot);
            double fx = -Math.sin(yaw);
            double fz = Math.cos(yaw);
            return (dx * fx + dz * fz) / len >= Math.cos(Math.toRadians(halfAngle));
        }

        /** 目标相对「当前躯干朝向」的夹角绝对值（0..180）。 */
        private static double angleOff(TrialHumanoid mob, LivingEntity target) {
            double dx = target.getX() - mob.getX();
            double dz = target.getZ() - mob.getZ();
            float targetYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
            return Math.abs(Mth.wrapDegrees(targetYaw - mob.yBodyRot));
        }

        /**
         * 以可控角速度（度/tick）平滑转向目标：头部略先于躯干转向（保持在躯干 ±35° 内），
         * 避免把头和身体焊死成一个僵硬圆柱体，同时保留重装单位的沉重惯性。
         */
        private static void rotateBodyTowards(TrialHumanoid mob, LivingEntity target, float maxBodyStepDeg) {
            double dx = target.getX() - mob.getX();
            double dz = target.getZ() - mob.getZ();
            float desired = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
            float bodyDiff = Mth.wrapDegrees(desired - mob.yBodyRot);
            float bodyStep = Mth.clamp(bodyDiff, -maxBodyStepDeg, maxBodyStepDeg);
            float nextBody = mob.yBodyRot + bodyStep;
            mob.setYBodyRot(nextBody);
            mob.setYRot(nextBody);

            float headMaxStep = Math.max(maxBodyStepDeg * 1.85F, 6.0F);
            float headDiff = Mth.wrapDegrees(desired - mob.yHeadRot);
            float nextHead = mob.yHeadRot + Mth.clamp(headDiff, -headMaxStep, headMaxStep);
            float headOffset = Mth.clamp(Mth.wrapDegrees(nextHead - nextBody), -35.0F, 35.0F);
            mob.setYHeadRot(nextBody + headOffset);
        }

        private static void faceInstantly(TrialHumanoid mob, LivingEntity target) {
            double dx = target.getX() - mob.getX();
            double dz = target.getZ() - mob.getZ();
            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
            mob.setYRot(yaw);
            mob.setYHeadRot(yaw);
            mob.setYBodyRot(yaw);
        }

        private void hit(LivingEntity target, double damage, double knockback) {
            if (this.mob.level() instanceof ServerLevel server) {
                if (target.hurtServer(server, server.damageSources().mobAttack(this.mob),
                        (float) damage)) {
                    double dx = target.getX() - this.mob.getX();
                    double dz = target.getZ() - this.mob.getZ();
                    double len = Math.hypot(dx, dz);
                    if (len > 1.0E-4D) {
                        target.push(dx / len * knockback, 0.22D, dz / len * knockback);
                    }
                    target.hurtMarked = true;
                }
            }
            this.mob.setLastHurtMob(target);
        }

        // -------------------------------------------------------- 1. FERAL

        private void tickFeral(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            double d = dist(target);
            brain.setPose(CombatPose.FERAL_CHARGE);

            // 扑击前摇中：霸体防推、停步锁定方向，判定严格使用与地面矩形完全同源的 EnemyBrain.inLane！
            if (this.feralWindup > 0) {
                this.mob.getNavigation().stop();
                this.mob.setHyperArmor(true);
                this.feralWindup++;
                if (this.feralWindup >= p.windupTicks()) {
                    this.feralWindup = 0;
                    this.mob.setTelegraphing(false);
                    this.mob.setHyperArmor(false);
                    brain.setAttackCooldown(p.cooldownTicks());
                    double yaw = Math.toRadians(this.mob.yBodyRot);
                    double dx = target.getX() - this.mob.getX();
                    double dz = target.getZ() - this.mob.getZ();
                    // 与地面直线矩形 (0.25..3.2, 半宽 0.85) 100% 同源判定，跨出框外绝不挨打！
                    boolean hitLane = EnemyBrain.inLane(dx, dz, yaw, 0.25D, p.reach(), 0.85D);
                    this.mob.setDeltaMovement(-Math.sin(yaw) * 0.42D, 0.14D, Math.cos(yaw) * 0.42D);
                    this.mob.hurtMarked = true;
                    this.mob.swing(InteractionHand.MAIN_HAND);
                    if (hitLane) {
                        hit(target, p.attackDamage(), 0.45D);
                    }
                    this.mob.enemySound(SoundEvents.ZOMBIE_ATTACK_IRON_DOOR, 0.7F, 1.35F);
                }
                return;
            }

            this.mob.setTelegraphing(false);
            this.mob.setHyperArmor(false);

            // 扑完硬直恢复期间不贴脸黏着玩家，给近战留出清晰输出窗口。
            if (brain.attackCooldown() > 12) {
                this.mob.getNavigation().stop();
                this.mob.getLookControl().setLookAt(target, 18.0F, 30.0F);
                return;
            }

            this.mob.getLookControl().setLookAt(target, 35.0F, 40.0F);
            if (d <= p.triggerRange() && brain.attackCooldown() == 0) {
                this.feralWindup = 1;
                this.mob.setTelegraphing(true);
                this.mob.setHyperArmor(true);
                this.mob.getNavigation().stop();
                faceInstantly(this.mob, target);
                this.mob.enemySound(SoundEvents.RAVAGER_ROAR, 0.45F, 1.65F);
                return;
            }
            if (d > p.reach() * 0.75D) {
                chase(target, 1.0D, 3);
            } else {
                this.mob.getNavigation().stop();
            }
        }

        // -------------------------------------------------------- 2. DISGUISED

        private void tickDisguised(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            double d = dist(target);
            if (!brain.isEnraged() && brain.shouldBurst(d, p.triggerRange())) {
                if (brain.startBurst()) {
                    // 解除伪装时给 10 tick (0.5 秒) 惊醒前摇，由地面收缩警示圆环提示。
                    brain.setAttackCooldown(p.windupTicks());
                    this.burstStrikes = 0;
                    this.disguisedSlashWindup = 0;
                    this.mob.setTelegraphing(true);
                    this.mob.setSlashWindup(false);
                    this.mob.getNavigation().stop();
                    this.mob.enemySound(SoundEvents.RAVAGER_ATTACK, 0.75F, 1.35F);
                }
            }

            if (brain.isEnraged()) {
                brain.setPose(CombatPose.FERAL_CHARGE);
                if (this.mob.isTelegraphing() && brain.attackCooldown() == 0) {
                    this.mob.setTelegraphing(false);
                }
                // 单刀短前摇（7 tick）：锁定出刀方向不瞬转，手长仅 2.1 格（短于玩家剑），与地面扇形 100% 同源。
                if (this.disguisedSlashWindup > 0) {
                    this.mob.getNavigation().stop();
                    this.disguisedSlashWindup++;
                    if (this.disguisedSlashWindup >= 7) {
                        this.disguisedSlashWindup = 0;
                        this.mob.setSlashWindup(false);
                        this.burstStrikes++;
                        boolean breather = this.burstStrikes >= 2;
                        if (breather) {
                            this.burstStrikes = 0;
                        }
                        brain.setAttackCooldown(breather ? 26 : p.cooldownTicks());
                        this.mob.swing(InteractionHand.MAIN_HAND);
                        double yaw = Math.toRadians(this.mob.yBodyRot);
                        double dx = target.getX() - this.mob.getX();
                        double dz = target.getZ() - this.mob.getZ();
                        if (EnemyBrain.inSector(dx, dz, yaw, p.reach(), Math.toRadians(60.0D))) {
                            hit(target, p.attackDamage(), 0.28D);
                        }
                        this.mob.enemySound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.65F, 1.55F);
                    }
                    return;
                }

                this.mob.getLookControl().setLookAt(target, 60.0F, 50.0F);
                // 喘息硬直期停步，给近战稳定反手窗。
                if (brain.attackCooldown() > p.cooldownTicks()) {
                    this.mob.getNavigation().stop();
                    return;
                }
                if (d > p.reach() * 0.9D) {
                    chase(target, 1.75D, 3);
                } else {
                    this.mob.getNavigation().stop();
                }
                if (d <= p.reach() && brain.attackCooldown() == 0) {
                    this.disguisedSlashWindup = 1;
                    this.mob.setSlashWindup(true);
                    this.mob.getNavigation().stop();
                    faceInstantly(this.mob, target);
                }
                return;
            }

            // 冷静缓步：躯干沿一条左右摆动的斜线「正常前走」，头始终锁向目标。
            brain.setPose(CombatPose.DISGUISED_STALK);
            this.mob.getLookControl().setLookAt(target, 70.0F, 45.0F);
            if (this.repathIn > 0) {
                this.repathIn--;
                return;
            }
            this.repathIn = 5;
            double dx = target.getX() - this.mob.getX();
            double dz = target.getZ() - this.mob.getZ();
            double len = Math.hypot(dx, dz);
            if (len < 1.0E-3D) {
                return;
            }
            double sway = Math.toRadians(52.0D * Math.sin(this.mob.tickCount * 0.05D));
            double rx = dx * Math.cos(sway) - dz * Math.sin(sway);
            double rz = dx * Math.sin(sway) + dz * Math.cos(sway);
            double step = Math.min(len, 3.2D);
            this.mob.getNavigation().moveTo(
                    this.mob.getX() + rx / len * step,
                    this.mob.getY(),
                    this.mob.getZ() + rz / len * step,
                    1.0D);
        }

        // -------------------------------------------------------- 3. HEAVY

        private void tickHeavy(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            double d = dist(target);
            if (brain.pose() == CombatPose.IDLE) {
                brain.setPose(CombatPose.HEAVY_DRAG);
            }
            switch (brain.pose()) {
                case HEAVY_WINDUP -> {
                    this.mob.getNavigation().stop();
                    this.mob.setHyperArmor(true);
                    // 前 60% 蓄力允许沉重微调（1.8°/tick），后 40% 彻底锁死劈砍方向，绕背手感顺滑清晰。
                    if (brain.poseTicks() < (p.windupTicks() * 3) / 5) {
                        rotateBodyTowards(this.mob, target, 1.8F);
                    }
                    if (brain.windupFinished(p.windupTicks())) {
                        brain.setPose(CombatPose.HEAVY_SLAM);
                        this.mob.setHyperArmor(false);
                        brain.setAttackCooldown(p.cooldownTicks());
                        this.mob.swing(InteractionHand.MAIN_HAND);
                        double dx = target.getX() - this.mob.getX();
                        double dz = target.getZ() - this.mob.getZ();
                        boolean connects = EnemyBrain.inSector(dx, dz,
                                Math.toRadians(this.mob.yBodyRot), p.reach(), Math.toRadians(55.0D));
                        if (connects) {
                            hit(target, p.attackDamage(), 0.9D);
                        }
                        slamFx(connects);
                    }
                }
                case HEAVY_SLAM -> {
                    this.mob.getNavigation().stop();
                    this.mob.setHyperArmor(false);
                    // 砸地后 20 tick (1.0 秒) 清晰硬直，给近战稳打一套。
                    if (brain.poseTicks() >= 20) {
                        brain.setPose(CombatPose.HEAVY_DRAG);
                    }
                }
                default -> {
                    // HEAVY_DRAG（以及任何意外状态都回落到这里）
                    this.mob.setHyperArmor(false);
                    brain.setPose(CombatPose.HEAVY_DRAG);
                    double off = angleOff(this.mob, target);
                    if (d <= p.triggerRange()) {
                        // 阻尼式平滑转身：偏差越大转得稍快，接近正对时自然减速停稳，取消进入蓄力瞬间的生硬跳变。
                        float turnSpeed = (float) Mth.clamp(off * 0.14D, 2.5D, 7.5D);
                        if (off > 28.0D) {
                            this.mob.getNavigation().stop();
                            rotateBodyTowards(this.mob, target, turnSpeed);
                        } else if (brain.attackCooldown() == 0) {
                            rotateBodyTowards(this.mob, target, Math.min(turnSpeed, 4.0F));
                            brain.setPose(CombatPose.HEAVY_WINDUP);
                            this.mob.getNavigation().stop();
                            this.mob.enemySound(SoundEvents.RAVAGER_ATTACK, 0.8F, 0.65F);
                        } else {
                            this.mob.getNavigation().stop();
                            rotateBodyTowards(this.mob, target, Math.min(turnSpeed, 4.5F));
                        }
                    } else {
                        this.mob.getLookControl().setLookAt(target, 18.0F, 30.0F);
                        chase(target, 1.0D, 4);
                    }
                }
            }
        }

        private void slamFx(boolean connects) {
            if (this.mob.level() instanceof ServerLevel server) {
                double yaw = Math.toRadians(this.mob.getYRot());
                double fx = -Math.sin(yaw) * 1.6D;
                double fz = Math.cos(yaw) * 1.6D;
                double x = this.mob.getX() + fx;
                double z = this.mob.getZ() + fz;
                server.sendParticles(ParticleTypes.LARGE_SMOKE, x, this.mob.getY() + 0.15D, z,
                        18, 0.55D, 0.08D, 0.55D, 0.02D);
                server.sendParticles(new DustParticleOptions(0xD7E2F0, 1.6F), x,
                        this.mob.getY() + 0.25D, z, 24, 0.6D, 0.1D, 0.6D, 0.03D);
            }
            this.mob.enemySound(SoundEvents.ANVIL_LAND, connects ? 1.0F : 0.6F, 0.6F);
        }

        // -------------------------------------------------------- 4. OPPORTUNIST

        private void tickOpportunist(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            double d = dist(target);
            if (brain.pose() == CombatPose.OPPORTUNIST_SWEEP) {
                tickOpportunistSweep(target);
                return;
            }
            this.mob.setHyperArmor(false);
            brain.setPose(CombatPose.OPPORTUNIST_READY);
            double off = angleOff(this.mob, target);
            if (off > 30.0D) {
                // 绕侧 / 绕背 → 身躯立刻同步回正，而不是像重刃那样慢慢磨。
                faceInstantly(this.mob, target);
            }
            this.mob.getLookControl().setLookAt(target, 55.0F, 30.0F);

            // 侧面/背后 (>55°)、刚被打、或贴身 (≤2.8) —— 任一成立就进入反手。
            // 距离必须在横扫的 reach 内：4 格外的绕侧只快速回头，不隔空反手。
            boolean flankedOrPressured = off > 55.0D || brain.isProvoked() || d <= 2.8D;
            if (d <= p.reach() && flankedOrPressured
                    && brain.tryFlankCounter(true, true, p.cooldownTicks())) {
                faceInstantly(this.mob, target);
                brain.setAttackCooldown(p.cooldownTicks() + p.windupTicks());
                this.mob.getNavigation().stop();
                tickOpportunistSweep(target);
                return;
            }

            if (d > 2.6D) {
                chase(target, 1.0D, 3);
            } else {
                this.mob.getNavigation().stop();
            }
        }

        private void tickOpportunistSweep(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            this.mob.getNavigation().stop();
            int age = brain.poseTicks();
            // 第 1 tick：挂霸体防打断 + 金属叮响（地面由 EnemyEffects 画 ±95° 清晰扇形预警区，0.5 秒后出刀）。
            if (age == 1) {
                this.mob.setHyperArmor(true);
                this.mob.enemySound(SoundEvents.ANVIL_PLACE, 0.55F, 1.85F);
            }
            // 第 10 tick（0.5 秒预警结束）：正式打出反手横扫（±95° 扇形，与地面图形 100% 同源）。
            if (age == 10) {
                this.mob.setHyperArmor(false);
                this.mob.swing(InteractionHand.MAIN_HAND);
                this.mob.enemySound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.9F, 1.05F);
                double dx = target.getX() - this.mob.getX();
                double dz = target.getZ() - this.mob.getZ();
                if (EnemyBrain.inSector(dx, dz, Math.toRadians(this.mob.yBodyRot),
                        p.reach(), Math.toRadians(95.0D))) {
                    hit(target, p.attackDamage(), 0.70D);
                }
            }
            // 第 11~15 tick：挥完后撤一小步，随后进入长冷却让近战追击反打。
            if (age >= 11 && age <= 15) {
                double dx = this.mob.getX() - target.getX();
                double dz = this.mob.getZ() - target.getZ();
                double len = Math.hypot(dx, dz);
                if (len < 1.0E-4D) {
                    double yaw = Math.toRadians(this.mob.getYRot());
                    dx = -Math.sin(yaw);
                    dz = Math.cos(yaw);
                    len = 1.0D;
                }
                double speed = age <= 13 ? 0.36D : 0.20D;
                this.mob.setDeltaMovement(dx / len * speed, this.mob.getDeltaMovement().y,
                        dz / len * speed);
                this.mob.hurtMarked = true;
            }
            if (age >= p.windupTicks()) {
                this.mob.setHyperArmor(false);
            brain.setPose(CombatPose.OPPORTUNIST_READY);
            }
        }

        // -------------------------------------------------------- 5. CASTER

        private void tickCaster(LivingEntity target, boolean overdraftKind) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            if (brain.pose().isCast()) {
                this.mob.getNavigation().stop();
                this.mob.setHyperArmor(overdraftKind);
                this.mob.getLookControl().setLookAt(target, 25.0F, 20.0F);
                if (overdraftKind && brain.poseTicks() % 5 == 0) {
                    stutterSound();
                }
                if (!brain.windupFinished(p.windupTicks())) {
                    return;
                }
                this.mob.setHyperArmor(false);
                // 结算资格 / 扣资源在 EnemyVitals 里；透支体残余理智不足整发时，按统一公式以最终绝境发烧干并异化。
                double effectiveCost = overdraftKind
                        ? this.mob.vitals().collapseManaCost(p.castManaCost())
                        : p.castManaCost();
                EnemyVitals.CastQuote quote = this.mob.vitals().cast(
                        effectiveCost, p.tierCap(), overdraftKind);
                if (quote.allowed()) {
                    this.mob.castBoltAt(target);
                    brain.setAttackCooldown(p.cooldownTicks());
                    if (quote.mutationDue()) {
                        // 本次施法已在上一行结算，然后立刻原地异化。
                        this.mob.mutateToFeralInPlace();
                        return;
                    }
                    brain.setPose(CombatPose.IDLE);
                } else {
                    // 付不起完整代价 → 整次施法取消（不扣部分资源）。
                    brain.setAttackCooldown(Math.max(10, p.cooldownTicks()));
                    brain.setPose(CombatPose.IDLE);
                }
                return;
            }

            this.mob.setHyperArmor(false);
            if (brain.pose() != CombatPose.IDLE) {
                brain.setPose(CombatPose.IDLE);
            }
            double d = dist(target);
            // 纯施法体（m4_caster）：安全距离拉扯优先于施法！玩家逼近 < 5.5 格时先往后撤离，
            // 只有拉开距离或连续后撤超过 22 tick（退无可退/卡墙）才被迫出手。
            // 透支施法体（m4_overdraft）则更疯魔，逼近也敢顶着半霸体硬透支施法。
            if (!overdraftKind && d < 5.5D) {
                this.kiteTicks++;
                if (this.kiteTicks < 22) {
                    maintainCastRange(target);
                    return;
                }
            } else {
                this.kiteTicks = 0;
            }
            if (brain.attackCooldown() == 0 && d <= p.castRange()) {
                double previewCost = overdraftKind
                        ? this.mob.vitals().collapseManaCost(p.castManaCost())
                        : p.castManaCost();
                EnemyVitals.CastQuote preview = this.mob.vitals().quote(
                        previewCost, p.tierCap(), overdraftKind);
                if (preview.allowed()) {
                    this.kiteTicks = 0;
                    this.mob.getNavigation().stop();
                    brain.setPose(overdraftKind ? CombatPose.CAST_OVERDRAFT : CombatPose.CAST_NORMAL);
                    this.mob.setHyperArmor(overdraftKind);
                    if (overdraftKind) {
                        stutterSound();
                    } else {
                        this.mob.enemySound(SoundEvents.EVOKER_CAST_SPELL, 0.55F, 1.25F);
                    }
                    return;
                }
            }
            maintainCastRange(target);
        }

        private void stutterSound() {
            float pitch = 0.5F + this.mob.getRandom().nextFloat() * 0.7F;
            this.mob.enemySound(SoundEvents.NOTE_BLOCK_BIT.value(), 0.5F, pitch);
        }

        // -------------------------------------------------------- 6. M5 圣典辅策体

        /**
         * 辅策体自己不出手：它只负责走位（保持在 7~11 格，太近就后退）和朝目标看。
         * 真正的双光丝连接 / 减伤 / 回蓝 / 受击打断都在 {@link TrialHumanoid} 与纯逻辑
         * {@link EnemyLinks.Board} 里按 tick 结算。
         */
        private void tickSupport(LivingEntity target) {
            this.mob.setHyperArmor(false);
            this.mob.brain().setPose(CombatPose.SUPPORT_CHANT);
            this.mob.getLookControl().setLookAt(target, 20.0F, 20.0F);
            if (this.repathIn > 0) {
                this.repathIn--;
                return;
            }
            this.repathIn = 6;
            double d = dist(target);
            if (d < 7.0D) {
                Vec3 away = this.mob.position().subtract(target.position());
                if (away.lengthSqr() < 1.0E-4D) {
                    away = new Vec3(1.0D, 0.0D, 0.0D);
                }
                away = away.normalize().scale(6.0D);
                this.mob.getNavigation().moveTo(this.mob.getX() + away.x, this.mob.getY(),
                        this.mob.getZ() + away.z, 1.0D);
            } else if (d > 11.0D) {
                this.mob.getNavigation().moveTo(target, 1.0D);
            } else {
                this.mob.getNavigation().stop();
            }
        }

        // -------------------------------------------------------- 7. M7 Relc 观测长弓手

        /**
         * 弓手只做走位 / 转身：锁定状态机（发现 / 锁定 / 确认 / 恢复）与射击由
         * {@link TrialHumanoid#customServerAiStep} 里的服务端 {@link EnemyLock} 推进。
         * 玩家逼近 &lt; 6.5 格时优先拉远（锁定进度在 DETECT / LOCKING 期间冻结，不 0 帧瞬发）。
         */
        private void tickArcher(LivingEntity target) {
            this.mob.setHyperArmor(false);
            rotateBodyTowards(this.mob, target, 16.0F);
            this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
            if (this.repathIn > 0) {
                this.repathIn--;
                return;
            }
            this.repathIn = 4;
            double d = dist(target);
            double retreat = EnemyLock.DEFAULT_CONFIG.retreatDistance();
            if (d < retreat) {
                Vec3 away = this.mob.position().subtract(target.position());
                if (away.lengthSqr() < 1.0E-4D) {
                    away = new Vec3(1.0D, 0.0D, 0.0D);
                }
                away = away.normalize().scale(6.5D);
                this.mob.getNavigation().moveTo(this.mob.getX() + away.x, this.mob.getY(),
                        this.mob.getZ() + away.z, 1.45D);
            } else if (d > 19.0D) {
                this.mob.getNavigation().moveTo(target, 1.05D);
            } else if (this.mob.archerLock().stage() == EnemyLock.Stage.RECOVER) {
                // 射后恢复期轻度侧向换位，避免像木桩一样原地罚站。
                Vec3 toTarget = target.position().subtract(this.mob.position());
                double len = Math.hypot(toTarget.x, toTarget.z);
                if (len > 1.0E-3D) {
                    double dir = ((this.mob.tickCount / 28) & 1) == 0 ? 1.0D : -1.0D;
                    double sx = (-toTarget.z / len) * 3.2D * dir;
                    double sz = (toTarget.x / len) * 3.2D * dir;
                    this.mob.getNavigation().moveTo(this.mob.getX() + sx, this.mob.getY(),
                            this.mob.getZ() + sz, 0.90D);
                }
            } else {
                this.mob.getNavigation().stop();
            }
        }
    }
}
