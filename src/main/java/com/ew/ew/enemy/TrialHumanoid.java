package com.ew.ew.enemy;

import com.ew.ew.EWMod;
import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.entity.SpellBolt;
import com.ew.ew.system.EWSounds;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * {@code ew:trial_humanoid} —— S26.2 八只试手小怪共用的服务端权威实体。
 *
 * <p>一个实体类型 + 一个 {@link EnemyKind} 同步字段，靠数据表切换数值与武器。
 * 所有资源、计时、攻击判定、透支与异化、M5 双光丝、M7 视线锁定与射击都只在这里 /
 * {@link EnemyGoals} / {@link EnemyLinks} / {@link EnemyLock} 里跑。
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
    /** M5 金白护盾光丝目标 id（0 = 空槽）。 */
    private static final EntityDataAccessor<Integer> DATA_LINK_A_ID =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> DATA_LINK_A_TYPE =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.STRING);
    /** M5 青蓝回蓝光丝目标 id（0 = 空槽）。 */
    private static final EntityDataAccessor<Integer> DATA_LINK_B_ID =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> DATA_LINK_B_TYPE =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.STRING);
    /** M7 锁定阶段（{@link EnemyLock.Stage} 名称）。 */
    private static final EntityDataAccessor<String> DATA_LOCK_STAGE =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.STRING);
    /** M7 锁定进度 0..1（LOCKING 阶段内环收缩用）。 */
    private static final EntityDataAccessor<Float> DATA_LOCK_PROGRESS =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.FLOAT);
    /** M7 被锁定目标实体 id。 */
    private static final EntityDataAccessor<Integer> DATA_LOCK_TARGET_ID =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.INT);
    /** M7 当前是否正在因掩体遮挡而双倍衰减锁定进度。 */
    private static final EntityDataAccessor<Boolean> DATA_LOCK_DECAYING =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.BOOLEAN);
    /** M7 进入 CONFIRMED 瞬间冻结下来的世界空间射击方向（供客户端画凝固红线）。 */
    private static final EntityDataAccessor<Float> DATA_LOCK_DIR_X =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_LOCK_DIR_Y =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_LOCK_DIR_Z =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.FLOAT);
    /**
     * S27：最近一次空弦干响的实体 tick。只在 feint=true 的 Shot 真正结算时写入，
     * 首轮锁定中绝不提前更新（不泄底）。客户端可据此做一次极短空弦瞬闪。
     */
    private static final EntityDataAccessor<Integer> DATA_LOCK_FEINT_PULSE =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.INT);
    /** S30：AdaptiveArmor 单字节同步（高 2bit 类别 ordinal，低 2bit 层数）。 */
    private static final EntityDataAccessor<Integer> DATA_ADAPT_CODE =
            SynchedEntityData.defineId(TrialHumanoid.class, EntityDataSerializers.INT);
    /** S31：B1/B2 Boss 状态机单 int 同步（零改网络协议）。 */
    private static final EntityDataAccessor<Integer> DATA_BOSS_STATE =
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
    /** S27：M13 长剑监察体正面举剑格挡中（正面 120° 内防御 80%，仅受 20% 伤害）。 */
    public static final int FLAG_GUARDING = 1 << 5;
    /** S29：M11 拾取者已吃掉临时资源，处于 200t 限时抢夺强化。 */
    public static final int FLAG_SCAVENGER_BUFFED = 1 << 6;

    private static final double AGGRO_RANGE = 24.0D;
    private static final String DEBUG_TAG = "ew_debug_enemy";
    /** M7 物理箭矢伤害（最终命中伤害 10.0）。 */
    public static final double ARROW_DAMAGE = 10.0D;
    /** M7 箭矢初速（blocks/tick）；弹道更直更快，配合 baseDamage = 10 / 3.1，命中结算恰好 = 10。 */
    public static final double ARROW_SPEED = 3.1D;
    /** M13 格挡的正面半角：直接传给与地面预警同源的 {@code inFront(..., 120°)}。 */
    public static final double WARDEN_GUARD_HALF_ANGLE_DEG = 120.0D;
    /** M13 正面格挡后的物理伤害倍率（防御 80% = 仅承受 20% 伤害）。 */
    public static final float WARDEN_GUARD_DAMAGE_MULTIPLIER = 0.20F;
    public static final int SCAVENGER_BUFF_TICKS = 200;
    public static final float SCAVENGER_BUFF_DAMAGE_MULT = 1.35F;
    public static final double SCAVENGER_BUFF_SPEED_MULT = 1.25D;

    // ------------------------------------------------------------ 服务端状态

    private EnemyBrain brain = new EnemyBrain(EnemyKind.M1_DISGUISED);
    private EnemyVitals vitals = EnemyVitals.forProfile(EnemyProfile.of(EnemyKind.M1_DISGUISED));
    private boolean mutated;
    private boolean telegraphing;
    private boolean slashWindup;
    private boolean hyperArmor;
    private boolean guarding;
    /** M5 双光丝连接板（仅服务端使用）。 */
    private EnemyLinks.Board supportLinks = new EnemyLinks.Board();
    /** M7 锁定状态机（仅服务端使用）。 */
    private EnemyLock archerLock = new EnemyLock();
    /** M7 是否处于掩体遮挡导致的双倍衰减中（仅服务端计算并同步给客户端）。 */
    private boolean lockDecaying;
    /** 最近一次空弦干响的 tick；随 DATA_LOCK_FEINT_PULSE 同步。 */
    private int lastLockFeintPulseTick;
    /** 房间在被动人形受伤时挂上的通知回调；只存在于服务端内存，不参与存档。 */
    private BiConsumer<ServerPlayer, TrialHumanoid> passiveHarmedHandler;
    /** 回蓝光丝去重：同一 gameTime 只让第一只 M5 的 addMana 生效。 */
    private long lastSupportManaTick = Long.MIN_VALUE;
    /** S28：M9 受难者供能去重；与 M5 的 1.5 MP/t 通道分开，互不吞掉。 */
    private long lastSuffererManaTick = Long.MIN_VALUE;
    /** S29：M11 的限时强化 / 资源目标与回调；均只存在于服务端内存。 */
    private int scavengerBuffTicks;
    private boolean scavengerBuffed;
    private BlockPos scavengerCacheTarget;
    private BiConsumer<TrialHumanoid, Vec3> breakerSlamHandler;
    private BiConsumer<TrialHumanoid, BlockPos> scavengerConsumeHandler;
    private BiConsumer<ServerPlayer, TrialHumanoid> scavengerDoubleLootHandler;
    /** S30 M8 解析者的自适应护甲（纯服务端逻辑，DATA_ADAPT_CODE 只同步结果）。 */
    private final AdaptiveArmor adaptiveArmor = new AdaptiveArmor();
    private BossBrain.Arbiter arbiterBrain = new BossBrain.Arbiter();
    private BossBrain.Prayer prayerBrain = new BossBrain.Prayer();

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
        builder.define(DATA_LINK_A_ID, 0);
        builder.define(DATA_LINK_A_TYPE, EnemyLinks.LinkType.NONE.name());
        builder.define(DATA_LINK_B_ID, 0);
        builder.define(DATA_LINK_B_TYPE, EnemyLinks.LinkType.NONE.name());
        builder.define(DATA_LOCK_STAGE, EnemyLock.Stage.IDLE.name());
        builder.define(DATA_LOCK_PROGRESS, 0.0F);
        builder.define(DATA_LOCK_TARGET_ID, 0);
        builder.define(DATA_LOCK_DECAYING, false);
        builder.define(DATA_LOCK_DIR_X, 0.0F);
        builder.define(DATA_LOCK_DIR_Y, 0.0F);
        builder.define(DATA_LOCK_DIR_Z, 0.0F);
        builder.define(DATA_LOCK_FEINT_PULSE, 0);
        builder.define(DATA_ADAPT_CODE, 0);
        builder.define(DATA_BOSS_STATE, 0);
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

    // ---- S26.2 M5 双光丝（客户端只读这四项做几何表现）

    public int getLinkAId() {
        return this.entityData.get(DATA_LINK_A_ID);
    }

    public EnemyLinks.LinkType getLinkAType() {
        return EnemyLinks.LinkType.byName(this.entityData.get(DATA_LINK_A_TYPE));
    }

    public int getLinkBId() {
        return this.entityData.get(DATA_LINK_B_ID);
    }

    public EnemyLinks.LinkType getLinkBType() {
        return EnemyLinks.LinkType.byName(this.entityData.get(DATA_LINK_B_TYPE));
    }

    // ---- S26.2 M7 观测长弓手锁定状态（客户端只读这三项做脚下缩环预警）

    public EnemyLock.Stage getLockStage() {
        String raw = this.entityData.get(DATA_LOCK_STAGE);
        for (EnemyLock.Stage stage : EnemyLock.Stage.values()) {
            if (stage.name().equals(raw)) {
                return stage;
            }
        }
        return EnemyLock.Stage.IDLE;
    }

    public float getLockProgress() {
        return this.entityData.get(DATA_LOCK_PROGRESS);
    }

    public int getLockTargetId() {
        return this.entityData.get(DATA_LOCK_TARGET_ID);
    }

    public boolean isLockDecaying() {
        return this.entityData.get(DATA_LOCK_DECAYING);
    }

    public float getLockDirX() {
        return this.entityData.get(DATA_LOCK_DIR_X);
    }

    public float getLockDirY() {
        return this.entityData.get(DATA_LOCK_DIR_Y);
    }

    public float getLockDirZ() {
        return this.entityData.get(DATA_LOCK_DIR_Z);
    }

    /** 最近一次空弦干响的实体 tick；没有任何干响时为 0。 */
    public int getLockFeintPulseTick() {
        return this.entityData.get(DATA_LOCK_FEINT_PULSE);
    }

    /** {@link #getLockFeintPulseTick()} 的短别名，供客户端特效读取。 */
    public int getLockFeintPulse() {
        return getLockFeintPulseTick();
    }

    public boolean isGuarding() {
        return (getFlags() & FLAG_GUARDING) != 0;
    }

    public boolean isScavengerBuffed() {
        return (getFlags() & FLAG_SCAVENGER_BUFFED) != 0;
    }

    public AdaptiveArmor.DamageCategory getAdaptCategory() {
        return AdaptiveArmor.unpackCategory(this.entityData.get(DATA_ADAPT_CODE));
    }

    public int getAdaptStacks() {
        return AdaptiveArmor.unpackStacks(this.entityData.get(DATA_ADAPT_CODE));
    }

    public AdaptiveArmor adaptiveArmor() {
        return this.adaptiveArmor;
    }

    /** R6 隐藏认知机关触发时清零解析层数与滚动采样，并同步客户端读数。 */
    public void resetAdaptiveArmor() {
        this.adaptiveArmor.reset();
        syncAdaptCode();
    }

    private void syncAdaptCode() {
        this.entityData.set(DATA_ADAPT_CODE, this.adaptiveArmor.packSyncCode());
    }

    public int getBossStateCode() {
        return this.entityData.get(DATA_BOSS_STATE);
    }

    public BossBrain.Arbiter arbiterBrain() {
        return this.arbiterBrain;
    }

    public BossBrain.Prayer prayerBrain() {
        return this.prayerBrain;
    }

    public boolean isBoss() {
        return getKind().isBoss();
    }

    public BossBrain.Phase getBossPhase() {
        if (this.level() != null && this.level().isClientSide()) {
            int code = getBossStateCode();
            if (getKind() == EnemyKind.B1_ARBITER) {
                return BossBrain.Arbiter.unpackPhase(code);
            }
            if (getKind() == EnemyKind.B2_PRAYER) {
                return BossBrain.Prayer.unpackPrayerPhase(code);
            }
            return BossBrain.Phase.PHASE_1;
        }
        if (getKind() == EnemyKind.B1_ARBITER) {
            return this.arbiterBrain.phase();
        }
        if (getKind() == EnemyKind.B2_PRAYER) {
            return this.prayerBrain.phase();
        }
        return BossBrain.Phase.PHASE_1;
    }

    public BossBrain.Arbiter.Module getArbiterModule() {
        if (this.level() != null && this.level().isClientSide()) {
            return BossBrain.Arbiter.unpackModule(getBossStateCode());
        }
        return this.arbiterBrain.activeModule();
    }

    public boolean isArbiterModuleLocked(BossBrain.Arbiter.Module module) {
        if (this.level() != null && this.level().isClientSide()) {
            return BossBrain.Arbiter.unpackLocked(getBossStateCode(), module);
        }
        return this.arbiterBrain.isLocked(module);
    }

    public int getPrayerActiveNodes() {
        if (this.level() != null && this.level().isClientSide()) {
            return BossBrain.Prayer.unpackPrayerNodes(getBossStateCode());
        }
        return this.prayerBrain.activeNodes();
    }

    public boolean isPrayerMutated() {
        if (this.level() != null && this.level().isClientSide()) {
            return BossBrain.Prayer.unpackPrayerMutated(getBossStateCode());
        }
        return this.prayerBrain.isMutated();
    }

    public boolean isPrayerOverdrafting() {
        if (this.level() != null && this.level().isClientSide()) {
            return BossBrain.Prayer.unpackPrayerOverdrafting(getBossStateCode());
        }
        return this.prayerBrain.isOverdrafting();
    }

    /** B1 终端封锁成功时重置解析护甲并播放系统锁闭音，返回是否真正锁定。 */
    public boolean lockArbiterModule(BossBrain.Arbiter.Module module) {
        if (getKind() != EnemyKind.B1_ARBITER || module == null) {
            return false;
        }
        boolean locked = this.arbiterBrain.tryLockModule(module);
        if (!locked) {
            return false;
        }
        // S31 规格允许“削减 1 层或 reset”；这里整层重置，保证终端封锁立刻见得到反馈。
        this.adaptiveArmor.reset();
        syncAdaptCode();
        syncBossState();
        this.enemySound(net.minecraft.sounds.SoundEvents.BEACON_DEACTIVATE, 0.85F, 0.72F);
        return true;
    }

    private void syncBossState() {
        int code = 0;
        if (getKind() == EnemyKind.B1_ARBITER) {
            code = this.arbiterBrain.packState();
        } else if (getKind() == EnemyKind.B2_PRAYER) {
            code = this.prayerBrain.packState();
        }
        this.entityData.set(DATA_BOSS_STATE, code);
    }

    public int getScavengerBuffTicks() {
        return this.scavengerBuffTicks;
    }

    /**
     * S29 COUNTER_MELEE 构筑的“破绽期”判定：前摇预警 / 短斩预警 / 攻击冷却硬直，
     * 或明确处于这些动作姿态时都视为可反击窗口。
     */
    public boolean isPunishable() {
        if (this.isTelegraphing() || this.isSlashWindup() || this.brain.attackCooldown() > 0) {
            return true;
        }
        return switch (this.brain.pose()) {
            case HEAVY_WINDUP, HEAVY_SLAM, OPPORTUNIST_SWEEP, ARCHER_AIM,
                    ARCHER_AIM_UPRIGHT, WARDEN_SLASH, STRIKER_SIDESTEP, STRIKER_FLURRY,
                    ERODER_SLASH, HOLLOW_CLEAVE, BREAKER_SLAM, SCAVENGER_STRIKE -> true;
            default -> false;
        };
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

    /**
     * 服务端设置正面格挡位；同步 DATA_FLAGS 的 FLAG_GUARDING 立即生效，
     * 这样同一 tick 的 hurtServer 就能读到最新格挡状态。
     */
    public void setGuarding(boolean active) {
        if (this.guarding == active) {
            return;
        }
        this.guarding = active;
        int flags = getFlags();
        if (active) {
            flags |= FLAG_GUARDING;
        } else {
            flags &= ~FLAG_GUARDING;
        }
        this.entityData.set(DATA_FLAGS, (byte) flags);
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
            case M10_BREAKER -> 0.75D;
            case B1_ARBITER -> 0.90D;
            case B2_PRAYER -> 0.65D;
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

    /** 服务端 M5 光丝连接板（同包内 AI / 测试钩子用）。 */
    public EnemyLinks.Board supportLinks() {
        return this.supportLinks;
    }

    /** 服务端 M7 锁定状态机（同包内 AI 用）。 */
    public EnemyLock archerLock() {
        return this.archerLock;
    }

    /** RoomRuntime 用它接收被动人形被玩家误伤的通知（由房间统一扣理智 / 激怒）。 */
    public void setPassiveHarmedHandler(BiConsumer<ServerPlayer, TrialHumanoid> handler) {
        this.passiveHarmedHandler = handler;
    }

    // ---- S29 M10 破拆 / M11 抢夺回调

    public void setBreakerSlamHandler(BiConsumer<TrialHumanoid, Vec3> handler) {
        this.breakerSlamHandler = handler;
    }

    /** RoomRuntime 绑定的白名单落点回调（不是直接改方块的入口）。 */
    public void notifyBreakerSlam(Vec3 impactPos) {
        if (this.breakerSlamHandler != null && impactPos != null) {
            this.breakerSlamHandler.accept(this, impactPos);
        }
    }

    public void setScavengerCacheTarget(BlockPos pos) {
        this.scavengerCacheTarget = pos == null ? null : pos.immutable();
    }

    public BlockPos getScavengerCacheTarget() {
        return this.scavengerCacheTarget;
    }

    public void setScavengerConsumeHandler(BiConsumer<TrialHumanoid, BlockPos> handler) {
        this.scavengerConsumeHandler = handler;
    }

    public void notifyScavengerConsume(BlockPos cachePos) {
        if (this.scavengerConsumeHandler != null && cachePos != null) {
            this.scavengerConsumeHandler.accept(this, cachePos);
        }
    }

    public void setScavengerDoubleLootHandler(BiConsumer<ServerPlayer, TrialHumanoid> handler) {
        this.scavengerDoubleLootHandler = handler;
    }

    /**
     * M11 吃掉临时资源后的 10 秒限时强化：同步 FLAG_SCAVENGER_BUFFED、移速 ×1.25、
     * 两个强化音；重复调用刷新到满 200t 而不叠乘速度。
     */
    public void grantScavengerBuff() {
        this.scavengerBuffTicks = SCAVENGER_BUFF_TICKS;
        this.scavengerBuffed = true;
        setScavengerFlag(true);
        AttributeInstance speed = this.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.setBaseValue(EnemyProfile.of(getKind()).moveSpeed() * SCAVENGER_BUFF_SPEED_MULT);
        }
        this.enemySound(SoundEvents.AMETHYST_CLUSTER_BREAK, 0.85F, 1.25F);
        this.enemySound(SoundEvents.PLAYER_LEVELUP, 0.55F, 1.45F);
    }

    private void setScavengerFlag(boolean active) {
        int flags = getFlags();
        if (active) {
            flags |= FLAG_SCAVENGER_BUFFED;
        } else {
            flags &= ~FLAG_SCAVENGER_BUFFED;
        }
        this.entityData.set(DATA_FLAGS, (byte) flags);
    }

    /** 每 tick 在主 AI 前递减强化；归零后自动清 flag 并恢复 profile 原始移速。 */
    private void tickScavengerBuff() {
        if (this.scavengerBuffTicks <= 0) {
            return;
        }
        this.scavengerBuffTicks--;
        if (this.scavengerBuffTicks > 0) {
            return;
        }
        this.scavengerBuffTicks = 0;
        this.scavengerBuffed = false;
        setScavengerFlag(false);
        AttributeInstance speed = this.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.setBaseValue(EnemyProfile.of(getKind()).moveSpeed());
        }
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
            this.supportLinks = kind == EnemyKind.M9_SUFFERER
                    ? EnemyLinks.Board.suffererBoard() : new EnemyLinks.Board();
            this.archerLock = new EnemyLock(kind == EnemyKind.M7_EMPTY_STRING
                    ? EnemyLock.DEFAULT_CONFIG.withEmptyStringVariant(true)
                    : EnemyLock.DEFAULT_CONFIG);
            this.lockDecaying = false;
            this.lastLockFeintPulseTick = 0;
            this.lastSupportManaTick = Long.MIN_VALUE;
            this.lastSuffererManaTick = Long.MIN_VALUE;
            if (this.getHealth() > this.getMaxHealth()) {
                this.setHealth(this.getMaxHealth());
            }
            publishBrain();
            publishLinks();
            publishLock();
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
            double scaleValue = kind == EnemyKind.M10_BREAKER ? 1.26D
                    : (kind.isRelcAutomaton() ? 1.22D : 1.0D);
            if (kind == EnemyKind.B1_ARBITER) {
                scaleValue = 2.05D;
            } else if (kind == EnemyKind.B2_PRAYER) {
                scaleValue = 1.32D;
            }
            scale.setBaseValue(scaleValue);
        }
        this.hyperArmor = false;
        this.telegraphing = false;
        this.slashWindup = false;
        this.guarding = false;
        this.scavengerBuffTicks = 0;
        this.scavengerBuffed = false;
        setScavengerFlag(false);
        this.scavengerCacheTarget = null;
        this.breakerSlamHandler = null;
        this.scavengerConsumeHandler = null;
        this.scavengerDoubleLootHandler = null;
        this.adaptiveArmor.reset();
        this.entityData.set(DATA_ADAPT_CODE, 0);
        this.arbiterBrain = new BossBrain.Arbiter();
        this.prayerBrain = new BossBrain.Prayer();
        this.entityData.set(DATA_BOSS_STATE, 0);
        refreshKnockbackResistance();
        this.setItemSlot(EquipmentSlot.MAINHAND, weaponFor(kind));
        this.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        if (kind == EnemyKind.M3_STRIKER) {
            this.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.IRON_SWORD));
        }
    }

    /** 拟态体初始显示名：未显形前分别伪装成静默病患 / 观测长弓手，不靠头顶名牌提前剧透。 */
    public static Component initialDisplayName(EnemyKind kind) {
        EnemyKind shown = EnemyProfile.displayKind(kind);
        return Component.translatable("entity.ew.trial_humanoid." + shown.id());
    }

    /** 伪装清醒体暴走显形：瞬间抽出隐藏铁剑，并将头顶名牌切回真名。 */
    public void revealDisguise() {
        if (this.level().isClientSide() || getKind() != EnemyKind.M1_DISGUISED) {
            return;
        }
        if (this.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()) {
            this.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        }
        this.setCustomName(Component.translatable("entity.ew.trial_humanoid." + EnemyKind.M1_DISGUISED.id()));
    }

    public static ItemStack weaponFor(EnemyKind kind) {
        return switch (kind) {
            case M1_FERAL -> ItemStack.EMPTY;
            // 未暴走前空手藏刃，外观与静默病患高度一致；暴走时经 revealDisguise() 拔剑。
            case M1_DISGUISED -> ItemStack.EMPTY;
            case M2_HEAVY, M2_OPPORTUNIST -> new ItemStack(Items.NETHERITE_SWORD);
            case M4_CASTER, M4_OVERDRAFT -> new ItemStack(EWMod.APPRENTICE_STAFF.get());
            case M5_SUPPORT -> new ItemStack(Items.ENCHANTED_BOOK);
            case M7_ARCHER, M7_EMPTY_STRING -> new ItemStack(Items.BOW);
            case M13_WARDEN, M3_STRIKER -> new ItemStack(Items.IRON_SWORD);
            case PASSIVE_PATIENT -> ItemStack.EMPTY;
            case M6_ERODER, M6_HOLLOW -> new ItemStack(Items.IRON_HOE);
            case M9_SUFFERER -> ItemStack.EMPTY;
            case M10_BREAKER -> new ItemStack(Items.NETHERITE_AXE);
            case M11_SCAVENGER -> new ItemStack(Items.GOLDEN_SWORD);
            case M8_ANALYZER -> new ItemStack(Items.AMETHYST_SHARD);
            case B1_ARBITER -> new ItemStack(Items.NETHERITE_SWORD);
            case B2_PRAYER -> ItemStack.EMPTY;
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
        if (this.getKind() == EnemyKind.M1_FERAL || this.getKind() == EnemyKind.B2_PRAYER
                || this.mutated) {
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

    /**
     * S31 B2 原地原子异化：绝不 setKind、绝不改最大血量/回血，只把自身 mutated 与 FLAG_MUTATED
     * 置位；之后复用 selectFeralTarget，连场上己方信徒一起劈砍。
     */
    public boolean mutatePrayerInPlace() {
        if (this.level().isClientSide() || getKind() != EnemyKind.B2_PRAYER || this.mutated) {
            return false;
        }
        if (!this.prayerBrain.isMutated() && !this.prayerBrain.applyMutationOnce()) {
            return false;
        }
        this.mutated = true;
        this.setHyperArmor(false);
        this.setTelegraphing(false);
        this.setSlashWindup(false);
        this.brain.forcePose(CombatPose.PRAYER_FERAL_RAMPAGE);
        this.brain.setAttackCooldown(0);
        this.getNavigation().stop();
        this.enemySound(SoundEvents.GLASS_BREAK, 1.0F, 0.72F);
        this.enemySound(SoundEvents.WARDEN_SONIC_BOOM, 0.92F, 0.62F);
        if (this.level() instanceof ServerLevel server) {
            selectFeralTarget(server);
            server.sendParticles(new DustParticleOptions(0xD8C8FF, 2.0F),
                    this.getX(), this.getY() + 1.2D, this.getZ(), 44, 0.5D, 0.7D, 0.5D, 0.04D);
        }
        syncBossState();
        publishBrain();
        return true;
    }

    // ------------------------------------------------------------ 受伤 / 死亡

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        // 服务端权威护盾减伤：同一目标无论挂了几条金白丝，每次受击只乘一次 0.75。
        boolean shielded = EnemyLinkService.isShielded(level, this.getId());
        float effective = EnemyLinkService.reduceDamage(amount, shielded);
        EnemyKind kind = getKind();
        if (kind == EnemyKind.M8_ANALYZER) {
            AdaptiveArmor.DamageCategory category = classifyDamage(source);
            effective = (float) this.adaptiveArmor.recordAndScaleDamage(
                    this.tickCount, category, effective);
            syncAdaptCode();
        } else if (kind == EnemyKind.B1_ARBITER
                && this.arbiterBrain.phase() != BossBrain.Phase.PHASE_1) {
            // S31 B1：仅 P2/P3 启用解析护甲，25%/层、20t 冷却、3 层 = 75%（当前 AdaptiveArmor 冻结值）。
            AdaptiveArmor.DamageCategory category = classifyDamage(source);
            effective = (float) this.adaptiveArmor.recordAndScaleDamage(
                    this.tickCount, category, effective);
            syncAdaptCode();
            syncBossState();
        }
        boolean guardBlocked = kind == EnemyKind.M13_WARDEN
                && isGuarding()
                && this.brain.pose() == CombatPose.WARDEN_GUARD
                && blockedFromFront(source);
        if (guardBlocked) {
            effective *= WARDEN_GUARD_DAMAGE_MULTIPLIER;
        }
        boolean hurt = super.hurtServer(level, source, effective);
        if (!hurt) {
            return false;
        }
        if (guardBlocked) {
            this.playSound(SoundEvents.SHIELD_BLOCK.value(), 0.85F, 1.0F);
        }
        if (kind == EnemyKind.M3_STRIKER
                && (this.brain.pose() == CombatPose.STRIKER_SIDESTEP
                || this.brain.pose() == CombatPose.STRIKER_FLURRY)) {
            // 速袭体无霸体、0 击退抗性：任意命中 / 击退都立即打断侧滑或二连，并进入喘息。
            this.brain.forcePose(CombatPose.IDLE);
            this.brain.setAttackCooldown(EnemyProfile.of(kind).cooldownTicks());
            this.getNavigation().stop();
            this.setSlashWindup(false);
        }
        if (kind == EnemyKind.PASSIVE_PATIENT) {
            // 被动人形绝不主动仇恨；扣理智 / 激怒由回调交给房间结算，避免多段伤害重复重罚。
            this.setTarget(null);
            if (source.getEntity() instanceof ServerPlayer attacker
                    && this.passiveHarmedHandler != null) {
                this.passiveHarmedHandler.accept(attacker, this);
            }
            return true;
        }
        if (kind == EnemyKind.M5_SUPPORT) {
            // 辅策体被近身攻击命中：立刻断开全部光丝并进入 40 tick 恢复冷却。
            breakSupportLinks(level);
        }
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
        if (kind != EnemyKind.M1_FERAL && kind != EnemyKind.PASSIVE_PATIENT
                && this.getTarget() == null
                && source.getEntity() instanceof Player attacker && attacker.isAlive()) {
            this.setTarget(attacker);
        }
        return true;
    }

    /**
     * S30 M8 伤害分类：SpellBolt / MAGIC / INDIRECT_MAGIC → MAGIC；
     * AbstractArrow / Projectile → RANGED；其余直伤 → MELEE。
     */
    private static AdaptiveArmor.DamageCategory classifyDamage(DamageSource source) {
        if (source.getDirectEntity() instanceof SpellBolt
                || source.is(DamageTypes.MAGIC)
                || source.is(DamageTypes.INDIRECT_MAGIC)) {
            return AdaptiveArmor.DamageCategory.MAGIC;
        }
        if (source.getDirectEntity() instanceof AbstractArrow
                || source.getDirectEntity() instanceof Projectile) {
            return AdaptiveArmor.DamageCategory.RANGED;
        }
        return AdaptiveArmor.DamageCategory.MELEE;
    }

    /**
     * 物理攻击是否来自正面格挡扇区：近战直接实体或箭矢命中点必须在正面，
     * 纯法术 / 环境伤害不享受格挡。
     */
    private boolean blockedFromFront(DamageSource source) {
        var direct = source.getDirectEntity();
        if (!(direct instanceof LivingEntity) && !(direct instanceof AbstractArrow)) {
            return false;
        }
        return EnemyGoals.inFront(this, direct.getX(), direct.getZ(),
                WARDEN_GUARD_HALF_ANGLE_DEG);
    }

    /** M5 受击打断：清空连接、撤销目标身上的护盾名册、同步给客户端并进入 40 tick 冷却。 */
    private void breakSupportLinks(ServerLevel level) {
        List<EnemyLinks.Link> before = this.supportLinks.links();
        this.supportLinks.onDamaged();
        for (EnemyLinks.Link link : before) {
            if (link.type() == EnemyLinks.LinkType.SHIELD) {
                EnemyLinkService.clearShield(level, link.entityId());
            }
        }
        publishLinks();
        this.enemySound(SoundEvents.GLASS_BREAK, 0.55F, 1.35F);
    }

    // ------------------------------------------------------------ AI 钩子

    @Override
    protected void customServerAiStep(ServerLevel level) {
        tickScavengerBuff();
        this.adaptiveArmor.tick(this.tickCount);
        syncAdaptCode();
        super.customServerAiStep(level);
        this.brain.tick();
        tickBossBrains(level);
        retarget(level);
        ambientEffects(level);
        tickKindAbilities(level);
        publishBrain();
    }

    private void tickBossBrains(ServerLevel level) {
        EnemyKind kind = getKind();
        double ratio = this.getMaxHealth() <= 0.0F ? 0.0D
                : this.getHealth() / (double) this.getMaxHealth();
        if (kind == EnemyKind.B1_ARBITER) {
            this.arbiterBrain.tick(ratio);
            syncBossState();
        } else if (kind == EnemyKind.B2_PRAYER) {
            this.prayerBrain.tick(ratio, this.vitals.mana(), this.vitals.sanity());
            syncBossState();
            if (this.prayerBrain.isMutated() && !this.mutated) {
                mutatePrayerInPlace();
            }
        }
    }

    // ------------------------------------------------------------ S26.2 M5 / M7 服务端能力

    private void tickKindAbilities(ServerLevel level) {
        EnemyKind kind = getKind();
        if (kind == EnemyKind.M5_SUPPORT) {
            brain.setPose(CombatPose.SUPPORT_CHANT);
            tickSupportLinks(level);
        } else if (kind == EnemyKind.M7_ARCHER || kind == EnemyKind.M7_EMPTY_STRING) {
            tickArcherLock(level);
        } else if (kind == EnemyKind.M9_SUFFERER) {
            tickSuffererLinks(level);
        } else if (kind == EnemyKind.M8_ANALYZER) {
            this.vitals.addMana(EnemyProfile.of(kind).manaRegenPerTick());
        } else if (kind == EnemyKind.B1_ARBITER) {
            tickArbiterBowLock(level);
        }
    }

    /**
     * M5 圣典辅策体：每 tick 扫描附近同族试手怪，把候选喂给纯逻辑
     * {@link EnemyLinks.Board}（由它裁定资格 / 12 格 / 遮挡 12 tick / 受击 40 tick 冷却），
     * 然后按连接结果结算服务端效果并同步四个光丝字段。
     */
    private void tickSupportLinks(ServerLevel level) {
        List<EnemyLinks.Candidate> candidates = new ArrayList<>();
        for (TrialHumanoid other : level.getEntitiesOfClass(TrialHumanoid.class,
                this.getBoundingBox().inflate(EnemyLinks.MAX_DISTANCE + 4.0D), this::isFeralCandidate)) {
            if (other == this) {
                continue;
            }
            EnemyKind otherKind = other.getKind();
            double distance = Math.sqrt(this.distanceToSqr(other));
            candidates.add(new EnemyLinks.Candidate(other.getId(), otherKind, distance,
                    this.hasLineOfSight(other), EnemyProfile.of(otherKind).manaMax(),
                    other.isMutated()));
        }
        // 记住上一 tick 的护盾目标：若本 tick 因超距 / 遮挡 12 tick / 资格失效而断线，
        // 立刻撤销服务端名册，不等 TTL 过期（「超距立即断线」连减伤也立即失效）。
        List<Integer> previousShieldIds = new ArrayList<>(2);
        for (EnemyLinks.Link old : this.supportLinks.links()) {
            if (old.type() == EnemyLinks.LinkType.SHIELD) {
                previousShieldIds.add(old.entityId());
            }
        }
        this.supportLinks.tick(candidates);
        for (int oldId : previousShieldIds) {
            boolean stillShielded = false;
            for (EnemyLinks.Link now : this.supportLinks.links()) {
                if (now.entityId() == oldId && now.type() == EnemyLinks.LinkType.SHIELD) {
                    stillShielded = true;
                    break;
                }
            }
            if (!stillShielded) {
                EnemyLinkService.clearShield(level, oldId);
            }
        }

        long now = level.getGameTime();
        for (EnemyLinks.Link link : this.supportLinks.links()) {
            if (!(level.getEntity(link.entityId()) instanceof TrialHumanoid target)) {
                continue;
            }
            if (link.type() == EnemyLinks.LinkType.MANA) {
                // 只走正常 vitals.addMana：延缓 M4_OVERDRAFT 的异化，不硬写异化发数。
                target.receiveSupportMana(now, EnemyLinks.MANA_PER_TICK);
            } else if (link.type() == EnemyLinks.LinkType.SHIELD) {
                EnemyLinkService.markShield(level, target.getId(), now);
            }
        }
        publishLinks();
    }

    /**
     * 回蓝光丝的服务端结算入口（同一 gameTime 仅一只 M5 生效，杜绝叠加）。
     * 内部只调用 {@link EnemyVitals#addMana(double)}；manaMax &lt;= 0 的 Relc 人造人是天然空操作。
     */
    public void receiveSupportMana(long gameTime, double amount) {
        if (this.vitals.manaMax() <= 0.0D) {
            return;
        }
        if (this.lastSupportManaTick == gameTime) {
            return;
        }
        this.lastSupportManaTick = gameTime;
        this.vitals.addMana(amount);
    }

    /**
     * S28 M9 受难者的单束供能采样：只找 14 格内、有视线、manaEligible 的 M4 施法体，
     * 经 suffererBoard（maxLinks=1 / 禁盾）裁定后立即 +2.5 MP/t。
     * 与 M5 共用 A 槽同步字段，零新增同步字段。
     */
    private void tickSuffererLinks(ServerLevel level) {
        List<EnemyLinks.Candidate> candidates = new ArrayList<>();
        for (TrialHumanoid other : level.getEntitiesOfClass(TrialHumanoid.class,
                this.getBoundingBox().inflate(EnemyLinks.SUFFERER_MAX_DISTANCE + 4.0D),
                this::isFeralCandidate)) {
            if (other == this) {
                continue;
            }
            EnemyKind otherKind = other.getKind();
            candidates.add(new EnemyLinks.Candidate(other.getId(), otherKind,
                    Math.sqrt(this.distanceToSqr(other)), this.hasLineOfSight(other),
                    EnemyProfile.of(otherKind).manaMax(), other.isMutated()));
        }
        this.supportLinks.tick(candidates);
        int manaLinkCount = 0;
        for (EnemyLinks.Link link : this.supportLinks.links()) {
            if (link.type() == EnemyLinks.LinkType.MANA) {
                manaLinkCount++;
            }
        }
        double grant = EnemyLinks.suffererManaPerTick(manaLinkCount);
        long now = level.getGameTime();
        for (EnemyLinks.Link link : this.supportLinks.links()) {
            if (link.type() != EnemyLinks.LinkType.MANA) {
                continue;
            }
            if (level.getEntity(link.entityId()) instanceof TrialHumanoid target) {
                target.receiveSuffererMana(now, grant);
            }
        }
        publishLinks();
    }

    /** M9 专用的 +2.5 MP/t 通道，与 M5 回蓝去重互不影响。 */
    public void receiveSuffererMana(long gameTime, double amount) {
        if (this.vitals.manaMax() <= 0.0D || amount <= 0.0D) {
            return;
        }
        if (this.lastSuffererManaTick == gameTime) {
            return;
        }
        this.lastSuffererManaTick = gameTime;
        this.vitals.addMana(amount);
    }

    /**
     * S28 M9 断链反噬（由 M9 的 die 或单测调用）：抽干 MP → -35 理智 → 播玻璃 /
     * 重生锚枯竭音 → 理智归零时原地 mutateToFeralInPlace（绝不 setKind，保血量比例）。
     *
     * @return true = 本次反噬把目标理智打空并触发了原地异化
     */
    public boolean applySuffererBacklash() {
        if (this.isMutated()) {
            return false;
        }
        this.vitals.drainMana(this.vitals.mana());
        boolean collapsed = this.vitals.applyBacklashSanityLoss(
                EnemyLinks.SUFFERER_BACKLASH_SANITY_LOSS);
        this.enemySound(SoundEvents.GLASS_BREAK, 0.9F, 0.78F);
        this.enemySound(SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), 0.85F, 0.65F);
        if (collapsed) {
            this.mutateToFeralInPlace();
        }
        publishBrain();
        return collapsed;
    }

    @Override
    public void die(DamageSource source) {
        if (!this.level().isClientSide() && this.getKind() == EnemyKind.M9_SUFFERER) {
            EnemyLinks.Link link = this.supportLinks.linkA();
            if (link != null && link.type() == EnemyLinks.LinkType.MANA
                    && this.level().getEntity(link.entityId()) instanceof TrialHumanoid target
                    && target.isAlive() && !target.isMutated()) {
                target.applySuffererBacklash();
            }
        } else if (!this.level().isClientSide() && this.getKind() == EnemyKind.M11_SCAVENGER
                && this.isScavengerBuffed()
                && source.getEntity() instanceof ServerPlayer killer
                && this.scavengerDoubleLootHandler != null) {
            this.scavengerDoubleLootHandler.accept(killer, this);
        }
        super.die(source);
    }

    /**
     * M7 / 空弦共用的服务端锁定推进。真 M7 用 5/18/6/24；空弦首轮假锁只演奏干响，
     * 二段快真锁才允许生成物理箭矢。真正的干响 / 箭矢处理都在这里，不在客户端。
     */
    /** B1 长弓模块：只在当前模块为 BOW 时推进既有 EnemyLock 双拍锁定并射物理长箭。 */
    private void tickArbiterBowLock(ServerLevel level) {
        if (getKind() != EnemyKind.B1_ARBITER
                || this.arbiterBrain.activeModule() != BossBrain.Arbiter.Module.BOW) {
            if (this.archerLock.stage() != EnemyLock.Stage.IDLE) {
                this.archerLock.reset();
                this.lockDecaying = false;
                publishLock();
            }
            return;
        }
        tickArcherLock(level);
    }

    private void tickArcherLock(ServerLevel level) {
        LivingEntity target = this.getTarget();
        if (target == null || !target.isAlive()) {
            this.archerLock.tick(0, 0.0D, false, false, 0.0D, 0.0D, 0.0D);
            this.lockDecaying = false;
            brain.setPose(CombatPose.IDLE);
            publishLock();
            return;
        }
        EnemyLock.Stage prevStage = this.archerLock.stage();
        double distance = Math.sqrt(this.distanceToSqr(target));
        Vec3 eye = this.getEyePosition();
        Vec3 aim = target.getEyePosition();
        boolean hasLos = this.hasLineOfSight(target);
        boolean retreat = distance < this.archerLock.config().retreatDistance();
        this.archerLock.tick(target.getId(), distance, hasLos, retreat,
                aim.x - eye.x, aim.y - eye.y, aim.z - eye.z);
        EnemyLock.Stage nextStage = this.archerLock.stage();
        this.lockDecaying = !hasLos
                && (nextStage == EnemyLock.Stage.DETECT || nextStage == EnemyLock.Stage.LOCKING);

        // 进入 CONFIRMED 瞬间：在目标耳边播放清脆的满弦锁定提示音，提醒立刻横移或进掩体。
        if (prevStage != EnemyLock.Stage.CONFIRMED && nextStage == EnemyLock.Stage.CONFIRMED) {
            level.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.CROSSBOW_LOADING_END.value(), SoundSource.HOSTILE, 0.80F, 1.45F);
            level.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.HOSTILE, 0.42F, 1.75F);
        }
        // 因躲入掩体双倍衰减而彻底脱锁：给玩家一声清脆的低音「脱锁成功」反馈。
        if ((prevStage == EnemyLock.Stage.DETECT || prevStage == EnemyLock.Stage.LOCKING)
                && nextStage == EnemyLock.Stage.IDLE && !hasLos) {
            level.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.55F, 0.55F);
        }

        EnemyLock.Shot shot = this.archerLock.takeShot();
        if (shot != null && shot.feint()) {
            // 首轮假锁：绝不生成 Arrow，只给低音空弦干响，并记录最近一次干响 tick 供客户端瞬闪。
            this.lastLockFeintPulseTick = this.tickCount;
            this.entityData.set(DATA_LOCK_FEINT_PULSE, this.lastLockFeintPulseTick);
            level.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.CROSSBOW_QUICK_CHARGE_1.value(), SoundSource.HOSTILE, 0.75F, 0.55F);
            this.enemySound(SoundEvents.ARROW_HIT_PLAYER, 0.58F, 0.55F);
        } else if (shot != null && !shot.blocked()) {
            // 二段真锁 / 普通 M7：被掩体挡住时绝不生成箭矢（不穿墙 / 不魔法追踪）。
            fireLockedArrow(level, shot);
        } else if (shot != null) {
            // 确认期最后瞬间躲进掩体挡住箭路：同样给一声闷响反馈。
            this.enemySound(SoundEvents.ARROW_SHOOT, 0.45F, 0.65F);
        }
        CombatPose aimingPose = getKind() == EnemyKind.B1_ARBITER
                ? CombatPose.ARBITER_BOW_LOCK
                : (getKind() == EnemyKind.M7_EMPTY_STRING
                ? CombatPose.ARCHER_AIM_UPRIGHT : CombatPose.ARCHER_AIM);
        this.brain.setPose(this.archerLock.isAiming() ? aimingPose : CombatPose.IDLE);
        publishLock();
    }

    private void fireLockedArrow(ServerLevel server, EnemyLock.Shot shot) {
        ItemStack weapon = this.getMainHandItem();
        if (weapon.isEmpty() || getKind() == EnemyKind.B1_ARBITER) {
            weapon = new ItemStack(Items.BOW);
        }
        Arrow arrow = new Arrow(server, this, new ItemStack(Items.ARROW), weapon);
        Vec3 eye = this.getEyePosition();
        arrow.setPos(eye.x + shot.dirX() * 0.6D, eye.y + shot.dirY() * 0.6D - 0.1D,
                eye.z + shot.dirZ() * 0.6D);
        // 原版 Arrow 命中公式 = ceil(速度 × baseDamage)：2.6 × (8 / 2.6) = 8。
        arrow.setBaseDamage(ARROW_DAMAGE / ARROW_SPEED);
        arrow.setCritArrow(false);
        arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
        arrow.shoot(shot.dirX(), shot.dirY(), shot.dirZ(), (float) ARROW_SPEED, 0.0F);
        server.addFreshEntity(arrow);
        this.swing(InteractionHand.MAIN_HAND);
        this.enemySound(SoundEvents.ARROW_SHOOT, 0.9F, 0.95F);
    }

    /**
     * 每 6 tick（或旧目标失效时）重选目标。
     *
     * <p>非 FERAL 只找玩家；FERAL 找「所有非自身活体」，评分交给
     * {@link EnemyBrain#selectFeralTarget(List)}。
     */
    private void retarget(ServerLevel level) {
        if (getKind() == EnemyKind.PASSIVE_PATIENT) {
            this.setTarget(null);
            return;
        }
        if (this.tickCount % 6 != 0) {
            LivingEntity current = this.getTarget();
            if (current != null && current.isAlive()) {
                return;
            }
        }
        if (getKind() == EnemyKind.M1_FERAL
                || (getKind() == EnemyKind.B2_PRAYER && this.mutated)) {
            selectFeralTarget(level);
        } else {
            selectNearestPlayer(level);
        }
    }

    private void selectNearestPlayer(ServerLevel level) {
        if (getKind() == EnemyKind.PASSIVE_PATIENT) {
            this.setTarget(null);
            return;
        }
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
            case M2_HEAVY -> 38;           // 允许头部略先于沉重躯干看向目标，避免整个人僵硬转盘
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
        boolean purpleTier = overdraft || getKind() == EnemyKind.M8_ANALYZER
                || getKind() == EnemyKind.B2_PRAYER;
        SpellBolt bolt = new SpellBolt(server, this,
                new ItemStack(purpleTier ? Items.AMETHYST_SHARD : Items.BLUE_ICE));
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
        EWSounds.play(server, this.position(), EWSounds.RELEASE_SMALL,
                getKind() == EnemyKind.M8_ANALYZER ? 1.15F : (overdraft ? 1.05F : 1.3F));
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
        if (this.guarding) {
            flags |= FLAG_GUARDING;
        }
        if (this.scavengerBuffed) {
            flags |= FLAG_SCAVENGER_BUFFED;
        }
        this.entityData.set(DATA_FLAGS, (byte) flags);
        LivingEntity target = this.getTarget();
        this.entityData.set(DATA_TARGET_ID, target == null ? 0 : target.getId());
    }

    /** 只把 M5 的两条连接（id + 类型）同步给客户端；客户端只读这些值画光丝。 */
    private void publishLinks() {
        EnemyLinks.Link a = this.supportLinks.linkA();
        EnemyLinks.Link b = this.supportLinks.linkB();
        this.entityData.set(DATA_LINK_A_ID, a == null ? 0 : a.entityId());
        this.entityData.set(DATA_LINK_A_TYPE, a == null ? EnemyLinks.LinkType.NONE.name() : a.type().name());
        this.entityData.set(DATA_LINK_B_ID, b == null ? 0 : b.entityId());
        this.entityData.set(DATA_LINK_B_TYPE, b == null ? EnemyLinks.LinkType.NONE.name() : b.type().name());
    }

    /** 把 M7 的锁定阶段 / 进度 / 目标 id / 掩体衰减态 / 固定方向同步给客户端。 */
    private void publishLock() {
        this.entityData.set(DATA_LOCK_STAGE, this.archerLock.stage().name());
        this.entityData.set(DATA_LOCK_PROGRESS, this.archerLock.progress01());
        this.entityData.set(DATA_LOCK_TARGET_ID, this.archerLock.targetId());
        this.entityData.set(DATA_LOCK_DECAYING, this.lockDecaying);
        this.entityData.set(DATA_LOCK_DIR_X, (float) this.archerLock.fixedDirX());
        this.entityData.set(DATA_LOCK_DIR_Y, (float) this.archerLock.fixedDirY());
        this.entityData.set(DATA_LOCK_DIR_Z, (float) this.archerLock.fixedDirZ());
        this.entityData.set(DATA_LOCK_FEINT_PULSE, this.lastLockFeintPulseTick);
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
        if (kind == EnemyKind.B2_PRAYER && this.mutated) {
            this.prayerBrain.applyMutationOnce();
        }
        this.vitals.restore(input.getFloatOr("EWMana", (float) this.vitals.mana()),
                input.getFloatOr("EWSanity", (float) this.vitals.sanity()),
                this.mutated || kind == EnemyKind.M1_FERAL);
        this.brain.restore(CombatPose.byName(input.getStringOr("EWPose", CombatPose.IDLE.name())),
                input.getIntOr("EWPoseTicks", 0),
                input.getIntOr("EWAttackCooldown", 0),
                input.getIntOr("EWSweepCooldown", 0),
                input.getBooleanOr("EWEnraged", this.brain.isEnraged()),
                input.getBooleanOr("EWProvoked", false));
        if (kind == EnemyKind.M1_DISGUISED && this.brain.isEnraged()) {
            revealDisguise();
        }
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
