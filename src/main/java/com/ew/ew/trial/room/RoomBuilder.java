package com.ew.ew.trial.room;

import java.util.List;
import java.util.Objects;

import com.ew.ew.registry.TaleMaterials;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;

/**
 * S26.3 房间建筑美术层（Relc 军事设施 × SUNA 模拟环境）。
 *
 * <p>严格遵守双策划冻结的视觉规范与 {@link RoomPlan} 唯一坐标真源：
 * <ul>
 *   <li>40% 深色石质承重（{@code tale_deck} / 磨制深板岩 / 深板岩砖）、25% 金属装甲与散热（{@code tale_titanium / tale_vent}）、
 *       18% 浅色陶瓷路径与设备外壳（{@code tale_ceramic}）、10% 管线与格栅（{@code tale_flux / tale_rack / copper_grate}）、
 *       5% 玻璃/栏杆/锁链、2% 功能灯带；</li>
 *   <li>严禁常驻红橙 / 紫色环境装饰，把红橙预警与淡紫感知的色彩优先级完整留给战斗机制；</li>
 *   <li>使用隐藏式原版 {@link Blocks#LIGHT} 补光，保证明暗层次与高辨识度而不满地铺灯；</li>
 *   <li>对外只暴露 {@link #buildRoom(ServerLevel, RoomPlan.Spec, List)} 与 {@link #refreshDevice(ServerLevel, RoomDevices.DeviceView)}，
 *       仅在装置状态切换时做局部静态方块替换，绝不逐 tick 刷方块。</li>
 * </ul>
 */
public final class RoomBuilder {

    private RoomBuilder() {
    }

    // ================================================================ 冻结入口

    public static void buildRoom(ServerLevel level, RoomPlan.Spec spec, List<RoomDevices.DeviceView> devices) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(spec, "spec");
        buildShell(level, spec.kind());
        switch (spec.kind()) {
            case R1_OBSERVATION -> buildObservationHall(level);
            case R2_POWER -> buildPowerChamber(level);
            case R3_SILENT_WARD -> buildSilentWard(level);
            case R5_PRAYER_HALL -> buildPrayerHall(level);
            case EVENT_CHAMBER -> buildEventChamber(level);
            case R4_FREIGHT_SHAFT -> buildFreightShaft(level);
            case R6_COGNITION_CORRIDOR -> buildCognitionCorridor(level);
            case BOSS_ARBITER -> buildArbiterArena(level);
            case BOSS_PRAYER -> buildPrayerArena(level);
            case LEGACY -> {
                // LEGACY 的站点陈设由 Trials.layoutLegacy 接管；这里已搭好统一 31×31×15 科技外壳。
            }
        }
        if (devices != null) {
            for (RoomDevices.DeviceView device : devices) {
                buildDeviceStructure(level, device);
                refreshDevice(level, device);
            }
        }
        placeAmbientLighting(level, spec.kind());
    }

    /**
     * 装置状态变化时局部替换实体方块（零逐 tick 方块刷屏）。
     * R2 阵列切换四态时，同步切换地面 4 条对角供能导槽的静态灯块。
     */
    public static void refreshDevice(ServerLevel level, RoomDevices.DeviceView device) {
        if (level == null || device == null) {
            return;
        }
        switch (device.type()) {
            case R1_OBSERVATION -> refreshObservationDevice(level, device);
            case R2_POWER_ARRAY -> refreshPowerArray(level, device);
            case M12_TERMINAL -> refreshTerminal(level, device);
            case R3_RECORD_TERMINAL -> refreshRecordTerminal(level, device);
            case R5_PRAYER_ALTAR -> refreshPrayerAltar(level, device);
            case R5_INNER_BASIN -> refreshInnerBasin(level, device);
            case EVENT_OPTION -> refreshEventOption(level, device);
            case R4_BREAKABLE -> refreshBreakableStructure(level, device);
            case R4_TEMP_CACHE -> refreshTempCache(level, device);
            case R6_HIDDEN_SWITCH -> refreshHiddenSwitch(level, device);
            case SCOUT_PING -> {
                // 侦察标点是纯世界空间 3D 光标（RoomDeviceRenderer），不改实体方块。
            }
            case B1_MODULE_TERMINAL -> refreshArbiterTerminal(level, device);
            case B1_COVER_PILLAR -> refreshArbiterCoverPillar(level, device);
            case B2_MANA_NODE -> refreshPrayerManaNode(level, device);
        }
    }

    // ================================================================ 统一 31×31×15 科技巨构外壳

    private static void buildShell(ServerLevel level, RoomPlan.RoomKind kind) {
        for (int x = RoomPlan.MIN_X; x <= RoomPlan.MAX_X; x++) {
            for (int z = RoomPlan.MIN_Z; z <= RoomPlan.MAX_Z; z++) {
                int ax = Math.abs(x);
                int az = Math.abs(z);
                int r = Math.max(ax, az);
                for (int y = RoomPlan.FLOOR_Y - 1; y <= RoomPlan.CEILING_Y; y++) {
                    Block block;
                    if (y == RoomPlan.FLOOR_Y - 1) {
                        block = Blocks.POLISHED_DEEPSLATE;
                    } else if (y == RoomPlan.FLOOR_Y) {
                        block = floorBlock(x, z, r);
                    } else if (y == RoomPlan.CEILING_Y) {
                        block = (ax % 6 == 0 || az % 6 == 0)
                                ? Blocks.WAXED_CUT_COPPER : Blocks.POLISHED_BLACKSTONE;
                    } else if (r == 15) {
                        block = wallBlock(x, y, z, ax, az);
                    } else {
                        block = Blocks.AIR;
                    }
                    set(level, x, y, z, block);
                }
            }
        }

        // 南门入口拱框（z = 15）：高辨识度冷白陶瓷门廊，给玩家清晰进场锚点。
        for (int x = -3; x <= 3; x++) {
            for (int y = 65; y <= 70; y++) {
                boolean frame = Math.abs(x) == 3 || y == 70;
                if (frame) {
                    set(level, x, y, RoomPlan.SOUTH_WALL_Z, Blocks.SMOOTH_QUARTZ);
                } else if (Math.abs(x) <= 2 && y <= 69) {
                    set(level, x, y, RoomPlan.SOUTH_WALL_Z, Blocks.GRAY_CONCRETE);
                }
            }
        }
        // 北墙过渡肋框（预留 x∈[-6,6], y∈[65,68] 给 Trials 奖励灯与光门，绝不覆盖终端区）。
        for (int x = -8; x <= 8; x++) {
            set(level, x, 70, RoomPlan.NORTH_WALL_Z, Blocks.SMOOTH_QUARTZ);
            set(level, x, 69, RoomPlan.NORTH_WALL_Z,
                    Math.abs(x) % 4 == 0 ? Blocks.SEA_LANTERN : Blocks.WAXED_CUT_COPPER);
        }

        // 顶部两侧逐层内收的倒置肋拱（通用巨构纵深感，绝不遮挡战斗视线）。
        if (kind == RoomPlan.RoomKind.LEGACY) {
            for (int z : new int[]{-10, 0, 10}) {
                for (int x = -14; x <= 14; x++) {
                    set(level, x, 77, z, Blocks.WAXED_CUT_COPPER);
                }
            }
        }
    }

    private static Block floorBlock(int x, int z, int r) {
        if (r == 14) {
            return Blocks.DEEPSLATE_TILES;
        }
        if ((Math.abs(x) % 5 == 0) && (Math.abs(z) % 5 == 0)) {
            return Blocks.CHISELED_DEEPSLATE;
        }
        return Blocks.POLISHED_DEEPSLATE;
    }

    private static Block wallBlock(int x, int y, int z, int ax, int az) {
        if (y == 65 || y == 77) {
            return Blocks.POLISHED_DEEPSLATE;
        }
        boolean rib = (ax == 15 ? az : ax) % 5 == 0;
        if (rib) {
            return (y == 68 || y == 73) ? Blocks.WAXED_CUT_COPPER : Blocks.DEEPSLATE_TILES;
        }
        if (y == 72) {
            return Blocks.SMOOTH_QUARTZ;
        }
        if (y == 71) {
            return Blocks.DEEPSLATE_TILES;
        }
        return Blocks.DEEPSLATE_BRICKS;
    }

    // ================================================================ R1 · Relc 交叉观测廊

    private static void buildObservationHall(ServerLevel level) {
        // 1) 2 秒读懂动线的地面分区：
        //    南门 5 格宽冷白陶瓷入口 → z=10 分叉为左右两条冷白侧道直通阶梯，每 4 格嵌一段短灯带；
        //    中央保持深色 deck + 两组克制的琥珀短警戒刻线（不铺发光十字，避免误认攻击判定）。
        for (int z = 10; z <= 14; z++) {
            for (int x = -2; x <= 2; x++) {
                boolean edge = Math.abs(x) == 2;
                set(level, x, RoomPlan.FLOOR_Y, z,
                        edge ? Blocks.SMOOTH_QUARTZ : Blocks.POLISHED_DEEPSLATE);
            }
        }
        // 横向分叉引导带（z = 10..11）
        for (int x = -12; x <= 12; x++) {
            set(level, x, RoomPlan.FLOOR_Y, 10, Blocks.SMOOTH_QUARTZ);
            if (Math.abs(x) == 6 || Math.abs(x) == 11) {
                set(level, x, RoomPlan.FLOOR_Y, 10, Blocks.SEA_LANTERN);
            }
        }
        // 左右两条沿墙绕后冷白路径（x = -13..-10 与 x = 10..13，z = -1..10）
        for (int z = -1; z <= 10; z++) {
            for (int side : new int[]{-1, 1}) {
                int inner = side * 10;
                int outer = side * 13;
                int lo = Math.min(inner, outer);
                int hi = Math.max(inner, outer);
                for (int x = lo; x <= hi; x++) {
                    boolean border = x == lo || x == hi;
                    boolean lamp = !border && Math.floorMod(z, 4) == 2 && Math.abs(x) == 11;
                    set(level, x, RoomPlan.FLOOR_Y, z,
                            lamp ? Blocks.SEA_LANTERN
                                    : border ? Blocks.SMOOTH_QUARTZ : Blocks.DEEPSLATE_TILES);
                }
            }
        }
        // 中央交叉火力区低调琥珀警戒短刻（仅 2 格短线，提示此处在狙击视线内）。
        for (int d : new int[]{-4, 4}) {
            set(level, d, RoomPlan.FLOOR_Y, 3, Blocks.OCHRE_FROGLIGHT);
            set(level, d, RoomPlan.FLOOR_Y, -3, Blocks.OCHRE_FROGLIGHT);
        }

        // 2) 左右悬挑式军事观测高台（左 +4 在 y=68，右 +5 在 y=69；左 1 琥珀标识灯、右 2 琥珀标识灯）。
        buildObservationPlatform(level, RoomPlan.R1_LEFT_PLATFORM, true);
        buildObservationPlatform(level, RoomPlan.R1_RIGHT_PLATFORM, false);

        // 3) 4 格宽冷白边绕后阶梯（左 x=-13..-10 上 4 级；右 x=10..13 上 5 级，顺畅冲刺登台）。
        buildWideFlankStairs(level, -13, -10, -2, 4);
        buildWideFlankStairs(level, 10, 13, -1, 5);

        // 4) 三组实心装甲掩体（100% 完整实体方块，可靠阻断 M7 视线）：
        //    前 (3, 7) 5×2×3、中 (-3, 1) 5×2×3、后 (1, -5) 4×2×3。
        buildCoverWall(level, 3, 7, 5, 2, 3);
        buildCoverWall(level, -3, 1, 5, 2, 3);
        buildCoverWall(level, 1, -5, 4, 2, 3);

        // 5) 五组天花板横向承重肋梁（z = -12, -6, 0, 6, 12）+ 两侧逐层内收斜撑，营造巨大地下设施压迫感。
        for (int z : new int[]{-12, -6, 0, 6, 12}) {
            for (int x = -14; x <= 14; x++) {
                int ax = Math.abs(x);
                if (ax >= 13) {
                    set(level, x, 75, z, Blocks.WAXED_CUT_COPPER);
                    set(level, x, 76, z, Blocks.POLISHED_DEEPSLATE);
                    set(level, x, 77, z, Blocks.POLISHED_DEEPSLATE);
                } else if (ax >= 10) {
                    set(level, x, 76, z, Blocks.WAXED_CUT_COPPER);
                    set(level, x, 77, z, Blocks.POLISHED_DEEPSLATE);
                } else {
                    set(level, x, 77, z, ax % 4 == 0 ? Blocks.SMOOTH_QUARTZ : Blocks.WAXED_CUT_COPPER);
                }
            }
            // 两侧倒置楼梯斜撑
            setStair(level, -12, 75, z, Direction.WEST, Half.TOP, Blocks.POLISHED_DEEPSLATE_STAIRS);
            setStair(level, 12, 75, z, Direction.EAST, Half.TOP, Blocks.POLISHED_DEEPSLATE_STAIRS);
            setStair(level, -9, 76, z, Direction.WEST, Half.TOP, Blocks.POLISHED_DEEPSLATE_STAIRS);
            setStair(level, 9, 76, z, Direction.EAST, Half.TOP, Blocks.POLISHED_DEEPSLATE_STAIRS);
        }
        // 角落视觉锁链（远离主战斗视线）。
        for (int x : new int[]{-14, 14}) {
            for (int z : new int[]{9, 13}) {
                for (int y = 73; y <= 77; y++) {
                    setRaw(level, x, y, z, Blocks.IRON_CHAIN.defaultBlockState());
                }
            }
        }
    }

    private static void buildObservationPlatform(ServerLevel level, RoomPlan.Platform p, boolean left) {
        int floorY = p.floorY();
        int frontZ = p.maxZ();      // -6，面向南侧主战场
        int innerX = left ? p.maxX() : p.minX(); // -7 或 +7，朝向中庭
        int outerX = left ? p.minX() : p.maxX(); // -14 或 +14，贴侧墙

        // 底部承重与机械散热结构（不做空壳也不做整块实心方砖）：
        // 留出内侧斜切悬挑，内底配纵向 tale_vent / tale_rack 散热舱。
        for (int x = p.minX(); x <= p.maxX(); x++) {
            for (int z = p.minZ(); z <= p.maxZ(); z++) {
                boolean frontRow = z == frontZ;
                boolean innerCol = x == innerX;
                boolean underSupport = !frontRow && !innerCol;
                for (int y = RoomPlan.FLOOR_Y + 1; y < floorY; y++) {
                    if (underSupport) {
                        boolean ventStripe = (x + z) % 2 == 0 && y > RoomPlan.FLOOR_Y + 1;
                        set(level, x, y, z, ventStripe ? Blocks.DEEPSLATE_TILES : Blocks.DEEPSLATE_BRICKS);
                    } else if (y == floorY - 1 && (frontRow || innerCol)) {
                        // 悬挑斜撑托梁
                        Direction facing = frontRow ? Direction.NORTH : (left ? Direction.WEST : Direction.EAST);
                        setStair(level, x, y, z, facing, Half.TOP, Blocks.POLISHED_DEEPSLATE_STAIRS);
                    }
                }
                // 顶面平台甲板：边缘浅陶瓷 + 内区深甲板
                boolean edge = x == p.minX() || x == p.maxX() || z == p.minZ() || z == p.maxZ();
                set(level, x, floorY, z, edge ? Blocks.SMOOTH_QUARTZ : Blocks.POLISHED_DEEPSLATE);
            }
        }

        // 前沿与中庭侧半高装甲护墙 + 宽敞真实射击口（绝不用玻璃挡 M7 箭矢！）。
        for (int x = p.minX(); x <= p.maxX(); x++) {
            // 留出楼梯接入点（左 x=-13..-10，右 x=10..13）不堵路！
            boolean stairEntrance = left ? (x >= -13 && x <= -10) : (x >= 10 && x <= 13);
            if (!stairEntrance) {
                set(level, x, floorY + 1, frontZ, Blocks.WAXED_CUT_COPPER);
            }
        }
        // 中庭侧（x = ±7）装深灰玻璃板护栏（仅作侧面视觉分层，不挡南向射击口）。
        for (int z = p.minZ() + 1; z <= frontZ - 1; z++) {
            set(level, innerX, floorY + 1, z, Blocks.WAXED_CUT_COPPER);
            if (z >= p.minZ() + 2 && z <= frontZ - 2) {
                setRaw(level, innerX, floorY + 2, z, Blocks.GRAY_STAINED_GLASS_PANE.defaultBlockState());
            }
        }

        // 高台底部正面标识灯带：左台 1 条琥珀灯、右台 2 条琥珀灯，远距离一秒区分 A / B！
        int midX = (p.minX() + p.maxX()) / 2;
        if (left) {
            set(level, midX, floorY, frontZ, Blocks.OCHRE_FROGLIGHT);
            set(level, midX + 1, floorY, frontZ, Blocks.OCHRE_FROGLIGHT);
        } else {
            set(level, midX - 2, floorY, frontZ, Blocks.OCHRE_FROGLIGHT);
            set(level, midX + 1, floorY, frontZ, Blocks.OCHRE_FROGLIGHT);
            set(level, midX + 2, floorY, frontZ, Blocks.OCHRE_FROGLIGHT);
        }
        // 侧墙立柱装甲收口
        for (int y = floorY + 1; y <= floorY + 4; y++) {
            set(level, outerX, y, p.minZ(), Blocks.WAXED_CUT_COPPER);
            set(level, outerX, y, frontZ, Blocks.WAXED_CUT_COPPER);
        }
    }

    /** 4 格宽冷白陶瓷边连续绕后阶梯，每级带实心支撑与入口白边引导。 */
    private static void buildWideFlankStairs(ServerLevel level, int minX, int maxX, int startZ, int steps) {
        // 阶梯底部入口白边
        for (int x = minX; x <= maxX; x++) {
            set(level, x, RoomPlan.FLOOR_Y, startZ + 1, Blocks.SMOOTH_QUARTZ);
        }
        for (int i = 0; i < steps; i++) {
            int y = RoomPlan.FLOOR_Y + 1 + i;
            int z = startZ - i;
            for (int x = minX; x <= maxX; x++) {
                for (int fill = RoomPlan.FLOOR_Y + 1; fill < y; fill++) {
                    set(level, x, fill, z, Blocks.DEEPSLATE_BRICKS);
                }
                boolean edge = x == minX || x == maxX;
                Block stairBlock = edge ? Blocks.QUARTZ_STAIRS : Blocks.POLISHED_DEEPSLATE_STAIRS;
                setStair(level, x, y, z, Direction.NORTH, Half.BOTTOM, stairBlock);
            }
        }
    }

    /** 完整实体方块装甲掩体（100% 阻挡 M7 视线，中央金属脊柱 + 顶部浅陶瓷压顶）。 */
    private static void buildCoverWall(ServerLevel level, int cx, int cz, int width, int depth, int height) {
        int x0 = cx - width / 2;
        int x1 = x0 + width - 1;
        int z0 = cz - depth / 2;
        int z1 = z0 + depth - 1;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int dy = 0; dy < height; dy++) {
                    int y = RoomPlan.FLOOR_Y + 1 + dy;
                    Block block;
                    if (dy == height - 1) {
                        block = (x == cx) ? Blocks.SMOOTH_QUARTZ : Blocks.WAXED_CUT_COPPER;
                    } else if (x == cx) {
                        block = Blocks.WAXED_CUT_COPPER;
                    } else if (dy == 1 && (x == x0 || x == x1)) {
                        block = Blocks.DEEPSLATE_TILES;
                    } else {
                        block = Blocks.DEEPSLATE_BRICKS;
                    }
                    set(level, x, y, z, block);
                }
            }
        }
    }

    // ================================================================ R2 · 过载供能室

    private static void buildPowerChamber(ServerLevel level) {
        // 1) 八角削角内壁（|x| + |z| >= 24 削掉四个方角），彻底打破方盒子观感。
        for (int x = RoomPlan.MIN_X + 1; x <= RoomPlan.MAX_X - 1; x++) {
            for (int z = RoomPlan.MIN_Z + 1; z <= RoomPlan.MAX_Z - 1; z++) {
                int sum = Math.abs(x) + Math.abs(z);
                if (sum >= 24) {
                    for (int y = RoomPlan.FLOOR_Y + 1; y < RoomPlan.CEILING_Y; y++) {
                        boolean face = sum == 24;
                        Block block;
                        if (!face) {
                            block = Blocks.DEEPSLATE_BRICKS;
                        } else if (y == 65 || y == 77) {
                            block = Blocks.POLISHED_DEEPSLATE;
                        } else if (y == 72) {
                            block = Blocks.SMOOTH_QUARTZ;
                        } else if ((x - z) % 3 == 0) {
                            block = Blocks.WAXED_CUT_COPPER;
                        } else {
                            block = Blocks.DEEPSLATE_TILES;
                        }
                        set(level, x, y, z, block);
                    }
                }
            }
        }

        // 2) 外环净宽通道地面纹路（同心八角冷白引导圈）
        for (int x = -13; x <= 13; x++) {
            for (int z = -13; z <= 13; z++) {
                int r = Math.max(Math.abs(x), Math.abs(z));
                int man = Math.abs(x) + Math.abs(z);
                if ((r == 11 && man <= 18) || (man == 18 && r <= 11)) {
                    set(level, x, RoomPlan.FLOOR_Y, z, Blocks.DEEPSLATE_TILES);
                }
                if (r == 5 && man <= 8) {
                    set(level, x, RoomPlan.FLOOR_Y, z, Blocks.SMOOTH_QUARTZ);
                }
            }
        }

        // 3) 抬高 1 格的 9×9 切角八角中央基座（y = 65）：外圈装甲金属 + 内圈浅陶瓷 + 中心 flux + 四角机械固定臂。
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                int ax = Math.abs(dx);
                int az = Math.abs(dz);
                int man = ax + az;
                if (man > 6) {
                    continue;
                }
                boolean outer = ax == 4 || az == 4 || man == 6;
                boolean innerRing = !outer && (ax == 2 || az == 2 || man == 3);
                Block block;
                if (ax <= 1 && az <= 1) {
                    block = Blocks.WAXED_OXIDIZED_CUT_COPPER; // tale_flux
                } else if (outer) {
                    block = Blocks.WAXED_CUT_COPPER; // tale_titanium
                } else if (innerRing) {
                    block = Blocks.SMOOTH_QUARTZ; // tale_ceramic
                } else {
                    block = Blocks.POLISHED_DEEPSLATE; // tale_deck
                }
                set(level, dx, RoomPlan.FLOOR_Y + 1, dz, block);
            }
        }
        // 四向台阶方便无障碍走上中央基座（东/西/南/北各 3 格宽）。
        for (int s = -1; s <= 1; s++) {
            setStair(level, s, 65, 5, Direction.NORTH, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
            setStair(level, s, 65, -5, Direction.SOUTH, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
            setStair(level, 5, 65, s, Direction.WEST, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
            setStair(level, -5, 65, s, Direction.EAST, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
        }
        // 基座四角向内弯折的小型机械固定臂（(±2, 66, ±2)）。
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                setRaw(level, sx * 2, 66, sz * 2, Blocks.COPPER_GRATE.defaultBlockState());
                setStair(level, sx * 2, 67, sz * 2,
                        sx > 0 ? Direction.WEST : Direction.EAST, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
            }
        }

        // 4) 四根导能掩体柱（中心 (±8, 65, ±8)，3×3 切角、6 格高，兼具掩体与视觉纵深）+ 对角导槽底框。
        for (RoomPlan.Point pillar : RoomPlan.R2_PILLARS) {
            int cx = (int) Math.floor(pillar.x());
            int cz = (int) Math.floor(pillar.z());
            buildConduitPillar(level, cx, cz);
        }
        // 初始铺设对角导槽外沿装甲（中心灯带由 refreshPowerArray 按四态切换）。
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                for (int k = 4; k <= 7; k++) {
                    int x = sx * k;
                    int z = sz * k;
                    set(level, x, RoomPlan.FLOOR_Y, z, Blocks.WAXED_OXIDIZED_CUT_COPPER);
                    set(level, x - sx, RoomPlan.FLOOR_Y, z, Blocks.DEEPSLATE_TILES);
                    set(level, x, RoomPlan.FLOOR_Y, z - sz, Blocks.DEEPSLATE_TILES);
                }
            }
        }

        // 5) 顶部悬垂集能装置（y = 74..77，直径 11 格，锁链吊挂，与中央悬浮核心留出 3 格以上视觉留白）。
        for (int x = -5; x <= 5; x++) {
            for (int z = -5; z <= 5; z++) {
                int man = Math.abs(x) + Math.abs(z);
                int r = Math.max(Math.abs(x), Math.abs(z));
                if (r == 5 && man <= 7) {
                    set(level, x, 75, z, Blocks.WAXED_CUT_COPPER);
                    set(level, x, 76, z, Blocks.POLISHED_DEEPSLATE);
                } else if (r == 3 && man <= 4) {
                    set(level, x, 74, z, Blocks.SMOOTH_QUARTZ);
                }
            }
        }
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                for (int y = 75; y <= 77; y++) {
                    setRaw(level, sx * 4, y, sz * 4, Blocks.IRON_CHAIN.defaultBlockState());
                }
                setRaw(level, sx * 2, 73, sz * 2, Blocks.LIGHTNING_ROD.defaultBlockState());
            }
        }
        set(level, 0, 74, 0, Blocks.WAXED_OXIDIZED_CUT_COPPER);
        set(level, 0, 75, 0, Blocks.SEA_LANTERN);
    }

    private static void buildConduitPillar(ServerLevel level, int cx, int cz) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                boolean corner = Math.abs(dx) == 1 && Math.abs(dz) == 1;
                if (corner) {
                    // 切角仅在底部与顶部做装甲护脚，中段收细，保证外环通行宽敞且掩体扎实。
                    set(level, cx + dx, 65, cz + dz, Blocks.POLISHED_DEEPSLATE);
                    set(level, cx + dx, 70, cz + dz, Blocks.WAXED_CUT_COPPER);
                    continue;
                }
                for (int dy = 0; dy < 6; dy++) {
                    int y = RoomPlan.FLOOR_Y + 1 + dy;
                    Block block;
                    if (dx == 0 && dz == 0) {
                        block = (dy == 5) ? Blocks.SEA_LANTERN : Blocks.WAXED_OXIDIZED_CUT_COPPER;
                    } else if (dy == 0 || dy == 5) {
                        block = Blocks.WAXED_CUT_COPPER;
                    } else if (dy == 3) {
                        block = Blocks.SMOOTH_QUARTZ;
                    } else {
                        block = Blocks.DEEPSLATE_BRICKS;
                    }
                    set(level, cx + dx, y, cz + dz, block);
                }
            }
        }
        setRaw(level, cx, 71, cz, Blocks.LIGHTNING_ROD.defaultBlockState());
    }

    // ================================================================ R3 · 静默病房（医疗隔离与观察窗）

    private static void buildSilentWard(ServerLevel level) {
        // 1) 冷白医疗瓷砖 + 灰绿/冷灰静默病区地板分区（严禁常驻红橙/紫灯，把色彩优先级留给战斗预警与异常感知）。
        for (int x = RoomPlan.MIN_X + 1; x <= RoomPlan.MAX_X - 1; x++) {
            for (int z = RoomPlan.MIN_Z + 1; z <= RoomPlan.MAX_Z - 1; z++) {
                boolean mainCorridor = (Math.abs(x) <= 4 && z >= -13 && z <= 14)
                        || (z >= -13 && z <= -7)
                        || (z >= 4 && z <= 6);
                boolean borderLine = (Math.abs(x) == 5 && z >= -6 && z <= 13)
                        || (z == -6 && Math.abs(x) <= 13);
                Block floor;
                if (borderLine) {
                    floor = Blocks.CYAN_TERRACOTTA; // 冷灰绿病房边界导引线
                } else if (mainCorridor) {
                    boolean tileAccent = ((x + z) & 3) == 0;
                    floor = tileAccent ? Blocks.LIGHT_GRAY_CONCRETE : Blocks.SMOOTH_QUARTZ;
                } else {
                    floor = ((x + z) & 1) == 0 ? Blocks.LIGHT_GRAY_CONCRETE : Blocks.DEEPSLATE_TILES;
                }
                set(level, x, RoomPlan.FLOOR_Y, z, floor);
            }
        }
        // 中央走廊极简冷白导引灯点（稀疏节制，局部留暗营造静默病房压迫感）
        for (int z : new int[]{11, 5, -7, -12}) {
            set(level, 0, RoomPlan.FLOOR_Y, z, Blocks.SEA_LANTERN);
        }
        set(level, -9, RoomPlan.FLOOR_Y, -10, Blocks.SEA_LANTERN);
        set(level, 7, RoomPlan.FLOOR_Y, -10, Blocks.SEA_LANTERN);

        // 2) 南入口消毒气闸门廊（z = 9..14，x = ±5 两侧竖框 + z=9 顶部冷白消毒拱，中央 9 格完全通透）
        for (int z = 9; z <= 14; z++) {
            for (int side : new int[]{-5, 5}) {
                for (int y = 65; y <= 69; y++) {
                    if (z == 9 || z == 14) {
                        set(level, side, y, z, y == 69 ? Blocks.SMOOTH_QUARTZ : Blocks.WAXED_CUT_COPPER);
                    } else if (y == 65) {
                        set(level, side, y, z, Blocks.SMOOTH_QUARTZ);
                    } else if (y == 66 || y == 67) {
                        setRaw(level, side, y, z, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE.defaultBlockState());
                    } else if (y == 68) {
                        set(level, side, y, z, Blocks.CYAN_TERRACOTTA);
                    }
                }
            }
        }
        for (int x = -5; x <= 5; x++) {
            set(level, x, 69, 9, Math.abs(x) <= 1 ? Blocks.SEA_LANTERN : Blocks.SMOOTH_QUARTZ);
            set(level, x, 70, 9, Blocks.CYAN_TERRACOTTA);
        }

        // 3) 西翼隔离病房（x = -14..-6, z = -5..6）：磨砂观察窗墙 + 两处 3 格宽敞门洞 + 内部隔离窗 + 两张医疗床
        buildWardObservationWallZ(level, -6, -5, 6);
        // 内部分隔窗（z = 0，x = -14..-9，留 x = -8..-7 内部连通通道）
        for (int x = -14; x <= -9; x++) {
            set(level, x, 65, 0, Blocks.SMOOTH_QUARTZ);
            setRaw(level, x, 66, 0, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE.defaultBlockState());
            setRaw(level, x, 67, 0, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE.defaultBlockState());
            set(level, x, 68, 0, Blocks.CYAN_TERRACOTTA);
        }
        // 两张靠西墙静默病床（避开 PASSIVE_A (-10.5,3.5) 与 DISGUISED (-10.5,-2.5)）
        buildMedicalBed(level, -14, 4);
        buildMedicalBed(level, -14, -4);

        // 4) 中央护士站（环抱记录 ② (0,65,0)，朝南完全敞开，半高陶瓷柜台 + 四角极细玻璃隔屏，不遮视野）
        for (int x = -3; x <= 3; x++) {
            set(level, x, 65, -2, Math.abs(x) == 3 ? Blocks.CYAN_TERRACOTTA : Blocks.SMOOTH_QUARTZ);
            if (Math.abs(x) <= 2) {
                setRaw(level, x, 66, -2, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE.defaultBlockState());
            }
        }
        for (int z = -1; z <= 1; z++) {
            set(level, -3, 65, z, Blocks.SMOOTH_QUARTZ);
            set(level, 3, 65, z, Blocks.SMOOTH_QUARTZ);
        }
        // 护士站上方低悬冷白顶棚（y = 70，局部 1 格熄灭灯板强化孤寂感）
        for (int x = -3; x <= 3; x++) {
            for (int z = -2; z <= 2; z++) {
                boolean rim = Math.abs(x) == 3 || Math.abs(z) == 2;
                boolean lamp = x == 0 && z == 0;
                boolean deadLamp = x == 2 && z == 0;
                set(level, x, 70, z,
                        lamp ? Blocks.SEA_LANTERN
                                : deadLamp ? Blocks.GRAY_CONCRETE
                                : rim ? Blocks.CYAN_TERRACOTTA : Blocks.SMOOTH_QUARTZ);
            }
        }
        for (int sx : new int[]{-3, 3}) {
            for (int sz : new int[]{-2, 2}) {
                for (int y = 71; y <= 77; y++) {
                    setRaw(level, sx, y, sz, Blocks.IRON_CHAIN.defaultBlockState());
                }
            }
        }

        // 5) 东翼检查区（x = 6..14, z = -5..6）：观察窗墙 + 低隔断分隔 M12 终端 (10,65,2) 与记录 ③ (11,65,-3)
        buildWardObservationWallZ(level, 6, -5, 6);
        for (int x = 8; x <= 12; x++) {
            set(level, x, 65, -1, Blocks.SMOOTH_QUARTZ);
            setRaw(level, x, 66, -1, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE.defaultBlockState());
        }
        // 东翼医疗检台点缀（靠北东角，绝不挡 M12 背面 (11,65,2) 和绕背路径 x=12..13）
        set(level, 14, 65, 5, Blocks.SMOOTH_QUARTZ);
        set(level, 13, 65, 5, Blocks.WAXED_CUT_COPPER);
        set(level, 14, 65, -5, Blocks.SMOOTH_QUARTZ);

        // 6) 北侧观察窗长廊（z = -6 分隔窗，中央 x=-5..5 敞开 + 两侧 x=±8..±9 侧门；长廊内设两根实心掩体柱防空弦/M7）
        for (int x = -14; x <= 14; x++) {
            if (Math.abs(x) <= 5 || Math.abs(x) == 8 || Math.abs(x) == 9) {
                continue;
            }
            set(level, x, 65, -6, Blocks.SMOOTH_QUARTZ);
            setRaw(level, x, 66, -6, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE.defaultBlockState());
            setRaw(level, x, 67, -6, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE.defaultBlockState());
            set(level, x, 68, -6, Blocks.CYAN_TERRACOTTA);
        }
        // 北廊两根实心医疗承重柱（掩体，100% 阻断 M7/空弦视线，与记录 ① (-11,-10)、病患 B (8.5,-10.5)、空弦 (11.5,-9.5) 完全错开）
        for (int px : new int[]{-4, 3}) {
            for (int dz = 0; dz <= 1; dz++) {
                for (int y = 65; y <= 69; y++) {
                    Block block = (y == 65 || y == 69) ? Blocks.SMOOTH_QUARTZ
                            : (y == 67 ? Blocks.CYAN_TERRACOTTA : Blocks.DEEPSLATE_TILES);
                    set(level, px, y, -10 + dz, block);
                }
            }
        }

        // 7) 医疗风冷白横梁顶棚（z = -10, -5, 0, 5, 10，夹杂局部失效暗灯板）
        for (int z : new int[]{-10, -5, 0, 5, 10}) {
            for (int x = -14; x <= 14; x++) {
                boolean fixture = Math.abs(x) == 6 || x == 0;
                boolean failed = (z == -5 && x == -6) || (z == 5 && x == 6);
                set(level, x, 76, z,
                        fixture ? (failed ? Blocks.GRAY_CONCRETE : Blocks.SEA_LANTERN)
                                : Blocks.SMOOTH_QUARTZ);
                set(level, x, 77, z, Blocks.CYAN_TERRACOTTA);
            }
        }
    }

    /** R3 病房纵向观察窗隔墙：保留 z=2..4 与 z=-4..-2 两处 3 格宽门洞，其余做陶瓷底座 + 磨砂观察窗。 */
    private static void buildWardObservationWallZ(ServerLevel level, int wallX, int minZ, int maxZ) {
        for (int z = minZ; z <= maxZ; z++) {
            boolean doorway = (z >= 2 && z <= 4) || (z >= -4 && z <= -2);
            if (doorway) {
                set(level, wallX, 68, z, Blocks.SMOOTH_QUARTZ);
                set(level, wallX, 69, z, Blocks.CYAN_TERRACOTTA);
                continue;
            }
            boolean pillar = z == minZ || z == maxZ || z == 0;
            for (int y = 65; y <= 69; y++) {
                if (pillar) {
                    set(level, wallX, y, z, y == 68 ? Blocks.CYAN_TERRACOTTA : Blocks.SMOOTH_QUARTZ);
                } else if (y == 65) {
                    set(level, wallX, y, z, Blocks.SMOOTH_QUARTZ);
                } else if (y == 66 || y == 67) {
                    setRaw(level, wallX, y, z, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE.defaultBlockState());
                } else {
                    set(level, wallX, y, z, y == 68 ? Blocks.CYAN_TERRACOTTA : Blocks.SMOOTH_QUARTZ);
                }
            }
        }
    }

    /** 简约冷白病床陈设（2 格长，紧贴墙面，绝不阻挡走位）。 */
    private static void buildMedicalBed(ServerLevel level, int headX, int z) {
        set(level, headX, 65, z, Blocks.WHITE_CONCRETE);
        set(level, headX + 1, 65, z, Blocks.LIGHT_GRAY_CONCRETE);
        setStair(level, headX, 66, z, Direction.WEST, Half.BOTTOM, Blocks.QUARTZ_STAIRS);
    }

    // ================================================================ R5 · 环形祷告厅（31×31×15）

    /**
     * R5 环形祷告厅：深板岩外环侵蚀回廊 + 氧化铜拱肋 + 抬升方解石内环圣坛（r≤7.35，脚踏 y=66）+
     * 8.5 格地面清晰同心界环 + 四向 5 格宽阶梯；严守零常驻红橙/紫灯规范。
     */
    private static void buildPrayerHall(ServerLevel level) {
        // 1. 地面同心环铺装（y=64）+ 内环抬升圣坛（y=65，精确覆盖三祭坛、双补给钵与内环出生点）
        for (int x = -14; x <= 14; x++) {
            for (int z = -14; z <= 14; z++) {
                double r = Math.hypot((x + 0.5D) - 0.5D, (z + 0.5D) - 0.5D);
                if (r <= 7.35D) {
                    // 内环圣坛（实心方解石 / 平滑石英 + 中央氧化铜罗盘纹）
                    set(level, x, 64, z, Blocks.POLISHED_DEEPSLATE);
                    boolean axis = Math.abs(x) <= 1 || Math.abs(z) <= 1;
                    boolean ring = r >= 6.45D;
                    boolean center = r <= 1.8D;
                    Block dais;
                    if (center) {
                        dais = r <= 0.8D ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.CALCITE;
                    } else if (ring) {
                        dais = Blocks.POLISHED_DEEPSLATE;
                    } else if (axis) {
                        dais = Blocks.SMOOTH_QUARTZ;
                    } else {
                        dais = ((x + z) & 1) == 0 ? Blocks.CALCITE : Blocks.LIGHT_GRAY_CONCRETE;
                    }
                    set(level, x, 65, z, dais);
                } else if (r <= 9.15D) {
                    // 8.5 格安全界环：方解石与氧化铜交替镶边，肉眼一眼分辨外环侵蚀线
                    boolean exactBorder = Math.abs(r - RoomPlan.R5_INNER_RADIUS) <= 0.45D;
                    set(level, x, 64, z, exactBorder
                            ? (((x + z) & 1) == 0 ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.CALCITE)
                            : Blocks.DEEPSLATE_BRICKS);
                } else {
                    // 外环侵蚀走廊：沉郁深板岩砖与细微同心石纹
                    boolean band = Math.abs(r - 12.0D) <= 0.55D;
                    set(level, x, 64, z, band ? Blocks.POLISHED_DEEPSLATE : Blocks.DEEPSLATE_TILES);
                }
            }
        }

        // 2. 四向 5 格宽圣坛台阶（位于 r≈7..8，绝不触碰 (-5, 65, 6) 的外环蚀理信徒）
        for (int s = -2; s <= 2; s++) {
            setStair(level, s, 65, 7, Direction.NORTH, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
            setStair(level, s, 65, -7, Direction.SOUTH, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
            setStair(level, -7, 65, s, Direction.EAST, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
            setStair(level, 7, 65, s, Direction.WEST, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
        }

        // 3. 四座对角高柱（(±7, 65..74, ±7)，距圆心 9.9 格，提供外环掩体并支撑拱顶）
        for (int sx : new int[]{-7, 7}) {
            for (int sz : new int[]{-7, 7}) {
                for (int y = 65; y <= 74; y++) {
                    Block b = (y == 65 || y == 74) ? Blocks.CHISELED_DEEPSLATE
                            : (y == 70 ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.DEEPSLATE_BRICKS);
                    set(level, sx, y, sz, b);
                }
                set(level, sx, 75, sz, Blocks.SMOOTH_QUARTZ);
            }
        }

        // 4. 外环壁柱与氧化铜高空环形拱肋（y=75..77，中空留出中央冷白天光穹眼）
        for (int k = -12; k <= 12; k += 6) {
            for (int y = 65; y <= 75; y++) {
                Block rib = (y % 4 == 0) ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.POLISHED_DEEPSLATE;
                set(level, -14, y, k, rib);
                set(level, 14, y, k, rib);
                if (Math.abs(k) > 5) {
                    set(level, k, y, -14, rib);
                    set(level, k, y, 14, rib);
                }
            }
        }
        // 高空环形氧化铜穹顶圈（y=76）+ 中央冷白穹眼（y=77）
        for (int x = -10; x <= 10; x++) {
            for (int z = -10; z <= 10; z++) {
                double r = Math.hypot(x, z);
                if (r >= 7.2D && r <= 8.8D) {
                    set(level, x, 76, z, Blocks.WAXED_OXIDIZED_CUT_COPPER);
                } else if (r <= 2.6D) {
                    set(level, x, 77, z, r <= 1.5D ? Blocks.SEA_LANTERN : Blocks.CALCITE);
                }
            }
        }
        // 四条穹顶辐射梁连接四根对角高柱到中央穹顶圈
        for (int step = 7; step <= 13; step++) {
            set(level, -step, 76, 0, Blocks.DEEPSLATE_BRICKS);
            set(level, step, 76, 0, Blocks.DEEPSLATE_BRICKS);
            set(level, 0, 76, -step, Blocks.DEEPSLATE_BRICKS);
            set(level, 0, 76, step, Blocks.DEEPSLATE_BRICKS);
        }
    }

    // ================================================================ S28 极简世界观事件室（31×31×15）

    /**
     * 极简世界观事件转场室：静谧方解石与深板岩观测长廊、两侧玻璃监测壁龛与开阔中央抉择台，
     * 留足无障碍走位空地支持「最后一次施法」A 选项半血异化体突袭战；零常驻红橙/紫灯。
     */
    private static void buildEventChamber(ServerLevel level) {
        // 1. 地面仪式感中轴与对称抉择地坪（y=64，保持全平零磕绊）
        for (int x = -14; x <= 14; x++) {
            for (int z = -14; z <= 14; z++) {
                boolean aisle = Math.abs(x) <= 2 && z >= -6 && z <= 13;
                boolean terrace = Math.abs(x) <= 7 && z >= -5 && z <= 1;
                boolean border = (Math.abs(x) == 8 && z >= -6 && z <= 2)
                        || ((z == -6 || z == 2) && Math.abs(x) <= 8);
                Block floor;
                if (terrace) {
                    floor = ((x + z) & 1) == 0 ? Blocks.CALCITE : Blocks.SMOOTH_QUARTZ;
                } else if (border) {
                    floor = Blocks.WAXED_OXIDIZED_CUT_COPPER;
                } else if (aisle) {
                    floor = Math.abs(x) == 2 ? Blocks.POLISHED_DEEPSLATE : Blocks.LIGHT_GRAY_CONCRETE;
                } else {
                    floor = Blocks.DEEPSLATE_TILES;
                }
                set(level, x, 64, z, floor);
            }
        }

        // 2. 东西两侧静谧 Tale 观测玻璃壁龛（x=±12..±14，绝不遮挡中央走位）
        for (int side : new int[]{-1, 1}) {
            int glassX = side * 12;
            int backX = side * 14;
            for (int z = -7; z <= 5; z++) {
                boolean frame = (z == -7 || z == -1 || z == 5);
                for (int y = 65; y <= 70; y++) {
                    if (frame || y == 65 || y == 70) {
                        set(level, glassX, y, z, y == 65 ? Blocks.POLISHED_DEEPSLATE : Blocks.SMOOTH_QUARTZ);
                    } else {
                        setRaw(level, glassX, y, z, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE.defaultBlockState());
                    }
                }
                // 壁龛内冷白服务器与低矮铜管陈设
                set(level, backX, 65, z, Blocks.DEEPSLATE_BRICKS);
                if (Math.abs(z) % 3 == 1) {
                    set(level, backX, 66, z, Blocks.CYAN_CONCRETE);
                    set(level, backX, 67, z, Blocks.COPPER_GRATE);
                }
            }
        }

        // 3. 顶部冷白线性天窗灯槽与横跨拱肋（y=76..77）
        for (int z = -9; z <= 9; z++) {
            set(level, 0, 77, z, (z % 2 == 0) ? Blocks.SEA_LANTERN : Blocks.SMOOTH_QUARTZ);
            set(level, -1, 77, z, Blocks.CALCITE);
            set(level, 1, 77, z, Blocks.CALCITE);
        }
        for (int z : new int[]{-7, -1, 5}) {
            for (int x = -11; x <= 11; x++) {
                set(level, x, 76, z, Math.abs(x) % 5 == 0
                        ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.POLISHED_DEEPSLATE);
            }
        }
    }

    // ================================================================ R4 · 崩塌式运输井（三层垂直结构）

    /**
     * R4 崩塌式运输井：下层货井底（y=65）+ 中层东西检修栈道（y=68）+ 上层北侧货运龙门台（y=71），
     * 两侧配备永久不可破坏宽楼梯保底通往三层与北出口；三处白名单脆弱结构可被 M10 砸穿开辟捷径与封存藏品。
     */
    private static void buildFreightShaft(ServerLevel level) {
        // 1. 底层工业货运地坪与导轨（y=64）
        for (int x = -14; x <= 14; x++) {
            for (int z = -14; z <= 14; z++) {
                boolean rail = Math.abs(x) == 3 && z >= -11 && z <= 12;
                boolean crossBay = (z == 1 && Math.abs(x) >= 4 && Math.abs(x) <= 11);
                boolean loadingPad = Math.abs(x) <= 2 && z >= 1 && z <= 5;
                Block floor;
                if (rail) {
                    floor = Blocks.WAXED_OXIDIZED_CUT_COPPER;
                } else if (loadingPad || crossBay) {
                    floor = Blocks.POLISHED_DEEPSLATE;
                } else {
                    floor = ((x + z) & 1) == 0 ? Blocks.DEEPSLATE_TILES : Blocks.DEEPSLATE_BRICKS;
                }
                set(level, x, 64, z, floor);
            }
        }

        // 2. 东西两侧藏品货舱框架（x=±9..±11, z=-1..3，留铁栏观察窗透出封存资源，面向中轴的 x=±8 留给白名单脆弱隔墙）
        for (int side : new int[]{-1, 1}) {
            for (int kx = 9; kx <= 11; kx++) {
                int x = side * kx;
                // 货舱南北隔板（z=-1 与 z=3），y=66 装铁栏让玩家一眼看见封存箱并诱使 M10 破墙
                for (int bz : new int[]{-1, 3}) {
                    set(level, x, 65, bz, Blocks.POLISHED_DEEPSLATE);
                    setRaw(level, x, 66, bz, Blocks.IRON_BARS.defaultBlockState());
                    set(level, x, 67, bz, Blocks.POLISHED_DEEPSLATE);
                }
                // 货舱顶棚即中层检修栈道地板的一部分（y=67）
                for (int z = 0; z <= 2; z++) {
                    set(level, x, 67, z, Blocks.DEEPSLATE_BRICKS);
                }
            }
        }

        // 3. 东西两条永久不可破坏主楼梯（x=±12..±14）：
        //    底层 y=65 → 中层 y=68（z=7,6,5），中层栈道（z=4..-4, y=67 地板），中层 → 上层 y=71（z=-5,-6,-7）
        for (int side : new int[]{-1, 1}) {
            for (int kx = 12; kx <= 14; kx++) {
                int x = side * kx;
                // 下段主梯（南向北升）
                setStair(level, x, 65, 7, Direction.NORTH, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
                set(level, x, 65, 6, Blocks.DEEPSLATE_BRICKS);
                setStair(level, x, 66, 6, Direction.NORTH, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
                set(level, x, 65, 5, Blocks.DEEPSLATE_BRICKS);
                set(level, x, 66, 5, Blocks.DEEPSLATE_BRICKS);
                setStair(level, x, 67, 5, Direction.NORTH, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);

                // 中层平台（z=4..-4, y=67 实心地板，脚踏 y=68）
                for (int z = -4; z <= 4; z++) {
                    set(level, x, 67, z, (z % 3 == 0)
                            ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.POLISHED_DEEPSLATE);
                }

                // 上段主梯（中层 y=68 → 上层 y=71，z=-5,-6,-7）
                setStair(level, x, 68, -5, Direction.NORTH, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
                set(level, x, 68, -6, Blocks.DEEPSLATE_BRICKS);
                setStair(level, x, 69, -6, Direction.NORTH, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
                set(level, x, 68, -7, Blocks.DEEPSLATE_BRICKS);
                set(level, x, 69, -7, Blocks.DEEPSLATE_BRICKS);
                setStair(level, x, 70, -7, Direction.NORTH, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
            }
            // 中层栈道延伸支耳（x=±9..±11, z=-4..-2 与 z=4，连通捷径口与楼梯）
            for (int kx = 9; kx <= 11; kx++) {
                int x = side * kx;
                for (int z = -4; z <= -2; z++) {
                    set(level, x, 67, z, Blocks.DEEPSLATE_BRICKS);
                }
                set(level, x, 67, 4, Blocks.DEEPSLATE_BRICKS);
                setRaw(level, side * 9, 68, -3, Blocks.IRON_BARS.defaultBlockState());
                setRaw(level, side * 9, 68, -2, Blocks.IRON_BARS.defaultBlockState());
            }
        }

        // 4. 第三层北侧货运龙门高台（x=-14..14, z=-11..-8, y=70 实心地板，脚踏 y=71，承载 R4_ARCHER (0.5,71,-10.5)）
        //    北墙前 z=-14..-12 底层 y=65..69 完全留空，确保北出口终端绝不遮挡！
        for (int x = -14; x <= 14; x++) {
            for (int z = -11; z <= -8; z++) {
                boolean trim = z == -8 || Math.abs(x) == 14;
                set(level, x, 70, z, trim ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.POLISHED_DEEPSLATE);
            }
            // 前缘护栏（中央 x=-1..1 留给白名单北支撑与俯射视野）
            if (Math.abs(x) >= 2 && Math.abs(x) <= 11) {
                setRaw(level, x, 71, -8, Blocks.IRON_BARS.defaultBlockState());
            }
        }
        // 高台两侧承重实心钢柱（x=±6, z=-8, y=65..69），绝不参与破坏
        for (int sx : new int[]{-6, 6}) {
            for (int y = 65; y <= 69; y++) {
                set(level, sx, y, -8, y == 67 ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.DEEPSLATE_BRICKS);
            }
        }

        // 5. 井顶工业吊机钢梁与冷白照明天窗（y=75..77）
        for (int z : new int[]{-9, -2, 5}) {
            for (int x = -14; x <= 14; x++) {
                set(level, x, 76, z, (Math.abs(x) % 4 == 0)
                        ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.DEEPSLATE_TILES);
            }
        }
        for (int sx : new int[]{-5, 5}) {
            for (int z = -11; z <= 9; z++) {
                set(level, sx, 77, z, (z % 4 == 0) ? Blocks.SEA_LANTERN : Blocks.POLISHED_DEEPSLATE);
            }
        }
        // 吊机悬垂铁链意象（高空 y=73..75，远离地面走位）
        for (int sx : new int[]{-4, 4}) {
            for (int y = 73; y <= 75; y++) {
                setRaw(level, sx, y, -2, Blocks.IRON_BARS.defaultBlockState());
            }
        }
    }

    // ================================================================ R6 · 双层认知回廊（单套物理碰撞 + 双层视觉引导）

    /**
     * R6 双层认知回廊：镜像对称的冷静 Tale 观测回廊（方解石 + 磨制深板岩 + 透明玻璃隔廊），
     * 东西两侧各有一条可从南北拱门步入的侧廊，中段（z=-3..-1, x=±9）为物理封锁捷径门；
     * 服务端严格维护唯一碰撞方块，任何玩家触发西/东隐藏认知机关后全队共享开启捷径门并清零 M8 解析层。
     */
    private static void buildCognitionCorridor(ServerLevel level) {
        // 1. 镜像双层几何地面（y=64）：中轴冷白观测廊道 + 东西对称侧廊
        for (int x = -14; x <= 14; x++) {
            for (int z = -14; z <= 14; z++) {
                int ax = Math.abs(x);
                Block floor;
                if (ax <= 1) {
                    floor = (z % 3 == 0) ? Blocks.SMOOTH_QUARTZ : Blocks.CALCITE;
                } else if (ax == 2 || ax == 8) {
                    floor = Blocks.POLISHED_DEEPSLATE;
                } else if (ax >= 10 && ax <= 13) {
                    // 东西侧廊：暗深板岩中嵌细石英导轨，隐约暗示侧廊内藏有认知节点
                    floor = (ax == 11 && z % 2 == 0) ? Blocks.CALCITE : Blocks.DEEPSLATE_TILES;
                } else {
                    floor = ((x + z) & 1) == 0 ? Blocks.LIGHT_GRAY_CONCRETE : Blocks.DEEPSLATE_BRICKS;
                }
                set(level, x, 64, z, floor);
            }
        }

        // 2. 东西两道对称玻璃观测隔廊墙（x=±9, z=-8..6），南北两端（z=-13..-9 与 z=7..13）留宽阔畅通拱门；
        //    中段 z=-3..-1 留给 R6 隐藏开关对应的物理捷径门 r6GateBlocks(0/1)！
        for (int side : new int[]{-1, 1}) {
            int wallX = side * 9;
            for (int z = -8; z <= 6; z++) {
                boolean gateSpan = (z >= -3 && z <= -1);
                boolean pillar = (z == -8 || z == -4 || z == 0 || z == 6);
                for (int y = 65; y <= 70; y++) {
                    if (gateSpan && y <= 67) {
                        // 留给 refreshHiddenSwitch 按状态统一写门体或清空
                        continue;
                    }
                    if (pillar || y == 65 || y >= 68) {
                        Block b = (y == 68) ? Blocks.WAXED_OXIDIZED_CUT_COPPER
                                : (pillar ? Blocks.POLISHED_DEEPSLATE : Blocks.SMOOTH_QUARTZ);
                        set(level, wallX, y, z, b);
                    } else {
                        setRaw(level, wallX, y, z, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE.defaultBlockState());
                    }
                }
            }
            // 中央大厅内对称低矮掩体立柱（x=±5, z=-6 与 z=3，高 4 格，绝不阻挡任何出生点）
            for (int pz : new int[]{-6, 3}) {
                for (int y = 65; y <= 68; y++) {
                    set(level, side * 5, y, pz, y == 68 ? Blocks.SMOOTH_QUARTZ : Blocks.POLISHED_DEEPSLATE);
                }
            }
        }

        // 3. 顶部对称冷白线性灯槽与镜像拱梁（y=75..77）
        for (int z = -12; z <= 12; z++) {
            set(level, 0, 77, z, (z % 3 == 0) ? Blocks.SEA_LANTERN : Blocks.SMOOTH_QUARTZ);
            set(level, -11, 77, z, (z % 4 == 0) ? Blocks.SEA_LANTERN : Blocks.POLISHED_DEEPSLATE);
            set(level, 11, 77, z, (z % 4 == 0) ? Blocks.SEA_LANTERN : Blocks.POLISHED_DEEPSLATE);
        }
        for (int z : new int[]{-8, -2, 6}) {
            for (int x = -13; x <= 13; x++) {
                set(level, x, 75, z, (Math.abs(x) == 9 || x == 0)
                        ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.DEEPSLATE_BRICKS);
            }
        }
    }

    // ================================================================ S31 B1 · 终端裁决庭（下沉决斗场 + +3 外围检修环道）

    /**
     * B1 Relc 终端仲裁机专属场地：
     * 下沉式深板岩决斗中庭（y=64 地板）+ 西/东/北三面 +3 高架检修环道（y=67 地板，脚踏 y=68），
     * 承载 HEAVY(-11,68,0) / STRIKER(11,68,0) / BOW(0,68,-11) 三座模块封锁终端；
     * 东西两侧各配一条 4 格宽不可破坏主阶梯（x=±10..±13, z=5..7）保底上下环道，
     * 严格避开 6 根白名单可破坏掩体柱、B1 出生点 (0.5,65,-4.5) 及南北永久保护通道。
     */
    private static void buildArbiterArena(ServerLevel level) {
        // 1. 决斗中庭地坪与几何战术刻线（y=64）：南入口引导带 + 分叉阶梯指引 + 中央仲裁同心环
        for (int x = -14; x <= 14; x++) {
            for (int z = -14; z <= 14; z++) {
                int ax = Math.abs(x);
                double rCenter = Math.hypot(x - 0.0D, z + 4.0D);
                boolean southEntry = ax <= 2 && z >= 6 && z <= 14;
                boolean stairFeed = z == 8 && ax >= 2 && ax <= 13;
                boolean ringOuter = Math.abs(rCenter - 7.6D) <= 0.48D;
                boolean ringInner = Math.abs(rCenter - 2.6D) <= 0.45D;
                boolean crossAxis = (x == 0 && z >= -9 && z <= 4) || (z == -4 && ax <= 8);
                Block floor;
                if (southEntry) {
                    floor = ax == 2 ? Blocks.SMOOTH_QUARTZ : Blocks.POLISHED_DEEPSLATE;
                } else if (stairFeed) {
                    floor = (ax == 6 || ax == 11) ? Blocks.SEA_LANTERN : Blocks.SMOOTH_QUARTZ;
                } else if (ringInner || ringOuter) {
                    floor = Blocks.WAXED_OXIDIZED_CUT_COPPER;
                } else if (crossAxis) {
                    floor = Blocks.POLISHED_DEEPSLATE;
                } else {
                    floor = ((x + z) & 1) == 0 ? Blocks.DEEPSLATE_TILES : Blocks.DEEPSLATE_BRICKS;
                }
                set(level, x, RoomPlan.FLOOR_Y, z, floor);
            }
        }

        // 2. +3 高架外围检修环道（y=67 实心甲板，脚踏 y=68）：西翼 x∈[-14,-10] / 东翼 x∈[10,14] / 北桥 z∈[-14,-10]
        for (int x = -14; x <= 14; x++) {
            for (int z = -14; z <= 4; z++) {
                boolean westWing = x <= -10;
                boolean eastWing = x >= 10;
                boolean northBridge = z <= -10;
                if (!westWing && !eastWing && !northBridge) {
                    continue;
                }
                boolean innerEdge = (westWing && x == -10 && z >= -10)
                        || (eastWing && x == 10 && z >= -10)
                        || (northBridge && z == -10 && Math.abs(x) <= 10);
                boolean centerStripe = (westWing && x == -12 && z >= -12)
                        || (eastWing && x == 12 && z >= -12)
                        || (northBridge && z == -12 && Math.abs(x) <= 12);
                Block deck = innerEdge ? Blocks.SMOOTH_QUARTZ
                        : (centerStripe ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.POLISHED_DEEPSLATE);
                set(level, x, 67, z, deck);

                // 内沿倒置斜撑托梁（y=66），打造厚重工业悬挑栈道观感，下层保持通透
                if (innerEdge) {
                    Direction face = northBridge && Math.abs(x) < 10 ? Direction.NORTH
                            : (westWing ? Direction.WEST : Direction.EAST);
                    setStair(level, x, 66, z, face, Half.TOP, Blocks.POLISHED_DEEPSLATE_STAIRS);
                }
            }
        }
        // 外墙承重肋柱支撑高架环道（贴墙 x=±14 或 z=-14，绝不进入中央战区与保护通道）
        for (int z : new int[]{-10, -5, 0, 4}) {
            for (int y = 65; y <= 66; y++) {
                set(level, -14, y, z, y == 66 ? Blocks.WAXED_CUT_COPPER : Blocks.DEEPSLATE_TILES);
                set(level, 14, y, z, y == 66 ? Blocks.WAXED_CUT_COPPER : Blocks.DEEPSLATE_TILES);
            }
        }
        for (int x : new int[]{-10, -5, 5, 10}) {
            for (int y = 65; y <= 66; y++) {
                set(level, x, y, -14, y == 66 ? Blocks.WAXED_CUT_COPPER : Blocks.DEEPSLATE_TILES);
            }
        }
        // 环道内沿局部铁栏护栏（在三座终端正面留出宽敞视野与跳落缺口，方便快速下跳或远距离观察 Boss）
        for (int z = -9; z <= 3; z++) {
            if (Math.abs(z) <= 1) {
                continue;
            }
            setRaw(level, -10, 68, z, Blocks.IRON_BARS.defaultBlockState());
            setRaw(level, 10, 68, z, Blocks.IRON_BARS.defaultBlockState());
        }
        for (int x = -9; x <= 9; x++) {
            if (Math.abs(x) <= 2) {
                continue;
            }
            setRaw(level, x, 68, -10, Blocks.IRON_BARS.defaultBlockState());
        }

        // 3. 东西两侧 4 格宽不可破坏主阶梯（x=±10..±13，z=7→6→5，顺畅从 y=65 冲上 y=68 检修环道）
        for (int side : new int[]{-1, 1}) {
            int xLo = side < 0 ? -13 : 10;
            int xHi = side < 0 ? -10 : 13;
            for (int x = xLo; x <= xHi; x++) {
                boolean border = (x == xLo || x == xHi);
                Block stair = border ? Blocks.QUARTZ_STAIRS : Blocks.POLISHED_DEEPSLATE_STAIRS;
                setStair(level, x, 65, 7, Direction.NORTH, Half.BOTTOM, stair);
                set(level, x, 65, 6, Blocks.DEEPSLATE_BRICKS);
                setStair(level, x, 66, 6, Direction.NORTH, Half.BOTTOM, stair);
                set(level, x, 65, 5, Blocks.DEEPSLATE_BRICKS);
                set(level, x, 66, 5, Blocks.DEEPSLATE_BRICKS);
                setStair(level, x, 67, 5, Direction.NORTH, Half.BOTTOM, stair);
            }
        }

        // 4. 顶部 Relc 重型工业龙门桁架与冷白聚光天窗（y=75..77，完全远离战斗视野）
        for (int z : new int[]{-11, -4, 4, 11}) {
            for (int x = -14; x <= 14; x++) {
                int ax = Math.abs(x);
                set(level, x, 76, z, (ax % 5 == 0) ? Blocks.WAXED_CUT_COPPER : Blocks.POLISHED_DEEPSLATE);
                if (ax >= 11) {
                    set(level, x, 75, z, Blocks.WAXED_OXIDIZED_CUT_COPPER);
                }
            }
        }
        for (int sx : new int[]{-7, 0, 7}) {
            for (int z = -12; z <= 10; z++) {
                boolean lamp = (sx == 0 && (z == -11 || z == -4 || z == 4))
                        || (Math.abs(sx) == 7 && (z == -6 || z == 2));
                set(level, sx, 77, z, lamp ? Blocks.SEA_LANTERN : Blocks.SMOOTH_QUARTZ);
            }
        }
        for (int sx : new int[]{-11, 11}) {
            set(level, sx, 77, 0, Blocks.SEA_LANTERN);
        }
    }

    // ================================================================ S31 B2 · 无声圣堂（中央方解石圣坛 + 三角节点底座 + 高耸柱廊穹眼）

    /**
     * B2 幻信仰·无声祷告者专属场地：
     * 庄严冷白与深板岩对比的礼拜圣堂——中央抬升 1 格圆形方解石圣坛（覆盖 B2_SPAWN (0.5,66,-2.5)，
     * 精准避开左右护法 B2_ACOLYTE_WEST (-5.5,65,-4.5) 与 B2_ACOLYTE_EAST (5.5,65,-4.5)）+
     * 三座抬升 1 格三角节点供能基座（北 (0,66,-8) / 西 (-7,66,3) / 东 (7,66,3)）+ 地面氧化铜供能脉冲线 +
     * 东西两侧礼拜柱廊与高空穹顶天光眼。严守零常驻红橙/紫灯规范。
     */
    private static void buildPrayerArena(ServerLevel level) {
        // 1. 圣堂外廊深板岩地面与几何仪式刻纹（y=64）
        for (int x = -14; x <= 14; x++) {
            for (int z = -14; z <= 14; z++) {
                double r = Math.hypot((x + 0.5D) - 0.5D, (z + 0.5D) + 2.5D);
                boolean entryAisle = Math.abs(x) <= 2 && z >= 3 && z <= 14;
                boolean sanctumRing = Math.abs(r - 8.2D) <= 0.45D;
                Block floor;
                if (entryAisle) {
                    floor = Math.abs(x) == 2 ? Blocks.CALCITE : Blocks.SMOOTH_QUARTZ;
                } else if (sanctumRing) {
                    floor = ((x + z) & 1) == 0 ? Blocks.CALCITE : Blocks.WAXED_OXIDIZED_CUT_COPPER;
                } else {
                    floor = ((x + z) & 1) == 0 ? Blocks.POLISHED_DEEPSLATE : Blocks.DEEPSLATE_TILES;
                }
                set(level, x, RoomPlan.FLOOR_Y, z, floor);
            }
        }

        // 2. 地面三条从三角节点直指中央圣坛的氧化铜/方解石供能脉线（y=64），1 秒读懂三节点供能网
        for (int z = -7; z <= -4; z++) {
            set(level, 0, RoomPlan.FLOOR_Y, z, (z % 2 == 0) ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.CALCITE);
        }
        for (int step = 1; step <= 6; step++) {
            int wx = -step;
            int wz = -2 + (step * 5) / 6;
            set(level, wx, RoomPlan.FLOOR_Y, wz, (step % 2 == 0) ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.CALCITE);
            set(level, -wx, RoomPlan.FLOOR_Y, wz, (step % 2 == 0) ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.CALCITE);
        }

        // 3. 中央圆形方解石圣坛台（y=65，圆心 (0.5, -2.5)，半径 ≤ 3.85，承载 B2_SPAWN (0.5,66,-2.5)
        //    并与左右护法 (-5.5,65,-4.5) / (5.5,65,-4.5) 保持 2 格以上净空）
        for (int x = -4; x <= 4; x++) {
            for (int z = -6; z <= 1; z++) {
                double r = Math.hypot((x + 0.5D) - 0.5D, (z + 0.5D) + 2.5D);
                if (r > 3.85D) {
                    continue;
                }
                Block dais;
                if (r <= 1.25D) {
                    dais = Blocks.WAXED_OXIDIZED_CUT_COPPER;
                } else if (r >= 3.05D) {
                    dais = Blocks.SMOOTH_QUARTZ;
                } else {
                    dais = ((x + z) & 1) == 0 ? Blocks.CALCITE : Blocks.LIGHT_GRAY_CONCRETE;
                }
                set(level, x, 65, z, dais);
            }
        }
        // 圣坛四向 3 格宽缓步石阶（南 z=2、西 x=-4、东 x=4）
        for (int s = -1; s <= 1; s++) {
            setStair(level, s, 65, 2, Direction.NORTH, Half.BOTTOM, Blocks.QUARTZ_STAIRS);
        }
        for (int s = -3; s <= -1; s++) {
            setStair(level, -4, 65, s, Direction.EAST, Half.BOTTOM, Blocks.QUARTZ_STAIRS);
            setStair(level, 4, 65, s, Direction.WEST, Half.BOTTOM, Blocks.QUARTZ_STAIRS);
        }

        // 4. 三座抬升 1 格三角节点供能基座（y=65 实心 3×3 切角圣盘，精准支撑 B2_NODES y=66）
        for (RoomPlan.Anchor node : RoomPlan.B2_NODES) {
            int nx = node.x();
            int nz = node.z();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    boolean corner = Math.abs(dx) == 1 && Math.abs(dz) == 1;
                    Block pad = (dx == 0 && dz == 0) ? Blocks.WAXED_OXIDIZED_CUT_COPPER
                            : (corner ? Blocks.POLISHED_DEEPSLATE : Blocks.CALCITE);
                    set(level, nx + dx, 65, nz + dz, pad);
                }
            }
        }

        // 5. 东西两侧礼拜堂高耸柱廊（x=±12, z=-10/-4/2/8，y=65..75，绝不阻碍视野与三角节点路径）
        for (int sx : new int[]{-12, 12}) {
            for (int pz : new int[]{-10, -4, 2, 8}) {
                for (int y = 65; y <= 75; y++) {
                    Block col = (y == 65 || y == 75) ? Blocks.SMOOTH_QUARTZ
                            : (y == 71 ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.CALCITE);
                    set(level, sx, y, pz, col);
                }
            }
            // 柱廊纵向连梁（y=75）
            for (int z = -10; z <= 8; z++) {
                set(level, sx, 75, z, (z % 3 == 0) ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.POLISHED_DEEPSLATE);
            }
        }

        // 6. 圣堂高空圆形穹眼天窗（y=76..77，正对中央圣坛 (0, -2) 垂落冷白神圣光束感）
        for (int x = -11; x <= 11; x++) {
            for (int z = -12; z <= 8; z++) {
                double r = Math.hypot(x - 0.0D, z + 2.0D);
                if (r >= 6.8D && r <= 8.2D) {
                    set(level, x, 76, z, Blocks.WAXED_OXIDIZED_CUT_COPPER);
                } else if (r <= 3.6D) {
                    set(level, x, 77, z, r <= 1.8D ? Blocks.SEA_LANTERN : Blocks.CALCITE);
                }
            }
        }
        // 顶部拱肋连通东西柱廊与穹顶圈
        for (int z : new int[]{-10, -2, 6}) {
            for (int x = -12; x <= 12; x++) {
                if (Math.hypot(x, z + 2.0D) > 4.2D) {
                    set(level, x, 76, z, (Math.abs(x) % 4 == 0) ? Blocks.CALCITE : Blocks.DEEPSLATE_BRICKS);
                }
            }
        }
    }

    // ================================================================ 装置静态结构与状态切换

    private static void buildDeviceStructure(ServerLevel level, RoomDevices.DeviceView device) {
        switch (device.type()) {
            case R1_OBSERVATION -> buildObservationDeviceBase(level, device);
            case R2_POWER_ARRAY -> buildPowerArrayFrame(level, device);
            case M12_TERMINAL -> buildTerminalStructure(level, device);
            case R3_RECORD_TERMINAL -> buildRecordTerminalStructure(level, device);
            case R5_PRAYER_ALTAR -> buildPrayerAltarStructure(level, device);
            case R5_INNER_BASIN -> buildInnerBasinStructure(level, device);
            case EVENT_OPTION -> buildEventOptionStructure(level, device);
            case R4_BREAKABLE -> refreshBreakableStructure(level, device);
            case R4_TEMP_CACHE -> buildTempCacheStructure(level, device);
            case R6_HIDDEN_SWITCH -> buildHiddenSwitchStructure(level, device);
            case SCOUT_PING -> {
                // 侦察标点不放置实体方块。
            }
            case B1_MODULE_TERMINAL -> buildArbiterTerminalStructure(level, device);
            case B1_COVER_PILLAR -> refreshArbiterCoverPillar(level, device);
            case B2_MANA_NODE -> buildPrayerManaNodeStructure(level, device);
        }
    }

    /** R1 观测装置：3×3 底座 + 4 格高环形观测头（锚点 (x, y, z) 落在核心基座，确保命中箱居中）。 */
    private static void buildObservationDeviceBase(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        // 3×3 底部装甲饰边（落在平台表面 y-1 及底座角）
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                boolean corner = Math.abs(dx) == 1 && Math.abs(dz) == 1;
                set(level, x + dx, y - 1, z + dz,
                        corner ? Blocks.SMOOTH_QUARTZ : Blocks.POLISHED_DEEPSLATE);
            }
        }
        set(level, x, y, z, Blocks.WAXED_CUT_COPPER);
        setRaw(level, x, y + 1, z, Blocks.LIGHTNING_ROD.defaultBlockState());
        set(level, x, y + 2, z, Blocks.CYAN_CONCRETE);
        set(level, x - 1, y + 2, z, Blocks.OCHRE_FROGLIGHT);
        set(level, x + 1, y + 2, z, Blocks.OCHRE_FROGLIGHT);
        set(level, x, y + 3, z, Blocks.SMOOTH_QUARTZ);
    }

    private static void refreshObservationDevice(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        Block lamp;
        Block core;
        switch (d.state()) {
            case CHANNELING -> {
                lamp = Blocks.SMOOTH_QUARTZ;
                core = Blocks.SEA_LANTERN;
            }
            case DISABLED -> {
                lamp = Blocks.DEEPSLATE_TILES;
                core = Blocks.GRAY_CONCRETE;
            }
            default -> {
                lamp = Blocks.OCHRE_FROGLIGHT;
                core = Blocks.CYAN_CONCRETE;
            }
        }
        set(level, x, y + 2, z, core);
        set(level, x - 1, y + 2, z, lamp);
        set(level, x + 1, y + 2, z, lamp);
    }

    /** R2 中央阵列实体骨架：底层锚点 (0,66,0)，四角细铁栏立柱留出悬浮 3D 几何核心的通透视野。 */
    private static void buildPowerArrayFrame(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        set(level, x, y, z, Blocks.WAXED_OXIDIZED_CUT_COPPER);
        for (int dx : new int[]{-1, 1}) {
            for (int dz : new int[]{-1, 1}) {
                set(level, x + dx, y, z + dz, Blocks.WAXED_CUT_COPPER);
                setRaw(level, x + dx, y + 1, z + dz, Blocks.IRON_BARS.defaultBlockState());
                setRaw(level, x + dx, y + 2, z + dz, Blocks.IRON_BARS.defaultBlockState());
                set(level, x + dx, y + 3, z + dz, Blocks.SMOOTH_QUARTZ);
            }
        }
        // 中央 (0,67..68,0) 保持空气，给 RoomDeviceRenderer 的三维切角菱形核心完整空间！
        set(level, x, y + 1, z, Blocks.AIR);
        set(level, x, y + 2, z, Blocks.AIR);
        set(level, x, y + 3, z, Blocks.AIR);
        setRaw(level, x, y + 4, z, Blocks.COPPER_GRATE.defaultBlockState());
    }

    private static void refreshPowerArray(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        Block coreBase;
        Block conduit;
        Block crown;
        switch (d.state()) {
            case POWER_CUT -> {
                coreBase = Blocks.GRAY_CONCRETE;
                conduit = Blocks.WAXED_CUT_COPPER;
                crown = Blocks.POLISHED_DEEPSLATE;
            }
            case POWER_TRANSFER -> {
                coreBase = Blocks.PEARLESCENT_FROGLIGHT;
                conduit = Blocks.SMOOTH_QUARTZ;
                crown = Blocks.SEA_LANTERN;
            }
            case POWER_DESTROYED -> {
                coreBase = Blocks.POLISHED_BLACKSTONE;
                conduit = Blocks.DEEPSLATE_TILES;
                crown = Blocks.COPPER_GRATE;
            }
            default -> {
                // POWER_HOLD：青蓝导槽点亮，核心充能
                coreBase = Blocks.SEA_LANTERN;
                conduit = Blocks.SEA_LANTERN;
                crown = Blocks.WAXED_OXIDIZED_CUT_COPPER;
            }
        }
        set(level, x, y, z, coreBase);
        if (d.state() == RoomDevices.DeviceState.POWER_DESTROYED) {
            setRaw(level, x, y + 4, z, Blocks.COPPER_GRATE.defaultBlockState());
            setRaw(level, x + 1, y + 2, z + 1, Blocks.AIR.defaultBlockState());
            setRaw(level, x - 1, y + 2, z - 1, Blocks.AIR.defaultBlockState());
        } else {
            set(level, x, y + 4, z, crown);
        }

        // 同步刷新 4 条对角供能导槽的静态灯块（仅在四态切换时触发一次）。
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                for (int k = 4; k <= 7; k++) {
                    Block block = (k % 2 == 0) ? conduit : Blocks.WAXED_OXIDIZED_CUT_COPPER;
                    set(level, sx * k, RoomPlan.FLOOR_Y, sz * k, block);
                }
            }
        }
    }

    /**
     * M12 工业接入终端（宽 2 × 深 2 × 高 3 风格）：
     * 真假终端使用 100% 相同的方块组合，绝不靠方块差异或材质包提前泄底！
     * 背面布置铜格栅 + 避雷针接线口，暗示玩家可绕到背面执行维护/反利用操作。
     */
    private static void buildTerminalStructure(ServerLevel level, RoomDevices.DeviceView d) {
        Direction front = directionOf(d.facingOrdinal());
        Direction back = front.getOpposite();
        int x = d.x();
        int y = d.y();
        int z = d.z();
        int bx = x + back.getStepX();
        int bz = z + back.getStepZ();

        // 主体前柱（位于锚点 (x, y..y+2, z)）
        set(level, x, y, z, Blocks.DEEPSLATE_TILES);         // vent 底座
        set(level, x, y + 1, z, Blocks.CYAN_CONCRETE);       // monitor 屏幕
        set(level, x, y + 2, z, Blocks.SMOOTH_QUARTZ);       // ceramic 顶罩

        // 背面维护接口柱（后退 1 格：铜格栅 + 避雷针 + 倒置操作台檐）
        set(level, bx, y, bz, Blocks.WAXED_CUT_COPPER);
        setRaw(level, bx, y + 1, bz, Blocks.COPPER_GRATE.defaultBlockState());
        setRaw(level, bx, y + 2, bz, Blocks.LIGHTNING_ROD.defaultBlockState());
    }

    private static void refreshTerminal(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        Block screen = switch (d.state()) {
            case TERMINAL_ARMED -> Blocks.OCHRE_FROGLIGHT;
            case TERMINAL_TRIGGERED -> Blocks.POLISHED_BLACKSTONE;
            case TERMINAL_USED -> Blocks.GRAY_CONCRETE;
            default -> Blocks.CYAN_CONCRETE; // IDLE：真假完全一致
        };
        set(level, x, y + 1, z, screen);
    }

    /**
     * R3 模拟记录档案台（纤巧冷白医疗读卡柱，外观明显区别于厚重工业风 M12 终端，一眼认出是调查记录）。
     */
    private static void buildRecordTerminalStructure(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        set(level, x, y, z, Blocks.SMOOTH_QUARTZ);
        set(level, x, y + 1, z, Blocks.CYAN_CONCRETE);
    }

    private static void refreshRecordTerminal(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        boolean collected = d.state() == RoomDevices.DeviceState.RECORD_COLLECTED;
        set(level, x, y, z, collected ? Blocks.LIGHT_GRAY_CONCRETE : Blocks.SMOOTH_QUARTZ);
        set(level, x, y + 1, z, collected ? Blocks.GRAY_CONCRETE : Blocks.SEA_LANTERN);
    }

    /** S28 R5 祷告祭坛底座（y=66 雕纹深板岩 + y=67 状态灯芯，上方留空给 3D 悬浮香炉与同心祷告环）。 */
    private static void buildPrayerAltarStructure(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        set(level, x, y - 1, z, Blocks.WAXED_OXIDIZED_CUT_COPPER);
        set(level, x, y, z, Blocks.CHISELED_DEEPSLATE);
        set(level, x, y + 1, z, Blocks.CYAN_CONCRETE);
        set(level, x, y + 2, z, Blocks.AIR);
    }

    private static void refreshPrayerAltar(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        Block core = switch (d.state()) {
            case CHANNELING -> Blocks.SEA_LANTERN;
            case DISABLED -> Blocks.GRAY_CONCRETE;
            default -> Blocks.CYAN_CONCRETE;
        };
        Block base = d.state() == RoomDevices.DeviceState.DISABLED
                ? Blocks.POLISHED_DEEPSLATE : Blocks.CHISELED_DEEPSLATE;
        set(level, x, y, z, base);
        set(level, x, y + 1, z, core);
    }

    /** S28 R5 内环清心补给钵（低矮方解石水钵，一眼区分高耸祭坛）。 */
    private static void buildInnerBasinStructure(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        set(level, x, y, z, Blocks.CALCITE);
        set(level, x, y + 1, z, Blocks.AIR);
    }

    private static void refreshInnerBasin(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        boolean ready = d.state() == RoomDevices.DeviceState.BASIN_READY;
        set(level, x, y, z, ready ? Blocks.SEA_LANTERN : Blocks.LIGHT_GRAY_CONCRETE);
    }

    /** S28 事件房抉择终端（纤巧深板岩基座 + 冷白全息核心，上方留空给 3D 选项菱碑）。 */
    private static void buildEventOptionStructure(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        set(level, x, y, z, Blocks.POLISHED_DEEPSLATE);
        set(level, x, y + 1, z, Blocks.CYAN_CONCRETE);
        set(level, x, y + 2, z, Blocks.AIR);
    }

    private static void refreshEventOption(ServerLevel level, RoomDevices.DeviceView d) {
        int x = d.x();
        int y = d.y();
        int z = d.z();
        Block core = switch (d.state()) {
            case EVENT_CHOSEN -> Blocks.PEARLESCENT_FROGLIGHT;
            case EVENT_LOCKED -> Blocks.GRAY_CONCRETE;
            default -> Blocks.SEA_LANTERN;
        };
        set(level, x, y + 1, z, core);
    }

    /**
     * S29 白名单预设可破坏结构切换：严格只写 {@link RoomPlan#r4BreakableBlocks(int)} 列表内的方块，
     * 绝不碰任何永久主路、出生点、北出口或保底楼梯。
     */
    private static void refreshBreakableStructure(ServerLevel level, RoomDevices.DeviceView d) {
        int idx = d.visualFlags();
        boolean broken = d.state() == RoomDevices.DeviceState.STRUCTURE_BROKEN;
        for (int[] cell : RoomPlan.r4BreakableBlocks(idx)) {
            int x = cell[0];
            int y = cell[1];
            int z = cell[2];
            if (broken) {
                if (idx == 2 && y == 65) {
                    // 北支撑砸塌后底层留碎石台阶，其余清空敞开视野
                    setStair(level, x, y, z, Direction.NORTH, Half.BOTTOM, Blocks.POLISHED_DEEPSLATE_STAIRS);
                } else {
                    set(level, x, y, z, Blocks.AIR);
                }
            } else {
                if (y == 66 && (z == 1 || x == 0)) {
                    setRaw(level, x, y, z, Blocks.COPPER_GRATE.defaultBlockState());
                } else if (y == 65 || y == 68) {
                    set(level, x, y, z, Blocks.WAXED_CUT_COPPER);
                } else {
                    set(level, x, y, z, Blocks.CRACKED_DEEPSLATE_BRICKS);
                }
            }
        }
    }

    /** S29 R4 临时资源箱底座（低矮工业补给基座，上方留空给 3D 悬浮金青资源晶核）。 */
    private static void buildTempCacheStructure(ServerLevel level, RoomDevices.DeviceView d) {
        set(level, d.x(), d.y(), d.z(), Blocks.WAXED_CUT_COPPER);
        set(level, d.x(), d.y() + 1, d.z(), Blocks.AIR);
    }

    private static void refreshTempCache(ServerLevel level, RoomDevices.DeviceView d) {
        Block base = switch (d.state()) {
            case CACHE_AVAILABLE -> Blocks.OCHRE_FROGLIGHT;
            case CACHE_SEALED -> Blocks.DEEPSLATE_TILES;
            case CACHE_CONSUMED_BY_MOB -> Blocks.POLISHED_BLACKSTONE;
            default -> Blocks.GRAY_CONCRETE;
        };
        set(level, d.x(), d.y(), d.z(), base);
    }

    /** S30 R6 隐藏认知机关（未触发时与深板岩回廊壁龛高度融合，触发后点亮为冷青海晶灯并全队共享打开物理捷径门）。 */
    private static void buildHiddenSwitchStructure(ServerLevel level, RoomDevices.DeviceView d) {
        set(level, d.x(), d.y(), d.z(), Blocks.CHISELED_DEEPSLATE);
        set(level, d.x(), d.y() + 1, d.z(), Blocks.POLISHED_DEEPSLATE);
    }

    private static void refreshHiddenSwitch(ServerLevel level, RoomDevices.DeviceView d) {
        boolean open = d.state() == RoomDevices.DeviceState.SWITCH_TRIGGERED;
        set(level, d.x(), d.y(), d.z(), open ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.CHISELED_DEEPSLATE);
        set(level, d.x(), d.y() + 1, d.z(), open ? Blocks.SEA_LANTERN : Blocks.POLISHED_DEEPSLATE);
        for (int[] cell : RoomPlan.r6GateBlocks(d.visualFlags())) {
            int gx = cell[0], gy = cell[1], gz = cell[2];
            if (open) {
                set(level, gx, gy, gz, Blocks.AIR);
            } else {
                if (gy == 66 && gz == -2) {
                    setRaw(level, gx, gy, gz, Blocks.IRON_BARS.defaultBlockState());
                } else {
                    set(level, gx, gy, gz, Blocks.POLISHED_DEEPSLATE);
                }
            }
        }
    }

    /** S31 B1 外围模块封锁终端（位于 +3 环道 y=68，上方留空给 3D 模块全息图标与封锁倒计时环）。 */
    private static void buildArbiterTerminalStructure(ServerLevel level, RoomDevices.DeviceView d) {
        set(level, d.x(), d.y() - 1, d.z(), Blocks.WAXED_CUT_COPPER);
        set(level, d.x(), d.y(), d.z(), Blocks.POLISHED_DEEPSLATE);
        set(level, d.x(), d.y() + 1, d.z(), Blocks.CYAN_CONCRETE);
        set(level, d.x(), d.y() + 2, d.z(), Blocks.AIR);
    }

    private static void refreshArbiterTerminal(ServerLevel level, RoomDevices.DeviceView d) {
        boolean locked = d.state() == RoomDevices.DeviceState.LOCK_ACTIVE;
        set(level, d.x(), d.y(), d.z(), locked ? Blocks.WAXED_OXIDIZED_CUT_COPPER : Blocks.POLISHED_DEEPSLATE);
        set(level, d.x(), d.y() + 1, d.z(), locked ? Blocks.OCHRE_FROGLIGHT : Blocks.SEA_LANTERN);
    }

    /**
     * S31 B1 六根白名单可破坏掩体柱：严格只写 {@link RoomPlan#b1PillarBlocks(int)} 内的 1×3 竖柱，
     * 绝不碰保护通道、主楼梯或外围环道。
     */
    private static void refreshArbiterCoverPillar(ServerLevel level, RoomDevices.DeviceView d) {
        boolean broken = d.state() == RoomDevices.DeviceState.STRUCTURE_BROKEN;
        for (int[] cell : RoomPlan.b1PillarBlocks(d.visualFlags())) {
            int x = cell[0], y = cell[1], z = cell[2];
            if (broken) {
                set(level, x, y, z, Blocks.AIR);
            } else {
                Block block = (y == 66) ? Blocks.WAXED_CUT_COPPER : Blocks.CRACKED_DEEPSLATE_BRICKS;
                set(level, x, y, z, block);
            }
        }
    }

    /** S31 B2 三角精神力补给节点（y=66 方解石供能柱 + y=67 冷白灯芯，上方留空给 3D 浮晶与流向 Boss 的供能流丝）。 */
    private static void buildPrayerManaNodeStructure(ServerLevel level, RoomDevices.DeviceView d) {
        set(level, d.x(), d.y(), d.z(), Blocks.CALCITE);
        set(level, d.x(), d.y() + 1, d.z(), Blocks.SEA_LANTERN);
        set(level, d.x(), d.y() + 2, d.z(), Blocks.AIR);
    }

    private static void refreshPrayerManaNode(ServerLevel level, RoomDevices.DeviceView d) {
        boolean disrupted = d.state() == RoomDevices.DeviceState.NODE_DISRUPTED;
        set(level, d.x(), d.y(), d.z(), disrupted ? Blocks.POLISHED_DEEPSLATE : Blocks.CALCITE);
        set(level, d.x(), d.y() + 1, d.z(), disrupted ? Blocks.GRAY_CONCRETE : Blocks.SEA_LANTERN);
    }

    // ================================================================ 隐藏式 Light Block 氛围照明

    private static void placeAmbientLighting(ServerLevel level, RoomPlan.RoomKind kind) {
        BlockState softLight = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 12);
        BlockState accentLight = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 14);

        // 均匀覆盖中上空域的隐藏光源（只在当前为空气处放置，绝不覆盖任何建筑方块）。
        int[] xs = {-11, -5, 0, 5, 11};
        int[] zs = {-11, -5, 0, 5, 11};
        for (int x : xs) {
            for (int z : zs) {
                setLightIfAir(level, x, 72, z, softLight);
            }
        }
        if (kind == RoomPlan.RoomKind.R1_OBSERVATION) {
            // 左右高台与阶梯局部清晰补光
            setLightIfAir(level, -11, 72, -9, accentLight);
            setLightIfAir(level, 11, 73, -9, accentLight);
            setLightIfAir(level, -11, 68, -2, softLight);
            setLightIfAir(level, 11, 68, -2, softLight);
        } else if (kind == RoomPlan.RoomKind.R2_POWER) {
            // 中央阵列上空重点打光，强化视觉中心
            setLightIfAir(level, 0, 71, 0, accentLight);
            setLightIfAir(level, 0, 68, 4, softLight);
            setLightIfAir(level, 0, 68, -4, softLight);
        } else if (kind == RoomPlan.RoomKind.R3_SILENT_WARD) {
            // 静默病房冷白重点补光：隔离病房观察窗内外、护士站与北侧长廊清晰可读，角落保有一丝冷清感。
            setLightIfAir(level, -10, 68, 3, softLight);
            setLightIfAir(level, -10, 68, -3, softLight);
            setLightIfAir(level, 10, 68, 2, softLight);
            setLightIfAir(level, 10, 68, -3, softLight);
            setLightIfAir(level, 0, 68, 0, accentLight);
            setLightIfAir(level, -10, 68, -10, softLight);
            setLightIfAir(level, 9, 68, -10, softLight);
        } else if (kind == RoomPlan.RoomKind.R5_PRAYER_HALL) {
            // 环形祷告厅：内环圣坛与三座祭坛冷白通明，外环相对沉暗，强化「进入内环」空间牵引。
            setLightIfAir(level, 0, 71, 0, accentLight);
            setLightIfAir(level, 0, 69, -6, accentLight);
            setLightIfAir(level, -5, 69, 3, accentLight);
            setLightIfAir(level, 5, 69, 3, accentLight);
            setLightIfAir(level, -3, 68, -2, softLight);
            setLightIfAir(level, 3, 68, -2, softLight);
        } else if (kind == RoomPlan.RoomKind.EVENT_CHAMBER) {
            // 世界观事件室：清亮聚焦抉择台与中轴长廊。
            setLightIfAir(level, 0, 70, -2, accentLight);
            setLightIfAir(level, -5, 69, -2, accentLight);
            setLightIfAir(level, 5, 69, -2, accentLight);
            setLightIfAir(level, 0, 69, 6, softLight);
        } else if (kind == RoomPlan.RoomKind.R4_FREIGHT_SHAFT) {
            // 崩塌式运输井：底层中央与两侧货舱、中层主梯、上层北高台均清晰可读。
            setLightIfAir(level, 0, 69, 2, accentLight);
            setLightIfAir(level, 0, 69, -5, accentLight);
            setLightIfAir(level, -10, 66, 1, softLight);
            setLightIfAir(level, 10, 66, 1, softLight);
            setLightIfAir(level, -13, 70, 0, softLight);
            setLightIfAir(level, 13, 70, 0, softLight);
            setLightIfAir(level, 0, 74, -10, accentLight);
        } else if (kind == RoomPlan.RoomKind.R6_COGNITION_CORRIDOR) {
            // 双层认知回廊：中轴清冷通透，东西侧廊柔和照亮壁龛与捷径门。
            setLightIfAir(level, 0, 69, -4, accentLight);
            setLightIfAir(level, 0, 69, 4, accentLight);
            setLightIfAir(level, -11, 68, -2, softLight);
            setLightIfAir(level, 11, 68, -2, softLight);
            setLightIfAir(level, -11, 68, 8, softLight);
            setLightIfAir(level, 11, 68, 8, softLight);
        } else if (kind == RoomPlan.RoomKind.BOSS_ARBITER) {
            // B1 终端裁决庭：中庭决斗区与三座 +3 终端高台聚光清晰可读。
            setLightIfAir(level, 0, 70, -4, accentLight);
            setLightIfAir(level, 0, 69, 4, softLight);
            setLightIfAir(level, -11, 71, 0, accentLight);
            setLightIfAir(level, 11, 71, 0, accentLight);
            setLightIfAir(level, 0, 71, -11, accentLight);
            setLightIfAir(level, -11, 69, 6, softLight);
            setLightIfAir(level, 11, 69, 6, softLight);
        } else if (kind == RoomPlan.RoomKind.BOSS_PRAYER) {
            // B2 无声圣堂：中央圣坛神圣冷白顶光 + 三座三角节点高亮聚焦。
            setLightIfAir(level, 0, 71, -2, accentLight);
            setLightIfAir(level, 0, 70, -8, accentLight);
            setLightIfAir(level, -7, 70, 3, accentLight);
            setLightIfAir(level, 7, 70, 3, accentLight);
            setLightIfAir(level, 0, 69, 7, softLight);
        }
    }

    private static void setLightIfAir(ServerLevel level, int x, int y, int z, BlockState light) {
        BlockPos pos = new BlockPos(x, y, z);
        if (level.getBlockState(pos).isAir()) {
            level.setBlock(pos, light, Block.UPDATE_CLIENTS);
        }
    }

    // ================================================================ 方块小工具

    private static Direction directionOf(int facingOrdinal) {
        return switch (facingOrdinal & 3) {
            case 0 -> Direction.NORTH;
            case 1 -> Direction.EAST;
            case 2 -> Direction.SOUTH;
            default -> Direction.WEST;
        };
    }

    private static void set(ServerLevel level, int x, int y, int z, Block block) {
        Block mapped = TaleMaterials.replacement(block);
        level.setBlock(new BlockPos(x, y, z), mapped.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static void setRaw(ServerLevel level, int x, int y, int z, BlockState state) {
        level.setBlock(new BlockPos(x, y, z), state, Block.UPDATE_CLIENTS);
    }

    private static void setStair(ServerLevel level, int x, int y, int z,
                                 Direction facing, Half half, Block stairBlock) {
        Block mapped = TaleMaterials.replacement(stairBlock);
        BlockState state = mapped.defaultBlockState();
        if (state.hasProperty(StairBlock.FACING)) {
            state = state.setValue(StairBlock.FACING, facing);
        }
        if (state.hasProperty(StairBlock.HALF)) {
            state = state.setValue(StairBlock.HALF, half);
        }
        level.setBlock(new BlockPos(x, y, z), state, Block.UPDATE_CLIENTS);
    }
}
