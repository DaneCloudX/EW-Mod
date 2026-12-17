package com.ew.ew.trial.room;

import com.ew.ew.enemy.TrialHumanoid;
import com.ew.ew.net.RoomDevicesPayload;
import com.ew.ew.player.PlayerStats;
import com.ew.ew.registry.EWEntities;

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
import java.util.List;
import java.util.Objects;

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
        this.level = Objects.requireNonNull(level, "level");
        this.spec = Objects.requireNonNull(spec, "spec");
        this.owner = owner;
        this.devices = RoomDevices.create(spec);
    }

    /** 建立一台房间运行时（状态机初始布局由 {@link RoomPlan.Spec} 的 seed 决定）。 */
    public static RoomRuntime create(ServerLevel level, RoomPlan.Spec spec, ServerPlayer owner) {
        return new RoomRuntime(level, spec, owner);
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

    public boolean ownedBy(ServerPlayer player) {
        return player != null && owner != null && owner.getUUID().equals(player.getUUID());
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 调试房间专用：允许清怪后继续交互测试中央供能阵列与终端（正式试炼保持 false）。 */
    public void setAllowPostClearInteract(boolean allow) {
        this.allowPostClearInteract = allow;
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
        for (RoomPlan.Spawn spawn : RoomPlan.spawns(spec.kind())) {
            RoomPlan.Point at = spawn.at();
            TrialHumanoid mob = spawnHumanoid(spawn.kind(), at.x(), at.y(), at.z());
            if (mob != null) {
                wave.add(mob);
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
        mob.setCustomName(Component.translatable("entity.ew.trial_humanoid." + kind.id()));
        mob.setCustomNameVisible(true);
        mob.setPersistenceRequired();
        if (!level.addFreshEntity(mob)) {
            return null;
        }
        if (owner != null && owner.isAlive() && !owner.isSpectator()) {
            mob.setTarget(owner);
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
        // 1) 先检查「敌人异常离场」：被外部 discard 且不是战死 → 判负（安全清怪走 clearSafely，先置 cleared）。
        for (Mob mob : wave) {
            if (mob.isRemoved() && !mob.isDeadOrDying()) {
                return fail("敌人异常离场");
            }
        }
        wave.removeIf(mob -> mob.isDeadOrDying() || mob.isRemoved());

        // 2) 状态机：R1 读条 / R2 四态供能 / M12 敌怪靠近触发。
        RoomDevices.Events events = devices.tick(level.getGameTime(), probe);
        apply(events);
        commit();

        // 3) 通关判定（纯函数，可单测）：已经发过 clear 信号后永远不再发。
        boolean allObservations = devices.allObservationDisabled();
        if (shouldSignalClear(spec.kind(), allObservations, wave.isEmpty(), cleared)) {
            // 安全非清敌通关：R1 两处观测全 DISABLED —— 先置通关，再安全 discard 残余敌人并清空 wave。
            if (spec.kind() == RoomPlan.RoomKind.R1_OBSERVATION && allObservations) {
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
     *   <li>其余情况 wave 为空即通关（R1 清怪通关 / R2 杀光）。</li>
     * </ul>
     */
    public static boolean shouldSignalClear(RoomPlan.RoomKind kind, boolean allObservationsDisabled,
                                            boolean waveEmpty, boolean alreadyCleared) {
        if (alreadyCleared) {
            return false;
        }
        if (kind == RoomPlan.RoomKind.R1_OBSERVATION && allObservationsDisabled) {
            return true;
        }
        return waveEmpty;
    }

    /** 先置 cleared，再 discard 残余敌人并清空 wave；之后 tick 不会再报 FAILED / 再发 CLEARED。 */
    private Outcome safeClear() {
        cleared = true;
        for (Mob mob : List.copyOf(wave)) {
            if (!mob.isRemoved()) {
                mob.discard();
            }
        }
        wave.clear();
        outcome = Outcome.CLEARED;
        if (listener != null) {
            listener.onCleared(this);
        }
        return Outcome.CLEARED;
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

    /** 装置锚点命中箱：R2 供能阵列 3×3×4；观测装置 / M12 终端 2×2×3。 */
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
     * 停止本房间（试炼 finish / 调试 clear / 重开房间）：安全 discard 全部 wave、清空列表，
     * 并向房内玩家发一份空快照让客户端缓存归零。幂等。
     */
    public void stop() {
        if (stopped) {
            return;
        }
        stopped = true;
        for (Mob mob : wave) {
            if (!mob.isRemoved()) {
                mob.discard();
            }
        }
        wave.clear();
        lastViews = List.of();
        broadcast(List.of());
    }
}
