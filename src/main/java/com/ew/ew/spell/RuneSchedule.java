package com.ew.ew.spell;

import java.util.ArrayList;
import java.util.List;

/**
 * 法阵绘制表 —— **施法前摇与时长的唯一数据源**。
 *
 * <p>模型是「一条母带」：所有元素的时间都用**绝对毫秒**表示（0 ~ 60000），
 * 第 n 档就是母带的前 {@code TIER_MS[n]} 毫秒。这样高档位的前半段与低档位逐帧相同，
 * 天然满足「累计」——观众第七次看到同一个 0.5 秒，才可能发现它哪里变了。
 *
 * <p>两侧共用：服务端用 {@link #castTicks(int)} 决定前摇，客户端用 {@link #windows(int)}
 * 决定每个元素出现在进度的哪一段。任何一处改时长都必须改这里。
 */
public final class RuneSchedule {

    /** 一个绘制阶段。时间轴是母带绝对毫秒，{@code minTier} 表示从第几档开始出现。 */
    public record Stage(int minTier, int startMs, int endMs, String id) {
    }

    /**
     * 归一化后的区间（0..1），给客户端用。
     *
     * @param tier 这个元素**属于哪一档**（= Stage.minTier）。
     *             客户端据此决定它用哪个档位的颜色：新元素直接是本色，老元素逐渐变浅。
     */
    public record Window(String id, double start, double end, int tier) {
    }

    /** 七档的出点（毫秒）：0.5 / 1 / 3 / 10 / 20 / 30 / 60 秒。 */
    private static final int[] TIER_MS = {500, 1000, 3000, 10000, 20000, 30000, 60000};

    public static int tierMs(int tier) {
        return TIER_MS[Math.max(0, Math.min(TIER_MS.length - 1, tier))];
    }

    /**
     * 白档三个元素（文档 §3）。0–0.5 秒是**所有档位**的共同开头。
     * 后面每一档的新增元素按轮次陆续替换掉这里的 legacy 段。
     */
    public static final List<Stage> STAGES = List.of(
            // ---------------- 白档「空」：三个元素定义「闭合、居中、对称」
            new Stage(0, 0, 180, "w_ring"),     // W1 界环 1.000R
            new Stage(0, 80, 260, "w_inner"),   // W2 内环 0.618R（与 W1 重叠 0.10s）
            new Stage(0, 260, 500, "w_tris"),   // W3 内接三角

            // ---------------- 蓝档「名」：法阵开始数自己（文档 §4）
            new Stage(1, 550, 900, "b_spokes"),  // B2 六辐：0.382R → 0.618R，落点咬合 W3
            new Stage(1, 600, 720, "b_core"),    // B1 心点：正中心的"我"

            // ---------------- 紫档起：legacy 段，后续轮次逐个替换
            // ---------------- 紫档「价」：在中心把白档缩 0.382 倍重画一遍（文档 §5）
            new Stage(2, 999, 1239, "p_copy_outer"),   // P1 复本外环 0.382R
            new Stage(2, 1101, 1299, "p_copy_inner"),  // P2 复本内环 0.236R
            new Stage(2, 1299, 1461, "p_copy_tri"),    // P3 复本三角
            new Stage(2, 1461, 2061, "p_12gon"),       // P4 正十二边 0.809R（最慢的一笔 0.6s）
            new Stage(2, 2061, 2859, "p_ticks12"),     // P5 十二刻 0.809R → 1.000R
            new Stage(2, 2700, 2859, "p_eye"),         // P6 偏心瞳（离中心 0.035R）
            // ---------------- 橙档「应」：对称塌陷 + 第一个缺口（文档 §6）
            new Stage(3, 3000, 4000, "o_16gon"),     // O1 正十六边 0.707R（gcd(3,16)=1，对称掉到 1 重）
            new Stage(3, 4000, 5600, "o_16ticks"),   // O2 十六刻外推到 0.809R
            new Stage(3, 4400, 5200, "o_chords"),    // O3 五弦：先把五个位置标出来
            new Stage(3, 5600, 6600, "o_sector"),    // O4 扇盘：第一个实心
            new Stage(3, 6600, 7800, "o_broken"),    // O5 断环：5 段 63° + 5 道 9° 缝
            new Stage(3, 7800, 9400, "o_star"),      // O6 五角星：永远偏 24.49°
            // ---------------- 红档「见」：长出一只眼（文档 §7）
            new Stage(4, 10000, 11200, "r_hept_a"),   // R1 七边A 0.500R，非周期转速 +0.0773
            new Stage(4, 11200, 12400, "r_hept_b"),   // R2 七边B 0.309R 反向
            new Stage(4, 10600, 11000, "r_iris"),     // R3 虹膜环（圆心 = 偏心瞳）
            new Stage(4, 11000, 12000, "r_iris_fib"), // R4 虹膜纹 8 根
            new Stage(4, 12000, 12800, "r_lids"),     // R5 上下睑
            new Stage(4, 12400, 13200, "r_lashes"),   // R6 睫 6 根
            new Stage(4, 13200, 13600, "r_trace1"),   // R7 复描·界环（偏 1.6°）
            new Stage(4, 13400, 13800, "r_trace2"),   // R8 复描·内环（偏 2.2°）
            new Stage(4, 13800, 14400, "r_trace3"),   // R9 复描·三角（偏 2.6°，会动）
            new Stage(4, 14400, 16000, "r_teeth"),    // R10 内齿 1.000→1.140R
            new Stage(4, 16000, 19000, "r_skyring"),  // R11 断天环 1.618R（第一次跑到自己外面）
            new Stage(4, 17000, 19000, "r_sutures"),  // R12 缝合弦
            new Stage(4, 17500, 19000, "r_stitches"), // R13 针脚
            // ---------------- 金档「时」：三个时间尺度同框（文档 §8）
            new Stage(5, 20000, 21200, "g_hept17"),   // G1 十七边 0.707R，共顶点只存在一帧
            new Stage(5, 21200, 25000, "g_sec59"),    // G2 五十九根秒针（数到 59 就停）
            new Stage(5, 22000, 24000, "g_min12"),    // G3 十二根分针
            new Stage(5, 24000, 24600, "g_sweep"),    // G4 逆秒针 0.055→1.900R，+1 rev/s
            new Stage(5, 25000, 26400, "g_slowring"), // G5 极慢环 167 秒一圈，本档只走 64.8°
            new Stage(5, 26000, 27600, "g_seals"),    // G6 三印
            new Stage(5, 27000, 28000, "g_ropes"),    // G7 印绳
            new Stage(5, 28000, 28800, "g_eyes"),     // G8 复眼三只，永不同步
            // ---------------- 黑档「谁」：不打碎秩序，只把每条线挪一点点（文档 §9）
            new Stage(6, 30000, 31980, "k_arc12"),     // K1 十二断弧 1.996R，缝 1°
            new Stage(6, 31980, 36000, "k_teeth36"),   // K2 三十六齿 1.382→1.520R
            new Stage(6, 34000, 38000, "k_inner36"),   // K3 三十六内齿
            new Stage(6, 38000, 41000, "k_sig7"),      // K4 第二签名：七笔带钩
            new Stage(6, 41000, 42000, "k_sigrev"),    // K5 倒写签名
            new Stage(6, 42000, 45000, "k_recopy4"),   // K6 复描四层
            new Stage(6, 45000, 46600, "k_nameless"),  // K7 无名符 + 影
            new Stage(6, 47000, 48800, "k_door"),      // K8 门
            new Stage(6, 49000, 49380, "k_pin"),       // K9 贯针 0.005→1.990R
            new Stage(6, 50000, 52000, "k_jitter12"),  // K10 抖针
            new Stage(6, 52000, 55000, "k_rings12"),   // K11 十二层同心环
            new Stage(6, 55000, 57000, "k_ink9"));     // K12 九点墨渍

    private static final int MAX_TIER = 8;
    private static final List<List<Window>> WINDOW_CACHE = buildCache();

    private RuneSchedule() {
    }

    /**
     * 该档位需要的前摇 tick 数。
     *
     * <p>「法阵画多久，前摇就多久」：0.5 / 1 / 3 / 10 / 20 / 30 / 60 秒。
     */
    public static int castTicks(int tier) {
        return Math.max(1, Math.round(tierMs(tier) / 50.0F));
    }

    /** 该档位参与绘制的阶段，按本档长度归一化成 0..1 的区间。 */
    public static List<Window> windows(int tier) {
        int index = Math.max(0, Math.min(MAX_TIER, tier));
        return WINDOW_CACHE.get(index);
    }

    private static List<List<Window>> buildCache() {
        List<List<Window>> all = new ArrayList<>(MAX_TIER + 1);
        for (int tier = 0; tier <= MAX_TIER; tier++) {
            int limit = tierMs(tier);
            List<Window> list = new ArrayList<>();
            for (Stage stage : STAGES) {
                if (stage.minTier() > tier || stage.startMs() >= limit) {
                    continue;
                }
                int end = Math.min(stage.endMs(), limit);
                if (end <= stage.startMs()) {
                    continue;
                }
                list.add(new Window(stage.id(),
                        stage.startMs() / (double) limit,
                        end / (double) limit,
                        stage.minTier()));
            }
            all.add(List.copyOf(list));
        }
        return all;
    }
}
