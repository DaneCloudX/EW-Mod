package com.ew.ew.enemy;

import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.player.PlayerStats;
import com.ew.ew.system.EWSounds;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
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

    /** 供实体受伤格挡判定复用的正面扇形检查（以当前躯干 yBodyRot 为准）。 */
    public static boolean inFront(TrialHumanoid mob, LivingEntity target, double halfAngleDeg) {
        return CombatGoal.inFront(mob, target, halfAngleDeg);
    }

    /** 坐标版正面扇形检查（伤害来源可能不是 LivingEntity 引用）。 */
    public static boolean inFront(TrialHumanoid mob, double x, double z, double halfAngleDeg) {
        return CombatGoal.inFront(mob, x, z, halfAngleDeg);
    }

    static final class CombatGoal extends Goal {

        private static final int WARDEN_SLASH_RECOVERY_TICKS = 18;
        private static final int WARDEN_GUARD_TICKS = 18;
        private static final int WARDEN_GUARD_RECOVERY_TICKS = 16;
        private static final double WARDEN_SLASH_HALF_ANGLE_DEG = 65.0D;
        private static final double STRIKER_SIDESTEP_TRIGGER = 5.5D;
        private static final double PATIENT_HOME_RADIUS = 2.0D;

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
        /** M13 斩击后摇 / 格挡收招的剩余 tick。 */
        private int wardenRecover;
        /** M10 重砸后的 30t 硬直计时。 */
        private int breakerRecover;
        /** M13 下一次近身动作：false = 剑斩，true = 举剑格挡（严格交替）。 */
        private boolean wardenGuardNext;
        /** M3 每次侧滑切入的方向交替。 */
        private int strikerSideSign = 1;
        /** M3 被动人形出生点；只在出生点 2 格内缓慢踱步。 */
        private double patientHomeX;
        private double patientHomeY;
        private double patientHomeZ;
        private int patientWanderCooldown;
        private int patientWanderTicks;
        /** S31 B1：当前模块已持续 tick、是否在下一次起手前轮换、已完成的模块动作数。 */
        private int arbiterModuleTicks;
        private boolean arbiterNeedRotate;
        private int arbiterActionsDone;
        /** S31 B2：狂暴连斩前摇 / 颂唱与环形预警轮换。 */
        private int prayerWindup;
        private boolean prayerRingNext;

        CombatGoal(TrialHumanoid mob) {
            this.mob = mob;
            this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (this.mob.getKind() == EnemyKind.PASSIVE_PATIENT) {
                return this.mob.isAlive();
            }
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
            this.wardenRecover = 0;
            this.breakerRecover = 0;
            this.arbiterModuleTicks = 0;
            this.arbiterNeedRotate = false;
            this.arbiterActionsDone = 0;
            this.prayerWindup = 0;
            this.prayerRingNext = false;
            this.wardenGuardNext = false;
            this.strikerSideSign = 1;
            this.patientHomeX = this.mob.getX();
            this.patientHomeY = this.mob.getY();
            this.patientHomeZ = this.mob.getZ();
            this.patientWanderCooldown = 40 + this.mob.getRandom().nextInt(60);
            this.patientWanderTicks = 0;
            this.mob.setTelegraphing(false);
            this.mob.setSlashWindup(false);
            this.mob.setHyperArmor(false);
            this.mob.setGuarding(false);
            this.mob.getNavigation().stop();
        }

        @Override
        public void stop() {
            this.feralWindup = 0;
            this.disguisedSlashWindup = 0;
            this.kiteTicks = 0;
            this.wardenRecover = 0;
            this.breakerRecover = 0;
            this.arbiterModuleTicks = 0;
            this.arbiterNeedRotate = false;
            this.arbiterActionsDone = 0;
            this.prayerWindup = 0;
            this.prayerRingNext = false;
            this.patientWanderTicks = 0;
            this.mob.setTelegraphing(false);
            this.mob.setSlashWindup(false);
            this.mob.setHyperArmor(false);
            this.mob.setGuarding(false);
            this.mob.getNavigation().stop();
        }

        @Override
        public void tick() {
            EnemyKind kind = this.mob.getKind();
            if (kind == EnemyKind.PASSIVE_PATIENT) {
                tickPatient();
                return;
            }
            LivingEntity target = this.mob.getTarget();
            if (target == null || !target.isAlive()) {
                return;
            }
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
                case M7_ARCHER, M7_EMPTY_STRING -> tickArcher(target);
                case M13_WARDEN -> tickWarden(target);
                case M3_STRIKER -> tickStriker(target);
                case PASSIVE_PATIENT -> tickPatient();
                case M6_ERODER -> tickEroder(target);
                case M6_HOLLOW -> tickHollow(target);
                case M9_SUFFERER -> tickSufferer(target);
                case M10_BREAKER -> tickBreaker(target);
                case M11_SCAVENGER -> tickScavenger(target);
                case M8_ANALYZER -> tickAnalyzer(target);
                case B1_ARBITER -> tickArbiter(target);
                case B2_PRAYER -> tickPrayer(target);
                default -> {
                    // 无动作的种类会落到这里（目前十七种都已覆盖）。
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
        public static boolean inFront(TrialHumanoid mob, LivingEntity target, double halfAngle) {
            return inFront(mob, target.getX(), target.getZ(), halfAngle);
        }

        /** 坐标版正面判定：与 {@link EnemyBrain#inSector} / 地面预警使用同一躯干朝向。 */
        public static boolean inFront(TrialHumanoid mob, double x, double z, double halfAngle) {
            double dx = x - mob.getX();
            double dz = z - mob.getZ();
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

        private boolean hit(LivingEntity target, double damage, double knockback) {
            boolean connected = false;
            if (this.mob.level() instanceof ServerLevel server) {
                if (target.hurtServer(server, server.damageSources().mobAttack(this.mob),
                        (float) damage)) {
                    connected = true;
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
            return connected;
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
                    // 解除伪装瞬间拔出隐藏铁剑并显露真名，给 10 tick (0.5 秒) 惊醒前摇。
                    this.mob.revealDisguise();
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

            // 冷静缓步伪装：步速压近静默病患（~0.14），小幅自然踱步贴近；唯一 10% 破绽是视线始终缓慢咬住玩家且持续靠拢。
            brain.setPose(CombatPose.DISGUISED_STALK);
            this.mob.getLookControl().setLookAt(target, 22.0F, 24.0F);
            if (this.repathIn > 0) {
                this.repathIn--;
                return;
            }
            this.repathIn = 8;
            double dx = target.getX() - this.mob.getX();
            double dz = target.getZ() - this.mob.getZ();
            double len = Math.hypot(dx, dz);
            if (len < 1.0E-3D) {
                return;
            }
            double sway = Math.toRadians(24.0D * Math.sin(this.mob.tickCount * 0.045D));
            double rx = dx * Math.cos(sway) - dz * Math.sin(sway);
            double rz = dx * Math.sin(sway) + dz * Math.cos(sway);
            double step = Math.min(len, 2.4D);
            this.mob.getNavigation().moveTo(
                    this.mob.getX() + rx / len * step,
                    this.mob.getY(),
                    this.mob.getZ() + rz / len * step,
                    0.62D);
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

        /**
         * S30 M8 解析者：保持 7..13 格，20t ANALYZER_CAST 后发紫阶 5.0 SpellBolt，
         * 随后 24t 冷却；近身沉稳后撤，0.6 MP/t 自然回蓝由 TrialHumanoid 结算。
         */
        private void tickAnalyzer(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            this.mob.setHyperArmor(false);
            this.mob.getLookControl().setLookAt(target, 25.0F, 20.0F);
            if (brain.pose() == CombatPose.ANALYZER_CAST) {
                this.mob.getNavigation().stop();
                if (!brain.windupFinished(p.windupTicks())) {
                    return;
                }
                EnemyVitals.CastQuote quote = this.mob.vitals().cast(
                        p.castManaCost(), p.tierCap(), false);
                if (quote.allowed()) {
                    this.mob.castBoltAt(target);
                }
                brain.setAttackCooldown(p.cooldownTicks());
                brain.setPose(CombatPose.IDLE);
                return;
            }

            if (brain.pose() != CombatPose.IDLE) {
                brain.setPose(CombatPose.IDLE);
            }
            double d = dist(target);
            if (d < 7.0D) {
                Vec3 away = this.mob.position().subtract(target.position());
                if (away.lengthSqr() < 1.0E-4D) {
                    away = new Vec3(1.0D, 0.0D, 0.0D);
                }
                away = away.normalize().scale(6.0D);
                this.mob.getNavigation().moveTo(this.mob.getX() + away.x, this.mob.getY(),
                        this.mob.getZ() + away.z, 1.15D);
                return;
            }
            if (d > 13.0D) {
                if (this.repathIn > 0) {
                    this.repathIn--;
                } else {
                    this.repathIn = 5;
                    this.mob.getNavigation().moveTo(target, 1.0D);
                }
            } else {
                this.mob.getNavigation().stop();
            }
            if (brain.attackCooldown() == 0 && d >= 7.0D && d <= p.castRange()) {
                EnemyVitals.CastQuote preview = this.mob.vitals().quote(
                        p.castManaCost(), p.tierCap(), false);
                if (preview.allowed()) {
                    this.mob.getNavigation().stop();
                    brain.forcePose(CombatPose.ANALYZER_CAST);
                    this.mob.enemySound(SoundEvents.EVOKER_CAST_SPELL, 0.55F, 1.15F);
                }
            }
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

        // -------------------------------------------------------- 6.4 S28 M6 / M9

        /**
         * M6_ERODER：低垂镰刀稳健追击；2.45 格且夹角 <=55° 才进入 14t 前摇。
         * 前 10t 微转 6°/t、后 4t 锁向，命中额外扣 8 点理智。
         */
        private void tickEroder(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            this.mob.setHyperArmor(false);
            this.mob.setGuarding(false);
            this.mob.setSlashWindup(false);

            if (brain.pose() == CombatPose.ERODER_SLASH) {
                this.mob.getNavigation().stop();
                this.mob.setTelegraphing(true);
                if (brain.poseTicks() <= 10) {
                    rotateBodyTowards(this.mob, target, 6.0F);
                } else {
                    this.mob.getLookControl().setLookAt(target, 18.0F, 20.0F);
                }
                if (brain.windupFinished(p.windupTicks())) {
                    this.mob.setTelegraphing(false);
                    brain.setPose(CombatPose.ERODER_STALK);
                    brain.setAttackCooldown(p.cooldownTicks());
                    this.mob.swing(InteractionHand.MAIN_HAND);
                    double dx = target.getX() - this.mob.getX();
                    double dz = target.getZ() - this.mob.getZ();
                    boolean connected = EnemyBrain.inSector(dx, dz,
                            Math.toRadians(this.mob.yBodyRot), p.reach(), Math.toRadians(60.0D))
                            && hit(target, p.attackDamage(), 0.25D);
                    if (connected && target instanceof ServerPlayer player) {
                        PlayerStats.addSanity(player, -8.0D);
                        this.mob.enemySound(SoundEvents.SOUL_ESCAPE.value(), 0.55F, 0.62F);
                    }
                    this.mob.enemySound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.72F, 0.90F);
                }
                return;
            }

            this.mob.setTelegraphing(false);
            if (brain.pose() != CombatPose.ERODER_STALK) {
                brain.setPose(CombatPose.ERODER_STALK);
            }
            rotateBodyTowards(this.mob, target, 12.0F);
            this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
            if (brain.attackCooldown() > 0) {
                this.mob.getNavigation().stop();
                return;
            }
            double d = dist(target);
            double off = angleOff(this.mob, target);
            if (d <= p.triggerRange() && off <= 55.0D) {
                brain.forcePose(CombatPose.ERODER_SLASH);
                this.mob.setTelegraphing(true);
                this.mob.getNavigation().stop();
                this.mob.enemySound(SoundEvents.ANVIL_PLACE, 0.32F, 1.65F);
            } else if (d > p.reach() * 0.85D) {
                chase(target, 1.0D, 4);
            } else {
                this.mob.getNavigation().stop();
            }
        }

        /**
         * M6_HOLLOW：高举镰刀靠近；2.75 格且夹角 <=60° 起手立刻断裂音，
         * 16t 前摇（10t 微转 5°/t、后 6t 锁向），±80° / 3.2 格重斩 11.0 + 0.55 击退，不扣理智。
         */
        private void tickHollow(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            this.mob.setHyperArmor(false);
            this.mob.setGuarding(false);
            this.mob.setSlashWindup(false);

            if (brain.pose() == CombatPose.HOLLOW_CLEAVE) {
                this.mob.getNavigation().stop();
                this.mob.setTelegraphing(true);
                if (brain.poseTicks() <= 10) {
                    rotateBodyTowards(this.mob, target, 5.0F);
                } else {
                    this.mob.getLookControl().setLookAt(target, 18.0F, 18.0F);
                }
                if (brain.windupFinished(p.windupTicks())) {
                    this.mob.setTelegraphing(false);
                    brain.setPose(CombatPose.HOLLOW_CARRY);
                    brain.setAttackCooldown(p.cooldownTicks());
                    this.mob.swing(InteractionHand.MAIN_HAND);
                    double dx = target.getX() - this.mob.getX();
                    double dz = target.getZ() - this.mob.getZ();
                    if (EnemyBrain.inSector(dx, dz, Math.toRadians(this.mob.yBodyRot),
                            p.reach(), Math.toRadians(80.0D))) {
                        hit(target, p.attackDamage(), 0.55D);
                    }
                    this.mob.enemySound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.95F, 0.65F);
                }
                return;
            }

            this.mob.setTelegraphing(false);
            if (brain.pose() != CombatPose.HOLLOW_CARRY) {
                brain.setPose(CombatPose.HOLLOW_CARRY);
            }
            this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
            if (brain.attackCooldown() > 0) {
                this.mob.getNavigation().stop();
                return;
            }
            rotateBodyTowards(this.mob, target, 18.0F);
            double d = dist(target);
            double off = angleOff(this.mob, target);
            if (d <= p.triggerRange() && off <= 60.0D) {
                brain.forcePose(CombatPose.HOLLOW_CLEAVE);
                this.mob.setTelegraphing(true);
                this.mob.getNavigation().stop();
                this.mob.enemySound(SoundEvents.GLASS_BREAK, 0.85F, 1.45F);
            } else if (d > p.reach() * 0.85D) {
                chase(target, 1.0D, 4);
            } else {
                this.mob.getNavigation().stop();
            }
        }

        /**
         * M9 受难者永不攻击：保持 6.5..10.5 格游走，并尽量不离开绑定施法体 12 格。
         * 真正的供能丝由 TrialHumanoid#tickSuffererLinks 用 suffererBoard 推进。
         */
        private void tickSufferer(LivingEntity target) {
            this.mob.setHyperArmor(false);
            this.mob.setGuarding(false);
            this.mob.setTelegraphing(false);
            this.mob.setSlashWindup(false);
            this.mob.brain().setPose(CombatPose.SUFFERER_CHANNEL);
            this.mob.getLookControl().setLookAt(target, 24.0F, 18.0F);
            if (this.repathIn > 0) {
                this.repathIn--;
                return;
            }
            this.repathIn = 5;
            double d = dist(target);
            TrialHumanoid bound = null;
            EnemyLinks.Link link = this.mob.supportLinks().linkA();
            if (link != null && this.mob.level().getEntity(link.entityId()) instanceof TrialHumanoid caster
                    && caster.isAlive()) {
                bound = caster;
            }
            double boundDist = bound == null ? 0.0D : Math.sqrt(this.mob.distanceToSqr(bound));
            if (bound != null && boundDist > 12.0D) {
                this.mob.getNavigation().moveTo(bound, 1.0D);
                return;
            }
            if (d < 6.5D) {
                Vec3 away = this.mob.position().subtract(target.position());
                if (away.lengthSqr() < 1.0E-4D) {
                    away = new Vec3(1.0D, 0.0D, 0.0D);
                }
                away = away.normalize().scale(6.0D);
                this.mob.getNavigation().moveTo(this.mob.getX() + away.x, this.mob.getY(),
                        this.mob.getZ() + away.z, 1.15D);
                return;
            }
            if (d > 10.5D) {
                this.mob.getNavigation().moveTo(target, 0.95D);
                return;
            }
            if (bound != null && boundDist > 10.0D) {
                this.mob.getNavigation().moveTo(bound, 0.80D);
                return;
            }
            this.mob.getNavigation().stop();
        }

        // -------------------------------------------------------- 6.4b S29 M10 / M11

        /**
         * M10 崩解者：重型行进；3.2 格且夹角 <=55° 进入 22t 霸体重砸。
         * 前 12t 微转 2°/t、后 10t 锁向，命中 13.0 + 0.75 击退，并通知房间做白名单破拆。
         */
        private void tickBreaker(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            this.mob.setGuarding(false);
            this.mob.setSlashWindup(false);
            if (brain.pose() == CombatPose.BREAKER_SLAM) {
                this.mob.getNavigation().stop();
                this.mob.setHyperArmor(true);
                this.mob.setTelegraphing(true);
                if (brain.poseTicks() <= 12) {
                    rotateBodyTowards(this.mob, target, 2.0F);
                } else {
                    this.mob.getLookControl().setLookAt(target, 18.0F, 20.0F);
                }
                if (brain.windupFinished(p.windupTicks())) {
                    this.mob.setHyperArmor(false);
                    this.mob.setTelegraphing(false);
                    brain.setPose(CombatPose.BREAKER_STOMP);
                    brain.setAttackCooldown(p.cooldownTicks());
                    this.breakerRecover = 30;
                    this.mob.swing(InteractionHand.MAIN_HAND);
                    double dx = target.getX() - this.mob.getX();
                    double dz = target.getZ() - this.mob.getZ();
                    if (EnemyBrain.inSector(dx, dz, Math.toRadians(this.mob.yBodyRot),
                            p.reach(), Math.toRadians(65.0D))) {
                        hit(target, p.attackDamage(), 0.75D);
                    }
                    this.mob.enemySound(SoundEvents.ANVIL_LAND, 1.0F, 0.68F);
                    this.mob.enemySound(SoundEvents.STONE_BREAK, 0.95F, 0.80F);
                    double yaw = Math.toRadians(this.mob.yBodyRot);
                    double fx = -Math.sin(yaw);
                    double fz = Math.cos(yaw);
                    Vec3 impact = new Vec3(this.mob.getX() + fx * 2.2D, this.mob.getY(),
                            this.mob.getZ() + fz * 2.2D);
                    this.mob.notifyBreakerSlam(impact);
                }
                return;
            }

            this.mob.setHyperArmor(false);
            this.mob.setTelegraphing(false);
            if (this.breakerRecover > 0) {
                this.mob.getNavigation().stop();
                this.breakerRecover--;
                this.mob.getLookControl().setLookAt(target, 20.0F, 20.0F);
                return;
            }
            if (brain.pose() != CombatPose.BREAKER_STOMP) {
                brain.setPose(CombatPose.BREAKER_STOMP);
            }
            rotateBodyTowards(this.mob, target, 10.0F);
            this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
            if (brain.attackCooldown() > 0) {
                this.mob.getNavigation().stop();
                return;
            }
            double d = dist(target);
            double off = angleOff(this.mob, target);
            if (d <= p.triggerRange() && off <= 55.0D) {
                brain.forcePose(CombatPose.BREAKER_SLAM);
                this.mob.setHyperArmor(true);
                this.mob.setTelegraphing(true);
                this.mob.getNavigation().stop();
                this.mob.enemySound(SoundEvents.ANVIL_PLACE, 0.75F, 0.55F);
            } else if (d > p.reach() * 0.85D) {
                chase(target, 1.0D, 4);
            } else {
                this.mob.getNavigation().stop();
            }
        }

        /**
         * M11 拾取者：未强化时优先疾奔最近 CACHE_AVAILABLE（2.1 格内通知房间吞噬），
         * 否则 2.2 格 / ±60° 进入 10t 突刺；强化时伤害 ×1.35。
         */
        private void tickScavenger(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            this.mob.setHyperArmor(false);
            this.mob.setGuarding(false);
            if (brain.pose() == CombatPose.SCAVENGER_STRIKE) {
                this.mob.getNavigation().stop();
                this.mob.setTelegraphing(true);
                if (brain.poseTicks() <= 7) {
                    rotateBodyTowards(this.mob, target, 18.0F);
                } else {
                    this.mob.getLookControl().setLookAt(target, 20.0F, 22.0F);
                }
                if (brain.windupFinished(p.windupTicks())) {
                    this.mob.setTelegraphing(false);
                    this.mob.setSlashWindup(false);
                    brain.setPose(CombatPose.SCAVENGER_SPRINT);
                    brain.setAttackCooldown(p.cooldownTicks());
                    this.mob.swing(InteractionHand.MAIN_HAND);
                    double dx = target.getX() - this.mob.getX();
                    double dz = target.getZ() - this.mob.getZ();
                    if (EnemyBrain.inSector(dx, dz, Math.toRadians(this.mob.yBodyRot),
                            p.reach(), Math.toRadians(60.0D))) {
                        double damage = p.attackDamage()
                                * (this.mob.isScavengerBuffed()
                                ? TrialHumanoid.SCAVENGER_BUFF_DAMAGE_MULT : 1.0F);
                        hit(target, damage, 0.20D);
                    }
                    this.mob.enemySound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.58F, 1.62F);
                }
                return;
            }

            this.mob.setTelegraphing(false);
            this.mob.setSlashWindup(false);
            BlockPos cache = this.mob.getScavengerCacheTarget();
            if (!this.mob.isScavengerBuffed() && cache != null) {
                brain.setPose(CombatPose.SCAVENGER_SPRINT);
                double cx = cache.getX() + 0.5D;
                double cy = cache.getY();
                double cz = cache.getZ() + 0.5D;
                this.mob.getNavigation().moveTo(cx, cy, cz, 1.25D);
                if (this.mob.distanceToSqr(cx, cy, cz) <= 2.1D * 2.1D) {
                    this.mob.notifyScavengerConsume(cache);
                }
                return;
            }
            brain.setPose(CombatPose.SCAVENGER_SPRINT);
            this.mob.getLookControl().setLookAt(target, 35.0F, 35.0F);
            if (brain.attackCooldown() > 0) {
                this.mob.getNavigation().stop();
                return;
            }
            double d = dist(target);
            double off = angleOff(this.mob, target);
            if (d <= p.triggerRange() && off <= 60.0D) {
                brain.forcePose(CombatPose.SCAVENGER_STRIKE);
                this.mob.setTelegraphing(true);
                this.mob.setSlashWindup(true);
                this.mob.getNavigation().stop();
            } else if (d > p.reach() * 0.85D) {
                chase(target, 1.0D, 2);
            } else {
                this.mob.getNavigation().stop();
            }
        }

        // -------------------------------------------------------- 6.5 S27 M13 长剑监察体

        /**
         * 标准稳健走位：3.0 格内严格交替「10t 剑斩前摇 → ±65° 扇形斩 → 18t 后摇」与
         * 「18t 举剑格挡 → 16t 清晰收招」。格挡只在 WARDEN_GUARD 姿态生效，正面减伤由
         * {@link TrialHumanoid#hurtServer} 结算，从背后打或收招期不减伤。
         */
        private void tickWarden(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            double d = dist(target);
            this.mob.setHyperArmor(false);
            this.mob.setSlashWindup(false);

            if (brain.pose() == CombatPose.WARDEN_SLASH) {
                this.mob.getNavigation().stop();
                this.mob.setGuarding(false);
                this.mob.setTelegraphing(true);
                if (brain.poseTicks() <= p.windupTicks() - 3) {
                    rotateBodyTowards(this.mob, target, 6.0F);
                } else {
                    this.mob.getLookControl().setLookAt(target, 18.0F, 20.0F);
                }
                if (brain.windupFinished(p.windupTicks())) {
                    this.mob.setTelegraphing(false);
                    brain.setPose(CombatPose.IDLE);
                    this.wardenRecover = WARDEN_SLASH_RECOVERY_TICKS;
                    this.wardenGuardNext = true;
                    this.mob.swing(InteractionHand.MAIN_HAND);
                    double dx = target.getX() - this.mob.getX();
                    double dz = target.getZ() - this.mob.getZ();
                    if (EnemyBrain.inSector(dx, dz, Math.toRadians(this.mob.yBodyRot),
                            p.reach(), Math.toRadians(WARDEN_SLASH_HALF_ANGLE_DEG))) {
                        hit(target, p.attackDamage(), 0.35D);
                    }
                    this.mob.enemySound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.80F, 0.92F);
                }
                return;
            }

            if (brain.pose() == CombatPose.WARDEN_GUARD) {
                this.mob.getNavigation().stop();
                this.mob.setTelegraphing(false);
                this.mob.setGuarding(true);
                if (brain.poseTicks() >= WARDEN_GUARD_TICKS) {
                    this.mob.setGuarding(false);
                    brain.setPose(CombatPose.IDLE);
                    this.wardenRecover = WARDEN_GUARD_RECOVERY_TICKS;
                    this.wardenGuardNext = false;
                    return;
                }
                // 格挡期间只允许极小幅度调整，玩家可以从侧面绕到背后或等收招。
                rotateBodyTowards(this.mob, target, 3.0F);
                this.mob.getLookControl().setLookAt(target, 25.0F, 25.0F);
                return;
            }

            this.mob.setGuarding(false);
            this.mob.setTelegraphing(false);
            if (this.wardenRecover > 0) {
                this.mob.getNavigation().stop();
                this.wardenRecover--;
                this.mob.getLookControl().setLookAt(target, 24.0F, 25.0F);
                return;
            }
            if (brain.pose() != CombatPose.IDLE) {
                brain.setPose(CombatPose.IDLE);
            }
            rotateBodyTowards(this.mob, target, 10.0F);
            this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
            if (d > p.triggerRange() * 0.80D) {
                chase(target, 1.05D, 4);
            } else {
                this.mob.getNavigation().stop();
            }
            if (this.wardenGuardNext) {
                // 举盾可以在稍远的中近距（≤3.2 格）提前展开挡玩家突进。
                if (d <= 3.2D) {
                    brain.forcePose(CombatPose.WARDEN_GUARD);
                    this.mob.setGuarding(true);
                    this.mob.getNavigation().stop();
                    this.mob.enemySound(SoundEvents.BEACON_ACTIVATE, 0.42F, 1.72F);
                }
            } else if (d <= p.triggerRange() && angleOff(this.mob, target) <= 55.0D) {
                // 剑斩严格在 triggerRange (2.55) < reach (2.9) 且已面向目标时触发，确保目标落在真实判定扇形内。
                brain.forcePose(CombatPose.WARDEN_SLASH);
                this.mob.setTelegraphing(true);
                this.mob.getNavigation().stop();
                this.mob.enemySound(SoundEvents.ANVIL_PLACE, 0.38F, 1.55F);
            }
        }

        // -------------------------------------------------------- 6.6 S27 M3 Relc 速袭试验体

        /**
         * 高速贴近到 5.5 格先侧向滑步（12t，tick 2 / 7 机械双响），再接二连短斩
         * （2.3 格短手长，两次均 4.5 伤害），随后 18t 喘息。全程无霸体，
         * {@link TrialHumanoid#hurtServer} 会在挨打 / 吃击退时把姿态打回 IDLE。
         */
        private void tickStriker(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            this.mob.setHyperArmor(false);
            this.mob.setGuarding(false);
            this.mob.setTelegraphing(false);
            if (brain.pose() == CombatPose.STRIKER_SIDESTEP) {
                tickStrikerSidestep(target);
                return;
            }
            if (brain.pose() == CombatPose.STRIKER_FLURRY) {
                tickStrikerFlurry(target);
                return;
            }
            this.mob.setSlashWindup(false);
            if (brain.pose() != CombatPose.IDLE) {
                brain.setPose(CombatPose.IDLE);
            }
            this.mob.getLookControl().setLookAt(target, 35.0F, 35.0F);
            if (brain.attackCooldown() > 0) {
                // 二连后的 18t 喘息：原地停步，留出清晰反打窗口。
                this.mob.getNavigation().stop();
                return;
            }
            double d = dist(target);
            rotateBodyTowards(this.mob, target, 28.0F);
            if (d <= STRIKER_SIDESTEP_TRIGGER) {
                brain.forcePose(CombatPose.STRIKER_SIDESTEP);
                this.strikerSideSign = -this.strikerSideSign;
                this.mob.getNavigation().stop();
                return;
            }
            if (d > p.reach() * 0.80D) {
                chase(target, 1.8D, 2);
            } else {
                this.mob.getNavigation().stop();
            }
        }

        private void tickStrikerSidestep(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            this.mob.getNavigation().stop();
            this.mob.setHyperArmor(false);
            int age = brain.poseTicks();
            if (age == 2) {
                this.mob.enemySound(SoundEvents.NOTE_BLOCK_HAT.value(), 0.72F, 1.82F);
            } else if (age == 6) {
                this.mob.enemySound(SoundEvents.IRON_DOOR_OPEN, 0.65F, 1.65F);
            }

            double dx = target.getX() - this.mob.getX();
            double dz = target.getZ() - this.mob.getZ();
            double len = Math.hypot(dx, dz);
            if (len < 1.0E-4D) {
                double yaw = Math.toRadians(this.mob.yBodyRot);
                dx = -Math.sin(yaw);
                dz = Math.cos(yaw);
                len = 1.0D;
            }
            double fx = dx / len;
            double fz = dz / len;
            faceInstantly(this.mob, target);

            // 前 7 tick 侧向绕切迫使玩家转视角；后 5 tick 果断内切突进收口，确保精准落到玩家身前 1.6~2.2 格！
            double forward;
            double side;
            if (age <= 6) {
                forward = len > 3.2D ? 0.34D : (len > 1.8D ? 0.20D : 0.04D);
                side = 0.28D * this.strikerSideSign;
            } else {
                forward = len > 1.65D ? Math.min(0.44D, (len - 1.35D) * 0.30D) : 0.05D;
                side = 0.06D * this.strikerSideSign;
            }
            this.mob.setDeltaMovement(fx * forward - fz * side,
                    this.mob.getDeltaMovement().y, fz * forward + fx * side);
            this.mob.hurtMarked = true;

            // 若已经贴到极近身且响完机械双响（age >= 9），不等满 12 tick 立刻衔接双刃连斩！
            if (age >= p.windupTicks() || (age >= 9 && len <= 2.15D)) {
                brain.setPose(CombatPose.STRIKER_FLURRY);
                faceInstantly(this.mob, target);
                this.mob.setSlashWindup(true);
                this.mob.getNavigation().stop();
            }
        }

        private void tickStrikerFlurry(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            EnemyProfile.Entry p = profile();
            this.mob.getNavigation().stop();
            this.mob.setHyperArmor(false);
            this.mob.setSlashWindup(true);
            int age = brain.poseTicks();
            rotateBodyTowards(this.mob, target, 32.0F);
            if (age == 3 || age == 7) {
                // 每刀附带轻巧前踏追击（防玩家轻微后退就砍空气，但吃击退照样立刻打断！）
                double dx = target.getX() - this.mob.getX();
                double dz = target.getZ() - this.mob.getZ();
                double len = Math.hypot(dx, dz);
                if (len > 1.55D && len < 4.2D) {
                    this.mob.setDeltaMovement(dx / len * 0.28D, this.mob.getDeltaMovement().y, dz / len * 0.28D);
                    this.mob.hurtMarked = true;
                }
                this.mob.swing(age == 3 ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND);
                if (EnemyBrain.inSector(dx, dz, Math.toRadians(this.mob.yBodyRot),
                        p.reach(), Math.toRadians(65.0D))) {
                    hit(target, p.attackDamage(), 0.16D);
                }
                this.mob.enemySound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.65F, age == 3 ? 1.52F : 1.72F);
            }
            if (age >= 8) {
                this.mob.setSlashWindup(false);
                brain.setAttackCooldown(p.cooldownTicks());
                brain.setPose(CombatPose.IDLE);
            }
        }

        // -------------------------------------------------------- 6.7 S27 静默病患 / 被动人形

        /**
         * 永远不出手：只用 PATIENT_IDLE 在出生点 2 格内偶发缓慢踱步，或停下来看最近玩家。
         * 它没有目标，因此 {@link #canUse()} 对它单独放行；但不会调用 {@link #hit}。
         */
        private void tickPatient() {
            EnemyBrain brain = this.mob.brain();
            this.mob.setTarget(null);
            this.mob.setHyperArmor(false);
            this.mob.setGuarding(false);
            this.mob.setTelegraphing(false);
            this.mob.setSlashWindup(false);
            brain.setPose(CombatPose.PATIENT_IDLE);

            Player nearest = null;
            double best = Double.MAX_VALUE;
            for (Player candidate : this.mob.level().getEntitiesOfClass(Player.class,
                    this.mob.getBoundingBox().inflate(16.0D),
                    player -> player.isAlive() && !player.isSpectator())) {
                double distance = this.mob.distanceToSqr(candidate);
                if (distance < best) {
                    best = distance;
                    nearest = candidate;
                }
            }
            if (nearest != null) {
                this.mob.getLookControl().setLookAt(nearest, 10.0F, 12.0F);
            }

            if (this.patientWanderTicks > 0) {
                this.patientWanderTicks--;
                if (this.patientWanderTicks == 0) {
                    this.mob.getNavigation().stop();
                }
                return;
            }
            if (this.patientWanderCooldown > 0) {
                this.patientWanderCooldown--;
                return;
            }

            // 偶尔原地静止看玩家；其余时间在出生点 1.6 格内选一个缓慢目的地。
            if (this.mob.getRandom().nextInt(3) == 0) {
                this.patientWanderCooldown = 50 + this.mob.getRandom().nextInt(50);
                return;
            }
            double angle = this.mob.getRandom().nextDouble() * Math.PI * 2.0D;
            double radius = PATIENT_HOME_RADIUS
                    * (0.35D + this.mob.getRandom().nextDouble() * 0.45D);
            double tx = this.patientHomeX + Math.cos(angle) * radius;
            double tz = this.patientHomeZ + Math.sin(angle) * radius;
            this.mob.getNavigation().moveTo(tx, this.patientHomeY, tz, 0.35D);
            this.patientWanderTicks = 30 + this.mob.getRandom().nextInt(25);
            this.patientWanderCooldown = 75 + this.mob.getRandom().nextInt(60);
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

        // -------------------------------------------------------- 8. S31 B1 终端仲裁机

        private void tickArbiter(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            BossBrain.Arbiter arb = this.mob.arbiterBrain();
            EnemyProfile.Entry p = profile();
            double d = dist(target);
            this.mob.getLookControl().setLookAt(target, 25.0F, 20.0F);
            if ((brain.pose() == CombatPose.ARBITER_HEAVY_SWEEP
                    && arb.activeModule() != BossBrain.Arbiter.Module.HEAVY)
                    || (brain.pose() == CombatPose.ARBITER_STRIKER_DASH
                    && arb.activeModule() != BossBrain.Arbiter.Module.STRIKER)
                    || (brain.pose() == CombatPose.ARBITER_BOW_LOCK
                    && arb.activeModule() != BossBrain.Arbiter.Module.BOW)) {
                // 终端封锁当前模块后立刻中止被封锁的旧动作，进入下一次未封锁模块起手。
                this.mob.setHyperArmor(false);
                this.mob.setTelegraphing(false);
                brain.setPose(CombatPose.IDLE);
                this.arbiterModuleTicks = 0;
            }

            if (brain.pose() == CombatPose.ARBITER_FEINT_SHIFT) {
                this.mob.getNavigation().stop();
                if (!brain.windupFinished(8)) {
                    return;
                }
                BossBrain.Arbiter.Module targetTrue = arb.activeModule();
                BossBrain.Arbiter.Module begun = arb.beginP3FeintSwitch(targetTrue);
                if (begun == null) {
                    brain.setPose(CombatPose.IDLE);
                    return;
                }
                this.mob.enemySound(SoundEvents.BEACON_ACTIVATE, 1.0F, 1.12F);
                beginArbiterModule(begun);
                return;
            }

            if (brain.pose() == CombatPose.ARBITER_HEAVY_SWEEP) {
                this.mob.getNavigation().stop();
                this.mob.setHyperArmor(true);
                this.mob.setTelegraphing(true);
                if (!brain.windupFinished(p.windupTicks())) {
                    return;
                }
                this.mob.setHyperArmor(false);
                this.mob.setTelegraphing(false);
                double yaw = Math.toRadians(this.mob.yBodyRot);
                double dx = target.getX() - this.mob.getX();
                double dz = target.getZ() - this.mob.getZ();
                if (EnemyBrain.inSector(dx, dz, yaw, p.reach(), Math.toRadians(75.0D))) {
                    hit(target, p.attackDamage(), 0.65D);
                }
                this.mob.swing(InteractionHand.MAIN_HAND);
                this.mob.enemySound(SoundEvents.ANVIL_LAND, 1.0F, 0.68F);
                this.mob.enemySound(SoundEvents.STONE_BREAK, 0.95F, 0.80F);
                if (arb.phase() == BossBrain.Phase.PHASE_3) {
                    double fx = -Math.sin(yaw);
                    double fz = Math.cos(yaw);
                    // 只通知落点；RoomRuntime -> RoomDevices.onBreakerSlam 按 B1_COVER_PILLAR 白名单切换，无爆炸。
                    this.mob.notifyBreakerSlam(new Vec3(this.mob.getX() + fx * 2.2D,
                            this.mob.getY(), this.mob.getZ() + fz * 2.2D));
                }
                finishArbiterAction(p);
                return;
            }

            if (brain.pose() == CombatPose.ARBITER_STRIKER_DASH) {
                this.arbiterModuleTicks++;
                this.mob.setHyperArmor(false);
                this.mob.setTelegraphing(true);
                if (this.arbiterModuleTicks == 8 || this.arbiterModuleTicks == 16
                        || this.arbiterModuleTicks == 24) {
                    double yaw = Math.toRadians(this.mob.yBodyRot);
                    double dx = target.getX() - this.mob.getX();
                    double dz = target.getZ() - this.mob.getZ();
                    if (EnemyBrain.inSector(dx, dz, yaw, p.reach(), Math.toRadians(55.0D))) {
                        hit(target, p.attackDamage() * 0.52D, 0.22D);
                    }
                    this.mob.swing(InteractionHand.MAIN_HAND);
                    this.mob.enemySound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.72F, 1.28F);
                }
                if (this.arbiterModuleTicks >= 24) {
                    finishArbiterAction(p);
                } else if (d > 2.6D) {
                    this.mob.getNavigation().moveTo(target, 1.35D);
                }
                return;
            }

            if (brain.pose() == CombatPose.ARBITER_BOW_LOCK) {
                this.arbiterModuleTicks++;
                this.mob.setHyperArmor(false);
                this.mob.setTelegraphing(false);
                maintainBossRange(target, 8.0D, 17.0D);
                if (this.arbiterModuleTicks >= 90) {
                    // 长弓模块结束时立即轮换，使 TrialHumanoid 的 EnemyLock 在下一 tick 被复位。
                    arb.rotateNextModule();
                    this.arbiterNeedRotate = false;
                    brain.setAttackCooldown(p.cooldownTicks());
                    brain.setPose(CombatPose.IDLE);
                    this.arbiterActionsDone++;
                    this.arbiterModuleTicks = 0;
                }
                return;
            }

            // 中立：等当前动作冷却完毕，再按 P3 假前摇节奏或正常轮换起手。
            this.mob.setHyperArmor(false);
            this.mob.setTelegraphing(false);
            if (brain.pose() != CombatPose.IDLE) {
                brain.setPose(CombatPose.IDLE);
            }
            if (brain.attackCooldown() > 0
                    || this.mob.archerLock().stage() != EnemyLock.Stage.IDLE) {
                maintainBossRange(target, 5.5D, 10.0D);
                return;
            }
            if (arb.phase() == BossBrain.Phase.PHASE_3 && (this.arbiterActionsDone % 2 == 0)) {
                arb.rotateNextModule();
                this.arbiterNeedRotate = false;
                brain.forcePose(CombatPose.ARBITER_FEINT_SHIFT);
                this.mob.setTelegraphing(true);
                this.mob.getNavigation().stop();
                this.mob.enemySound(SoundEvents.BEACON_POWER_SELECT, 0.55F, 0.65F);
                return;
            }
            if (this.arbiterNeedRotate) {
                arb.rotateNextModule();
                this.arbiterNeedRotate = false;
            }
            if (d <= p.castRange()) {
                beginArbiterModule(arb.activeModule());
            } else {
                maintainBossRange(target, 5.5D, 10.0D);
            }
        }

        private void beginArbiterModule(BossBrain.Arbiter.Module module) {
            EnemyBrain brain = this.mob.brain();
            this.arbiterModuleTicks = 0;
            this.mob.getNavigation().stop();
            this.mob.setHyperArmor(false);
            this.mob.setTelegraphing(false);
            switch (module) {
                case HEAVY -> {
                    brain.forcePose(CombatPose.ARBITER_HEAVY_SWEEP);
                    this.mob.setTelegraphing(true);
                    this.mob.setHyperArmor(true);
                    this.mob.enemySound(SoundEvents.RAVAGER_ATTACK, 0.85F, 0.62F);
                }
                case STRIKER -> {
                    brain.forcePose(CombatPose.ARBITER_STRIKER_DASH);
                    this.mob.setTelegraphing(true);
                    this.mob.enemySound(SoundEvents.NOTE_BLOCK_BIT.value(), 0.65F, 0.58F);
                    this.mob.enemySound(SoundEvents.NOTE_BLOCK_BIT.value(), 0.65F, 0.76F);
                }
                case BOW -> {
                    brain.forcePose(CombatPose.ARBITER_BOW_LOCK);
                    this.mob.enemySound(SoundEvents.CROSSBOW_LOADING_START.value(), 0.65F, 0.75F);
                }
            }
        }

        private void finishArbiterAction(EnemyProfile.Entry p) {
            EnemyBrain brain = this.mob.brain();
            this.mob.setTelegraphing(false);
            this.mob.setHyperArmor(false);
            brain.setAttackCooldown(p.cooldownTicks());
            brain.setPose(CombatPose.IDLE);
            this.arbiterNeedRotate = true;
            this.arbiterActionsDone++;
            this.arbiterModuleTicks = 0;
        }

        private void maintainBossRange(LivingEntity target, double min, double max) {
            if (this.repathIn > 0) {
                this.repathIn--;
                return;
            }
            this.repathIn = 5;
            double d = dist(target);
            if (d > max) {
                this.mob.getNavigation().moveTo(target, 1.05D);
            } else if (d < min) {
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

        // -------------------------------------------------------- 9. S31 B2 无声祷告者

        private void tickPrayer(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            BossBrain.Prayer prayer = this.mob.prayerBrain();
            EnemyProfile.Entry p = profile();
            if (prayer.isMutated() || this.mob.isMutated()) {
                if (!this.mob.isMutated()) {
                    this.mob.mutatePrayerInPlace();
                    LivingEntity retargeted = this.mob.getTarget();
                    if (retargeted != null && retargeted.isAlive()) {
                        target = retargeted;
                    }
                }
                tickPrayerRampage(target);
                return;
            }
            this.mob.setHyperArmor(false);
            this.mob.getLookControl().setLookAt(target, 25.0F, 20.0F);
            if (brain.pose() == CombatPose.PRAYER_SACRIFICE) {
                this.mob.getNavigation().stop();
                this.mob.setTelegraphing(true);
                if (!brain.windupFinished(p.windupTicks())) {
                    return;
                }
                this.mob.setTelegraphing(false);
                double cost = this.mob.vitals().collapseManaCost(p.manaMax());
                EnemyVitals.CastQuote quote = this.mob.vitals().cast(cost, p.tierCap(), true);
                if (quote.allowed()) {
                    this.mob.enemySound(SoundEvents.BEACON_DEACTIVATE, 1.0F, 0.55F);
                    if (quote.mutationDue() || this.mob.vitals().sanity() <= 0.0D) {
                        this.mob.mutatePrayerInPlace();
                        return;
                    }
                }
                brain.setAttackCooldown(p.cooldownTicks());
                brain.setPose(CombatPose.IDLE);
                return;
            }
            if (brain.pose() == CombatPose.PRAYER_CHANT) {
                this.mob.getNavigation().stop();
                if (!brain.windupFinished(p.windupTicks())) {
                    return;
                }
                EnemyVitals.CastQuote quote = this.mob.vitals().cast(
                        p.castManaCost(), p.tierCap(), false);
                if (quote.allowed()) {
                    this.mob.castBoltAt(target);
                    this.mob.castBoltAt(target);
                }
                brain.setAttackCooldown(p.cooldownTicks());
                brain.setPose(CombatPose.IDLE);
                return;
            }
            if (brain.pose() == CombatPose.PRAYER_RING) {
                this.mob.getNavigation().stop();
                if (!brain.windupFinished(p.windupTicks())) {
                    return;
                }
                resolvePrayerRingDamage();
                brain.setAttackCooldown(p.cooldownTicks());
                brain.setPose(CombatPose.IDLE);
                return;
            }
            if (brain.pose() != CombatPose.IDLE) {
                brain.setPose(CombatPose.IDLE);
            }
            if (prayer.shouldCastSacrifice(this.mob.vitals().mana())) {
                brain.forcePose(CombatPose.PRAYER_SACRIFICE);
                this.mob.setTelegraphing(true);
                this.mob.getNavigation().stop();
                this.mob.enemySound(SoundEvents.BELL_RESONATE, 0.6F, 0.55F);
                return;
            }
            // 全节点断供后残留 1 MP 以上时缓慢漏蓝，直至满足统一献祭门槛（<=1 MP）。
            if (prayer.activeNodes() == 0 && this.mob.vitals().mana() > 1.0D) {
                this.mob.vitals().drainMana(Math.min(8.0D, this.mob.vitals().mana() - 1.0D));
                maintainBossRange(target, 7.0D, 15.0D);
                return;
            }
            double d = dist(target);
            if (brain.attackCooldown() == 0 && d <= p.castRange()) {
                EnemyVitals.CastQuote preview = this.mob.vitals().quote(
                        p.castManaCost(), p.tierCap(), false);
                if (preview.allowed()) {
                    this.mob.getNavigation().stop();
                    if (this.prayerRingNext) {
                        brain.forcePose(CombatPose.PRAYER_RING);
                        this.mob.enemySound(SoundEvents.EVOKER_PREPARE_ATTACK, 0.7F, 0.65F);
                    } else {
                        brain.forcePose(CombatPose.PRAYER_CHANT);
                        this.mob.enemySound(SoundEvents.EVOKER_CAST_SPELL, 0.65F, 1.15F);
                    }
                    this.mob.setTelegraphing(true);
                    this.prayerRingNext = !this.prayerRingNext;
                    return;
                }
            }
            maintainBossRange(target, 7.0D, 15.0D);
        }

        private void resolvePrayerRingDamage() {
            this.mob.enemySound(SoundEvents.WARDEN_SONIC_BOOM, 0.85F, 0.72F);
            if (!(this.mob.level() instanceof ServerLevel server)) {
                return;
            }
            double radiusSq = 4.8D * 4.8D;
            for (Player player : server.players()) {
                if (!player.isAlive() || player.isSpectator() || player.level() != server) {
                    continue;
                }
                if (player.distanceToSqr(this.mob) <= radiusSq) {
                    player.hurtServer(server, server.damageSources().mobAttack(this.mob),
                            (float) (this.mob.prayerBrain().phase() == BossBrain.Phase.PHASE_3
                                    ? 11.0D : 9.0D));
                }
            }
        }

        private void tickPrayerRampage(LivingEntity target) {
            EnemyBrain brain = this.mob.brain();
            this.mob.setHyperArmor(false);
            brain.setPose(CombatPose.PRAYER_FERAL_RAMPAGE);
            double d = dist(target);
            if (this.prayerWindup > 0) {
                this.mob.getNavigation().stop();
                this.mob.setTelegraphing(true);
                this.prayerWindup++;
                if (this.prayerWindup >= 12) {
                    this.prayerWindup = 0;
                    this.mob.setTelegraphing(false);
                    double yaw = Math.toRadians(this.mob.yBodyRot);
                    double dx = target.getX() - this.mob.getX();
                    double dz = target.getZ() - this.mob.getZ();
                    if (EnemyBrain.inSector(dx, dz, yaw, 3.2D, Math.toRadians(60.0D))) {
                        hit(target, 12.0D, 0.55D);
                    }
                    this.mob.swing(InteractionHand.MAIN_HAND);
                    brain.setAttackCooldown(22);
                    this.mob.enemySound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.9F, 0.7F);
                }
                return;
            }
            this.mob.setTelegraphing(false);
            if (brain.attackCooldown() == 0 && d <= 3.2D) {
                this.prayerWindup = 1;
                this.mob.setTelegraphing(true);
                this.mob.getNavigation().stop();
                this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
                this.mob.enemySound(SoundEvents.RAVAGER_ATTACK, 0.55F, 1.25F);
                return;
            }
            if (d > 2.5D) {
                chase(target, 1.25D, 2);
            } else {
                this.mob.getNavigation().stop();
            }
        }
    }
}
