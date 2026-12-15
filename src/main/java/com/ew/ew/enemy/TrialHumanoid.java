package com.ew.ew.enemy;

import com.ew.ew.EWMod;
import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.entity.SpellBolt;
import com.ew.ew.system.EWSounds;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code ew:trial_humanoid} —— S26.1 六只试手小怪共用的服务端权威实体。
 *
 * <p>一个实体类型 + 一个 {@link EnemyKind} 同步字段，靠数据表切换数值与武器。
 * 所有资源、计时、攻击判定、透支与异化都只在这里 / {@link EnemyGoals} 里跑。
 * 客户端只读 {@code SynchedEntityData} 渲染。
 */
public class TrialHumanoid extends Monster {

    // ------------------------------------------------------------ 同步字段

    private static final EntityDataAccessor<String> DATA_KIND =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_POSE =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_POSE_START =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_MANA_RATIO =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_SANITY_RATIO =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Byte> DATA_FLAGS =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Integer> DATA_TARGET_ID =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.INT);

    /** 伪装清醒体已暴走。 */
    public static final int FLAG_ENRAGED = 1;
    /** 由施法体原地异化而来（不是直接刷出的 FERAL）。 */
    public static final int FLAG_MUTATED = 1 << 1;
    /** 当前姿态是施法前摇。 */
    public static final int FLAG_CASTING = 1 << 2;
    /** 当前处于扑击/惊醒/短斩预警前摇：客户端据此绘制清晰的地面几何预警图形。 */
    public static final int FLAG_TELEGRAPH = 1 << 3;
    /** 伪装体单刀短斩前摇（区分于首次惊醒圆环）。 */
    public static final int FLAG_SLASH_WINDUP = 1 << 4;

    private static final double AGGRO_RANGE = 24.0D;
    private static final String DEBUG_TAG = "ew_debug_enemy";

    // ------------------------------------------------------------ 服务端状态

    private EnemyBrain brain = new EnemyBrain(EnemyKind.M1_DISGUISED);
    private EnemyVitals vitals = EnemyVitals.forProfile(EnemyProfile.of(EnemyKind.M1_DISGUISED));
    private boolean mutated;
    private boolean telegraphing;
    private boolean slashWindup;
    private boolean hyperArmor;

    public TrialHumanoid(EntityType<? extends TrialHumanoid> type, Level level) {
        super(type, level);
        this.xpReward = 8;
        this.setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 30.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.25D)
                .add(Attributes.FOLLOW_RANGE, 32.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.0D)
                .add(Attributes.SCALE, 1.0D)
                .add(Attributes.ATTACK_DAMAGE, 4.0D);
    }

    @Override
    protected void registerGoals() {
        EnemyGoals.register(this);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_KIND, EnemyKind.M1_DISGUISED.id());
        builder.define(DATA_POSE, CombatPose.IDLE.name());
        builder.define(DATA_POSE_START, 0);
        builder.define(DATA_MANA_RATIO, 0.0F);
        builder.define(DATA_SANITY_RATIO, 1.0F);
        builder.define(DATA_FLAGS, (byte) 0);
        builder.define(DATA_TARGET_ID, 0);
    }

    // ------------------------------------------------------------ 读数（双端）

    public EnemyKind getKind() {
        return EnemyKind.byId(this.entityData.get(DATA_KIND));
    }

    public CombatPose getCombatPose() {
        return CombatPose.byName(this.entityData.get(DATA_POSE));
    }

    public int getPoseStartTick() {
        return this.entityData.get(DATA_POSE_START);
    }

    public float getManaRatio() {
        return this.entityData.get(DATA_MANA_RATIO);
    }

    public float getSanityRatio() {
        return this.entityData.get(DATA_SANITY_RATIO);
    }

    public int getFlags() {
        return this.entityData.get(DATA_FLAGS) & 0xFF;
    }

    public int getTargetEntityId() {
        return this.entityData.get(DATA_TARGET_ID);
    }

    public boolean isCastingPose() {
        return getCombatPose().isCast();
    }

    public boolean isTelegraphing() {
        return (getFlags() & FLAG_TELEGRAPH) != 0;
    }

    public boolean isSlashWindup() {
        return (getFlags() & FLAG_SLASH_WINDUP) != 0;
    }

    /** 服务端标记前摇预警图形开关；刚开启时同步刷新 DATA_POSE_START，供客户端算 0..1 进度。 */
    public void setTelegraphing(boolean active) {
        if (active && !this.telegraphing) {
            this.entityData.set(DATA_POSE_START, this.tickCount);
        }
        this.telegraphing = active;
    }

    public void setSlashWindup(boolean active) {
        if (active && !this.slashWindup) {
            this.entityData.set(DATA_POSE_START, this.tickCount);
        }
        this.slashWindup = active;
    }

    /** 前摇临时霸体：大幅拉高击退抗性，防止被普通轻击无限打断/推走。 */
    public void setHyperArmor(boolean active) {
        if (this.hyperArmor == active) {
            return;
        }
        this.hyperArmor = active;
        refreshKnockbackResistance();
    }

    private double baseKnockbackResistance(EnemyKind kind) {
        return switch (kind) {
            case M2_HEAVY -> 0.85D;
            case M2_OPPORTUNIST -> 0.45D;
            case M1_FERAL -> 0.20D;
            default -> 0.0D;
        };
    }

    private void refreshKnockbackResistance() {
        EnemyKind kind = getKind();
        double base = baseKnockbackResistance(kind);
        double effective = this.hyperArmor
                ? Math.max(base, kind == EnemyKind.M4_OVERDRAFT ? 0.65D : 0.95D)
                : base;
        AttributeInstance kb = this.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        if (kb != null) {
            kb.setBaseValue(effective);
        }
    }

    /** 服务端 AI 状态机（同包内的 EnemyGoals 会直接读写它）。 */
    public EnemyBrain brain() {
        return this.brain;
    }

    /** 服务端资源引擎（同包内的 EnemyGoals 会直接结算它）。 */
    public EnemyVitals vitals() {
        return this.vitals;
    }

    // ------------------------------------------------------------ 种类切换

    /**
     * 把实体切到某个种类：同步字段、属性、主手武器、资源与状态机一起换。
     * 不是异化入口（异化必须走 {@link #mutateToFeralInPlace()} 才保留血量）。
     */
    public void setKind(EnemyKind kind) {
        if (kind == null) {
            kind = EnemyKind.M1_DISGUISED;
        }
        applyKind(kind);
        if (!this.level().isClientSide()) {
            this.brain.setKind(kind);
            this.vitals = EnemyVitals.forProfile(EnemyProfile.of(kind));
            if (this.getHealth() > this.getMaxHealth()) {
                this.setHealth(this.getMaxHealth());
            }
            publishBrain();
        }
    }

    /** 只做种类外观 / 属性 / 装备；不清空 brain / vitals，供原地异化复用。 */
    private void applyKind(EnemyKind kind) {
        EnemyProfile.Entry profile = EnemyProfile.of(kind);
        this.entityData.set(DATA_KIND, kind.id());
        if (this.level().isClientSide()) {
            return;
        }
        AttributeInstance health = this.getAttribute(Attributes.MAX_HEALTH);
        if (health != null) {
            health.setBaseValue(profile.maxHealth());
        }
        AttributeInstance speed = this.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.setBaseValue(profile.moveSpeed());
        }
        AttributeInstance damage = this.getAttribute(Attributes.ATTACK_DAMAGE);
        if (damage != null) {
            damage.setBaseValue(profile.attackDamage());
        }
        AttributeInstance scale = this.getAttribute(Attributes.SCALE);
        if (scale != null) {
            scale.setBaseValue(kind.isRelcAutomaton() ? 1.22D : 1.0D);
        }
        this.hyperArmor = false;
        this.telegraphing = false;
        this.slashWindup = false;
        refreshKnockbackResistance();
        this.setItemSlot(EquipmentSlot.MAINHAND, weaponFor(kind));
        this.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
    }

    private static ItemStack weaponFor(EnemyKind kind) {
        return switch (kind) {
            case M1_FERAL -> ItemStack.EMPTY;
            case M1_DISGUISED -> new ItemStack(Items.IRON_SWORD);
            case M2_HEAVY, M2_OPPORTUNIST -> new ItemStack(Items.NETHERITE_SWORD);
            case M4_CASTER, M4_OVERDRAFT -> new ItemStack(EWMod.APPRENTICE_STAFF.get());
            default -> new ItemStack(Items.IRON_SWORD);
        };
    }

    // ------------------------------------------------------------ 原地异化

    /**
     * 理智烧到 0 后的原地异化。**不删除、不重建实体**：
     * <ul>
     *   <li>同一个实体、同一个 UUID；</li>
     *   <li>先记住异化前的生命比例，切到 FERAL 的最大生命后按同一比例还原；</li>
     *   <li>清空原仇恨（target / lastHurtBy / lastHurt），由 FERAL 自己按
     *       距离 + 最近受击重新选目标（玩家与其它活体一视同仁）；</li>
     *   <li>重复调用直接返回 false。</li>
     * </ul>
     *
     * @return true = 这次调用真的完成了异化
     */
    public boolean mutateToFeralInPlace() {
        if (this.level().isClientSide()) {
            return false;
        }
        if (this.getKind() == EnemyKind.M1_FERAL || this.mutated) {
            return false;
        }
        EnemyProfile.Entry feral = EnemyProfile.of(EnemyKind.M1_FERAL);
        EnemyVitals.Mutation mutation = this.vitals.applyMutation(
                this.getHealth(), this.getMaxHealth(), (float) feral.maxHealth());
        if (!mutation.applied()) {
            return false;
        }

        this.mutated = true;
        this.brain.resetToFeral();
        applyKind(EnemyKind.M1_FERAL);
        this.vitals = EnemyVitals.forProfile(feral);
        this.setHealth((float) Math.max(0.0D, Math.min(this.getMaxHealth(), mutation.health())));

        // 清空旧阵营仇恨，立刻按 FERAL 的敌我不分评分重选。
        this.setTarget(null);
        this.setLastHurtByMob(null);
        this.setLastHurtMob(null);

        if (this.level() instanceof ServerLevel server) {
            selectFeralTarget(server);
            server.sendParticles(new DustParticleOptions(0x2B1740, 2.0F),
                    this.getX(), this.getY() + 1.0D, this.getZ(), 36, 0.45D, 0.65D, 0.45D, 0.03D);
        }
        this.playSound(SoundEvents.RAVAGER_ROAR, 0.9F, 0.65F);
        publishBrain();
        return true;
    }

    public boolean isMutated() {
        return this.mutated;
    }

    // ------------------------------------------------------------ 受伤 / 死亡

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        boolean hurt = super.hurtServer(level, source, amount);
        if (!hurt) {
            return false;
        }
        EnemyKind kind = getKind();
        if (kind == EnemyKind.M1_DISGUISED || kind == EnemyKind.M2_OPPORTUNIST) {
            // 被打就记仇：伪装体会提前暴走，投机者会立刻反手。
            this.brain.provoke();
        }
        // 纯精神力阶位施法体无霸体：贴脸挨打直接打断当前蓄力，鼓励近战突脸反制。
        if (kind == EnemyKind.M4_CASTER && this.brain.pose() == CombatPose.CAST_NORMAL) {
            this.brain.setPose(CombatPose.IDLE);
            this.brain.setAttackCooldown(20);
            this.enemySound(SoundEvents.GLASS_BREAK, 0.45F, 1.4F);
        }
        if (kind != EnemyKind.M1_FERAL && this.getTarget() == null
                && source.getEntity() instanceof Player attacker && attacker.isAlive()) {
            this.setTarget(attacker);
        }
        return true;
    }

    // ------------------------------------------------------------ AI 钩子

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        this.brain.tick();
        retarget(level);
        ambientEffects(level);
        publishBrain();
    }

    /**
     * 每 6 tick（或旧目标失效时）重选目标。
     *
     * <p>非 FERAL 只找玩家；FERAL 找「所有非自身活体」，评分交给
     * {@link EnemyBrain#selectFeralTarget(List)}。
     */
    private void retarget(ServerLevel level) {
        if (this.tickCount % 6 != 0) {
            LivingEntity current = this.getTarget();
            if (current != null && current.isAlive()) {
                return;
            }
        }
        if (getKind() == EnemyKind.M1_FERAL) {
            selectFeralTarget(level);
        } else {
            selectNearestPlayer(level);
        }
    }

    private void selectNearestPlayer(ServerLevel level) {
        Player best = null;
        double bestDist = Double.MAX_VALUE;
        for (Player player : level.getEntitiesOfClass(Player.class,
                this.getBoundingBox().inflate(AGGRO_RANGE), TrialHumanoid::isHostileCandidate)) {
            double dist = this.distanceToSqr(player);
            if (dist < bestDist) {
                bestDist = dist;
                best = player;
            }
        }
        this.setTarget(best);
    }

    /**
     * 敌我不分：候选包括玩家、其它小怪、甚至别的 FERAL；只排除自己、死物、
     * 旁观者、盔甲架与绝对无敌实体。
     */
    private void selectFeralTarget(ServerLevel level) {
        List<LivingEntity> entities = level.getEntitiesOfClass(LivingEntity.class,
                this.getBoundingBox().inflate(AGGRO_RANGE), this::isFeralCandidate);
        LivingEntity lastAttacker = this.getLastHurtByMob();
        int lastTimestamp = this.getLastHurtByMobTimestamp();
        List<EnemyBrain.FeralCandidate> candidates = new ArrayList<>(entities.size());
        for (LivingEntity entity : entities) {
            int since = entity == lastAttacker && lastTimestamp > 0
                    ? Math.max(0, this.tickCount - lastTimestamp)
                    : Integer.MAX_VALUE;
            candidates.add(new EnemyBrain.FeralCandidate(
                    entity.getId(), Math.sqrt(this.distanceToSqr(entity)), since,
                    entity instanceof Player, entity.isAlive()));
        }
        int bestId = EnemyBrain.selectFeralTarget(candidates);
        LivingEntity best = null;
        for (LivingEntity entity : entities) {
            if (entity.getId() == bestId) {
                best = entity;
                break;
            }
        }
        this.setTarget(best);
    }

    private static boolean isHostileCandidate(LivingEntity entity) {
        return entity.isAlive() && !entity.isRemoved() && !(entity instanceof Player p && p.isSpectator());
    }

    private boolean isFeralCandidate(LivingEntity entity) {
        return entity != this
                && isHostileCandidate(entity)
                && !(entity instanceof ArmorStand)
                && !entity.isInvulnerable();
    }

    /**
     * 六只试手怪不受原版「创造 / 旁观不能被选为目标」的过滤。
     * 调试命令需要 op（往往在创造模式），如果照原版逻辑，怪会直视创造玩家却永远
     * 不出手——试不了动作。旁观者仍然被排除；创造玩家仍不会被真正打掉血。
     */
    @Override
    protected LivingEntity asValidTarget(LivingEntity target) {
        if (target == null || target == this || !target.isAlive()) {
            return null;
        }
        if (target instanceof Player player && player.isSpectator()) {
            return null;
        }
        return target;
    }

    /** 前摇 / 蓄力时的主体朝向由 AI 话事，这里只要一个够用的头部摆幅。 */
    @Override
    public int getMaxHeadYRot() {
        return switch (getKind()) {
            case M2_HEAVY -> 8;            // 转身极慢：头只带一点，身体慢慢追
            case M1_DISGUISED -> 170;      // 头可以完全拧向目标，躯干继续向前走
            case M2_OPPORTUNIST -> 130;    // 绕背瞬间也能马上回头
            default -> 75;
        };
    }

    // ------------------------------------------------------------ 粒子 / 投射物

    private void ambientEffects(ServerLevel level) {
        EnemyKind kind = getKind();
        if (kind == EnemyKind.M1_FERAL && this.tickCount % 3 == 0) {
            level.sendParticles(new DustParticleOptions(0x2B1740, 1.4F),
                    this.getX(), this.getY() + 1.0D, this.getZ(), 3, 0.28D, 0.4D, 0.28D, 0.01D);
            if (this.tickCount % 9 == 0) {
                level.sendParticles(ParticleTypes.SMOKE,
                        this.getX(), this.getY() + 1.15D, this.getZ(), 2, 0.22D, 0.3D, 0.22D, 0.01D);
            }
        }
        if (this.getCombatPose().isCast() && this.tickCount % 2 == 0) {
            Vec3 front = castCircleCenter();
            level.sendParticles(new DustParticleOptions(0x5FA8E8, 0.85F),
                    front.x, front.y, front.z, 1, 0.28D, 0.28D, 0.28D, 0.0D);
        }
    }

    /** 身前法阵的圆心（世界坐标），客户端画法阵也用同一套几何。 */
    public Vec3 castCircleCenter() {
        double yaw = Math.toRadians(this.yBodyRot);
        double forwardX = -Math.sin(yaw);
        double forwardZ = Math.cos(yaw);
        return new Vec3(this.getX() + forwardX * 1.15D, this.getY() + 1.05D,
                this.getZ() + forwardZ * 1.15D);
    }

    public Vec3 castCircleNormal() {
        double yaw = Math.toRadians(this.yBodyRot);
        return new Vec3(-Math.sin(yaw), 0.0D, Math.cos(yaw));
    }

    /** 发一颗真实 {@link SpellBolt}（视觉物品给蓝色阶位色，法阵几何另画）。 */
    public void castBoltAt(LivingEntity target) {
        if (!(this.level() instanceof ServerLevel server)) {
            return;
        }
        EnemyProfile.Entry profile = EnemyProfile.of(getKind());
        boolean overdraft = getKind() == EnemyKind.M4_OVERDRAFT;
        SpellBolt bolt = new SpellBolt(server, this, new ItemStack(overdraft ? Items.AMETHYST_SHARD : Items.BLUE_ICE));
        Vec3 from = this.getEyePosition();
        Vec3 dir = target.getEyePosition().subtract(from);
        if (dir.lengthSqr() < 1.0E-6D) {
            dir = this.getLookAngle();
        }
        dir = dir.normalize();
        bolt.setPos(from.x + dir.x * 0.8D, from.y + dir.y * 0.8D - 0.1D, from.z + dir.z * 0.8D);
        bolt.configure((float) profile.spellDamage(), overdraft ? 0.20D : 0.12D, 0, 0);
        if (overdraft) {
            bolt.setSanityDrain(2.0D);
        }
        bolt.shoot(dir.x, dir.y, dir.z, overdraft ? 1.50F : 1.35F, 0.5F);
        server.addFreshEntity(bolt);
        EWSounds.play(server, this.position(), EWSounds.RELEASE_SMALL, overdraft ? 1.05F : 1.3F);
    }

    // ------------------------------------------------------------ 同步

    private void publishBrain() {
        CombatPose pose = this.brain.pose();
        if (!pose.name().equals(this.entityData.get(DATA_POSE))) {
            this.entityData.set(DATA_POSE, pose.name());
            this.entityData.set(DATA_POSE_START, this.tickCount - this.brain.poseTicks());
        }
        this.entityData.set(DATA_MANA_RATIO, (float) this.vitals.manaRatio());
        this.entityData.set(DATA_SANITY_RATIO, (float) this.vitals.sanityRatio());
        int flags = 0;
        if (this.brain.isEnraged()) {
            flags |= FLAG_ENRAGED;
        }
        if (this.mutated) {
            flags |= FLAG_MUTATED;
        }
        if (pose.isCast()) {
            flags |= FLAG_CASTING;
        }
        if (this.telegraphing) {
            flags |= FLAG_TELEGRAPH;
        }
        if (this.slashWindup) {
            flags |= FLAG_SLASH_WINDUP;
        }
        this.entityData.set(DATA_FLAGS, (byte) flags);
        LivingEntity target = this.getTarget();
        this.entityData.set(DATA_TARGET_ID, target == null ? 0 : target.getId());
    }

    // ------------------------------------------------------------ 存档

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putString("EWKind", getKind().id());
        output.putString("EWPose", this.brain.pose().name());
        output.putInt("EWPoseTicks", this.brain.poseTicks());
        output.putInt("EWAttackCooldown", this.brain.attackCooldown());
        output.putInt("EWSweepCooldown", this.brain.sweepCooldown());
        output.putBoolean("EWEnraged", this.brain.isEnraged());
        output.putBoolean("EWProvoked", this.brain.isProvoked());
        output.putFloat("EWMana", (float) this.vitals.mana());
        output.putFloat("EWSanity", (float) this.vitals.sanity());
        output.putBoolean("EWMutated", this.mutated);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        EnemyKind kind = EnemyKind.byId(input.getStringOr("EWKind", EnemyKind.M1_DISGUISED.id()));
        setKind(kind);
        this.mutated = input.getBooleanOr("EWMutated", false);
        this.vitals.restore(input.getFloatOr("EWMana", (float) this.vitals.mana()),
                input.getFloatOr("EWSanity", (float) this.vitals.sanity()),
                this.mutated || kind == EnemyKind.M1_FERAL);
        this.brain.restore(CombatPose.byName(input.getStringOr("EWPose", CombatPose.IDLE.name())),
                input.getIntOr("EWPoseTicks", 0),
                input.getIntOr("EWAttackCooldown", 0),
                input.getIntOr("EWSweepCooldown", 0),
                input.getBooleanOr("EWEnraged", this.brain.isEnraged()),
                input.getBooleanOr("EWProvoked", false));
        publishBrain();
    }

    // ------------------------------------------------------------ 音效小工具

    /** 给 EnemyGoals 用的发包式音效。 */
    public void enemySound(SoundEvent sound, float volume, float pitch) {
        if (this.level() instanceof ServerLevel server) {
            server.playSound(null, this.getX(), this.getY(), this.getZ(),
                    sound, SoundSource.HOSTILE, volume, pitch);
        }
    }

    /** 调试刷怪标签：与 TrialDebug 的清理命令共用。 */
    public static String debugTag() {
        return DEBUG_TAG;
    }
}
