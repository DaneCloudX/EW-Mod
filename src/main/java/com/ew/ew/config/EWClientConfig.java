package com.ew.ew.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 客户端显示配置（只影响画面，不影响任何游戏规则）。
 *
 * <p>写成 {@code CLIENT} 配置：存在 {@code config/ew-client.toml}，只在本机生效，
 * 不会被服务端覆盖，也不需要服务端同意。
 */
public final class EWClientConfig {

    public static final ModConfigSpec SPEC;

    // ------------------------------------------------------------ 怪物态压暗层
    public static final ModConfigSpec.BooleanValue OVERLAY_ENABLED;
    public static final ModConfigSpec.IntValue OVERLAY_MAX_ALPHA;
    public static final ModConfigSpec.IntValue OVERLAY_FADE_TICKS;
    public static final ModConfigSpec.IntValue OVERLAY_COLOR_RGB;
    public static final ModConfigSpec.BooleanValue OVERLAY_PULSE;
    public static final ModConfigSpec.DoubleValue OVERLAY_PULSE_AMPLITUDE;
    public static final ModConfigSpec.DoubleValue OVERLAY_PULSE_SPEED;

    // ------------------------------------------------------------ 状态条 HUD
    public static final ModConfigSpec.BooleanValue HUD_ENABLED;
    public static final ModConfigSpec.ConfigValue<String> HUD_ANCHOR;
    public static final ModConfigSpec.IntValue HUD_OFFSET_X;
    public static final ModConfigSpec.IntValue HUD_OFFSET_Y;
    public static final ModConfigSpec.IntValue HUD_BAR_WIDTH;
    public static final ModConfigSpec.IntValue HUD_BAR_HEIGHT;
    public static final ModConfigSpec.IntValue HUD_BAR_GAP;
    public static final ModConfigSpec.BooleanValue HUD_SHOW_NUMBERS;
    public static final ModConfigSpec.BooleanValue HUD_SHOW_THRESHOLDS;
    public static final ModConfigSpec.BooleanValue HUD_SHOW_LOCK;
    public static final ModConfigSpec.BooleanValue HUD_SANITY_PULSE;
    public static final ModConfigSpec.DoubleValue HUD_SANITY_PULSE_SPEED;
    public static final ModConfigSpec.DoubleValue HUD_SMOOTHING;
    public static final ModConfigSpec.IntValue HUD_MANA_COLOR;
    public static final ModConfigSpec.IntValue HUD_SANITY_COLOR;
    public static final ModConfigSpec.IntValue HUD_SANITY_DANGER_COLOR;
    public static final ModConfigSpec.IntValue HUD_THRESHOLD_COLOR;
    public static final ModConfigSpec.IntValue HUD_LOCK_COLOR;
    public static final ModConfigSpec.IntValue HUD_EMPTY_COLOR;
    public static final ModConfigSpec.IntValue HUD_BACKPLATE_COLOR;
    public static final ModConfigSpec.IntValue HUD_DRAIN_COLOR;
    public static final ModConfigSpec.ConfigValue<String> HUD_PANEL_STYLE;
    public static final ModConfigSpec.ConfigValue<String> HUD_ACCENT_COLOR;
    public static final ModConfigSpec.BooleanValue HUD_ORNAMENTS;
    public static final ModConfigSpec.IntValue HUD_GRAIN;

    // ------------------------------------------------------------ 调试
    public static final ModConfigSpec.BooleanValue LOG_RENDER;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();

        b.comment("============ 怪物态压暗层 / Monster Overlay ============").push("monsterOverlay");

        OVERLAY_ENABLED = b
                .comment("处于怪物态时，是否在屏幕上盖一层暗色（纯客户端表现）。")
                .define("enabled", true);

        OVERLAY_MAX_ALPHA = b
                .comment("压暗层的最大不透明度。0 = 全透明，255 = 全黑。",
                        "设定书里「屏幕压暗」的默认强度是 170（约 67%）。")
                .defineInRange("maxAlpha", 170, 0, 255);

        OVERLAY_FADE_TICKS = b
                .comment("淡入淡出时长（tick，20 tick = 1 秒）。0 = 瞬间切换。")
                .defineInRange("fadeTicks", 40, 0, 400);

        OVERLAY_COLOR_RGB = b
                .comment("压暗层的颜色（0xRRGGBB）。0 是纯黑；",
                        "想要偏暗红可以用 0x1A0000，偏暗蓝用 0x00060F。")
                .defineInRange("colorRgb", 0x000000, 0x000000, 0xFFFFFF);

        OVERLAY_PULSE = b
                .comment("是否让暗层轻微「呼吸」（模拟心跳）。")
                .define("pulse", true);

        OVERLAY_PULSE_AMPLITUDE = b
                .comment("呼吸幅度：0 = 不浮动，0.15 = 上下浮动 15%。")
                .defineInRange("pulseAmplitude", 0.15D, 0.0D, 1.0D);

        OVERLAY_PULSE_SPEED = b
                .comment("呼吸速度（越大越快）。2.4 约等于每秒两下多。")
                .defineInRange("pulseSpeed", 2.4D, 0.1D, 20.0D);

        b.pop();

        b.comment("============ 状态条 HUD / Stats Bars ============",
                "精神力与理智两条条。纯客户端表现，改了立即生效（下次重开界面或重启）。",
                "位置单位是 GUI 像素，会随「界面尺寸」缩放一起变。").push("hud");

        HUD_ENABLED = b
                .comment("是否显示精神力 / 理智两条状态条。")
                .define("enabled", true);

        HUD_ANCHOR = b
                .comment("锚点（区分大小写）：",
                        "TOP_LEFT      = 左上角（默认，原版唯一不会和血条/护甲/伤害吸收重叠的位置）",
                        "ABOVE_HOTBAR  = 快捷栏上方居中（好看，但护甲/伤害吸收行会往上堆，可能撞）",
                        "BESIDE_HOTBAR = 快捷栏左侧（和快捷栏同一水平带）",
                        "填错值不会崩，按 TOP_LEFT 处理。")
                .define("anchor", "TOP_LEFT");

        HUD_OFFSET_X = b
                .comment("相对锚点的横向偏移（像素）。")
                .defineInRange("offsetX", 8, -400, 400);

        HUD_OFFSET_Y = b
                .comment("相对锚点的纵向偏移（像素）。")
                .defineInRange("offsetY", 8, -400, 400);

        HUD_BAR_WIDTH = b
                .comment("条的宽度（像素）。80 大约是 4 个物品格宽。")
                .defineInRange("barWidth", 80, 20, 300);

        HUD_BAR_HEIGHT = b
                .comment("条的高度（像素）。10 能装下贴图凹槽的内阴影和高光；",
                        "低于 8 会自动退回纯色细条（贴图那套在小尺寸下会糊）。")
                .defineInRange("barHeight", 10, 1, 20);

        HUD_BAR_GAP = b
                .comment("两条之间的间距（像素）。")
                .defineInRange("barGap", 3, 0, 20);

        HUD_SHOW_NUMBERS = b
                .comment("在条的右侧显示数字（精神力 x/x，理智 x.x）。")
                .define("showNumbers", true);

        HUD_SHOW_THRESHOLDS = b
                .comment("在理智条上画刻痕：永久锁定线（默认 70%）与衰减线（默认 30%）。",
                        "这两条线是「不可逆」的唯一可视化，建议留着。")
                .define("showThresholds", true);

        HUD_SHOW_LOCK = b
                .comment("理智被永久锁定后，在条左侧画一个小锁。")
                .define("showLock", true);

        // ---- 外观 / 装饰 ----
        HUD_PANEL_STYLE = b
                .comment("面板画法。",
                        "chrome = 贴图九宫格（默认，边缘/圆角/斜面都在图里）；",
                        "flat = 纯矩形回退（贴图丢失或资源包覆盖时自动用它）。")
                .define("panelStyle", "chrome");

        HUD_ACCENT_COLOR = b
                .comment("主强调色（0xRRGGBB）。面板描边、角饰、选中态都从它染色。",
                        "换一个值就等于换一套配色，不需要任何额外贴图。")
                .define("accentColor", "0xC9A86A");

        HUD_ORNAMENTS = b
                .comment("在面板左上/右下画一对角饰（9×9 小纹样）。")
                .define("ornaments", true);

        HUD_GRAIN = b
                .comment("面板噪点强度（0～100）。0 = 干净平面，8～16 = 一点纸纹感。",
                        "强度越高每帧多画的方块越多，联机低配建议 0。")
                .defineInRange("grain", 0, 0, 100);

        HUD_SANITY_PULSE = b
                .comment("理智低于衰减线时，条随心跳闪烁。")
                .define("sanityPulse", true);

        HUD_SANITY_PULSE_SPEED = b
                .comment("闪烁速度（越大越快）。3.0 约等于每秒一次半。")
                .defineInRange("sanityPulseSpeed", 3.0D, 0.1D, 20.0D);

        HUD_SMOOTHING = b
                .comment("数值变化的平滑速度。0 = 瞬间跳变；12 大约 0.1 秒追上。")
                .defineInRange("smoothing", 12.0D, 0.0D, 60.0D);

        HUD_MANA_COLOR = b
                .comment("精神力条颜色（0xRRGGBB）。默认 0x4A79C8 群青。")
                .defineInRange("manaColor", 0x4A79C8, Integer.MIN_VALUE, Integer.MAX_VALUE);

        HUD_SANITY_COLOR = b
                .comment("理智条颜色（0xRRGGBB）。默认 0xD8D8D8 骨白。")
                .defineInRange("sanityColor", 0xD8D8D8, Integer.MIN_VALUE, Integer.MAX_VALUE);

        HUD_SANITY_DANGER_COLOR = b
                .comment("理智跌到衰减线以下时，逐渐向这个颜色靠拢。默认 0xE23B3B 警示红。")
                .defineInRange("sanityDangerColor", 0xE23B3B, Integer.MIN_VALUE, Integer.MAX_VALUE);

        HUD_THRESHOLD_COLOR = b
                .comment("刻痕颜色（0xAARRGGBB）。默认半透明暖白。")
                .defineInRange("thresholdColor", 0xB0FFE0A0, Integer.MIN_VALUE, Integer.MAX_VALUE);

        HUD_LOCK_COLOR = b
                .comment("小锁的颜色（0xFFAARRGGBB）。默认暗金。")
                .defineInRange("lockColor", 0xFFD8C070, Integer.MIN_VALUE, Integer.MAX_VALUE);

        HUD_EMPTY_COLOR = b
                .comment("空槽颜色（0xAARRGGBB）。")
                .defineInRange("emptyColor", 0xC0202020, Integer.MIN_VALUE, Integer.MAX_VALUE);

        HUD_BACKPLATE_COLOR = b
                .comment("底板颜色（0xAARRGGBB）。设成 0x00000000 可以完全去掉底板。")
                .defineInRange("backplateColor", 0x90000000, Integer.MIN_VALUE, Integer.MAX_VALUE);

        HUD_DRAIN_COLOR = b
                .comment("「本次施法将消耗」的红色刻度（0xAARRGGBB）。")
                .defineInRange("drainColor", 0xCCB02020, Integer.MIN_VALUE, Integer.MAX_VALUE);

        b.pop();

        b.comment("============ 调试 / Debug ============").push("debug");

        LOG_RENDER = b
                .comment("每秒往日志打一行压暗层的绘制状态（验证层有没有跑、尺寸对不对）。")
                .define("logRender", false);

        b.pop();

        SPEC = b.build();
    }

    private EWClientConfig() {
    }
}
