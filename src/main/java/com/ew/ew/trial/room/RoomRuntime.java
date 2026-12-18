package com.ew.ew.trial.room;

import com.ew.ew.enemy.EnemyProfile;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.BossBrain;
import com.ew.ew.enemy.TrialHumanoid;
import com.ew.ew.net.RoomDevicesPayload;
import com.ew.ew.player.PlayerStats;
import com.ew.ew.registry.EWEntities;
import com.ew.ew.trial.RunEventState;
import com.ew.ew.trial.RunEventState.EventKind;
import com.ew.ew.trial.RunBuildState;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * S26.3 服务端房间生命周期（试炼正式流程与 {@code /ew debug room} 共用同一个类）。
 *
 * <p>职责边界：
 * <ul>
 *   <li>按 {@link RoomPlan} 的冻结锚点生成 {@link TrialHumanoid}（标签 {@code ew_trial}）并托管 wave；</li>
 *   <li>每 tick 推进 {@link RoomDevices}，把 {@link RoomDevices.Events} 翻译成**真实**效果：
 *       R2 HOLD → {@code vitals().addMana(1.5)}（绝不直接碰理智 / 异化）；
 *       TRANSFER → {@code PlayerStats.addMana}；
 *       DESTROYED 当 tick → 对每只还活着的敌人
 *       {@code vitals().restore(0, vitals().sanity(), vitals().isMutated())} 一次性清零当前 MP，
 *       理智与异化标记原样保留；</li>
 *   <li>消费 M12 伏击事件并**立即**把新刷出的敌怪纳入 wave；</li>
 *   <li>R1 两处观测装置全 DISABLED 时：先把遭遇置为已通关，再安全 discard 残余敌人并清空 wave，
 *       返回且只返回一次 {@link Outcome#CLEARED}——不会触发 Trials 的「敌人异常离场」判负；</li>
 *   <li>把 {@link RoomDevicesPayload} 同步给房内玩家；处理玩家右键与 C2S 动作包。</li>
 * </ul>
 *
 * <p>本类只依赖服务端 Minecraft 类；{@code com.ew.ew.trial.room} 包整体零客户端引用。
 */
public final class RoomRuntime {

    /** 试炼敌怪标签：Trials 的旧清场逻辑也认这个标签。 */
    public static final String TRIAL_TAG = "ew_trial";

    /** C2S 动作包允许的最远交互距离（格）；右键路径本身受原版方块交互距离限制。 */
    public static final double MAX_ACTION_RANGE = 6.0D;
    /** S27：误伤被动人形每次扣攻击者 8.0 理智。 */
    public static final double PASSIVE_HURT_SANITY_PENALTY = 8.0D;
    /** S27：同一攻击者连续误伤被动人形的结算冷却（tick）。 */
    public static final int PASSIVE_HURT_COOLDOWN_TICKS = 40;
    /** S27：误伤被动人形时，激怒该半径内尚未暴走的 M1_DISGUISED。 */
    public static final double PASSIVE_AGGRO_RADIUS = 16.0D;
    /** S29 强化 M11 被玩家击杀的额外奖励。 */
    public static final double SCAVENGER_DOUBLE_MANA = 40.0D;
    public static final float SCAVENGER_DOUBLE_HEALTH = 6.0F;
    public static final double SCAVENGER_DOUBLE_SANITY = 12.0D;

    /** 房间结果。{@code CLEARED} 只在状态跃迁的那一次 tick 返回（保证只触发一次 clear 信号）。 */
    public enum Outcome {
        ONGOING,
        CLEARED,
        FAILED
    }

    /** 可选回调（Trials / 调试共用）；状态查询始终可用，不依赖是否注册监听者。 */
    public interface Listener {
        default void onCleared(RoomRuntime room) {
        }

        default void onFailed(RoomRuntime room, String reason) {
        }
    }

    private final ServerLevel level;
    private final RoomPlan.Spec spec;
    private final ServerPlayer owner;
    private final RoomDevices devices;
    private final List<Mob> wave = new ArrayList<>();
    /** S27：被动人形单独托管，绝不进入 wave / 敌对存活数 / 清场阻塞判断。 */
    private final List<Mob> passives = new ArrayList<>();
    /** 同一攻击者在冷却窗口内只扣一次理智，防多段 AOE / 连击重复惩罚。 */
    private final Map<Integer, Long> lastPassivePenaltyTick = new HashMap<>();
    /** 试炼当前房间进度 0..1（ENTRY=0 / 后续按 (room-1)/(LAST-1) 线性）；调试房默认 0。 */
    private double actProgress01;
    /** 事件房抉择 / 跨房修正（正式试炼与调试房各自注入，纯状态机随房间存活）。 */
    private RunEventState eventState;
    /** LAST_CAST 选 A 后，半血伏击者未击杀前为 true。 */
    private boolean eventAmbushPending;
    private RunEventState.AmbushKind eventAmbushKind = RunEventState.AmbushKind.NONE;
    private int r5ErosionTicks;
    /** S29 玩家构筑状态（正式由 Trials 持有；调试房由 debugBuildState 注入）。 */
    private RunBuildState buildState;
    /** 可选测试 / 外部升级回调；仅在未注入 RunBuildState 时兜底。 */
    private Consumer<ServerPlayer> buildUpgradeHandler;
    /** S31 B2 终局判定：Boss 死亡当 tick 锁死路线；B1 保持 PENDING。 */
    private BossBrain.Prayer.EndingRoute bossEnding = BossBrain.Prayer.EndingRoute.PENDING;
    private double bossEndingSanity;
    private int bossEndingNodes;
    /** S31 B2 信徒召唤：整场最多 2 只，P1/P2 周期性补足；异化后停止。 */
    private int bossAcolytesSpawned;
    private int bossSummonCooldown = 80;

    private Outcome outcome = Outcome.ONGOING;
    private boolean cleared;
    private boolean stopped;
    private boolean spawned;
    private boolean allowPostClearInteract;
    private List<RoomDevices.DeviceView> lastViews = List.of();
    private int syncCounter;
    private Listener listener;

    private final RoomDevices.TickInput probe = new RoomDevices.TickInput() {
        @Override
        public double channelDistance(int deviceId, int playerId) {
            RoomDevices.DeviceView view = devices.view(deviceId);
            if (view == null || !(level.getEntity(playerId) instanceof ServerPlayer player)) {
                return Double.NaN;
            }
            if (!player.isAlive() || player.isSpectator() || player.level() != level) {
                return Double.NaN;
            }
            return Math.sqrt(player.distanceToSqr(view.x() + 0.5D, view.y() + 0.5D, view.z() + 0.5D));
        }

        @Override
        public double nearestEnemyDistance(int deviceId) {
            RoomDevices.DeviceView view = devices.view(deviceId);
            if (view == null) {
                return Double.POSITIVE_INFINITY;
            }
            double cx = view.x() + 0.5D;
            double cy = view.y() + 0.5D;
            double cz = view.z() + 0.5D;
            double best = Double.POSITIVE_INFINITY;
            for (Mob mob : wave) {
                if (!mob.isAlive()) {
                    continue;
                }
                best = Math.min(best, Math.sqrt(mob.distanceToSqr(cx, cy, cz)));
            }
            return best;
        }
    };

    private RoomRuntime(ServerLevel level, RoomPlan.Spec spec, ServerPlayer owner) {
        this(level, spec, owner, RoomDevices.create(spec));
    }

    private RoomRuntime(ServerLevel level, RoomPlan.Spec spec, ServerPlayer owner,
                        RoomDevices devices) {
        this.level = Objects.requireNonNull(level, "level");
        this.spec = Objects.requireNonNull(spec, "spec");
        this.owner = owner;
        this.devices = Objects.requireNonNull(devices, "devices");
    }

    /** 建立一台房间运行时（状态机初始布局由 {@link RoomPlan.Spec} 的 seed 决定）。 */
    public static RoomRuntime create(ServerLevel level, RoomPlan.Spec spec, ServerPlayer owner) {
        return new RoomRuntime(level, spec, owner);
    }

    /**
     * S28 事件房工厂：RoomKind 显式 EVENT_CHAMBER（不改 TrialRun），设备选项按 kind 生成。
     */
    public static RoomRuntime createEvent(ServerLevel level, long seed, ServerPlayer owner,
                                          EventKind kind, RunEventState state) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(state, "state");
        RoomPlan.Spec spec = RoomPlan.eventSpec(seed);
        RoomRuntime runtime = new RoomRuntime(level, spec, owner, RoomDevices.event(kind));
        runtime.eventState = state;
        state.startEvent(kind);
        return runtime;
    }

    // ------------------------------------------------------------ 只读状态

    public ServerLevel level() {
        return level;
    }

    public RoomPlan.Spec spec() {
        return spec;
    }

    public RoomPlan.RoomKind kind() {
        return spec.kind();
    }

    /** 状态机本体（服务端权威）。客户端永远读不到这个对象，只拿 {@link RoomDevicesPayload}。 */
    public RoomDevices devices() {
        return devices;
    }

    public List<Mob> wave() {
        return java.util.Collections.unmodifiableList(wave);
    }

    /** R3 的两名被动人形；只读视图，不计入敌对 wave。 */
    public List<Mob> passives() {
        return java.util.Collections.unmodifiableList(passives);
    }

    public boolean cleared() {
        return cleared;
    }

    public Outcome outcome() {
        return outcome;
    }

    public boolean stopped() {
        return stopped;
    }

    public boolean ownsMob(Entity entity) {
        return entity instanceof Mob mob && wave.contains(mob);
    }

    /** 是否为该房间独立托管的被动人形（不影响 ownsMob 的敌对归属语义）。 */
    public boolean ownsPassive(Entity entity) {
        return entity instanceof Mob mob && passives.contains(mob);
    }

    public boolean ownedBy(ServerPlayer player) {
        return player != null && owner != null && owner.getUUID().equals(player.getUUID());
    }

    /** 注入跨房事件状态（正式由 Trials 持有，调试由 TrialDebug.debugEventState 持有）。 */
    public void setEventState(RunEventState state) {
        this.eventState = state;
    }

    public RunEventState eventState() {
        return eventState;
    }

    public boolean eventAmbushPending() {
        return eventAmbushPending;
    }

    public RunEventState.AmbushKind eventAmbushKind() {
        return eventAmbushKind;
    }

    public boolean isBossRoom() {
        return spec.kind() == RoomPlan.RoomKind.BOSS_ARBITER
                || spec.kind() == RoomPlan.RoomKind.BOSS_PRAYER;
    }

    /** S31 B2 死亡当 tick 锁死的终局路线；B1 始终 PENDING。 */
    public BossBrain.Prayer.EndingRoute bossEndingRoute() {
        return bossEnding;
    }

    public double bossEndingSanity() {
        return bossEndingSanity;
    }

    public int bossEndingNodes() {
        return bossEndingNodes;
    }

    /**
     * S30 低理智手动标点入口：委托纯逻辑状态机 addScoutPing，并立刻同步新的 DeviceView 列表。
     */
    public boolean addScoutPing(int senderEntityId, RoomDevices.PingKind kind,
                                int x, int y, int z, double senderSanityRatio) {
        if (stopped || (outcome != Outcome.ONGOING && !allowPostClearInteract)) {
            return false;
        }
        boolean added = devices.addScoutPing(senderEntityId, kind, x, y, z, senderSanityRatio);
        if (added) {
            commit();
        }
        return added;
    }

    public void setBuildState(RunBuildState state) {
        this.buildState = state;
    }

    public RunBuildState buildState() {
        return buildState;
    }

    /** 可选的外部升级回调（仅没有注入 RunBuildState 时用于兜底）。 */
    public void setBuildUpgradeHandler(Consumer<ServerPlayer> handler) {
        this.buildUpgradeHandler = handler;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 调试房间专用：允许清怪后继续交互测试中央供能阵列与终端（正式试炼保持 false）。 */
    public void setAllowPostClearInteract(boolean allow) {
        this.allowPostClearInteract = allow;
    }

    /**
     * 在 {@link #spawnWave()} 之前设置试炼房间进度（0..1），用于 S27 混淆变体曲线。
     * 已刷怪后调用无效，避免中途改掉本房已经抽出的教学样本。
     */
    public void setActProgress01(double progress) {
        if (spawned || !Double.isFinite(progress)) {
            return;
        }
        this.actProgress01 = Math.max(0.0D, Math.min(1.0D, progress));
    }

    // ------------------------------------------------------------ 刷怪

    /**
     * 生成初始波次（只做一次）。R1：两只 M7 长弓手在高台 + 两只 M2 地面；
     * R2：M4_OVERDRAFT / M4_CASTER / M5_SUPPORT。全部是已有的 {@code ew:trial_humanoid}。
     */
    public void spawnWave() {
        if (spawned || stopped) {
            return;
        }
        spawned = true;
        List<RoomPlan.Spawn> baseSpawns = RoomPlan.spawns(spec.kind());
        List<EnemyKind> baseKinds = new ArrayList<>(baseSpawns.size());
        for (RoomPlan.Spawn spawn : baseSpawns) {
            baseKinds.add(spawn.kind());
        }
        // S27：曲线只换同族原型；前 20% 进度（ENTRY / 调试默认）恒为 0% 变体。
        List<EnemyKind> resolvedKinds = EnemyProfile.applyVariantCurve(
                baseKinds, actProgress01, spec.seed());
        for (int i = 0; i < baseSpawns.size(); i++) {
            RoomPlan.Spawn spawn = baseSpawns.get(i);
            RoomPlan.Point at = spawn.at();
            EnemyKind resolvedKind = i < resolvedKinds.size() ? resolvedKinds.get(i) : spawn.kind();
            TrialHumanoid mob = spawnHumanoid(resolvedKind, at.x(), at.y(), at.z());
            if (mob != null) {
                wave.add(mob);
            }
        }
        if (spec.kind() == RoomPlan.RoomKind.R3_SILENT_WARD) {
            // 被动人形独立列表：不进入 wave，不参与 clear / fail / 存活数。
            for (RoomPlan.Point at : RoomPlan.r3PassiveSpawns()) {
                TrialHumanoid patient = spawnHumanoid(EnemyKind.PASSIVE_PATIENT,
                        at.x(), at.y(), at.z());
                if (patient != null) {
                    passives.add(patient);
                }
            }
        }
        if (spec.kind() == RoomPlan.RoomKind.R4_FREIGHT_SHAFT) {
            tickR4Caches();
        }
        if (spec.kind() == RoomPlan.RoomKind.BOSS_PRAYER) {
            TrialHumanoid boss = bossOfKind(EnemyKind.B2_PRAYER);
            if (boss != null) {
                boss.prayerBrain().setActiveNodes(devices.activeManaNodeCount());
            }
        }
        commit();
    }

    private TrialHumanoid spawnHumanoid(com.ew.ew.enemy.EnemyProfile.EnemyKind kind,
                                        double x, double y, double z) {
        TrialHumanoid mob = EWEntities.TRIAL_HUMANOID.get().create(level, EntitySpawnReason.EVENT);
        if (mob == null) {
            return null;
        }
        // 先定种类（属性上限 / 主手 / 资源表），再回满血。
        mob.setKind(kind);
        mob.setHealth(mob.getMaxHealth());
        mob.snapTo(x, y, z, facingYaw(x, z), 0.0F);
        mob.addTag(TRIAL_TAG);
        mob.setCustomName(TrialHumanoid.initialDisplayName(kind));
        mob.setCustomNameVisible(true);
        mob.setPersistenceRequired();
        if (!level.addFreshEntity(mob)) {
            return null;
        }
        if (kind == EnemyKind.PASSIVE_PATIENT) {
            mob.setTarget(null);
            mob.setPassiveHarmedHandler(this::onPassiveHarmed);
        } else if (owner != null && owner.isAlive() && !owner.isSpectator()) {
            mob.setTarget(owner);
        }
        if (spec.kind() == RoomPlan.RoomKind.R4_FREIGHT_SHAFT) {
            if (kind == EnemyKind.M10_BREAKER) {
                mob.setBreakerSlamHandler(this::onBreakerSlam);
            } else if (kind == EnemyKind.M11_SCAVENGER) {
                mob.setScavengerConsumeHandler(this::onScavengerConsume);
                mob.setScavengerDoubleLootHandler(this::onScavengerDoubleLoot);
            }
        }
        if (kind == EnemyKind.B1_ARBITER) {
            mob.setBreakerSlamHandler(this::onBreakerSlam);
        }
        return mob;
    }

    private float facingYaw(double x, double z) {
        double tx = owner != null ? owner.getX() : 0.5D;
        double tz = owner != null ? owner.getZ() : 0.5D;
        double dx = tx - x;
        double dz = tz - z;
        if (Math.abs(dx) + Math.abs(dz) < 1.0E-6D) {
            return 0.0F;
        }
        return (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
    }

    /**
     * 落实 M12 伏击事件：直接在终端锚点上方一格（脚底）刷出 M1，并立刻加入 wave。
     * {@code provoked=true} 走既有 {@code brain().provoke()}，不改伤害 / 掉奖。
     */
    private TrialHumanoid spawnAmbush(RoomDevices.Ambush ambush) {
        TrialHumanoid mob = spawnHumanoid(ambush.kind(),
                ambush.x() + 0.5D, ambush.y() + 1.0D, ambush.z() + 0.5D);
        if (mob == null) {
            return null;
        }
        if (ambush.provoked()) {
            mob.brain().provoke();
        }
        return mob;
    }

    // ------------------------------------------------------------ Tick

    /**
     * 推进一 tick。
     *
     * @return 只在状态跃迁的那一次返回 {@link Outcome#CLEARED} / {@link Outcome#FAILED}；
     *         之后永远返回 {@link Outcome#ONGOING}（clear 信号只发一次）。
     */
    public Outcome tick() {
        if (stopped || !spawned) {
            return Outcome.ONGOING;
        }
        if (outcome != Outcome.ONGOING) {
            if (allowPostClearInteract && outcome == Outcome.CLEARED) {
                RoomDevices.Events events = devices.tick(level.getGameTime(), probe);
                apply(events);
                commit();
                if (++syncCounter % 20 == 0) {
                    broadcast(devices.views());
                }
            }
            return Outcome.ONGOING;
        }
        enforceForcedAnomalyReveal();
        // 1) 先检查「敌人异常离场」：被外部 discard 且不是战死 → 判负（安全清怪走 clearSafely，先置 cleared）。
        for (Mob mob : wave) {
            if (mob.isRemoved() && !mob.isDeadOrDying()) {
                return fail("敌人异常离场");
            }
        }
        boolean bossDied = false;
        if (isBossRoom()) {
            for (Mob mob : wave) {
                if (!(mob instanceof TrialHumanoid humanoid) || !humanoid.isBoss()
                        || !(humanoid.isDeadOrDying() || humanoid.isRemoved())) {
                    continue;
                }
                bossDied = true;
                if (humanoid.getKind() == EnemyKind.B2_PRAYER
                        && bossEnding == BossBrain.Prayer.EndingRoute.PENDING) {
                    bossEnding = humanoid.prayerBrain().resolveOnDeath(
                            humanoid.vitals().sanity());
                    bossEndingSanity = humanoid.vitals().sanity();
                    bossEndingNodes = devices.activeManaNodeCount();
                }
            }
        }
        wave.removeIf(mob -> mob.isDeadOrDying() || mob.isRemoved());
        // 被动人形可以自然死亡 / 被外部清理；永远不参与「敌人异常离场」判负。
        passives.removeIf(mob -> mob.isDeadOrDying() || mob.isRemoved());
        // S31：Boss 一击杀即通关，立即清退残余信徒，绝不因小怪卡关。
        if (bossDied) {
            return safeClear();
        }
        TrialHumanoid prayerBoss = spec.kind() == RoomPlan.RoomKind.BOSS_PRAYER
                ? bossOfKind(EnemyKind.B2_PRAYER) : null;
        if (prayerBoss != null) {
            devices.setBossNodesDisruptable(
                    prayerBoss.prayerBrain().phase() != BossBrain.Phase.PHASE_1);
        }

        // 2) 状态机：R1 读条 / R2 四态供能 / M12 敌怪靠近触发。
        RoomDevices.Events events = devices.tick(level.getGameTime(), probe);
        apply(events);
        commit();

        if (spec.kind() == RoomPlan.RoomKind.BOSS_PRAYER) {
            tickPrayerBossMechanics(prayerBoss);
        }

        // S29：M11 每 tick 只跟踪最近的 CACHE_AVAILABLE；破拆 / 拾取永远不参与 R4 清场判定。
        tickR4Caches();
        // S28：R5 外环侵蚀；清光怪或三祭坛全中断 / 玩家死亡时停止，避免清场后折磨。
        tickR5Erosion();
        // 事件房 LAST_CAST 选 A：伏击者死后先结算“立即 +6HP + 下房 1.30 增伤”。
        if (spec.kind() == RoomPlan.RoomKind.EVENT_CHAMBER
                && eventAmbushPending && devices.eventResolved() && wave.isEmpty()) {
            completeEventAmbush();
        }

        // 3) 通关判定（纯函数，可单测）：已经发过 clear 信号后永远不再发。
        boolean allObservations = devices.allObservationDisabled();
        boolean allRecords = devices.allRecordsCollected();
        boolean allAltars = devices.allPrayerAltarsDisrupted();
        boolean eventResolved = devices.eventResolved();
        if (shouldSignalClear(spec.kind(), allObservations, allRecords, allAltars,
                eventResolved, eventAmbushPending, wave.isEmpty(), cleared)) {
            // 安全非清敌通关：R1 两处观测全 DISABLED / R3 集齐三份记录 —— 先置通关，
            // 再安全 discard 残余敌人（以及 R3 被动人形）并清空列表。
            if ((spec.kind() == RoomPlan.RoomKind.R1_OBSERVATION && allObservations)
                    || spec.kind() == RoomPlan.RoomKind.R3_SILENT_WARD
                    || spec.kind() == RoomPlan.RoomKind.R5_PRAYER_HALL
                    || spec.kind() == RoomPlan.RoomKind.EVENT_CHAMBER) {
                return safeClear();
            }
            // 常规清场（R1 也可清怪通关；R2 靠击杀全部敌人）。
            cleared = true;
            outcome = Outcome.CLEARED;
            if (listener != null) {
                listener.onCleared(this);
            }
            return Outcome.CLEARED;
        }

        // 5) 新加入的玩家也能拿到快照：变化时立即发，否则每 20 tick 重发一次。
        if (++syncCounter % 20 == 0) {
            broadcast(devices.views());
        }
        return Outcome.ONGOING;
    }

    /**
     * 纯逻辑通关判定（可在没有 Minecraft 世界的 JUnit 里直接断言）：
     * <ul>
     *   <li>已经发过 clear 信号（{@code alreadyCleared=true}）→ 永不再次发出；</li>
     *   <li>R1 且两处观测全 DISABLED → 即使 wave 还有敌人也通关（非清敌通关）；</li>
     *   <li>R3 且三份模拟记录全收集 → 即使 wave 还有敌人也通关；</li>
     *   <li>其余情况 wave 为空即通关（R1 清怪通关 / R2 杀光 / R3 清场）。</li>
     *   <li>被动人形不传入、也不阻塞判定。</li>
     * </ul>
     *
     * <p>4 参重载保留 S26 测试 / 调用方兼容：R3 时第 2 个布尔值按「记录集齐」解释；
     * R1 仍按「观测全关」解释；R2 忽略该值。
     */
    public static boolean shouldSignalClear(RoomPlan.RoomKind kind, boolean objectiveComplete,
                                            boolean waveEmpty, boolean alreadyCleared) {
        if (alreadyCleared) {
            return false;
        }
        return switch (kind) {
            case R1_OBSERVATION, R3_SILENT_WARD -> objectiveComplete || waveEmpty;
            // S28 关键防坑：清光怪绝不代替三祭坛；R5 只认祭坛目标。
            case R5_PRAYER_HALL -> objectiveComplete;
            // 兼容旧调用：事件已解决且 wave 空才通过（有伏击时 wave 必不空）。
            case EVENT_CHAMBER -> objectiveComplete && waveEmpty;
            case R4_FREIGHT_SHAFT -> waveEmpty;
            case R6_COGNITION_CORRIDOR -> waveEmpty;
            case BOSS_ARBITER, BOSS_PRAYER -> waveEmpty;
            default -> waveEmpty;
        };
    }

    /**
     * S27 显式双目标版本：R1 读 allObservations，R3 读 allRecords；两者都只发一次 clear。
     */
    public static boolean shouldSignalClear(RoomPlan.RoomKind kind,
                                            boolean allObservationsDisabled,
                                            boolean allRecordsCollected,
                                            boolean waveEmpty, boolean alreadyCleared) {
        if (alreadyCleared) {
            return false;
        }
        return switch (kind) {
            case R1_OBSERVATION -> allObservationsDisabled || waveEmpty;
            case R3_SILENT_WARD -> allRecordsCollected || waveEmpty;
            // 旧 5 参兼容：R5 接受两个目标位中任一作为祭坛完成位，并忽略 waveEmpty。
            case R5_PRAYER_HALL -> allObservationsDisabled || allRecordsCollected;
            // 旧 5 参兼容：EVENT 第 2 位读 eventResolved、第 3 位读 eventAmbushPending。
            case EVENT_CHAMBER -> allObservationsDisabled
                    && (!allRecordsCollected || waveEmpty);
            case R4_FREIGHT_SHAFT -> waveEmpty;
            case R6_COGNITION_CORRIDOR -> waveEmpty;
            case BOSS_ARBITER, BOSS_PRAYER -> waveEmpty;
            default -> waveEmpty;
        };
    }

    // ------------------------------------------------------------ S28 R5 / EVENT 实时逻辑

    /**
     * 纯逻辑外环侵蚀判定：必须是 R5、尚有存活敌人、三祭坛未全中断，玩家在房内且距
     * 圆心 (0.5,0.5) 严格大于 8.5 格。
     */
    public static boolean shouldApplyR5Erosion(RoomPlan.RoomKind kind, boolean allAltarsDisrupted,
                                               boolean waveEmpty, boolean playerInsideRoom,
                                               double distanceFromCenter) {
        return kind == RoomPlan.RoomKind.R5_PRAYER_HALL
                && !allAltarsDisrupted && !waveEmpty && playerInsideRoom
                && distanceFromCenter > RoomPlan.R5_INNER_RADIUS;
    }

    private void tickR5Erosion() {
        if (spec.kind() != RoomPlan.RoomKind.R5_PRAYER_HALL) {
            return;
        }
        if (owner == null || !owner.isAlive() || owner.isSpectator() || owner.level() != level) {
            r5ErosionTicks = 0;
            return;
        }
        double dx = owner.getX() - 0.5D;
        double dz = owner.getZ() - 0.5D;
        boolean eligible = shouldApplyR5Erosion(spec.kind(),
                devices.allPrayerAltarsDisrupted(), wave.isEmpty(),
                RoomPlan.inside(owner.getX(), owner.getZ()), Math.sqrt(dx * dx + dz * dz));
        if (!eligible) {
            r5ErosionTicks = 0;
            return;
        }
        if (++r5ErosionTicks >= RoomPlan.R5_EROSION_INTERVAL_TICKS) {
            r5ErosionTicks = 0;
            PlayerStats.addSanity(owner, -RoomPlan.R5_EROSION_SANITY_STEP);
            level.playSound(null, owner.getX(), owner.getY(), owner.getZ(),
                    SoundEvents.SOUL_ESCAPE.value(), SoundSource.HOSTILE, 0.28F, 0.55F);
        }
    }

    private void enforceForcedAnomalyReveal() {
        if (eventState == null || !eventState.forcedAnomalyReveal()
                || owner == null || !owner.isAlive() || owner.isSpectator()) {
            return;
        }
        // 不改包结构：把玩家理智压到 65%，现有客户端异常感知自然覆盖所有混淆变体与 M12。
        if (PlayerStats.sanity(owner) > 65.0D) {
            PlayerStats.setSanity(owner, 65.0D);
        }
    }

    private void applyResolution(ServerPlayer player, RunEventState.Resolution resolution) {
        if (player == null || resolution == null || !player.isAlive()) {
            return;
        }
        if (resolution.manaGain() != 0.0D) {
            PlayerStats.addMana(player, resolution.manaGain());
        }
        if (resolution.healthGain() > 0.0D) {
            player.heal((float) resolution.healthGain());
        }
        if (resolution.sanityMultiplier() != 1.0D) {
            PlayerStats.setSanity(player, resolution.sanityAfter(PlayerStats.sanity(player)));
        }
        for (int i = 0; i < resolution.buildRankGain(); i++) {
            grantBuildRank(player);
        }
        if (resolution.ambushKind() != RunEventState.AmbushKind.NONE) {
            spawnEventAmbush(resolution.ambushKind());
        }
    }

    private void spawnEventAmbush(RunEventState.AmbushKind kind) {
        RoomPlan.Point at = RoomPlan.EVENT_AMBUSH_POINT;
        boolean disguised = kind == RunEventState.AmbushKind.ENRAGED_DISGUISED;
        EnemyKind spawnKind = disguised ? EnemyKind.M1_DISGUISED : EnemyKind.M1_FERAL;
        TrialHumanoid mob = spawnHumanoid(spawnKind, at.x(), at.y(), at.z());
        if (mob == null) {
            eventAmbushPending = false;
            eventAmbushKind = RunEventState.AmbushKind.NONE;
            return;
        }
        if (kind == RunEventState.AmbushKind.HALF_FERAL) {
            mob.setHealth(Math.max(1.0F, mob.getMaxHealth() * 0.5F));
        } else if (kind == RunEventState.AmbushKind.FULL_FERAL) {
            mob.setHealth(mob.getMaxHealth());
        }
        if (owner != null && owner.isAlive()) {
            mob.setTarget(owner);
        }
        if (disguised) {
            // FAULTY_SUPPLY A：拟态终端伏击，立即激怒并显形，但仍走同一套击杀后结算。
            mob.revealDisguise();
            mob.brain().provoke();
            mob.brain().startBurst();
        } else {
            // M1_FERAL 的既有暴走态：明确写 enraged=true，确保发射 FLAG_ENRAGED 并仇恨玩家。
            mob.brain().resetToFeral();
        }
        wave.add(mob);
        eventAmbushPending = true;
        eventAmbushKind = kind;
    }

    private void completeEventAmbush() {
        eventAmbushPending = false;
        eventAmbushKind = RunEventState.AmbushKind.NONE;
        if (eventState == null) {
            return;
        }
        RunEventState.Resolution completion = eventState.completeAmbush();
        applyResolution(owner, completion);
    }

    /**
     * S28 全量目标入口：R5 只认三祭坛全中断；EVENT 认 eventResolved 且无待击杀伏击
     * （或 wave 已空）。R2 / LEGACY 仍只靠清场。
     */
    public static boolean shouldSignalClear(RoomPlan.RoomKind kind,
                                            boolean allObservationsDisabled,
                                            boolean allRecordsCollected,
                                            boolean allPrayerAltarsDisrupted,
                                            boolean eventResolved,
                                            boolean eventAmbushPending,
                                            boolean waveEmpty,
                                            boolean alreadyCleared) {
        if (alreadyCleared) {
            return false;
        }
        return switch (kind) {
            case R1_OBSERVATION -> allObservationsDisabled || waveEmpty;
            case R3_SILENT_WARD -> allRecordsCollected || waveEmpty;
            case R5_PRAYER_HALL -> allPrayerAltarsDisrupted;
            case EVENT_CHAMBER -> eventResolved
                    && (!eventAmbushPending || waveEmpty);
            case R4_FREIGHT_SHAFT -> waveEmpty;
            case R6_COGNITION_CORRIDOR -> waveEmpty;
            case BOSS_ARBITER, BOSS_PRAYER -> waveEmpty;
            default -> waveEmpty;
        };
    }

    // ------------------------------------------------------------ S29 R4 白名单破拆 / M11 资源

    /**
     * 每 tick 给未强化的 M11 同步最近 CACHE_AVAILABLE 锚点（没有则 null）。
     * 强化时总是清空目标，避免 buff 结束后朝已被吃掉的旧资源点空跑。
     */
    private void tickR4Caches() {
        if (spec.kind() != RoomPlan.RoomKind.R4_FREIGHT_SHAFT) {
            return;
        }
        for (Mob mob : wave) {
            if (!(mob instanceof TrialHumanoid humanoid) || !humanoid.isAlive()
                    || humanoid.getKind() != EnemyKind.M11_SCAVENGER) {
                continue;
            }
            if (humanoid.isScavengerBuffed()) {
                humanoid.setScavengerCacheTarget(null);
                continue;
            }
            RoomDevices.DeviceView cache = devices.nearestAvailableCache(
                    humanoid.getX(), humanoid.getZ());
            humanoid.setScavengerCacheTarget(cache == null ? null
                    : new BlockPos(cache.x(), cache.y(), cache.z()));
        }
    }

    private TrialHumanoid bossOfKind(EnemyKind kind) {
        for (Mob mob : wave) {
            if (mob instanceof TrialHumanoid humanoid && humanoid.isAlive()
                    && humanoid.getKind() == kind) {
                return humanoid;
            }
        }
        return null;
    }

    /**
     * S31 B2 实时机制：节点数镜像到 Prayer 状态机；每存活节点 +1.2 MP/t；
     * P1/P2 周期性召唤最多 2 只低阶信徒（先 M6_ERODER 再 M4_CASTER），异化/P3 后停止。
     */
    private void tickPrayerBossMechanics(TrialHumanoid boss) {
        if (boss == null || !boss.isAlive()) {
            return;
        }
        int nodes = devices.activeManaNodeCount();
        boss.prayerBrain().setActiveNodes(nodes);
        boolean mutated = boss.prayerBrain().isMutated() || boss.isMutated();
        if (mutated) {
            return;
        }
        if (nodes > 0) {
            boss.vitals().addMana(nodes * BossBrain.Prayer.NODE_MANA_PER_TICK);
        }
        if (boss.prayerBrain().phase() == BossBrain.Phase.PHASE_3
                || bossAcolytesSpawned >= BossBrain.Prayer.MAX_ACOLYTES) {
            return;
        }
        if (--bossSummonCooldown > 0) {
            return;
        }
        bossSummonCooldown = 100;
        boolean west = bossAcolytesSpawned == 0;
        RoomPlan.Point at = west ? RoomPlan.B2_ACOLYTE_WEST : RoomPlan.B2_ACOLYTE_EAST;
        EnemyKind kind = west ? EnemyKind.M6_ERODER : EnemyKind.M4_CASTER;
        TrialHumanoid acolyte = spawnHumanoid(kind, at.x(), at.y(), at.z());
        if (acolyte != null) {
            wave.add(acolyte);
            bossAcolytesSpawned++;
        }
    }

    /** M10 重砸落点：只切白名单预设状态并刷新快照，绝不调用原版自由爆炸。 */
    private void onBreakerSlam(TrialHumanoid breaker, Vec3 impact) {
        if (stopped || (spec.kind() != RoomPlan.RoomKind.R4_FREIGHT_SHAFT
                && spec.kind() != RoomPlan.RoomKind.BOSS_ARBITER)) {
            return;
        }
        RoomDevices.Events events = devices.onBreakerSlam(impact.x, impact.y, impact.z);
        if (events.brokenStructures().isEmpty()) {
            return;
        }
        for (RoomDevices.BrokenStructure broken : events.brokenStructures()) {
            RoomDevices.DeviceView view = devices.view(broken.deviceId());
            if (view != null) {
                RoomBuilder.refreshDevice(level, view);
            }
        }
        commit();
        level.playSound(null, impact.x, impact.y, impact.z,
                SoundEvents.STONE_BREAK, SoundSource.BLOCKS, 1.0F, 0.78F);
        if (owner != null && owner.isAlive()) {
            if (spec.kind() == RoomPlan.RoomKind.BOSS_ARBITER) {
                int brokenPillars = 0;
                for (RoomDevices.DeviceView v : devices.views()) {
                    if (v.type() == RoomDevices.DeviceType.B1_COVER_PILLAR
                            && v.state() == RoomDevices.DeviceState.STRUCTURE_BROKEN) {
                        brokenPillars++;
                    }
                }
                owner.sendSystemMessage(Component.literal("§6崩塌 §8· §f白名单掩体柱已砸塌（"
                        + brokenPillars + "/6）"));
            } else {
                owner.sendSystemMessage(Component.literal("§6崩塌 §8· §f脆弱结构已破拆（"
                        + devices.brokenStructureCount() + "/" + devices.totalBreakableCount()
                        + "）· 隐藏资源点已解封"));
            }
        }
    }

    /** M11 抵达资源点：先校验缓存仍 AVAILABLE 且幂等消费，再授予它 200t 抢夺强化。 */
    private void onScavengerConsume(TrialHumanoid scavenger, BlockPos cachePos) {
        if (stopped || spec.kind() != RoomPlan.RoomKind.R4_FREIGHT_SHAFT) {
            return;
        }
        int cacheId = -1;
        for (RoomDevices.DeviceView view : devices.views()) {
            if (view.type() == RoomDevices.DeviceType.R4_TEMP_CACHE
                    && view.x() == cachePos.getX() && view.y() == cachePos.getY()
                    && view.z() == cachePos.getZ()) {
                cacheId = view.id();
                break;
            }
        }
        if (cacheId >= 0 && devices.consumeCacheByMob(cacheId)) {
            scavenger.setScavengerCacheTarget(null);
            scavenger.grantScavengerBuff();
            commit();
            if (owner != null && owner.isAlive()) {
                owner.sendSystemMessage(Component.literal(
                        "§c拾取者吞掉了临时资源 · 它进入 10 秒抢夺强化"));
            }
        } else {
            scavenger.setScavengerCacheTarget(null);
        }
    }

    /**
     * 强化 M11 被玩家击杀：+40 MP / +6 HP / +12 理智 / +1 构筑等级。
     * 不触碰玩家背包、遗物或货币，也不重复调用（die 每实体只一次）。
     */
    private void onScavengerDoubleLoot(ServerPlayer killer, TrialHumanoid scavenger) {
        if (killer == null || !killer.isAlive()) {
            return;
        }
        PlayerStats.addMana(killer, SCAVENGER_DOUBLE_MANA);
        killer.heal(SCAVENGER_DOUBLE_HEALTH);
        PlayerStats.addSanity(killer, SCAVENGER_DOUBLE_SANITY);
        grantBuildRank(killer);
        killer.sendSystemMessage(Component.literal(
                "§d双倍额外奖励 §8· §f+40 MP / +6 HP / +12 理智 / +1 构筑等级"));
    }

    /** R4 拾取 / 强化 M11 击杀的 +1 流派等级：优先注入的 RunBuildState，其次可选回调。 */
    private void grantBuildRank(ServerPlayer player) {
        if (player == null || !player.isAlive()) {
            return;
        }
        if (this.buildState != null) {
            RunBuildState.Archetype granted = this.buildState.grantBonusUpgrade(spec.seed());
            if (granted != null) {
                player.sendSystemMessage(Component.literal(
                        "§d构筑升级 §8· §f" + granted.title() + " +1 · "
                                + this.buildState.summary()));
            } else {
                player.sendSystemMessage(Component.literal(
                        "§d构筑已满级 §8· §f" + this.buildState.summary()));
            }
        } else if (this.buildUpgradeHandler != null) {
            this.buildUpgradeHandler.accept(player);
        }
    }

    /**
     * 先置 cleared，再 discard 残余敌人与被动人形并清空两份列表；
     * 之后 tick 不会再报 FAILED / 再发 CLEARED。
     */
    private Outcome safeClear() {
        cleared = true;
        discardAll(wave);
        discardAll(passives);
        outcome = Outcome.CLEARED;
        if (listener != null) {
            listener.onCleared(this);
        }
        return Outcome.CLEARED;
    }

    private static void discardAll(List<Mob> mobs) {
        for (Mob mob : List.copyOf(mobs)) {
            if (!mob.isRemoved()) {
                mob.discard();
            }
        }
        mobs.clear();
    }

    private Outcome fail(String reason) {
        outcome = Outcome.FAILED;
        if (listener != null) {
            listener.onFailed(this, reason);
        }
        return Outcome.FAILED;
    }

    // ------------------------------------------------------------ 事件 → 真实效果

    private void apply(RoomDevices.Events events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        // R2 POWER_HOLD：通过真实 EnemyVitals#addMana 回蓝（manaMax<=0 的 M2/M7 天然无效）。
        double enemyMana = events.enemyManaPerEnemy();
        if (enemyMana > 0.0D) {
            for (Mob mob : wave) {
                if (mob instanceof TrialHumanoid humanoid && humanoid.isAlive()) {
                    humanoid.vitals().addMana(enemyMana);
                }
            }
        }

        // R2 POWER_TRANSFER：受益玩家按真实 PlayerStats 回蓝。
        if (events.playerManaGrant() > 0.0D) {
            ServerPlayer beneficiary = playerById(events.playerManaTargetId());
            if (beneficiary != null) {
                PlayerStats.addMana(beneficiary, events.playerManaGrant());
            }
        }

        // POWER_DESTROYED 当 tick：所有敌人当前 MP 归 0 一次；理智 / 异化标记原样保留。
        if (events.shatterDrainEnemyMana()) {
            for (Mob mob : wave) {
                if (mob instanceof TrialHumanoid humanoid && humanoid.isAlive()) {
                    var vitals = humanoid.vitals();
                    vitals.restore(0.0D, vitals.sanity(), vitals.isMutated());
                }
            }
        }

        // 真终端一次性补给：+25 MP、+4 HP。
        for (RoomDevices.SupplyGrant supply : events.supplies()) {
            ServerPlayer player = playerById(supply.playerId());
            if (player != null) {
                PlayerStats.addMana(player, RoomDevices.SUPPLY_MANA);
                player.heal(RoomDevices.SUPPLY_HEALTH);
            }
        }

        // S28 R5 清心补给钵：+25 MP / +12 理智，一次性幂等由状态机保证。
        for (RoomDevices.BasinGrant grant : events.basinGrants()) {
            ServerPlayer player = playerById(grant.playerId());
            if (player != null) {
                PlayerStats.addMana(player, RoomDevices.BASIN_MANA);
                PlayerStats.addSanity(player, RoomDevices.BASIN_SANITY);
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.85F, 1.25F);
            }
        }

        // S29 R4 临时资源：玩家 +20 MP / +4 HP / +8 理智，并立刻授予 +1 流派等级。
        for (RoomDevices.CachePickup pickup : events.cachePickups()) {
            ServerPlayer player = playerById(pickup.playerId());
            if (player != null) {
                PlayerStats.addMana(player, RoomDevices.CACHE_MANA);
                player.heal(RoomDevices.CACHE_HEALTH);
                PlayerStats.addSanity(player, RoomDevices.CACHE_SANITY);
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.72F, 1.40F);
                grantBuildRank(player);
            }
        }

        // S30 R6 隐藏认知机关：全队共享物理捷径、+30 MP，并清零同房所有 M8 解析层数。
        for (RoomDevices.HiddenSwitchTrigger trigger : events.hiddenSwitchTriggers()) {
            RoomDevices.DeviceView switchView = devices.view(trigger.deviceId());
            if (switchView != null) {
                RoomBuilder.refreshDevice(level, switchView);
            }
            for (ServerPlayer player : level.players()) {
                if (player.isAlive() && !player.isSpectator()) {
                    PlayerStats.addMana(player, RoomDevices.HIDDEN_SWITCH_MANA);
                    player.sendSystemMessage(Component.literal(
                            "§b认知回廊 §8· §f隐藏机关已开启 · 全队 +30 MP · 解析层数清零"));
                }
            }
            for (Mob mob : wave) {
                if (mob instanceof TrialHumanoid humanoid
                        && humanoid.getKind() == EnemyKind.M8_ANALYZER) {
                    humanoid.resetAdaptiveArmor();
                }
            }
        }

        // S31 B1 终端：成功启动的模块封锁交给 BossBrain，并重置其解析护甲、播放系统锁闭音。
        for (RoomDevices.ModuleLock lock : events.moduleLocks()) {
            BossBrain.Arbiter.Module[] modules = BossBrain.Arbiter.Module.values();
            if (lock.moduleOrdinal() < 0 || lock.moduleOrdinal() >= modules.length) {
                continue;
            }
            TrialHumanoid boss = bossOfKind(EnemyKind.B1_ARBITER);
            if (boss != null && boss.lockArbiterModule(modules[lock.moduleOrdinal()])) {
                ServerPlayer player = playerById(lock.playerId());
                if (player != null) {
                    player.sendSystemMessage(Component.literal(
                            "§5终端仲裁 §8· §f" + modules[lock.moduleOrdinal()].name()
                                    + " 模块已封锁 240t · 解析层数清零"));
                }
            }
        }

        // S28 事件选项：立即效果走 Resolution；跨房修正留在 RunEventState.pending。
        for (RoomDevices.EventSelection selection : events.eventSelections()) {
            EventKind eventKind = EventKind.byOrdinal(selection.eventOrdinal());
            if (eventKind == null) {
                continue;
            }
            if (this.eventState == null) {
                this.eventState = new RunEventState();
            }
            RunEventState.Resolution resolution =
                    this.eventState.resolveOption(eventKind, selection.optionIndex());
            ServerPlayer player = playerById(selection.playerId());
            if (player == null) {
                player = owner;
            }
            applyResolution(player, resolution);
        }

        // 拟态终端伏击：M1_DISGUISED（正面）或 M1_FERAL（背面布设被敌怪踩中）；新怪立刻纳入 wave。
        for (RoomDevices.Ambush ambush : events.ambushes()) {
            TrialHumanoid spawnedMob = spawnAmbush(ambush);
            if (spawnedMob != null) {
                wave.add(spawnedMob);
            }
        }
    }

    private ServerPlayer playerById(int entityId) {
        if (entityId <= 0) {
            return null;
        }
        Entity entity = level.getEntity(entityId);
        return entity instanceof ServerPlayer player && player.isAlive() && player.level() == level
                ? player : null;
    }

    private void commit() {
        List<RoomDevices.DeviceView> views = devices.views();
        if (views.equals(lastViews)) {
            return;
        }
        for (int i = 0; i < views.size(); i++) {
            RoomDevices.DeviceView view = views.get(i);
            RoomDevices.DeviceView previous = i < lastViews.size() ? lastViews.get(i) : null;
            if (!view.equals(previous)) {
                RoomBuilder.refreshDevice(level, view);
                playTransitionSound(previous, view);
            }
        }
        lastViews = views;
        broadcast(views);
    }

    private void playTransitionSound(RoomDevices.DeviceView prev, RoomDevices.DeviceView next) {
        if (prev == null || next == null) {
            return;
        }
        double x = next.x() + 0.5D;
        double y = next.y() + 1.2D;
        double z = next.z() + 0.5D;
        if (prev.state() != next.state()) {
            switch (next.state()) {
                case CHANNELING -> level.playSound(null, x, y, z,
                        SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.55F, 1.35F);
                case DISABLED -> level.playSound(null, x, y, z,
                        SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.85F, 1.15F);
                case POWER_HOLD -> level.playSound(null, x, y, z,
                        SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.75F, 1.10F);
                case POWER_CUT -> level.playSound(null, x, y, z,
                        SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.75F, 0.85F);
                case POWER_TRANSFER -> level.playSound(null, x, y, z,
                        SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.90F, 1.30F);
                case POWER_DESTROYED -> {
                    level.playSound(null, x, y, z,
                            SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.0F, 0.70F);
                    level.playSound(null, x, y, z,
                            SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.65F, 0.55F);
                }
                case TERMINAL_USED -> level.playSound(null, x, y, z,
                        SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.75F, 1.25F);
                case TERMINAL_ARMED -> level.playSound(null, x, y, z,
                        SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.75F, 1.45F);
                case TERMINAL_TRIGGERED -> level.playSound(null, x, y, z,
                        SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 0.75F, 1.15F);
                case NODE_DISRUPTED -> {
                    level.playSound(null, x, y, z,
                            SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.90F, 0.95F);
                    level.playSound(null, x, y, z,
                            SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.85F, 0.80F);
                }
                default -> {
                }
            }
        } else if ((prev.visualFlags() & RoomDevices.FLAG_DESTROY_CONFIRM) == 0
                && (next.visualFlags() & RoomDevices.FLAG_DESTROY_CONFIRM) != 0) {
            level.playSound(null, x, y, z,
                    SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 0.85F, 0.65F);
        }
    }

    private void broadcast(List<RoomDevices.DeviceView> views) {
        RoomDevicesPayload payload = new RoomDevicesPayload(spec.kind(), views);
        for (ServerPlayer player : level.players()) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    /** 进入房间 / 重新登录时补发一次当前快照。 */
    public void sendSnapshot(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new RoomDevicesPayload(spec.kind(), devices.views()));
    }

    // ------------------------------------------------------------ 玩家交互

    /**
     * 右键装置方块：按 {@link #hitBox(RoomDevices.DeviceView)}（2×2×3 / 3×3×4 锚点命中箱）
     * 判断命中哪台装置，并自动计算玩家是否站在 M12 背面（facing dot < -0.25）。
     *
     * @return true = 命中了某台装置（事件已被消费）
     */
    public boolean interact(ServerPlayer player, BlockPos clicked) {
        if (stopped || (outcome != Outcome.ONGOING && !allowPostClearInteract) || !player.isAlive()) {
            return false;
        }
        if (player.level() != level) {
            return false;
        }
        Vec3 hit = Vec3.atCenterOf(clicked);
        RoomDevices.DeviceView target = null;
        for (RoomDevices.DeviceView view : devices.views()) {
            if (hitBox(view).contains(hit)) {
                target = view;
                break;
            }
        }
        if (target == null) {
            return false;
        }
        double distance = Math.sqrt(player.distanceToSqr(
                target.x() + 0.5D, target.y() + 0.5D, target.z() + 0.5D));
        double dot = facingDot(player, target);
        RoomDevices.Events events;
        if (target.type() == RoomDevices.DeviceType.R2_POWER_ARRAY && player.isShiftKeyDown()) {
            // 潜行右键供能阵列：触发 / 二次确认破坏（防普通右键误触）。
            events = devices.act(target.id(), RoomDevices.Action.SET_DESTROY, player.getId(),
                    distance, dot, level.getGameTime());
        } else {
            events = devices.use(target.id(), player.getId(), distance, dot,
                    level.getGameTime());
        }
        apply(events);
        commit();
        return true;
    }

    /**
     * C2S {@link com.ew.ew.net.RoomActionPayload}：只接受房内、可达（<= 6 格）玩家的明确动作。
     * 设备 id / 动作序号越界一律静默丢弃。服务端重新校验距离、朝向与状态机合法性。
     */
    public boolean onAction(ServerPlayer player, int deviceId, int actionOrdinal) {
        if (stopped || (outcome != Outcome.ONGOING && !allowPostClearInteract)
                || !player.isAlive() || player.level() != level) {
            return false;
        }
        RoomDevices.Action action = RoomDevices.Action.byOrdinal(actionOrdinal);
        RoomDevices.DeviceView view = devices.view(deviceId);
        if (action == null || view == null) {
            return false;
        }
        double distance = Math.sqrt(player.distanceToSqr(
                view.x() + 0.5D, view.y() + 0.5D, view.z() + 0.5D));
        if (distance > MAX_ACTION_RANGE) {
            return false;
        }
        double dot = facingDot(player, view);
        RoomDevices.Events events = devices.act(deviceId, action, player.getId(), distance, dot,
                level.getGameTime());
        apply(events);
        commit();
        return true;
    }

    /** 玩家受伤：打断该玩家正在进行的全部 R1 观测读条（进度归 0）。 */
    public void onPlayerDamaged(ServerPlayer player) {
        if (stopped || player == null) {
            return;
        }
        if (devices.interruptChannel(player.getId()) > 0) {
            commit();
        }
    }

    /**
     * S27：玩家误伤被动人形的唯一有限惩罚入口。
     *
     * <p>同一攻击者 40 tick 内只扣一次 8.0 理智（防单次多段 / AOE 连扣）；
     * 同时让患者 16 格内尚未暴走的 M1_DISGUISED 进入 provoke 惊醒流程。
     * 患者永远不在 wave 内，这个惩罚不会改动清场条件，也不会因误伤把人卡在房间里：
     * R3 仍然可以靠三份记录或击杀全部敌对者通关。
     *
     * @return true = 本次确实结算了一次惩罚
     */
    public boolean onPassiveHarmed(ServerPlayer attacker, Mob patient) {
        if (stopped || outcome != Outcome.ONGOING || attacker == null || !attacker.isAlive()
                || attacker.level() != level || !ownsPassive(patient)) {
            return false;
        }
        long now = level.getGameTime();
        Long last = lastPassivePenaltyTick.get(attacker.getId());
        long lastTick = last == null ? Long.MIN_VALUE : last;
        if (!passivePenaltyAllowed(now, lastTick)) {
            return false;
        }
        lastPassivePenaltyTick.put(attacker.getId(), now);
        PlayerStats.addSanity(attacker, -PASSIVE_HURT_SANITY_PENALTY);
        double radiusSq = PASSIVE_AGGRO_RADIUS * PASSIVE_AGGRO_RADIUS;
        for (Mob mob : wave) {
            if (mob instanceof TrialHumanoid humanoid
                    && humanoid.isAlive()
                    && humanoid.getKind() == EnemyKind.M1_DISGUISED
                    && !humanoid.brain().isEnraged()
                    && humanoid.distanceToSqr(patient) <= radiusSq) {
                // 只走现有 provoke：下一 tick 的 AI 会按正常 10t 惊醒前摇暴走，不跳过教学窗口。
                humanoid.brain().provoke();
            }
        }
        return true;
    }

    /**
     * 纯逻辑冷却判断（S27 单测用）：同攻击者 40 tick 内只允许一次误伤惩罚。
     * 时间倒流 / 新维度 gameTime 回退时视为可惩罚，避免永久堵死。
     */
    public static boolean passivePenaltyAllowed(long now, long lastPenaltyTick) {
        if (lastPenaltyTick == Long.MIN_VALUE) {
            return true;
        }
        long elapsed = now - lastPenaltyTick;
        return elapsed < 0L || elapsed >= PASSIVE_HURT_COOLDOWN_TICKS;
    }

    /** 装置锚点命中箱：R2 供能阵列 3×3×4；观测装置 / M12 / 记录终端 2×2×3。 */
    public static AABB hitBox(RoomDevices.DeviceView view) {
        if (view.type() == RoomDevices.DeviceType.R2_POWER_ARRAY) {
            return new AABB(view.x() - 1.0D, view.y() - 1.0D, view.z() - 1.0D,
                    view.x() + 2.0D, view.y() + 3.0D, view.z() + 2.0D);
        }
        return new AABB(view.x() - 1.0D, view.y() - 1.0D, view.z() - 1.0D,
                view.x() + 1.0D, view.y() + 2.0D, view.z() + 1.0D);
    }

    /** 玩家相对装置的水平方向 · 装置朝向（1=正前，-1=正后）。 */
    public static double facingDot(ServerPlayer player, RoomDevices.DeviceView view) {
        double dx = player.getX() - (view.x() + 0.5D);
        double dz = player.getZ() - (view.z() + 0.5D);
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-6D) {
            return 0.0D;
        }
        double fx = 0.0D;
        double fz = 0.0D;
        switch (view.facingOrdinal() & 3) {
            case 0 -> fz = -1.0D; // NORTH
            case 1 -> fx = 1.0D;  // EAST
            case 2 -> fz = 1.0D;  // SOUTH
            default -> fx = -1.0D; // WEST
        }
        return (dx * fx + dz * fz) / length;
    }

    // ------------------------------------------------------------ 结束 / 清理

    /**
     * 停止本房间（试炼 finish / 调试 clear / 重开房间）：安全 discard 全部 wave 与被动人形、
     * 清空列表，并向房内玩家发一份空快照让客户端缓存归零。幂等。
     */
    public void stop() {
        if (stopped) {
            return;
        }
        stopped = true;
        discardAll(wave);
        discardAll(passives);
        lastPassivePenaltyTick.clear();
        lastViews = List.of();
        broadcast(List.of());
    }
}
