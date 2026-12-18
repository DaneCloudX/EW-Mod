package com.ew.ew.trial.room;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.BossBrain;
import com.ew.ew.trial.RunEventState;

/**
 * S26.3 房间装置唯一状态机：观测装置 / 过载供能阵列 / M12 拟态终端。
 *
 * <p><b>100% 纯 Java</b>：整个类没有任何 Minecraft 依赖，JUnit 可以直接 new 出来推 tick。
 * 服务端权威：所有状态变化都发生在这里，{@link RoomRuntime} 只负责把本类返回的
 * {@link Events} 翻译成真实世界效果（加敌方 MP、给玩家回蓝、刷怪……），客户端永远只读
 * {@link DeviceView} 快照。
 *
 * <h2>状态与不变量</h2>
 * <ul>
 *   <li>R1 观测装置：{@code ACTIVE → CHANNELING → DISABLED}，打断只能退回 {@code ACTIVE}。</li>
 *   <li>R2 供能阵列：{@code POWER_HOLD ⇄ POWER_CUT ⇄ POWER_TRANSFER}；
 *       {@code POWER_DESTROYED} 为永久终态，进入后不能任何方式回退。</li>
 *   <li>M12 终端：真终端 {@code TERMINAL_IDLE → TERMINAL_USED}；
 *       拟态 {@code TERMINAL_IDLE → TERMINAL_TRIGGERED}（正面）或
 *       {@code TERMINAL_IDLE → TERMINAL_ARMED → TERMINAL_TRIGGERED}（背面布设 / 敌怪靠近）。</li>
 * </ul>
 *
 * <h2>M12 真伪不外泄</h2>
 * 拟态与否只有内部 {@code mimic} 字段。对外 {@link DeviceView} 只在
 * {@code visualFlags} 里给拟态打 {@link #FLAG_ANOMALY_CUE}——这是一个**公开的视觉破绽位**，
 * 用于渲染层的逆向扫描 / 低理智残影，不携带任何「内部奖励」信息。网络包、JUINT 断言、
 * 客户端缓存都看不到 {@code mimic}。
 */
public final class RoomDevices {

    // ------------------------------------------------------------ 冻结契约

    public enum DeviceType {
        R1_OBSERVATION,
        R2_POWER_ARRAY,
        M12_TERMINAL,
        /** S27：R3 的模拟记录终端（3 台，永久可达，不占 M12 名额）。 */
        R3_RECORD_TERMINAL,
        /** S28 R5 三座祷告祭坛。 */
        R5_PRAYER_ALTAR,
        /** S28 R5 两处一次性清心补给钵。 */
        R5_INNER_BASIN,
        /** S28 事件房 2/3 选一的选项终端。 */
        EVENT_OPTION,
        /** S29 白名单预设脆弱结构（只能被 M10 崩解者砸坏）。 */
        R4_BREAKABLE,
        /** S29 场地临时资源点（玩家与 M11 开场竞速）。 */
        R4_TEMP_CACHE,
        /** S30 R6 隐藏认知机关（全队共享触发）。 */
        R6_HIDDEN_SWITCH,
        /** S30 低理智手动侦察标点（8 秒自动过期）。 */
        SCOUT_PING,
        /** S31 B1 三座外围模块封锁终端（HEAVY/STRIKER/BOW）。 */
        B1_MODULE_TERMINAL,
        /** S31 B1 六根白名单可破坏掩体柱（由重砸破拆）。 */
        B1_COVER_PILLAR,
        /** S31 B2 三座三角精神力补给节点（P2/P3 可断供）。 */
        B2_MANA_NODE
    }

    public enum DeviceState {
        ACTIVE,
        CHANNELING,
        DISABLED,
        POWER_HOLD,
        POWER_CUT,
        POWER_TRANSFER,
        POWER_DESTROYED,
        TERMINAL_IDLE,
        TERMINAL_ARMED,
        TERMINAL_TRIGGERED,
        TERMINAL_USED,
        /** S27：记录终端的初始可收集态。 */
        RECORD_UNREAD,
        /** S27：记录已收集（幂等，重复右键不计数）。 */
        RECORD_COLLECTED,
        /** S28：补给钵可交互。 */
        BASIN_READY,
        /** S28：补给钵已使用（幂等）。 */
        BASIN_USED,
        /** S28：事件选项可选。 */
        EVENT_AVAILABLE,
        /** S28：事件选项中选。 */
        EVENT_CHOSEN,
        /** S28：同房其余选项被锁。 */
        EVENT_LOCKED,
        /** S29：白名单脆弱结构完好。 */
        STRUCTURE_INTACT,
        /** S29：白名单结构已破拆。 */
        STRUCTURE_BROKEN,
        /** S29：资源点被对应结构封锁。 */
        CACHE_SEALED,
        /** S29：资源点可被玩家或 M11 抢夺。 */
        CACHE_AVAILABLE,
        /** S29：资源点已被玩家拾取。 */
        CACHE_COLLECTED,
        /** S29：资源点已被 M11 吃掉。 */
        CACHE_CONSUMED_BY_MOB,
        /** S30：R6 隐藏机关尚未触发。 */
        SWITCH_CONCEALED,
        /** S30：R6 隐藏机关已触发（共享阵营幂等）。 */
        SWITCH_TRIGGERED,
        /** S30：侦察标点生效中。 */
        PING_ACTIVE,
        /** S31：B1 模块封锁终端可被启动。 */
        LOCK_AVAILABLE,
        /** S31：B1 模块封锁生效中（240t）。 */
        LOCK_ACTIVE,
        /** S31：B2 补给节点存活供能。 */
        NODE_ACTIVE,
        /** S31：B2 补给节点已永久断供。 */
        NODE_DISRUPTED
    }

    public enum Action {
        INTERACT,
        SET_HOLD,
        SET_CUT,
        SET_TRANSFER,
        SET_DESTROY,
        ARM_BACK;

        public static Action byOrdinal(int ordinal) {
            Action[] values = values();
            if (ordinal < 0 || ordinal >= values.length) {
                return null;
            }
            return values[ordinal];
        }
    }

    /** S30 低理智侦察位的手动标点类型（不共享视野，只共享标记）。 */
    public enum PingKind {
        SUSPICIOUS_TARGET("target", "可疑目标"),
        IMMINENT_MUTATION("mutation", "即将异化"),
        ANOMALOUS_DEVICE("device", "异常装置");

        private final String id;
        private final String title;

        PingKind(String id, String title) {
            this.id = id;
            this.title = title;
        }

        public String id() {
            return id;
        }

        public String title() {
            return title;
        }

        public static PingKind byId(String raw) {
            if (raw == null) {
                return null;
            }
            for (PingKind kind : values()) {
                if (kind.id.equals(raw)) {
                    return kind;
                }
            }
            return null;
        }
    }

    /**
     * 对外只读视图（网络同步、客户端渲染与 HUD 直接消费）。
     *
     * @param facingOrdinal 0=NORTH, 1=EAST, 2=SOUTH, 3=WEST
     * @param visualFlags   bit0 = {@link #FLAG_ANOMALY_CUE}，bit1 = {@link #FLAG_DESTROY_CONFIRM}
     * @param energyRatio   R2 转移储能剩余比例 0..1
     */
    public record DeviceView(
            int id,
            DeviceType type,
            int x, int y, int z,
            int facingOrdinal,
            DeviceState state,
            long stateStartTick,
            int interactionTicks,
            int durationTicks,
            int targetEntityId,
            int visualFlags,
            float energyRatio
    ) {
        public boolean hasFlag(int flag) {
            return (visualFlags & flag) != 0;
        }
    }

    // ------------------------------------------------------------ 数值常量

    /** 公开视觉破绽位：拟态终端可见的「逆向扫描 / 低理智残影」提示。 */
    public static final int FLAG_ANOMALY_CUE = 1;
    /** R2 破坏二次确认中。 */
    public static final int FLAG_DESTROY_CONFIRM = 2;

    /** R1 观测读条时长（tick）。 */
    public static final int CHANNEL_TICKS = 20;
    /** 开始读条的最大距离（格）。 */
    public static final double CHANNEL_START_RANGE = 3.8D;
    /** 读条维持的最大距离；超过立即打断。 */
    public static final double CHANNEL_KEEP_RANGE = 4.0D;
    /** S27：右键模拟记录终端的最大距离（3.8 格内立即收集）。 */
    public static final double RECORD_INTERACT_RANGE = 3.8D;

    /** R2 有限转移储能上限。 */
    public static final double RESERVE_MAX = 120.0D;
    /** R2 HOLD 每 tick 给每只施法体补充的 MP；也是 TRANSFER 每 tick 的转移量。 */
    public static final double ENEMY_MANA_PER_TICK = 1.5D;
    /** 两次 SET_DESTROY 允许的最大间隔（tick）。 */
    public static final int DESTROY_CONFIRM_TICKS = 60;

    /** 站在终端背面：{@code dot(playerDir, facingDir) < -0.25}。 */
    public static final double BACK_DOT = -0.25D;
    /** 已布设的拟态终端被敌怪靠近的触发半径（格）。 */
    public static final double TRAP_RANGE = 3.2D;

    /** 真终端一次性战术补给：+25 MP、+4 HP。 */
    public static final double SUPPLY_MANA = 25.0D;
    public static final float SUPPLY_HEALTH = 4.0F;
    /** S28 R5 补给钵：+25 MP、+12 理智。 */
    public static final double BASIN_MANA = 25.0D;
    public static final double BASIN_SANITY = 12.0D;
    /** S28 事件选项的最大右键距离。 */
    public static final double EVENT_INTERACT_RANGE = 4.2D;
    /** S29 M10 白名单重砸的水平判定半径。 */
    public static final double BREAKER_SMASH_RANGE = 4.2D;
    /** S29 玩家拾取 R4 临时资源：+20 MP、+4 HP、+8 理智、+1 流派等级。 */
    public static final double CACHE_MANA = 20.0D;
    public static final float CACHE_HEALTH = 4.0F;
    public static final double CACHE_SANITY = 8.0D;
    /** S30 R6 隐藏认知机关：30 MP 团队奖励、3.8 格右键范围。 */
    public static final double HIDDEN_SWITCH_MANA = 30.0D;
    public static final int SCOUT_PING_DURATION_TICKS = 160;
    public static final int MAX_SCOUT_PINGS_PER_SENDER = 3;
    public static final double SCOUT_SANITY_THRESHOLD = 0.70D;
    /** S31 B1 模块封锁终端交互距离 / 封锁时长。 */
    public static final double B1_TERMINAL_RANGE = 4.0D;
    public static final int B1_LOCK_DURATION_TICKS = 240;
    /** S31 B2 节点引导断供时长。 */
    public static final int B2_NODE_CHANNEL_TICKS = 20;

    private static final double EPS = 1.0E-9D;

    /** S28 事件选项把 eventOrdinal(4bit) + optionIndex(4bit) 编进既有 visualFlags，不改协议。 */
    public static int encodeEventOptionFlags(int eventOrdinal, int optionIndex) {
        return ((eventOrdinal & 0xF) << 4) | (optionIndex & 0xF);
    }

    public static int decodeEventOrdinal(int visualFlags) {
        return (visualFlags >>> 4) & 0xF;
    }

    public static int decodeEventOptionIndex(int visualFlags) {
        return visualFlags & 0xF;
    }

    // ------------------------------------------------------------ 对外事件

    /** 拟态终端产出的伏击：{@code M1_DISGUISED}（正面）或 {@code M1_FERAL}（背刺引爆）。 */
    public record Ambush(int deviceId, EnemyKind kind, int x, int y, int z, boolean provoked) {
    }

    /** 真终端一次性补给（由运行时落实为玩家 +MP / +HP）。 */
    public record SupplyGrant(int deviceId, int playerId) {
    }

    /** R5 一次性清心补给钵（由运行时落实为玩家 +25 MP / +12 理智）。 */
    public record BasinGrant(int deviceId, int playerId) {
    }

    /**
     * 事件房的一次性选择结果。
     *
     * @param eventOrdinal {@link RunEventState.EventKind#ordinal()}，网络包里不新增字段
     * @param optionIndex  0-based 选项序号
     */
    public record EventSelection(int deviceId, int eventOrdinal, int optionIndex, int playerId) {
    }

    /** R4 玩家拾取临时资源点的一次性结果。 */
    public record CachePickup(int deviceId, int playerId) {
    }

    /** R4 白名单结构被 M10 重砸破拆的结果；breakableIndex 为 0 / 1 / 2。 */
    public record BrokenStructure(int deviceId, int breakableIndex) {
    }

    /** R6 任一玩家触发的全队共享隐藏认知机关。 */
    public record HiddenSwitchTrigger(int deviceId, int switchIndex, int playerId) {
    }

    /** S31 B1 终端启动模块封锁的结果；moduleOrdinal = 0/1/2（HEAVY/STRIKER/BOW）。 */
    public record ModuleLock(int deviceId, int moduleOrdinal, int playerId) {
    }

    /**
     * 一次 tick / 一次交互产生的外部效果。运行时不直接改状态，只消费本对象。
     * 字段默认值 = 无效果（0 / 空表 / -1）。
     */
    public static final class Events {
        private final List<Ambush> ambushes = new ArrayList<>();
        private final List<SupplyGrant> supplies = new ArrayList<>();
        private final List<BasinGrant> basinGrants = new ArrayList<>();
        private final List<EventSelection> eventSelections = new ArrayList<>();
        private final List<CachePickup> cachePickups = new ArrayList<>();
        private final List<BrokenStructure> brokenStructures = new ArrayList<>();
        private final List<HiddenSwitchTrigger> hiddenSwitchTriggers = new ArrayList<>();
        private final List<ModuleLock> moduleLocks = new ArrayList<>();
        private final List<Integer> observationsCompleted = new ArrayList<>();
        private boolean allObservationDisabled;
        private boolean shatterDrainEnemyMana;
        private double enemyManaPerEnemy;
        private double playerManaGrant;
        private int playerManaTargetId = -1;

        public List<Ambush> ambushes() {
            return Collections.unmodifiableList(ambushes);
        }

        public List<SupplyGrant> supplies() {
            return Collections.unmodifiableList(supplies);
        }

        public List<Integer> observationsCompleted() {
            return Collections.unmodifiableList(observationsCompleted);
        }

        public List<BasinGrant> basinGrants() {
            return Collections.unmodifiableList(basinGrants);
        }

        public List<EventSelection> eventSelections() {
            return Collections.unmodifiableList(eventSelections);
        }

        public List<CachePickup> cachePickups() {
            return Collections.unmodifiableList(cachePickups);
        }

        public List<BrokenStructure> brokenStructures() {
            return Collections.unmodifiableList(brokenStructures);
        }

        public List<HiddenSwitchTrigger> hiddenSwitchTriggers() {
            return Collections.unmodifiableList(hiddenSwitchTriggers);
        }

        public List<ModuleLock> moduleLocks() {
            return Collections.unmodifiableList(moduleLocks);
        }

        /** 本 tick 所有 R1 观测装置首次全部进入 DISABLED（仅触发一次）。 */
        public boolean allObservationDisabled() {
            return allObservationDisabled;
        }

        /** 破坏阵列的那一 tick 为 true，仅一次。 */
        public boolean shatterDrainEnemyMana() {
            return shatterDrainEnemyMana;
        }

        /** POWER_HOLD 时每只施法体应通过运行时真实资源引擎 {@code vitals().addMana(...)} 获得的量。 */
        public double enemyManaPerEnemy() {
            return enemyManaPerEnemy;
        }

        /** POWER_TRANSFER 时受益玩家应通过 {@code PlayerStats.addMana} 获得的量。 */
        public double playerManaGrant() {
            return playerManaGrant;
        }

        public int playerManaTargetId() {
            return playerManaTargetId;
        }

        public boolean isEmpty() {
            return ambushes.isEmpty() && supplies.isEmpty() && basinGrants.isEmpty()
                    && eventSelections.isEmpty() && cachePickups.isEmpty()
                    && brokenStructures.isEmpty() && hiddenSwitchTriggers.isEmpty()
                    && moduleLocks.isEmpty()
                    && observationsCompleted.isEmpty()
                    && !allObservationDisabled && !shatterDrainEnemyMana
                    && enemyManaPerEnemy == 0.0D && playerManaGrant == 0.0D;
        }
    }

    /**
     * 每 tick 由运行时提供的「外部观测」，保持本类零 Minecraft 依赖：
     * <ul>
     *   <li>{@link #channelDistance(int, int)}：读条玩家到装置锚点的距离；玩家已不在 / 已死 / 已切维
     *       时返回 {@code NaN} 或负数，本类据此立即打断；</li>
     *   <li>{@link #nearestEnemyDistance(int)}：已布设拟态终端最近的敌方单位距离；
     *       无敌人时返回 {@code +∞}。</li>
     * </ul>
     */
    public interface TickInput {
        default double channelDistance(int deviceId, int playerId) {
            return 0.0D;
        }

        default double nearestEnemyDistance(int deviceId) {
            return Double.POSITIVE_INFINITY;
        }

        /** 不打断、不触发的默认输入（纯逻辑单测直接 {@code tick(now, TickInput.NONE)}）。 */
        TickInput NONE = new TickInput() {
        };
    }

    // ------------------------------------------------------------ 内部状态

    private static final class Device {
        final int id;
        final DeviceType type;
        final int x, y, z;
        final int facingOrdinal;
        final boolean mimic;

        DeviceState state;
        long stateStartTick;
        int interactionTicks;
        int durationTicks;
        int targetEntityId;
        int visualFlags;
        double reserve;
        long destroyConfirmAt = Long.MIN_VALUE;

        Device(int id, DeviceType type, int x, int y, int z, int facingOrdinal, boolean mimic,
               DeviceState state, int durationTicks, double reserve, int visualFlags) {
            this.id = id;
            this.type = type;
            this.x = x;
            this.y = y;
            this.z = z;
            this.facingOrdinal = facingOrdinal;
            this.mimic = mimic;
            this.state = state;
            this.durationTicks = durationTicks;
            this.reserve = reserve;
            this.visualFlags = visualFlags;
        }
    }

    private final List<Device> devices;
    private boolean allObservationDisabledReported;
    private boolean shatterPending;
    /** 最近一次交互 / tick 的服务端 gameTime；interruptChannel(playerId) 的契约不带时刻。 */
    private long lastTick;
    /** 动态侦察标点使用高段 id，绝不与静态房间装置 id（0..）冲突。 */
    private int nextPingDeviceId = 1_000_000;
    /** B2 补给节点在 P1 不可断供；进入 P2/P3 后由运行时开启。 */
    private boolean bossNodesDisruptable;

    private RoomDevices(List<Device> devices) {
        // SCOUT_PING 是运行期动态增删的只读 DeviceView 源；静态 0.. 装置仍由工厂确定性生成。
        this.devices = new ArrayList<>(devices);
    }

    // ------------------------------------------------------------ 工厂

    /** 按 {@link RoomPlan.Spec} 的站点与 seed 建立确定的初始布局与状态。 */
    public static RoomDevices create(RoomPlan.Spec spec) {
        Objects.requireNonNull(spec, "spec");
        return switch (spec.kind()) {
            case R1_OBSERVATION -> r1(RoomPlan.r1TerminalIsMimic(spec.seed()));
            case R2_POWER -> r2(RoomPlan.r2WestTerminalIsMimic(spec.seed()));
            case R3_SILENT_WARD -> r3(RoomPlan.r3TerminalIsMimic(spec.seed()));
            case R5_PRAYER_HALL -> r5();
            case EVENT_CHAMBER -> event(RunEventState.EventKind.pickForSeed(spec.seed()));
            case R4_FREIGHT_SHAFT -> r4();
            case R6_COGNITION_CORRIDOR -> r6();
            case BOSS_ARBITER -> b1();
            case BOSS_PRAYER -> b2();
            case LEGACY -> new RoomDevices(List.of());
        };
    }

    /**
     * R1：两处观测装置（id 0 / 1，坐标严格取 {@link RoomPlan}）+ 一台可选 M12 终端（id 2）。
     *
     * @param terminalMimic 单元测试可直接指定终端真伪
     */
    public static RoomDevices r1(boolean terminalMimic) {
        List<Device> list = new ArrayList<>(3);
        RoomPlan.Anchor a = RoomPlan.R1_OBSERVATION_A;
        RoomPlan.Anchor b = RoomPlan.R1_OBSERVATION_B;
        list.add(new Device(0, DeviceType.R1_OBSERVATION, a.x(), a.y(), a.z(), a.facingOrdinal(),
                false, DeviceState.ACTIVE, CHANNEL_TICKS, 0.0D, 0));
        list.add(new Device(1, DeviceType.R1_OBSERVATION, b.x(), b.y(), b.z(), b.facingOrdinal(),
                false, DeviceState.ACTIVE, CHANNEL_TICKS, 0.0D, 0));
        RoomPlan.Anchor t = RoomPlan.R1_TERMINAL;
        list.add(new Device(2, DeviceType.M12_TERMINAL, t.x(), t.y(), t.z(), t.facingOrdinal(),
                terminalMimic, DeviceState.TERMINAL_IDLE, 0, 0.0D,
                terminalMimic ? FLAG_ANOMALY_CUE : 0));
        return new RoomDevices(list);
    }

    /**
     * R2：一台过载供能阵列（id 0）+ 两台 M12 终端（id 1 = 西侧 x=-9，id 2 = 东侧 x=9），
     * 固定一真一拟态。
     *
     * @param westTerminalMimic 单元测试可直接指定西侧终端是否拟态
     */
    public static RoomDevices r2(boolean westTerminalMimic) {
        List<Device> list = new ArrayList<>(3);
        RoomPlan.Anchor power = RoomPlan.R2_POWER_ARRAY;
        list.add(new Device(0, DeviceType.R2_POWER_ARRAY, power.x(), power.y(), power.z(),
                power.facingOrdinal(), false, DeviceState.POWER_HOLD, 0, RESERVE_MAX, 0));
        RoomPlan.Anchor west = RoomPlan.R2_TERMINAL_WEST;
        RoomPlan.Anchor east = RoomPlan.R2_TERMINAL_EAST;
        list.add(new Device(1, DeviceType.M12_TERMINAL, west.x(), west.y(), west.z(),
                west.facingOrdinal(), westTerminalMimic, DeviceState.TERMINAL_IDLE, 0, 0.0D,
                westTerminalMimic ? FLAG_ANOMALY_CUE : 0));
        list.add(new Device(2, DeviceType.M12_TERMINAL, east.x(), east.y(), east.z(),
                east.facingOrdinal(), !westTerminalMimic, DeviceState.TERMINAL_IDLE, 0, 0.0D,
                !westTerminalMimic ? FLAG_ANOMALY_CUE : 0));
        return new RoomDevices(list);
    }

    /**
     * S27 R3 静默病房：id 0 / 1 / 2 为三份模拟记录（RECORD_UNREAD），
     * id 3 为唯一 M12 终端（东翼，由 seed 决定真伪）。M12 永远不占记录名额。
     *
     * @param m12Mimic 单元测试可直接指定东翼 M12 是否拟态
     */
    public static RoomDevices r3(boolean m12Mimic) {
        List<Device> list = new ArrayList<>(4);
        for (int i = 0; i < RoomPlan.R3_RECORDS.size(); i++) {
            RoomPlan.Anchor record = RoomPlan.R3_RECORDS.get(i);
            list.add(new Device(i, DeviceType.R3_RECORD_TERMINAL, record.x(), record.y(),
                    record.z(), record.facingOrdinal(), false, DeviceState.RECORD_UNREAD,
                    0, 0.0D, 0));
        }
        RoomPlan.Anchor terminal = RoomPlan.R3_M12_TERMINAL;
        list.add(new Device(3, DeviceType.M12_TERMINAL, terminal.x(), terminal.y(), terminal.z(),
                terminal.facingOrdinal(), m12Mimic, DeviceState.TERMINAL_IDLE, 0, 0.0D,
                m12Mimic ? FLAG_ANOMALY_CUE : 0));
        return new RoomDevices(list);
    }

    /**
     * S28 R5 环形祷告厅：id 0/1/2 三座祭坛（ACTIVE，20t 读条，永久 DISABLED），
     * id 3/4 两处补给钵（BASIN_READY，一次性）。
     */
    public static RoomDevices r5() {
        List<Device> list = new ArrayList<>(5);
        for (int i = 0; i < RoomPlan.R5_ALTARS.size(); i++) {
            RoomPlan.Anchor altar = RoomPlan.R5_ALTARS.get(i);
            list.add(new Device(i, DeviceType.R5_PRAYER_ALTAR, altar.x(), altar.y(), altar.z(),
                    altar.facingOrdinal(), false, DeviceState.ACTIVE, CHANNEL_TICKS, 0.0D, 0));
        }
        for (int i = 0; i < RoomPlan.R5_BASINS.size(); i++) {
            RoomPlan.Anchor basin = RoomPlan.R5_BASINS.get(i);
            list.add(new Device(3 + i, DeviceType.R5_INNER_BASIN, basin.x(), basin.y(), basin.z(),
                    basin.facingOrdinal(), false, DeviceState.BASIN_READY, 0, 0.0D, 0));
        }
        return new RoomDevices(list);
    }

    /**
     * S29 R4 运输井：id 0/1/2 三处白名单脆弱结构（visualFlags=breakableIndex），
     * id 3/4/5 三处临时资源点（中心 initial available；西/东分别绑定 0/1 并初始 sealed）。
     */
    public static RoomDevices r4() {
        List<Device> list = new ArrayList<>(6);
        for (int i = 0; i < RoomPlan.R4_BREAKABLES.size(); i++) {
            RoomPlan.Anchor anchor = RoomPlan.R4_BREAKABLES.get(i);
            list.add(new Device(i, DeviceType.R4_BREAKABLE, anchor.x(), anchor.y(), anchor.z(),
                    anchor.facingOrdinal(), false, DeviceState.STRUCTURE_INTACT, 0, 0.0D, i));
        }
        for (int i = 0; i < RoomPlan.R4_CACHES.size(); i++) {
            RoomPlan.Anchor cache = RoomPlan.R4_CACHES.get(i);
            int boundBreakable = i == 0 ? 0xF : i - 1;
            DeviceState state = i == 0 ? DeviceState.CACHE_AVAILABLE : DeviceState.CACHE_SEALED;
            list.add(new Device(3 + i, DeviceType.R4_TEMP_CACHE, cache.x(), cache.y(), cache.z(),
                    cache.facingOrdinal(), false, state, 0, 0.0D, boundBreakable));
        }
        return new RoomDevices(list);
    }

    /** S30 R6 回廊：id0 西隐藏机关、id1 东隐藏机关（visualFlags=switchIndex，初始 CONCEALED）。 */
    public static RoomDevices r6() {
        List<Device> list = new ArrayList<>(2);
        for (int i = 0; i < RoomPlan.R6_SWITCHES.size(); i++) {
            RoomPlan.Anchor anchor = RoomPlan.R6_SWITCHES.get(i);
            list.add(new Device(i, DeviceType.R6_HIDDEN_SWITCH, anchor.x(), anchor.y(),
                    anchor.z(), anchor.facingOrdinal(), false, DeviceState.SWITCH_CONCEALED,
                    0, 0.0D, i));
        }
        return new RoomDevices(list);
    }

    /**
     * S31 B1 专属装置：id0/1/2 三座模块封锁终端（visualFlags=HEAVY/STRIKER/BOW），
     * id3..8 六根白名单掩体柱（visualFlags=pillarIndex，初始 STRUCTURE_INTACT）。
     */
    public static RoomDevices b1() {
        List<Device> list = new ArrayList<>(9);
        for (int i = 0; i < RoomPlan.B1_TERMINALS.size(); i++) {
            RoomPlan.Anchor terminal = RoomPlan.B1_TERMINALS.get(i);
            list.add(new Device(i, DeviceType.B1_MODULE_TERMINAL,
                    terminal.x(), terminal.y(), terminal.z(), terminal.facingOrdinal(),
                    false, DeviceState.LOCK_AVAILABLE, 0, 0.0D, i));
        }
        for (int i = 0; i < RoomPlan.B1_PILLARS.size(); i++) {
            RoomPlan.Anchor pillar = RoomPlan.B1_PILLARS.get(i);
            list.add(new Device(3 + i, DeviceType.B1_COVER_PILLAR,
                    pillar.x(), pillar.y(), pillar.z(), pillar.facingOrdinal(),
                    false, DeviceState.STRUCTURE_INTACT, 0, 0.0D, i));
        }
        return new RoomDevices(list);
    }

    /** S31 B2 专属装置：三座三角补给节点（id0/1/2，NODE_ACTIVE，P1 不可断供）。 */
    public static RoomDevices b2() {
        List<Device> list = new ArrayList<>(3);
        for (int i = 0; i < RoomPlan.B2_NODES.size(); i++) {
            RoomPlan.Anchor node = RoomPlan.B2_NODES.get(i);
            list.add(new Device(i, DeviceType.B2_MANA_NODE,
                    node.x(), node.y(), node.z(), node.facingOrdinal(),
                    false, DeviceState.NODE_ACTIVE, 0, 0.0D, i));
        }
        return new RoomDevices(list);
    }

    /** 事件房选项工厂：按事件类型的 2 / 3 个冻结锚点生成，选项元数据编码在 visualFlags。 */
    public static RoomDevices event(RunEventState.EventKind kind) {
        Objects.requireNonNull(kind, "kind");
        List<RoomPlan.Anchor> anchors = kind.optionCount() == 2
                ? List.of(RoomPlan.EVENT_OPTION_2A, RoomPlan.EVENT_OPTION_2B)
                : List.of(RoomPlan.EVENT_OPTION_3A, RoomPlan.EVENT_OPTION_3B,
                RoomPlan.EVENT_OPTION_3C);
        List<Device> list = new ArrayList<>(anchors.size());
        for (int i = 0; i < anchors.size(); i++) {
            RoomPlan.Anchor option = anchors.get(i);
            list.add(new Device(i, DeviceType.EVENT_OPTION, option.x(), option.y(), option.z(),
                    option.facingOrdinal(), false, DeviceState.EVENT_AVAILABLE, 0, 0.0D,
                    encodeEventOptionFlags(kind.ordinal(), i)));
        }
        return new RoomDevices(list);
    }

    public static RoomDevices event(int eventOrdinal, int optionCount) {
        RunEventState.EventKind kind = RunEventState.EventKind.byOrdinal(eventOrdinal);
        if (kind == null) {
            throw new IllegalArgumentException("unknown event ordinal " + eventOrdinal);
        }
        if (optionCount != kind.optionCount()) {
            throw new IllegalArgumentException("optionCount " + optionCount
                    + " does not match " + kind);
        }
        return event(kind);
    }

    /** 无 optionCount 的便捷重载：按 EventKind 冻结的选项数量生成。 */
    public static RoomDevices event(int eventOrdinal) {
        RunEventState.EventKind kind = RunEventState.EventKind.byOrdinal(eventOrdinal);
        if (kind == null) {
            throw new IllegalArgumentException("unknown event ordinal " + eventOrdinal);
        }
        return event(kind);
    }

    // ------------------------------------------------------------ 只读查询

    public List<DeviceView> views() {
        List<DeviceView> out = new ArrayList<>(devices.size());
        for (Device d : devices) {
            out.add(view(d));
        }
        return List.copyOf(out);
    }

    public DeviceView view(int deviceId) {
        Device d = find(deviceId);
        return d == null ? null : view(d);
    }

    public int size() {
        return devices.size();
    }

    private static DeviceView view(Device d) {
        float ratio = 0.0F;
        if (d.type == DeviceType.R2_POWER_ARRAY) {
            ratio = (float) Math.max(0.0D, Math.min(1.0D, d.reserve / RESERVE_MAX));
        }
        return new DeviceView(d.id, d.type, d.x, d.y, d.z, d.facingOrdinal, d.state,
                d.stateStartTick, d.interactionTicks, d.durationTicks, d.targetEntityId,
                d.visualFlags, ratio);
    }

    private Device find(int deviceId) {
        if (deviceId >= 0 && deviceId < devices.size()) {
            Device indexed = devices.get(deviceId);
            if (indexed.id == deviceId) {
                return indexed;
            }
        }
        for (Device d : devices) {
            if (d.id == deviceId) {
                return d;
            }
        }
        return null;
    }

    /** 至少存在一处 R1 观测装置，且全部已 DISABLED。 */
    public boolean allObservationDisabled() {
        boolean any = false;
        for (Device d : devices) {
            if (d.type == DeviceType.R1_OBSERVATION) {
                any = true;
                if (d.state != DeviceState.DISABLED) {
                    return false;
                }
            }
        }
        return any;
    }

    public boolean hasObservations() {
        for (Device d : devices) {
            if (d.type == DeviceType.R1_OBSERVATION) {
                return true;
            }
        }
        return false;
    }

    /** R3 已收集的模拟记录数；只统计 R3_RECORD_TERMINAL，M12 永远不占名额。 */
    public int collectedRecordCount() {
        int collected = 0;
        for (Device d : devices) {
            if (d.type == DeviceType.R3_RECORD_TERMINAL
                    && d.state == DeviceState.RECORD_COLLECTED) {
                collected++;
            }
        }
        return collected;
    }

    /** R3 是否存在记录终端且三份全部收齐。没有记录终端的房间恒为 false。 */
    public boolean allRecordsCollected() {
        int total = 0;
        int collected = 0;
        for (Device d : devices) {
            if (d.type == DeviceType.R3_RECORD_TERMINAL) {
                total++;
                if (d.state == DeviceState.RECORD_COLLECTED) {
                    collected++;
                }
            }
        }
        return total > 0 && collected == total;
    }

    public int totalPrayerAltars() {
        int total = 0;
        for (Device d : devices) {
            if (d.type == DeviceType.R5_PRAYER_ALTAR) {
                total++;
            }
        }
        return total;
    }

    public int disruptedPrayerAltars() {
        int count = 0;
        for (Device d : devices) {
            if (d.type == DeviceType.R5_PRAYER_ALTAR
                    && d.state == DeviceState.DISABLED) {
                count++;
            }
        }
        return count;
    }

    /** 至少存在 1 座祷告祭坛且全部永久 DISABLED 才为 true。 */
    public boolean allPrayerAltarsDisrupted() {
        int total = 0;
        int disrupted = 0;
        for (Device d : devices) {
            if (d.type == DeviceType.R5_PRAYER_ALTAR) {
                total++;
                if (d.state == DeviceState.DISABLED) {
                    disrupted++;
                }
            }
        }
        return total > 0 && disrupted == total;
    }

    /** 事件房是否已选出一项（任意 EVENT_CHOSEN）。 */
    public boolean eventResolved() {
        for (Device d : devices) {
            if (d.type == DeviceType.EVENT_OPTION && d.state == DeviceState.EVENT_CHOSEN) {
                return true;
            }
        }
        return false;
    }

    // ---- S29 R4 白名单结构 / 临时资源点

    public int brokenStructureCount() {
        int count = 0;
        for (Device d : devices) {
            if (d.type == DeviceType.R4_BREAKABLE && d.state == DeviceState.STRUCTURE_BROKEN) {
                count++;
            }
        }
        return count;
    }

    public int totalBreakableCount() {
        int count = 0;
        for (Device d : devices) {
            if (d.type == DeviceType.R4_BREAKABLE) {
                count++;
            }
        }
        return count;
    }

    /**
     * 距离玩家 (x,z) 最近的、当前 CACHE_AVAILABLE 的临时资源点只读视图。
     * 无可用资源时返回 null；M11 运行时同步坐标和玩家调试都走这一个确定性入口。
     */
    public DeviceView nearestAvailableCache(double x, double z) {
        Device best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (Device d : devices) {
            if (d.type != DeviceType.R4_TEMP_CACHE
                    || d.state != DeviceState.CACHE_AVAILABLE) {
                continue;
            }
            double dx = d.x + 0.5D - x;
            double dz = d.z + 0.5D - z;
            double dist = dx * dx + dz * dz;
            if (dist < bestDist - 1.0E-12D
                    || (Math.abs(dist - bestDist) <= 1.0E-12D
                    && (best == null || d.id < best.id))) {
                best = d;
                bestDist = dist;
            }
        }
        return best == null ? null : view(best);
    }

    /**
     * S29 M10 白名单重砸结算：所有仍 STRUCTURE_INTACT 且落点水平距离 <=4.2 的
     * R4_BREAKABLE 变 BROKEN，并立即可解封同 breakableIndex 的 SEALED 资源点。
     * 不改任何方块、不调用原版自由爆炸；返回的 Events 含 brokenStructures 供运行时提示/刷新。
     */
    public Events onBreakerSlam(double impactX, double impactY, double impactZ) {
        Events events = new Events();
        for (Device d : devices) {
            if (d.type != DeviceType.R4_BREAKABLE || d.state != DeviceState.STRUCTURE_INTACT) {
                continue;
            }
            double dx = d.x + 0.5D - impactX;
            double dz = d.z + 0.5D - impactZ;
            if (Math.hypot(dx, dz) > BREAKER_SMASH_RANGE) {
                continue;
            }
            int breakableIndex = d.visualFlags & 0xF;
            d.state = DeviceState.STRUCTURE_BROKEN;
            d.stateStartTick = lastTick;
            d.interactionTicks = 0;
            events.brokenStructures.add(new BrokenStructure(d.id, breakableIndex));
            for (Device cache : devices) {
                if (cache.type == DeviceType.R4_TEMP_CACHE
                        && cache.state == DeviceState.CACHE_SEALED
                        && (cache.visualFlags & 0xF) == breakableIndex) {
                    cache.state = DeviceState.CACHE_AVAILABLE;
                    cache.stateStartTick = lastTick;
                    cache.targetEntityId = 0;
                    cache.interactionTicks = 0;
                }
            }
        }
        // S31 B1 重刃 P3 同样只按落点与白名单 1×3 掩体柱切换状态，绝不触发自由爆炸。
        for (Device d : devices) {
            if (d.type != DeviceType.B1_COVER_PILLAR || d.state != DeviceState.STRUCTURE_INTACT) {
                continue;
            }
            double dx = d.x + 0.5D - impactX;
            double dz = d.z + 0.5D - impactZ;
            if (Math.hypot(dx, dz) > BREAKER_SMASH_RANGE) {
                continue;
            }
            int pillarIndex = d.visualFlags & 0xF;
            d.state = DeviceState.STRUCTURE_BROKEN;
            d.stateStartTick = lastTick;
            d.interactionTicks = 0;
            events.brokenStructures.add(new BrokenStructure(d.id, pillarIndex));
        }
        return events;
    }

    /** 仅 CACHE_AVAILABLE 能被 M11 吃掉；重复调用严格 no-op。 */
    public boolean consumeCacheByMob(int deviceId) {
        Device d = find(deviceId);
        if (d == null || d.type != DeviceType.R4_TEMP_CACHE
                || d.state != DeviceState.CACHE_AVAILABLE) {
            return false;
        }
        d.state = DeviceState.CACHE_CONSUMED_BY_MOB;
        d.stateStartTick = lastTick;
        d.targetEntityId = 0;
        d.interactionTicks = 0;
        return true;
    }

    // ---- S30 R6 低理智手动侦察标点

    /**
     * 低理智侦察位放置 8 秒共享标点。理智比例 >=70% / NaN / 非法参数直接拒绝；
     * 同一发送者最多同时 3 个，超限时先顶掉其最旧的一个。
     */
    public boolean addScoutPing(int senderEntityId, PingKind kind, int x, int y, int z,
                                double senderSanityRatio) {
        if (senderEntityId < 0 || kind == null || !Double.isFinite(senderSanityRatio)
                || senderSanityRatio >= SCOUT_SANITY_THRESHOLD) {
            return false;
        }
        List<Device> mine = new ArrayList<>();
        for (Device d : devices) {
            if (d.type == DeviceType.SCOUT_PING && d.targetEntityId == senderEntityId) {
                mine.add(d);
            }
        }
        while (mine.size() >= MAX_SCOUT_PINGS_PER_SENDER) {
            Device oldest = mine.remove(0);
            devices.remove(oldest);
        }
        Device ping = new Device(nextPingDeviceId++, DeviceType.SCOUT_PING, x, y, z, 0,
                false, DeviceState.PING_ACTIVE, SCOUT_PING_DURATION_TICKS, 0.0D, kind.ordinal());
        ping.targetEntityId = senderEntityId;
        ping.interactionTicks = SCOUT_PING_DURATION_TICKS;
        ping.stateStartTick = lastTick;
        devices.add(ping);
        return true;
    }

    public int scoutPingCountForSender(int senderEntityId) {
        int count = 0;
        for (Device d : devices) {
            if (d.type == DeviceType.SCOUT_PING && d.targetEntityId == senderEntityId) {
                count++;
            }
        }
        return count;
    }

    /** 只测观察用：内部真伪，绝不进 view。 */
    boolean isMimic(int deviceId) {
        Device d = find(deviceId);
        return d != null && d.mimic;
    }

    // ------------------------------------------------------------ 交互入口

    /**
     * 普通右键（{@code Action.INTERACT}）。
     *
     * @param distance   玩家到装置锚点的距离；R1 要求 {@code <= 3.8}
     * @param facingDot  玩家相对装置的水平方向 · 装置朝向（1=正前，-1=正后）；只有 M12 用到
     * @param now        服务端 gameTime
     */
    public Events use(int deviceId, int playerId, double distance, double facingDot, long now) {
        lastTick = now;
        Device d = find(deviceId);
        Events events = new Events();
        if (d == null) {
            return events;
        }
        switch (d.type) {
            case R1_OBSERVATION -> useObservation(d, playerId, distance, now);
            case R2_POWER_ARRAY -> cyclePower(d, playerId, now);
            case M12_TERMINAL -> useTerminal(d, playerId, facingDot, now, events);
            case R3_RECORD_TERMINAL -> useRecordTerminal(d, playerId, distance, now);
            case R5_PRAYER_ALTAR -> useObservation(d, playerId, distance, now);
            case R5_INNER_BASIN -> useBasin(d, playerId, distance, now, events);
            case EVENT_OPTION -> useEventOption(d, playerId, distance, now, events);
            case R4_BREAKABLE -> {
                // S29：白名单结构只能由 M10 重砸回调破拆，玩家右键无效。
            }
            case R4_TEMP_CACHE -> useCache(d, playerId, distance, now, events);
            case R6_HIDDEN_SWITCH -> useHiddenSwitch(d, playerId, distance, now, events);
            case SCOUT_PING -> {
                // S30：侦察标点只由 /ew ping 命令创建，不能右键改状态。
            }
            case B1_MODULE_TERMINAL -> useModuleTerminal(d, playerId, distance, now, events);
            case B1_COVER_PILLAR -> {
                // S31：掩体柱只能被 B1 重刃 / M10 重砸白名单破拆，玩家右键无效。
            }
            case B2_MANA_NODE -> useManaNode(d, playerId, distance, now);
        }
        return events;
    }

    /**
     * 统一动作入口（客户端 R2 四态图标菜单发来的明确动作，以及 {@code ARM_BACK}）。
     * {@code INTERACT} 等价于 {@link #use}。
     */
    public Events act(int deviceId, Action action, int playerId, double distance, double facingDot, long now) {
        lastTick = now;
        if (action == null) {
            return new Events();
        }
        if (action == Action.INTERACT) {
            return use(deviceId, playerId, distance, facingDot, now);
        }
        Device d = find(deviceId);
        Events events = new Events();
        if (d == null) {
            return events;
        }
        switch (action) {
            case SET_HOLD -> setPower(d, DeviceState.POWER_HOLD, playerId, now);
            case SET_CUT -> setPower(d, DeviceState.POWER_CUT, playerId, now);
            case SET_TRANSFER -> setPower(d, DeviceState.POWER_TRANSFER, playerId, now);
            case SET_DESTROY -> setDestroy(d, now);
            case ARM_BACK -> armBackInternal(d, facingDot, now);
            case INTERACT -> {
                // handled above
            }
        }
        return events;
    }

    /** 显式 ARM_BACK（不透传距离；运行时已校验可达性）。只有拟态终端背面才会生效。 */
    public Events armBack(int deviceId, int playerId, double facingDot, long now) {
        lastTick = now;
        Device d = find(deviceId);
        Events events = new Events();
        if (d != null) {
            armBackInternal(d, facingDot, now);
        }
        return events;
    }

    // ---- R1

    private void useObservation(Device d, int playerId, double distance, long now) {
        if (d.state != DeviceState.ACTIVE) {
            return;
        }
        // 超出开始距离（包括 NaN / 负数）不接受。
        if (!(distance >= 0.0D) || distance > CHANNEL_START_RANGE) {
            return;
        }
        d.state = DeviceState.CHANNELING;
        d.stateStartTick = now;
        d.targetEntityId = playerId;
        d.interactionTicks = 0;
        d.durationTicks = CHANNEL_TICKS;
    }

    /**
     * 玩家受伤（或任何需要打断）时调用：该玩家正在读条的全部观测装置立即退回 ACTIVE，
     * 进度归 0。
     *
     * @return 被打断的装置数量
     */
    public int interruptChannel(int playerId) {
        int count = 0;
        for (Device d : devices) {
            if ((d.type == DeviceType.R1_OBSERVATION || d.type == DeviceType.R5_PRAYER_ALTAR)
                    && d.state == DeviceState.CHANNELING
                    && d.targetEntityId == playerId) {
                resetObservation(d, lastTick);
                count++;
            }
        }
        return count;
    }

    private static void resetObservation(Device d, long now) {
        d.state = DeviceState.ACTIVE;
        d.interactionTicks = 0;
        d.targetEntityId = 0;
        d.stateStartTick = now;
        d.durationTicks = CHANNEL_TICKS;
    }

    // ---- R3 模拟记录终端

    /**
     * 3.8 格内右键首次收集；COLLECTED 后再右键是纯幂等 no-op，
     * 不可能被重复计数，也不会被 M12 的真伪状态影响。
     */
    private void useRecordTerminal(Device d, int playerId, double distance, long now) {
        if (d.type != DeviceType.R3_RECORD_TERMINAL
                || d.state != DeviceState.RECORD_UNREAD) {
            return;
        }
        if (!(distance >= 0.0D) || !Double.isFinite(distance)
                || distance > RECORD_INTERACT_RANGE) {
            return;
        }
        d.state = DeviceState.RECORD_COLLECTED;
        d.stateStartTick = now;
        d.targetEntityId = playerId;
        d.interactionTicks = 1;
        d.durationTicks = 1;
    }

    // ---- S28 R5 补给钵 / 事件选项

    private void useBasin(Device d, int playerId, double distance, long now, Events events) {
        if (d.type != DeviceType.R5_INNER_BASIN || d.state != DeviceState.BASIN_READY) {
            return;
        }
        if (!(distance >= 0.0D) || !Double.isFinite(distance)
                || distance > CHANNEL_START_RANGE) {
            return;
        }
        d.state = DeviceState.BASIN_USED;
        d.stateStartTick = now;
        d.targetEntityId = playerId;
        d.interactionTicks = 1;
        d.durationTicks = 1;
        events.basinGrants.add(new BasinGrant(d.id, playerId));
    }

    private void useEventOption(Device d, int playerId, double distance, long now, Events events) {
        if (d.type != DeviceType.EVENT_OPTION || d.state != DeviceState.EVENT_AVAILABLE) {
            return;
        }
        if (!(distance >= 0.0D) || !Double.isFinite(distance)
                || distance > EVENT_INTERACT_RANGE) {
            return;
        }
        int eventOrdinal = decodeEventOrdinal(d.visualFlags);
        int optionIndex = decodeEventOptionIndex(d.visualFlags);
        d.state = DeviceState.EVENT_CHOSEN;
        d.stateStartTick = now;
        d.targetEntityId = playerId;
        d.interactionTicks = 1;
        d.durationTicks = 1;
        for (Device other : devices) {
            if (other != d && other.type == DeviceType.EVENT_OPTION
                    && other.state == DeviceState.EVENT_AVAILABLE) {
                other.state = DeviceState.EVENT_LOCKED;
                other.stateStartTick = now;
                other.targetEntityId = playerId;
                other.interactionTicks = 0;
                other.durationTicks = 0;
            }
        }
        events.eventSelections.add(new EventSelection(d.id, eventOrdinal, optionIndex, playerId));
    }

    private void useCache(Device d, int playerId, double distance, long now, Events events) {
        if (d.type != DeviceType.R4_TEMP_CACHE || d.state != DeviceState.CACHE_AVAILABLE) {
            return;
        }
        if (!(distance >= 0.0D) || !Double.isFinite(distance)
                || distance > CHANNEL_START_RANGE) {
            return;
        }
        d.state = DeviceState.CACHE_COLLECTED;
        d.stateStartTick = now;
        d.targetEntityId = playerId;
        d.interactionTicks = 1;
        d.durationTicks = 1;
        events.cachePickups.add(new CachePickup(d.id, playerId));
    }

    private void useHiddenSwitch(Device d, int playerId, double distance, long now, Events events) {
        if (d.type != DeviceType.R6_HIDDEN_SWITCH || d.state != DeviceState.SWITCH_CONCEALED) {
            return;
        }
        if (!(distance >= 0.0D) || !Double.isFinite(distance)
                || distance > CHANNEL_START_RANGE) {
            return;
        }
        d.state = DeviceState.SWITCH_TRIGGERED;
        d.stateStartTick = now;
        d.targetEntityId = playerId;
        d.interactionTicks = 1;
        d.durationTicks = 1;
        events.hiddenSwitchTriggers.add(new HiddenSwitchTrigger(d.id, d.visualFlags & 0xF, playerId));
    }

    // ---- S31 B1 模块封锁终端 / B2 补给节点

    private void useModuleTerminal(Device d, int playerId, double distance, long now, Events events) {
        if (d.type != DeviceType.B1_MODULE_TERMINAL || d.state != DeviceState.LOCK_AVAILABLE) {
            return;
        }
        if (!(distance >= 0.0D) || !Double.isFinite(distance) || distance > B1_TERMINAL_RANGE) {
            return;
        }
        if (activeLockCount() >= BossBrain.Arbiter.MAX_SIMULTANEOUS_LOCKS) {
            return;
        }
        d.state = DeviceState.LOCK_ACTIVE;
        d.stateStartTick = now;
        d.targetEntityId = playerId;
        d.durationTicks = B1_LOCK_DURATION_TICKS;
        d.interactionTicks = B1_LOCK_DURATION_TICKS;
        events.moduleLocks.add(new ModuleLock(d.id, d.visualFlags & 0xF, playerId));
    }

    private void useManaNode(Device d, int playerId, double distance, long now) {
        if (d.type != DeviceType.B2_MANA_NODE || !bossNodesDisruptable
                || d.state != DeviceState.NODE_ACTIVE) {
            return;
        }
        if (!(distance >= 0.0D) || !Double.isFinite(distance)
                || distance > CHANNEL_START_RANGE) {
            return;
        }
        d.state = DeviceState.CHANNELING;
        d.stateStartTick = now;
        d.targetEntityId = playerId;
        d.interactionTicks = 0;
        d.durationTicks = B2_NODE_CHANNEL_TICKS;
    }

    /** 当前进行中的 B1 模块封锁数（仅 LOCK_ACTIVE）；供并发上限裁决与测试读取。 */
    public int activeLockCount() {
        int count = 0;
        for (Device d : devices) {
            if (d.type == DeviceType.B1_MODULE_TERMINAL && d.state == DeviceState.LOCK_ACTIVE) {
                count++;
            }
        }
        return count;
    }

    /** 当前仍供能的 B2 节点数（NODE_ACTIVE 或正在 20t 引导的 CHANNELING）。 */
    public int activeManaNodeCount() {
        int count = 0;
        for (Device d : devices) {
            if (d.type == DeviceType.B2_MANA_NODE
                    && (d.state == DeviceState.NODE_ACTIVE || d.state == DeviceState.CHANNELING)) {
                count++;
            }
        }
        return count;
    }

    public void setBossNodesDisruptable(boolean disruptable) {
        this.bossNodesDisruptable = disruptable;
        if (!disruptable) {
            for (Device d : devices) {
                if (d.type == DeviceType.B2_MANA_NODE && d.state == DeviceState.CHANNELING) {
                    d.state = DeviceState.NODE_ACTIVE;
                    d.targetEntityId = 0;
                    d.interactionTicks = 0;
                    d.durationTicks = 0;
                }
            }
        }
    }

    public boolean bossNodesDisruptable() {
        return this.bossNodesDisruptable;
    }

    /** 兼容命名：B2 节点是否允许断供。 */
    public void setNodesDisruptable(boolean disruptable) {
        setBossNodesDisruptable(disruptable);
    }

    public boolean nodesDisruptable() {
        return bossNodesDisruptable();
    }

    // ---- R2 四态

    /** 普通右键循环：HOLD → CUT → TRANSFER → HOLD（DESTROYED 永久拒绝）。 */
    private void cyclePower(Device d, int playerId, long now) {
        if (d.state == DeviceState.POWER_DESTROYED) {
            return;
        }
        clearDestroyConfirm(d);
        switch (d.state) {
            case POWER_HOLD -> setPowerState(d, DeviceState.POWER_CUT, 0, now);
            case POWER_CUT -> setPowerState(d, DeviceState.POWER_TRANSFER, playerId, now);
            case POWER_TRANSFER -> setPowerState(d, DeviceState.POWER_HOLD, 0, now);
            default -> {
                // not a power state
            }
        }
    }

    private void setPower(Device d, DeviceState target, int playerId, long now) {
        if (d.type != DeviceType.R2_POWER_ARRAY || d.state == DeviceState.POWER_DESTROYED) {
            return;
        }
        clearDestroyConfirm(d);
        switch (target) {
            case POWER_HOLD, POWER_CUT -> setPowerState(d, target, 0, now);
            case POWER_TRANSFER -> {
                if (d.reserve > EPS) {
                    setPowerState(d, DeviceState.POWER_TRANSFER, playerId, now);
                } else {
                    // 储能已空：转入转移态等于直接回到 CUT。
                    d.reserve = 0.0D;
                    setPowerState(d, DeviceState.POWER_CUT, 0, now);
                }
            }
            default -> {
                // no-op
            }
        }
    }

    private static void setPowerState(Device d, DeviceState target, int targetEntityId, long now) {
        d.state = target;
        d.stateStartTick = now;
        d.targetEntityId = targetEntityId;
        d.interactionTicks = 0;
    }

    /**
     * SET_DESTROY 的二次确认：首次置 {@link #FLAG_DESTROY_CONFIRM} 并记下时刻；
     * 60 tick 内再次调用才进入 {@code POWER_DESTROYED}（并排队一次性 shatter 事件）。
     * 超时后再次 SET_DESTROY 会重新置确认位（防误触）。
     */
    private void setDestroy(Device d, long now) {
        if (d.type != DeviceType.R2_POWER_ARRAY || d.state == DeviceState.POWER_DESTROYED) {
            return;
        }
        if (d.destroyConfirmAt != Long.MIN_VALUE
                && now - d.destroyConfirmAt >= 0L
                && now - d.destroyConfirmAt <= DESTROY_CONFIRM_TICKS) {
            // 第二次确认：永久破坏。
            d.state = DeviceState.POWER_DESTROYED;
            d.stateStartTick = now;
            d.targetEntityId = 0;
            d.interactionTicks = 0;
            d.reserve = 0.0D;
            d.destroyConfirmAt = Long.MIN_VALUE;
            d.visualFlags &= ~FLAG_DESTROY_CONFIRM;
            shatterPending = true;
        } else {
            d.destroyConfirmAt = now;
            d.visualFlags |= FLAG_DESTROY_CONFIRM;
        }
    }

    private static void clearDestroyConfirm(Device d) {
        if (d.type == DeviceType.R2_POWER_ARRAY) {
            d.destroyConfirmAt = Long.MIN_VALUE;
            d.visualFlags &= ~FLAG_DESTROY_CONFIRM;
        }
    }

    // ---- M12 终端

    private void useTerminal(Device d, int playerId, double facingDot, long now, Events events) {
        if (d.mimic) {
            if (d.state != DeviceState.TERMINAL_IDLE) {
                return;
            }
            if (facingDot < BACK_DOT) {
                // 背面右键 = ARM_BACK：布设陷阱，不攻击玩家。
                d.state = DeviceState.TERMINAL_ARMED;
                d.stateStartTick = now;
            } else {
                triggerTerminal(d, EnemyKind.M1_DISGUISED, playerId, now, events);
            }
        } else if (d.state == DeviceState.TERMINAL_IDLE) {
            // 真终端：正面 / 背面 右键都只发一次补给。
            d.state = DeviceState.TERMINAL_USED;
            d.stateStartTick = now;
            events.supplies.add(new SupplyGrant(d.id, playerId));
        }
    }

    private void armBackInternal(Device d, double facingDot, long now) {
        if (d.type != DeviceType.M12_TERMINAL || !d.mimic || d.state != DeviceState.TERMINAL_IDLE) {
            return;
        }
        if (facingDot < BACK_DOT) {
            d.state = DeviceState.TERMINAL_ARMED;
            d.stateStartTick = now;
        }
    }

    private static void triggerTerminal(Device d, EnemyKind kind, int playerId, long now, Events events) {
        d.state = DeviceState.TERMINAL_TRIGGERED;
        d.stateStartTick = now;
        events.ambushes.add(new Ambush(d.id, kind, d.x, d.y, d.z, true));
    }

    // ------------------------------------------------------------ Tick

    /**
     * 推进一 tick，并返回本 tick 需要运行时落实的外部效果。
     *
     * <p>顺序：R1 读条（距离 / 打断判定后 +1，满 20 转 DISABLED）→ R2 四态结算（HOLD 产出 1.5 MP /
     * TRANSFER 消耗 1.5 储能并给受益者回 1.5 MP，归 0 自动切 CUT）→ 已布设 M12 的敌怪接近触发 →
     * 一次性 shatter 事件 → 观测全关闭的一次性信号。
     *
     * @param now 服务端 gameTime
     */
    public Events tick(long now, TickInput input) {
        Objects.requireNonNull(input, "input");
        lastTick = now;
        Events events = new Events();
        for (Device d : List.copyOf(devices)) {
            if (d.type == DeviceType.SCOUT_PING) {
                d.interactionTicks = Math.max(0, d.interactionTicks - 1);
                d.durationTicks = Math.max(0, d.durationTicks - 1);
                continue;
            }
            switch (d.type) {
                case R1_OBSERVATION -> tickObservation(d, now, input, events);
                case R2_POWER_ARRAY -> tickPower(d, now, events);
                case M12_TERMINAL -> tickTerminal(d, now, input, events);
                case R3_RECORD_TERMINAL -> {
                    // 记录只由玩家右键即时变更；没有读条、衰减或自动收集。
                }
                case R5_PRAYER_ALTAR -> tickPrayerAltar(d, now, input);
                case R5_INNER_BASIN, EVENT_OPTION -> {
                    // 补给与事件选项只由玩家一次性右键结算。
                }
                case R4_BREAKABLE, R4_TEMP_CACHE -> {
                    // S29：破拆只由 M10 的 onBreakerSlam 回调，资源点只由玩家 / M11 即时消费。
                }
                case R6_HIDDEN_SWITCH -> {
                    // S30：隐藏机关只由玩家一次性右键触发，全队共享状态。
                }
                case B1_MODULE_TERMINAL -> tickModuleTerminal(d);
                case B1_COVER_PILLAR -> {
                    // S31：掩体柱只由白名单重砸破拆，无自动衰减。
                }
                case B2_MANA_NODE -> tickManaNode(d, now, input);
            }
        }
        devices.removeIf(d -> d.type == DeviceType.SCOUT_PING
                && (d.interactionTicks <= 0 || d.durationTicks <= 0));
        if (shatterPending) {
            shatterPending = false;
            events.shatterDrainEnemyMana = true;
        }
        boolean all = allObservationDisabled();
        if (all && !allObservationDisabledReported) {
            allObservationDisabledReported = true;
            events.allObservationDisabled = true;
        }
        return events;
    }

    private void tickModuleTerminal(Device d) {
        if (d.state != DeviceState.LOCK_ACTIVE) {
            return;
        }
        d.interactionTicks = Math.max(0, d.interactionTicks - 1);
        d.durationTicks = Math.max(0, d.durationTicks - 1);
        if (d.interactionTicks <= 0 || d.durationTicks <= 0) {
            d.state = DeviceState.LOCK_AVAILABLE;
            d.targetEntityId = 0;
            d.interactionTicks = 0;
            d.durationTicks = 0;
        }
    }

    private void tickManaNode(Device d, long now, TickInput input) {
        if (d.state != DeviceState.CHANNELING) {
            return;
        }
        if (!bossNodesDisruptable) {
            d.state = DeviceState.NODE_ACTIVE;
            d.targetEntityId = 0;
            d.interactionTicks = 0;
            d.durationTicks = 0;
            return;
        }
        double distance = input.channelDistance(d.id, d.targetEntityId);
        if (!(distance >= 0.0D) || distance > CHANNEL_KEEP_RANGE) {
            d.state = DeviceState.NODE_ACTIVE;
            d.targetEntityId = 0;
            d.interactionTicks = 0;
            d.durationTicks = 0;
            return;
        }
        d.interactionTicks++;
        if (d.interactionTicks >= B2_NODE_CHANNEL_TICKS) {
            d.state = DeviceState.NODE_DISRUPTED;
            d.stateStartTick = now;
            d.targetEntityId = 0;
            d.interactionTicks = B2_NODE_CHANNEL_TICKS;
            d.durationTicks = B2_NODE_CHANNEL_TICKS;
        }
    }

    private void tickObservation(Device d, long now, TickInput input, Events events) {
        if (d.state != DeviceState.CHANNELING) {
            return;
        }
        double distance = input.channelDistance(d.id, d.targetEntityId);
        // NaN / 负数 = 玩家已经不在了；> 4.0 = 离开读条范围：立即打断并归零。
        if (!(distance >= 0.0D) || distance > CHANNEL_KEEP_RANGE) {
            resetObservation(d, now);
            return;
        }
        d.interactionTicks++;
        if (d.interactionTicks >= CHANNEL_TICKS) {
            d.interactionTicks = CHANNEL_TICKS;
            d.state = DeviceState.DISABLED;
            d.stateStartTick = now;
            d.targetEntityId = 0;
            events.observationsCompleted.add(d.id);
        }
    }

    private void tickPrayerAltar(Device d, long now, TickInput input) {
        if (d.state != DeviceState.CHANNELING) {
            return;
        }
        double distance = input.channelDistance(d.id, d.targetEntityId);
        if (!(distance >= 0.0D) || distance > CHANNEL_KEEP_RANGE) {
            resetObservation(d, now);
            return;
        }
        d.interactionTicks++;
        if (d.interactionTicks >= CHANNEL_TICKS) {
            d.interactionTicks = CHANNEL_TICKS;
            d.state = DeviceState.DISABLED;
            d.stateStartTick = now;
            d.targetEntityId = 0;
        }
    }

    private void tickPower(Device d, long now, Events events) {
        if (d.type != DeviceType.R2_POWER_ARRAY) {
            return;
        }
        if (d.destroyConfirmAt != Long.MIN_VALUE
                && (now - d.destroyConfirmAt > DESTROY_CONFIRM_TICKS || now < d.destroyConfirmAt)) {
            // 60 tick 内没有第二次确认：清掉确认位（不改变当前四态）。
            d.destroyConfirmAt = Long.MIN_VALUE;
            d.visualFlags &= ~FLAG_DESTROY_CONFIRM;
        }
        switch (d.state) {
            case POWER_HOLD -> events.enemyManaPerEnemy = ENEMY_MANA_PER_TICK;
            case POWER_TRANSFER -> {
                if (d.reserve > EPS) {
                    double grant = Math.min(ENEMY_MANA_PER_TICK, d.reserve);
                    d.reserve -= grant;
                    events.playerManaGrant = grant;
                    events.playerManaTargetId = d.targetEntityId;
                    if (d.reserve <= EPS) {
                        d.reserve = 0.0D;
                        setPowerState(d, DeviceState.POWER_CUT, 0, now);
                    }
                } else {
                    d.reserve = 0.0D;
                    setPowerState(d, DeviceState.POWER_CUT, 0, now);
                }
            }
            default -> {
                // HOLD / CUT / DESTROYED: no per-tick grant.
            }
        }
    }

    private void tickTerminal(Device d, long now, TickInput input, Events events) {
        if (!d.mimic || d.state != DeviceState.TERMINAL_ARMED) {
            return;
        }
        double nearest = input.nearestEnemyDistance(d.id);
        if (nearest >= 0.0D && nearest <= TRAP_RANGE) {
            triggerTerminal(d, EnemyKind.M1_FERAL, 0, now, events);
        }
    }
}
