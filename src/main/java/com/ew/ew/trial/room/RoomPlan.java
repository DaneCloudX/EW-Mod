package com.ew.ew.trial.room;

import java.util.List;
import java.util.Objects;

import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.trial.TrialRun;

import net.minecraft.world.phys.AABB;

/**
 * S26.3 试炼房间的**唯一坐标来源**：空间常数、站点映射、精确冻结的锚点与默认出生点。
 *
 * <p>纯坐标 / 蓝图锚点，零客户端依赖。建筑层（{@link RoomBuilder}）、运行时
 * （{@link RoomRuntime}）、{@link com.ew.ew.trial.Trials} 与调试命令全部从这里读坐标，
 * 不允许再各自硬编码一套。
 *
 * <p>冻结空间：{@code x ∈ [-15, 15]}、{@code z ∈ [-15, 15]}、{@code y ∈ [64, 78]}，
 * 即 31×31×15；北墙终端统一在 {@code z = -15}。S27 的 R3 静默病房沿用同一空间。
 */
public final class RoomPlan {

    // ------------------------------------------------------------ 空间常数

    public static final int MIN_X = -15;
    public static final int MAX_X = 15;
    public static final int MIN_Z = -15;
    public static final int MAX_Z = 15;
    public static final int FLOOR_Y = 64;
    public static final int CEILING_Y = 78;
    public static final int NORTH_WALL_Z = -15;
    public static final int SOUTH_WALL_Z = 15;

    /** 玩家默认出生点（脚底坐标）与朝向（面北）。 */
    public static final double SPAWN_X = 0.5D;
    public static final double SPAWN_Y = 65.0D;
    public static final double SPAWN_Z = 12.5D;
    public static final float SPAWN_YAW = 180.0F;

    /** 北墙终端 / 光门的冻结区域（{@code z = NORTH_WALL_Z}）。 */
    public static final int TERMINAL_HALF_WIDTH = 6;
    public static final int TERMINAL_MIN_Y = 65;
    public static final int TERMINAL_MAX_Y = 68;
    /** 三盏奖励灯位于 x = -5 / 0 / +5。 */
    public static final int PICK_LAMP_SPACING = 5;
    /** 两扇光门（只有一扇时改走中门）。 */
    public static final int ROUTE_DOOR_OFFSET = 3;

    // ------------------------------------------------------------ 房间类型

    /** 房间玩法类型。{@code LEGACY} 沿用原有五关节奏。 */
    public enum RoomKind {
        LEGACY,
        R1_OBSERVATION,
        R2_POWER,
        R3_SILENT_WARD
    }

    /**
     * 站点 → 房间类型。
     * <ul>
     *   <li>{@code RELAY} → R1 交叉观测廊</li>
     *   <li>{@code VAULT} → R2 过载供能室</li>
     *   <li>{@code INFIRMARY} → S27 R3 静默病房</li>
     *   <li>其余（ENTRY / NEST / CORE）→ LEGACY</li>
     * </ul>
     */
    public static RoomKind forSite(TrialRun.Room site) {
        Objects.requireNonNull(site, "site");
        return switch (site) {
            case RELAY -> RoomKind.R1_OBSERVATION;
            case VAULT -> RoomKind.R2_POWER;
            case INFIRMARY -> RoomKind.R3_SILENT_WARD;
            case ENTRY, NEST, CORE -> RoomKind.LEGACY;
        };
    }

    public static boolean usesDevices(RoomKind kind) {
        return kind == RoomKind.R1_OBSERVATION || kind == RoomKind.R2_POWER
                || kind == RoomKind.R3_SILENT_WARD;
    }

    // ------------------------------------------------------------ 清场边界

    /**
     * 安全清场 / 实体清扫边界：{@code AABB(-16, 63, -16, 17, 80, 17)}。
     * 比房间本体大一圈、高一格，用来扫掉墙边 / 地板下的残留掉落物与实体。
     */
    public static AABB clearBounds() {
        return new AABB(-16.0D, 63.0D, -16.0D, 17.0D, 80.0D, 17.0D);
    }

    /** 房间本体（含地板下方一层）的连续边界，供运行时判断玩家是否在房内。 */
    public static AABB roomBounds() {
        return new AABB(MIN_X, FLOOR_Y - 1, MIN_Z, MAX_X + 1, CEILING_Y + 1, MAX_Z + 1);
    }

    public static boolean inside(int x, int y, int z) {
        return x >= MIN_X && x <= MAX_X && y >= FLOOR_Y && y <= CEILING_Y
                && z >= MIN_Z && z <= MAX_Z;
    }

    public static boolean inside(double x, double z) {
        return x >= MIN_X && x <= MAX_X + 1 && z >= MIN_Z && z <= MAX_Z + 1;
    }

    // ------------------------------------------------------------ 小值类型

    /** 连续坐标点（实体出生点 / 掩体中心）。 */
    public record Point(double x, double y, double z) {
    }

    /** 方块锚点 + 朝向序号（0=NORTH, 1=EAST, 2=SOUTH, 3=WEST）。 */
    public record Anchor(int x, int y, int z, int facingOrdinal) {
        public Anchor {
            if (facingOrdinal < 0 || facingOrdinal > 3) {
                throw new IllegalArgumentException("facingOrdinal must be 0..3");
            }
        }
    }

    /** 高台平台（闭区间，floorY 是最高一层实心方块的 y）。 */
    public record Platform(int minX, int maxX, int minZ, int maxZ, int floorY) {
        public boolean contains(int x, int z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }
    }

    /** 敌怪出生点（只描述种类与坐标；实例由 {@link RoomRuntime} 生成）。 */
    public record Spawn(EnemyKind kind, Point at) {
    }

    /** M12 终端锚点；{@code mimic} 是内部真伪，只用于建状态机，永不直接发给客户端。 */
    public record TerminalAnchor(int x, int y, int z, int facingOrdinal, boolean mimic) {
    }

    // ------------------------------------------------------------ R1 冻结锚点

    public static final Anchor R1_OBSERVATION_A = new Anchor(-11, 69, -10, 2);
    public static final Anchor R1_OBSERVATION_B = new Anchor(11, 70, -10, 2);
    public static final Anchor R1_TERMINAL = new Anchor(-7, 65, 5, 1);

    /** 左高台（+4）与右高台（+5）。 */
    public static final Platform R1_LEFT_PLATFORM = new Platform(-14, -7, -13, -6, 68);
    public static final Platform R1_RIGHT_PLATFORM = new Platform(7, 14, -13, -6, 69);

    public static final Point R1_ARCHER_LEFT = new Point(-9.5D, 69.0D, -7.5D);
    public static final Point R1_ARCHER_RIGHT = new Point(9.5D, 70.0D, -7.5D);
    public static final Point R1_HEAVY = new Point(-2.5D, 65.0D, -2.5D);
    public static final Point R1_OPPORTUNIST = new Point(3.5D, 65.0D, 1.5D);
    public static final Point R1_COVER_FRONT = new Point(3.0D, 65.0D, 7.0D);
    public static final Point R1_COVER_MID = new Point(-3.0D, 65.0D, 1.0D);
    public static final Point R1_COVER_REAR = new Point(1.0D, 65.0D, -5.0D);

    public static final List<Anchor> R1_OBSERVATIONS = List.of(R1_OBSERVATION_A, R1_OBSERVATION_B);
    public static final List<Point> R1_COVERS = List.of(R1_COVER_FRONT, R1_COVER_MID, R1_COVER_REAR);

    // ------------------------------------------------------------ R2 冻结锚点

    public static final Point R2_PEDESTAL_CENTER = new Point(0.0D, 65.0D, 0.0D);
    public static final Anchor R2_POWER_ARRAY = new Anchor(0, 66, 0, 2);

    /** 四根导能掩体柱中心：(±8, 65, ±8)。 */
    public static final List<Point> R2_PILLARS = List.of(
            new Point(8.0D, 65.0D, 8.0D),
            new Point(8.0D, 65.0D, -8.0D),
            new Point(-8.0D, 65.0D, 8.0D),
            new Point(-8.0D, 65.0D, -8.0D));

    public static final Point R2_OVERDRAFT = new Point(-4.5D, 65.0D, -6.5D);
    public static final Point R2_CASTER = new Point(4.5D, 65.0D, -6.5D);
    public static final Point R2_SUPPORT = new Point(0.5D, 65.0D, -9.5D);

    public static final Anchor R2_TERMINAL_WEST = new Anchor(-9, 65, 2, 1);
    public static final Anchor R2_TERMINAL_EAST = new Anchor(9, 65, 2, 3);

    // ------------------------------------------------------------ R3 静默病房冻结锚点

    /** 三处永久可达、永不占 M12 名额的模拟记录终端。 */
    public static final Anchor R3_RECORD_ONE = new Anchor(-11, 65, -10, 2);
    public static final Anchor R3_RECORD_TWO = new Anchor(0, 65, 0, 2);
    public static final Anchor R3_RECORD_THREE = new Anchor(11, 65, -3, 3);
    public static final List<Anchor> R3_RECORDS = List.of(
            R3_RECORD_ONE, R3_RECORD_TWO, R3_RECORD_THREE);

    /** 东翼唯一 M12 终端：id 3，真伪由 seed 决定；调试房默认拟态。 */
    public static final Anchor R3_M12_TERMINAL = new Anchor(10, 65, 2, 3);

    /** 两名非敌对被动人形出生点；独立于敌对 spawns()，绝不参与波次存活计数。 */
    public static final Point R3_PASSIVE_A = new Point(-10.5D, 65.0D, 3.5D);
    public static final Point R3_PASSIVE_B = new Point(8.5D, 65.0D, -10.5D);

    public static final Point R3_WARDEN = new Point(0.5D, 65.0D, 7.5D);
    public static final Point R3_DISGUISED = new Point(-10.5D, 65.0D, -2.5D);
    public static final Point R3_STRIKER = new Point(-3.5D, 65.0D, -7.5D);
    public static final Point R3_EMPTY_STRING = new Point(11.5D, 65.0D, -9.5D);

    /** @return R3 的 2 个被动人形出生点（独立列表，绝不混入 {@link #spawns}）。 */
    public static List<Point> r3PassiveSpawns() {
        return List.of(R3_PASSIVE_A, R3_PASSIVE_B);
    }

    // ------------------------------------------------------------ Spec

    /**
     * 一次房间实例的不可变描述：站点 + 本局种子。
     * 种子决定 M12 拟态终端的真伪布局；同一 seed 必然得到同一布局。
     */
    public record Spec(TrialRun.Room site, long seed) {
        public Spec {
            Objects.requireNonNull(site, "site");
        }

        public RoomKind kind() {
            return forSite(site);
        }
    }

    public static Spec spec(TrialRun.Room site, long seed) {
        return new Spec(site, seed);
    }

    // ------------------------------------------------------------ 确定性布局

    /** SplitMix64 finalizer：跨 JVM / 跨平台稳定，不像 String#hashCode 那样依赖实现细节。 */
    private static long mix(long z) {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** R1 唯一可选终端（{@code (-7,65,5)} 朝东）是否为拟态。 */
    public static boolean r1TerminalIsMimic(long seed) {
        return (mix(seed ^ 0x2C1B3C6D4E5F7081L) & 1L) != 0L;
    }

    /** R2 西侧（x=-9）终端是否为拟态；东侧固定取反，保证 1 真 1 拟态。 */
    public static boolean r2WestTerminalIsMimic(long seed) {
        return (mix(seed ^ 0x51ED270B2E4C8F17L) & 1L) != 0L;
    }

    /** R3 东翼 M12 终端是否拟态：seed 决定，跨平台稳定。 */
    public static boolean r3TerminalIsMimic(long seed) {
        return (mix(seed ^ 0x6A09E667F3BCC909L) & 1L) != 0L;
    }

    /**
     * 调试房 {@code /ew debug room r3} 不带 seed 时使用的第一个拟态 seed。
     * 世界正式流程从不调用它，正式 seed 仍完全由本局试炼决定。
     */
    public static long r3DebugSeed() {
        long candidate = 0L;
        while (!r3TerminalIsMimic(candidate)) {
            candidate++;
        }
        return candidate;
    }

    /**
     * 房间内的 M12 终端锚点。R1 固定 1 台（真 / 拟态由 seed 决定）；
     * R2 固定 2 台且一定 1 真 1 拟态（哪边拟态由 seed 决定）。
     */
    public static List<TerminalAnchor> terminals(RoomKind kind, long seed) {
        return switch (kind) {
            case R1_OBSERVATION -> List.of(new TerminalAnchor(
                    R1_TERMINAL.x(), R1_TERMINAL.y(), R1_TERMINAL.z(),
                    R1_TERMINAL.facingOrdinal(), r1TerminalIsMimic(seed)));
            case R2_POWER -> {
                boolean westMimic = r2WestTerminalIsMimic(seed);
                yield List.of(
                        new TerminalAnchor(R2_TERMINAL_WEST.x(), R2_TERMINAL_WEST.y(), R2_TERMINAL_WEST.z(),
                                R2_TERMINAL_WEST.facingOrdinal(), westMimic),
                        new TerminalAnchor(R2_TERMINAL_EAST.x(), R2_TERMINAL_EAST.y(), R2_TERMINAL_EAST.z(),
                                R2_TERMINAL_EAST.facingOrdinal(), !westMimic));
            }
            case R3_SILENT_WARD -> List.of(new TerminalAnchor(
                    R3_M12_TERMINAL.x(), R3_M12_TERMINAL.y(), R3_M12_TERMINAL.z(),
                    R3_M12_TERMINAL.facingOrdinal(), r3TerminalIsMimic(seed)));
            case LEGACY -> List.of();
        };
    }

    // ------------------------------------------------------------ 刷怪点

    /**
     * 房间初始波次的冻结刷怪点。
     *
     * <p>R1：左 / 右 M7 长弓手、地面 M2_HEAVY、M2_OPPORTUNIST。
     * <p>R2：M4_OVERDRAFT、M4_CASTER、M5_SUPPORT。
     * <p>LEGACY 由 {@link #legacySpawnPoints(TrialRun.Room)} 提供原版怪坐标。
     */
    public static List<Spawn> spawns(RoomKind kind) {
        return switch (kind) {
            case R1_OBSERVATION -> List.of(
                    new Spawn(EnemyKind.M7_ARCHER, R1_ARCHER_LEFT),
                    new Spawn(EnemyKind.M7_ARCHER, R1_ARCHER_RIGHT),
                    new Spawn(EnemyKind.M2_HEAVY, R1_HEAVY),
                    new Spawn(EnemyKind.M2_OPPORTUNIST, R1_OPPORTUNIST));
            case R2_POWER -> List.of(
                    new Spawn(EnemyKind.M4_OVERDRAFT, R2_OVERDRAFT),
                    new Spawn(EnemyKind.M4_CASTER, R2_CASTER),
                    new Spawn(EnemyKind.M5_SUPPORT, R2_SUPPORT));
            case R3_SILENT_WARD -> List.of(
                    new Spawn(EnemyKind.M13_WARDEN, R3_WARDEN),
                    new Spawn(EnemyKind.M1_DISGUISED, R3_DISGUISED),
                    new Spawn(EnemyKind.M3_STRIKER, R3_STRIKER),
                    new Spawn(EnemyKind.M7_EMPTY_STRING, R3_EMPTY_STRING));
            case LEGACY -> List.of();
        };
    }

    /**
     * 原有原版怪波次的出生坐标（顺序与原 {@code Trials.spawn()} 的 add 顺序一致）。
     * RELAY / VAULT 现在由 {@link RoomPlan#spawns(RoomKind)} 接管，这里返回空表。
     */
    public static List<Point> legacySpawnPoints(TrialRun.Room site) {
        return switch (site) {
            case ENTRY -> List.of(new Point(-2.5D, 65.0D, -5.5D), new Point(3.5D, 65.0D, -5.5D));
            case INFIRMARY -> List.of(); // S27 起由 R3_SILENT_WARD 冻结刷怪点接管
            case NEST -> List.of(new Point(-4.5D, 65.0D, -5.5D), new Point(-1.5D, 65.0D, -5.5D),
                    new Point(2.5D, 65.0D, -5.5D), new Point(5.5D, 65.0D, -5.5D));
            case CORE -> List.of(new Point(0.5D, 65.0D, -5.5D));
            case RELAY, VAULT -> List.of();
        };
    }

    /** CORE 首领半血时增援两只回响幼蛛的出生点。 */
    public static List<Point> coreRoarSpawns() {
        return List.of(new Point(-1.5D, 65.0D, -5.5D), new Point(2.5D, 65.0D, -5.5D));
    }

    private RoomPlan() {
    }
}
