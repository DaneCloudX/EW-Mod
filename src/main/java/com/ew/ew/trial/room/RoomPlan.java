package com.ew.ew.trial.room;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.ew.ew.enemy.EnemyProfile;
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
        R3_SILENT_WARD,
        /** S28 环形祷告厅：三座祭坛全部中断才通关。 */
        R5_PRAYER_HALL,
        /** S28 事件房：四选一抉择，LAST_CAST A 还有半血伏击。 */
        EVENT_CHAMBER,
        /** S29 崩塌式运输井：三层垂直结构 + 白名单可破坏捷径。 */
        R4_FREIGHT_SHAFT,
        /** S30 双层认知回廊：同碰撞异视野 + 全队共享隐藏机关。 */
        R6_COGNITION_CORRIDOR,
        /** S31 第一幕压轴 B1：Relc 终端仲裁机专属立体场地。 */
        BOSS_ARBITER,
        /** S31 第一幕压轴 B2：无声祷告者专属三角节点场地。 */
        BOSS_PRAYER
    }

    /**
     * 站点 → 房间类型。
     * <ul>
     *   <li>{@code RELAY} → R1 交叉观测廊</li>
     *   <li>{@code VAULT} → R2 过载供能室</li>
     *   <li>{@code INFIRMARY} → S27 R3 静默病房</li>
     *   <li>{@code NEST} → S28 R5 环形祷告厅</li>
     *   <li>其余（ENTRY / CORE）→ LEGACY</li>
     * </ul>
     */
    public static RoomKind forSite(TrialRun.Room site) {
        Objects.requireNonNull(site, "site");
        return switch (site) {
            case RELAY -> RoomKind.R1_OBSERVATION;
            case VAULT -> RoomKind.R2_POWER;
            case INFIRMARY -> RoomKind.R3_SILENT_WARD;
            case NEST -> RoomKind.R5_PRAYER_HALL;
            case ENTRY, CORE -> RoomKind.LEGACY;
        };
    }

    public static boolean usesDevices(RoomKind kind) {
        return kind == RoomKind.R1_OBSERVATION || kind == RoomKind.R2_POWER
                || kind == RoomKind.R3_SILENT_WARD || kind == RoomKind.R5_PRAYER_HALL
                || kind == RoomKind.EVENT_CHAMBER || kind == RoomKind.R4_FREIGHT_SHAFT
                || kind == RoomKind.R6_COGNITION_CORRIDOR
                || kind == RoomKind.BOSS_ARBITER || kind == RoomKind.BOSS_PRAYER;
    }

    /**
     * S29 VAULT 种子轮换：50% 走既有 R2 过载供能室，50% 走 R4 运输井。
     * 该判别只影响 {@link #resolveSiteKind} 与 {@link #freightSpec}，绝不改 forSite(VAULT)。
     */
    public static boolean vaultUsesFreightShaft(long seed) {
        return (mix(seed ^ 0x1F83D9ABFB41BD6BL) & 1L) != 0L;
    }

    /** S30 RELAY 种子轮换：50% R1 观测廊，50% R6 双层认知回廊；不改 forSite(RELAY)。 */
    public static boolean relayUsesCognitionCorridor(long seed) {
        return (mix(seed ^ 0xBB67AE8584CAA73BL) & 1L) != 0L;
    }

    /** S31 CORE 种子轮换：50% B1 Relc 终端仲裁机，50% B2 无声祷告者；不改 forSite(CORE)=LEGACY。 */
    public static boolean coreUsesPrayerBoss(long seed) {
        return (mix(seed ^ 0x3C6EF372FE94F82BL) & 1L) != 0L;
    }

    /** S29 正式试炼的房间类型解析；VAULT 可按 seed 切换 R2 / R4，其余委托 forSite。 */
    public static RoomKind resolveSiteKind(TrialRun.Room site, long seed) {
        Objects.requireNonNull(site, "site");
        if (site == TrialRun.Room.RELAY) {
            return relayUsesCognitionCorridor(seed)
                    ? RoomKind.R6_COGNITION_CORRIDOR : RoomKind.R1_OBSERVATION;
        }
        if (site == TrialRun.Room.CORE) {
            return coreUsesPrayerBoss(seed)
                    ? RoomKind.BOSS_PRAYER : RoomKind.BOSS_ARBITER;
        }
        if (site == TrialRun.Room.VAULT) {
            return vaultUsesFreightShaft(seed) ? RoomKind.R4_FREIGHT_SHAFT : RoomKind.R2_POWER;
        }
        return forSite(site);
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

    // ------------------------------------------------------------ R5 环形祷告厅冻结锚点

    /** 内环半径；圆心 (0.5, 0.5)，玩家在外圈时触发理智侵蚀。 */
    public static final double R5_INNER_RADIUS = 8.5D;
    public static final int R5_EROSION_INTERVAL_TICKS = 20;
    public static final double R5_EROSION_SANITY_STEP = 1.5D;

    /** 三座内环祷告祭坛：脚底装置锚点在抬升圣坛 y=66。 */
    public static final Anchor R5_ALTAR_NORTH = new Anchor(0, 66, -6, 2);
    public static final Anchor R5_ALTAR_WEST = new Anchor(-5, 66, 3, 1);
    public static final Anchor R5_ALTAR_EAST = new Anchor(5, 66, 3, 3);
    public static final List<Anchor> R5_ALTARS = List.of(
            R5_ALTAR_NORTH, R5_ALTAR_WEST, R5_ALTAR_EAST);

    /** 两处内环一次性清心补给钵。 */
    public static final Anchor R5_BASIN_WEST = new Anchor(-3, 66, -2, 1);
    public static final Anchor R5_BASIN_EAST = new Anchor(3, 66, -2, 3);
    public static final List<Anchor> R5_BASINS = List.of(R5_BASIN_WEST, R5_BASIN_EAST);

    public static final Point R5_SUFFERER = new Point(0.5D, 66.0D, -2.5D);
    public static final Point R5_OVERDRAFT = new Point(-3.5D, 66.0D, -4.5D);
    public static final Point R5_ERODER_A = new Point(4.5D, 66.0D, -1.5D);
    public static final Point R5_ERODER_B = new Point(-4.5D, 65.0D, 6.5D);

    // ------------------------------------------------------------ EVENT_CHAMBER 冻结锚点

    public static final Anchor EVENT_OPTION_2A = new Anchor(-4, 65, -2, 2);
    public static final Anchor EVENT_OPTION_2B = new Anchor(4, 65, -2, 2);
    public static final Anchor EVENT_OPTION_3A = new Anchor(-5, 65, -2, 2);
    public static final Anchor EVENT_OPTION_3B = new Anchor(0, 65, -3, 2);
    public static final Anchor EVENT_OPTION_3C = new Anchor(5, 65, -2, 2);
    public static final Point EVENT_AMBUSH_POINT = new Point(0.5D, 65.0D, -6.5D);

    // ------------------------------------------------------------ R4 崩塌式运输井冻结锚点

    /** 三处白名单预设脆弱结构（索引即 visualFlags 中的 breakableIndex）。 */
    public static final Anchor R4_BREAK_WEST = new Anchor(-8, 65, 1, 1);
    public static final Anchor R4_BREAK_EAST = new Anchor(8, 65, 1, 3);
    public static final Anchor R4_BREAK_NORTH = new Anchor(0, 65, -7, 2);
    public static final List<Anchor> R4_BREAKABLES = List.of(
            R4_BREAK_WEST, R4_BREAK_EAST, R4_BREAK_NORTH);

    /** 三处临时资源点：中心初始可抢，西 / 东分别绑定破坏索引 0 / 1。 */
    public static final Anchor R4_CACHE_CENTER = new Anchor(0, 65, 3, 2);
    public static final Anchor R4_CACHE_WEST = new Anchor(-11, 65, 1, 1);
    public static final Anchor R4_CACHE_EAST = new Anchor(11, 65, 1, 3);
    public static final List<Anchor> R4_CACHES = List.of(
            R4_CACHE_CENTER, R4_CACHE_WEST, R4_CACHE_EAST);

    public static final Point R4_BREAKER = new Point(0.5D, 65.0D, -2.5D);
    public static final Point R4_SCAVENGER = new Point(4.5D, 65.0D, 4.5D);
    public static final Point R4_STRIKER = new Point(-4.5D, 65.0D, -3.5D);
    public static final Point R4_ARCHER = new Point(0.5D, 71.0D, -10.5D);

    // ------------------------------------------------------------ R6 双层认知回廊

    public static final Anchor R6_SWITCH_WEST = new Anchor(-11, 65, -2, 1);
    public static final Anchor R6_SWITCH_EAST = new Anchor(11, 65, -2, 3);
    public static final List<Anchor> R6_SWITCHES = List.of(
            R6_SWITCH_WEST, R6_SWITCH_EAST);

    public static final Point R6_ANALYZER = new Point(0.5D, 65.0D, -5.5D);
    public static final Point R6_WARDEN = new Point(-3.5D, 65.0D, -1.5D);
    public static final Point R6_CASTER = new Point(4.5D, 65.0D, -6.5D);
    public static final Point R6_ERODER = new Point(-4.5D, 65.0D, 3.5D);

    /** 隐藏机关对应物理捷径门方块组：西 x=-9 / 东 x=9，y65..67，z-3..-1。 */
    public static List<int[]> r6GateBlocks(int switchIndex) {
        if (switchIndex != 0 && switchIndex != 1) {
            return List.of();
        }
        int x = switchIndex == 0 ? -9 : 9;
        List<int[]> out = new ArrayList<>(9);
        for (int y = 65; y <= 67; y++) {
            for (int z = -3; z <= -1; z++) {
                out.add(new int[]{x, y, z});
            }
        }
        return List.copyOf(out);
    }

    // ------------------------------------------------------------ S31 双 Boss 专属场地

    public static final Anchor B1_TERM_HEAVY = new Anchor(-11, 68, 0, 1);
    public static final Anchor B1_TERM_STRIKER = new Anchor(11, 68, 0, 3);
    public static final Anchor B1_TERM_BOW = new Anchor(0, 68, -11, 2);
    public static final List<Anchor> B1_TERMINALS = List.of(
            B1_TERM_HEAVY, B1_TERM_STRIKER, B1_TERM_BOW);

    /** 六根白名单掩体柱的底部锚点；每根向上 1×3 竖柱（y65..67）。 */
    public static final Anchor B1_PILLAR_0 = new Anchor(-5, 65, -4, 0);
    public static final Anchor B1_PILLAR_1 = new Anchor(5, 65, -4, 0);
    public static final Anchor B1_PILLAR_2 = new Anchor(-6, 65, 2, 0);
    public static final Anchor B1_PILLAR_3 = new Anchor(6, 65, 2, 0);
    public static final Anchor B1_PILLAR_4 = new Anchor(-4, 65, 7, 0);
    public static final Anchor B1_PILLAR_5 = new Anchor(4, 65, 7, 0);
    public static final List<Anchor> B1_PILLARS = List.of(
            B1_PILLAR_0, B1_PILLAR_1, B1_PILLAR_2,
            B1_PILLAR_3, B1_PILLAR_4, B1_PILLAR_5);
    public static final Point B1_SPAWN = new Point(0.5D, 65.0D, -4.5D);

    public static final Anchor B2_NODE_NORTH = new Anchor(0, 66, -8, 2);
    public static final Anchor B2_NODE_WEST = new Anchor(-7, 66, 3, 1);
    public static final Anchor B2_NODE_EAST = new Anchor(7, 66, 3, 3);
    public static final List<Anchor> B2_NODES = List.of(
            B2_NODE_NORTH, B2_NODE_WEST, B2_NODE_EAST);
    public static final Point B2_SPAWN = new Point(0.5D, 66.0D, -2.5D);
    public static final Point B2_ACOLYTE_WEST = new Point(-5.5D, 65.0D, -4.5D);
    public static final Point B2_ACOLYTE_EAST = new Point(5.5D, 65.0D, -4.5D);

    /** B1 掩体柱 1×3 竖柱的绝对方块坐标；未知索引返回空表。 */
    public static List<int[]> b1PillarBlocks(int pillarIndex) {
        if (pillarIndex < 0 || pillarIndex >= B1_PILLARS.size()) {
            return List.of();
        }
        Anchor base = B1_PILLARS.get(pillarIndex);
        List<int[]> out = new ArrayList<>(3);
        for (int y = 65; y <= 67; y++) {
            out.add(new int[]{base.x(), y, base.z()});
        }
        return List.copyOf(out);
    }

    /** B1 永久安全区：南出生点、中央主干、北出口与主楼梯不与白名单掩体柱相交。 */
    public static boolean isProtectedB1Cell(int x, int y, int z) {
        if (x >= -2 && x <= 2 && y >= 65 && y <= 72 && z >= 4 && z <= 14) {
            return true;
        }
        if (x >= -2 && x <= 2 && y >= 65 && y <= 72 && z >= -15 && z <= -8) {
            return true;
        }
        boolean westStair = x >= -14 && x <= -11;
        boolean eastStair = x >= 11 && x <= 14;
        return (westStair || eastStair) && y >= 65 && y <= 72 && z >= -4 && z <= 4;
    }

    /** S29 纯逻辑 BFS 图节点：8 个永备核心点 + 3 个可选白名单捷径。 */
    public enum R4Node {
        SPAWN,
        FLOOR_CENTER,
        MAIN_STAIR_WEST,
        MAIN_STAIR_EAST,
        MID_WEST,
        MID_EAST,
        UPPER_NORTH,
        NORTH_EXIT,
        WEST_SHORTCUT,
        EAST_SHORTCUT,
        NORTH_RAMP
    }

    /**
     * 白名单脆弱结构的绝对方块坐标。列表只包含结构本体，不含任何永久主路 / 楼梯 /
     * 出生点 / 出口；破坏后仅改变预设通行与解封状态，不触发原版自由爆炸。
     */
    public static List<int[]> r4BreakableBlocks(int breakableIndex) {
        List<int[]> out = new ArrayList<>();
        switch (breakableIndex) {
            case 0 -> {
                // 西翼脆弱货舱隔墙：x=-8，y=65..69，z=0..2。
                for (int y = 65; y <= 69; y++) {
                    for (int z = 0; z <= 2; z++) {
                        out.add(new int[]{-8, y, z});
                    }
                }
            }
            case 1 -> {
                // 东翼脆弱封存板：x=8，y=65..69，z=0..2。
                for (int y = 65; y <= 69; y++) {
                    for (int z = 0; z <= 2; z++) {
                        out.add(new int[]{8, y, z});
                    }
                }
            }
            case 2 -> {
                // 北侧上层高台脆弱支撑：x=-1..1，z=-7，y=65..70。
                for (int y = 65; y <= 70; y++) {
                    for (int x = -1; x <= 1; x++) {
                        out.add(new int[]{x, y, -7});
                    }
                }
            }
            default -> {
                // 未知索引返回空表，不产生任何可破坏方块。
            }
        }
        return List.copyOf(out);
    }

    /**
     * 永久保护区：南出生点、北出口、中央主干道、西 / 东两条永备主楼梯与上层北廊。
     * 白名单破拆列表必须与这里零交集（单测逐块验证）。
     */
    public static boolean isProtectedR4Cell(int x, int y, int z) {
        // 南出生点整块安全区。
        if (x >= -2 && x <= 2 && y >= 65 && y <= 70 && z >= 8 && z <= 14) {
            return true;
        }
        // 北出口 / 光门前的永久安全区。
        if (x >= -2 && x <= 2 && y >= 65 && y <= 72 && z >= -15 && z <= -12) {
            return true;
        }
        // 中央主干道（刻意在 z=-7 前断开，让北侧支撑成为唯一可破拆点）。
        if (x >= -2 && x <= 2 && y >= 65 && y <= 66 && z >= -6 && z <= 7) {
            return true;
        }
        // 西 / 东两条永久安全主楼梯（贯穿 floor→mid→upper）。
        boolean westStair = x >= -14 && x <= -12;
        boolean eastStair = x >= 12 && x <= 14;
        if ((westStair || eastStair) && y >= 65 && y <= 72 && z >= -5 && z <= 7) {
            return true;
        }
        // 上层北廊：通往 NORTH_EXIT 的永备连接段（位于北侧支撑之前）。
        return x >= -2 && x <= 2 && y >= 65 && y <= 72 && z >= -11 && z <= -8;
    }

    /**
     * 2^3=8 种破拆掩码下的 BFS 连通性证明器。永远从 SPAWN 出发，要求 8 个
     * 核心节点全部可达（因此必然可达 NORTH_EXIT）；3 个捷径只在对应 bit 打开时存在。
     *
     * @param brokenMask bit0=西捷径、bit1=东捷径、bit2=北碎石坡（0..7）
     */
    public static boolean r4NavigableUnderMask(int brokenMask) {
        int mask = brokenMask & 0b111;
        R4Node[] nodes = R4Node.values();
        List<List<R4Node>> graph = new ArrayList<>(nodes.length);
        for (int i = 0; i < nodes.length; i++) {
            graph.add(new ArrayList<>());
        }
        connect(graph, R4Node.SPAWN, R4Node.FLOOR_CENTER);
        connect(graph, R4Node.FLOOR_CENTER, R4Node.MAIN_STAIR_WEST);
        connect(graph, R4Node.FLOOR_CENTER, R4Node.MAIN_STAIR_EAST);
        connect(graph, R4Node.MAIN_STAIR_WEST, R4Node.MID_WEST);
        connect(graph, R4Node.MAIN_STAIR_EAST, R4Node.MID_EAST);
        connect(graph, R4Node.MID_WEST, R4Node.UPPER_NORTH);
        connect(graph, R4Node.MID_EAST, R4Node.UPPER_NORTH);
        connect(graph, R4Node.UPPER_NORTH, R4Node.NORTH_EXIT);
        if ((mask & (1 << 0)) != 0) {
            connect(graph, R4Node.FLOOR_CENTER, R4Node.WEST_SHORTCUT);
            connect(graph, R4Node.WEST_SHORTCUT, R4Node.MID_WEST);
        }
        if ((mask & (1 << 1)) != 0) {
            connect(graph, R4Node.FLOOR_CENTER, R4Node.EAST_SHORTCUT);
            connect(graph, R4Node.EAST_SHORTCUT, R4Node.MID_EAST);
        }
        if ((mask & (1 << 2)) != 0) {
            connect(graph, R4Node.FLOOR_CENTER, R4Node.NORTH_RAMP);
            connect(graph, R4Node.NORTH_RAMP, R4Node.UPPER_NORTH);
        }

        boolean[] visited = new boolean[nodes.length];
        ArrayDeque<R4Node> queue = new ArrayDeque<>();
        visited[R4Node.SPAWN.ordinal()] = true;
        queue.add(R4Node.SPAWN);
        while (!queue.isEmpty()) {
            R4Node at = queue.removeFirst();
            for (R4Node next : graph.get(at.ordinal())) {
                if (!visited[next.ordinal()]) {
                    visited[next.ordinal()] = true;
                    queue.addLast(next);
                }
            }
        }
        for (R4Node required : List.of(R4Node.SPAWN, R4Node.FLOOR_CENTER,
                R4Node.MAIN_STAIR_WEST, R4Node.MAIN_STAIR_EAST, R4Node.MID_WEST,
                R4Node.MID_EAST, R4Node.UPPER_NORTH, R4Node.NORTH_EXIT)) {
            if (!visited[required.ordinal()]) {
                return false;
            }
        }
        return true;
    }

    private static void connect(List<List<R4Node>> graph, R4Node a, R4Node b) {
        graph.get(a.ordinal()).add(b);
        graph.get(b.ordinal()).add(a);
    }

    // ------------------------------------------------------------ Spec

    /**
     * 一次房间实例的不可变描述：站点 + 本局种子。
     * 种子决定 M12 拟态终端的真伪布局；同一 seed 必然得到同一布局。
     */
    public record Spec(TrialRun.Room site, long seed, RoomKind kindOverride) {
        public Spec {
            Objects.requireNonNull(site, "site");
        }

        public Spec(TrialRun.Room site, long seed) {
            this(site, seed, null);
        }

        public RoomKind kind() {
            return kindOverride == null ? forSite(site) : kindOverride;
        }
    }

    public static Spec spec(TrialRun.Room site, long seed) {
        return new Spec(site, seed);
    }

    /**
     * S28 事件房没有 TrialRun.Room 枚举站点（不得改 TrialRun）：site 仅作占位 NEST，
     * 实际 RoomKind 显式覆盖为 EVENT_CHAMBER，seed 仍用于事件抽签。
     */
    public static Spec eventSpec(long seed) {
        return new Spec(TrialRun.Room.NEST, seed, RoomKind.EVENT_CHAMBER);
    }

    /** S29 R4 运输井：保留 VAULT 站点名，但显式覆盖 RoomKind 为 R4_FREIGHT_SHAFT。 */
    public static Spec freightSpec(long seed) {
        return new Spec(TrialRun.Room.VAULT, seed, RoomKind.R4_FREIGHT_SHAFT);
    }

    /** S30 R6 回廊：保留 RELAY 站点名，显式覆盖 RoomKind 为 R6_COGNITION_CORRIDOR。 */
    public static Spec cognitionSpec(long seed) {
        return new Spec(TrialRun.Room.RELAY, seed, RoomKind.R6_COGNITION_CORRIDOR);
    }

    /** S31 压轴 Boss 专属 Spec；保持 CORE 的 forSite 旧契约 LEGACY，仅显式覆盖 kind。 */
    public static Spec bossSpec(RoomKind kind, long seed) {
        if (kind != RoomKind.BOSS_ARBITER && kind != RoomKind.BOSS_PRAYER) {
            throw new IllegalArgumentException("bossSpec requires BOSS_ARBITER or BOSS_PRAYER: " + kind);
        }
        return new Spec(TrialRun.Room.CORE, seed, kind);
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
     * 调试房 {@code /ew debug room r5} 的固定示范 seed：在 0.75 进度下至少抽中一只
     * 蚀理信徒→虚刃狂信徒的 10% 教学变体，方便直接验收两种 M6 行为。
     */
    public static long r5DebugSeed() {
        long candidate = 0L;
        while (r5Spawns(candidate, 0.75D).stream()
                .noneMatch(spawn -> spawn.kind() == EnemyKind.M6_HOLLOW)) {
            candidate++;
        }
        return candidate;
    }

    /** 调试房 {@code /ew debug room r4} 默认 seed：第一个会走 R4 的 VAULT 确定性种子。 */
    public static long r4DebugSeed() {
        long candidate = 0L;
        while (!vaultUsesFreightShaft(candidate)) {
            candidate++;
        }
        return candidate;
    }

    /** 调试房 {@code /ew debug room r6} 默认 seed：第一个会走 R6 的 RELAY 确定性种子。 */
    public static long r6DebugSeed() {
        long candidate = 0L;
        while (!relayUsesCognitionCorridor(candidate)) {
            candidate++;
        }
        return candidate;
    }

    public static long b1DebugSeed() {
        long candidate = 0L;
        while (coreUsesPrayerBoss(candidate)) {
            candidate++;
        }
        return candidate;
    }

    public static long b2DebugSeed() {
        long candidate = 0L;
        while (!coreUsesPrayerBoss(candidate)) {
            candidate++;
        }
        return candidate;
    }

    /**
     * R5 默认波次（已按进度应用 S27 变体曲线）。两名 M6_ERODER 中最多替换一只，
     * 至少留一只原版教学样本；M9 与 M4_OVERDRAFT 不参与变体。
     */
    public static List<Spawn> r5Spawns(long seed, double actProgress01) {
        List<Spawn> base = spawns(RoomKind.R5_PRAYER_HALL);
        List<EnemyKind> kinds = new java.util.ArrayList<>(base.size());
        for (Spawn spawn : base) {
            kinds.add(spawn.kind());
        }
        List<EnemyKind> resolved = EnemyProfile.applyVariantCurve(kinds, actProgress01, seed);
        List<Spawn> out = new java.util.ArrayList<>(base.size());
        for (int i = 0; i < base.size(); i++) {
            out.add(new Spawn(resolved.get(i), base.get(i).at()));
        }
        return List.copyOf(out);
    }

    /** R4 波次：高台 M7 走通用变体曲线，M10/M11/M3 原型不变。 */
    public static List<Spawn> r4Spawns(long seed, double actProgress01) {
        List<Spawn> base = spawns(RoomKind.R4_FREIGHT_SHAFT);
        List<EnemyKind> kinds = new ArrayList<>(base.size());
        for (Spawn spawn : base) {
            kinds.add(spawn.kind());
        }
        List<EnemyKind> resolved = EnemyProfile.applyVariantCurve(kinds, actProgress01, seed);
        List<Spawn> out = new ArrayList<>(base.size());
        for (int i = 0; i < base.size(); i++) {
            out.add(new Spawn(resolved.get(i), base.get(i).at()));
        }
        return List.copyOf(out);
    }

    /** R6 波次：M8 与 M13 固定原型；M4_CASTER / M6_ERODER 走通用变体曲线。 */
    public static List<Spawn> r6Spawns(long seed, double actProgress01) {
        List<Spawn> base = spawns(RoomKind.R6_COGNITION_CORRIDOR);
        List<EnemyKind> kinds = new ArrayList<>(base.size());
        for (Spawn spawn : base) {
            kinds.add(spawn.kind());
        }
        List<EnemyKind> resolved = EnemyProfile.applyVariantCurve(kinds, actProgress01, seed);
        List<Spawn> out = new ArrayList<>(base.size());
        for (int i = 0; i < base.size(); i++) {
            out.add(new Spawn(resolved.get(i), base.get(i).at()));
        }
        return List.copyOf(out);
    }

    /** 事件房基础波次为空；LAST_CAST A 的半血伏击由 RoomRuntime 按选后效果临时生成。 */
    public static List<Spawn> eventSpawns() {
        return List.of();
    }

    /** 单 seed 重载：事件房基础波次永远为空，LAST_CAST A 的伏击由运行时按抉择临时生成。 */
    public static List<Spawn> eventSpawns(long seed) {
        return List.of();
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
            case R5_PRAYER_HALL, EVENT_CHAMBER -> List.of();
            case R4_FREIGHT_SHAFT -> List.of();
            case R6_COGNITION_CORRIDOR -> List.of();
            case BOSS_ARBITER, BOSS_PRAYER -> List.of();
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
            case R5_PRAYER_HALL -> List.of(
                    new Spawn(EnemyKind.M9_SUFFERER, R5_SUFFERER),
                    new Spawn(EnemyKind.M4_OVERDRAFT, R5_OVERDRAFT),
                    new Spawn(EnemyKind.M6_ERODER, R5_ERODER_A),
                    new Spawn(EnemyKind.M6_ERODER, R5_ERODER_B));
            case EVENT_CHAMBER -> eventSpawns();
            case R4_FREIGHT_SHAFT -> List.of(
                    new Spawn(EnemyKind.M10_BREAKER, R4_BREAKER),
                    new Spawn(EnemyKind.M11_SCAVENGER, R4_SCAVENGER),
                    new Spawn(EnemyKind.M3_STRIKER, R4_STRIKER),
                    new Spawn(EnemyKind.M7_ARCHER, R4_ARCHER));
            case R6_COGNITION_CORRIDOR -> List.of(
                    new Spawn(EnemyKind.M8_ANALYZER, R6_ANALYZER),
                    new Spawn(EnemyKind.M13_WARDEN, R6_WARDEN),
                    new Spawn(EnemyKind.M4_CASTER, R6_CASTER),
                    new Spawn(EnemyKind.M6_ERODER, R6_ERODER));
            case BOSS_ARBITER -> List.of(new Spawn(EnemyKind.B1_ARBITER, B1_SPAWN));
            case BOSS_PRAYER -> List.of(new Spawn(EnemyKind.B2_PRAYER, B2_SPAWN));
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
            case NEST -> List.of(); // S28 起由 R5_PRAYER_HALL 冻结刷怪点接管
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
