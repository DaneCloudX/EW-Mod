package com.ew.ew.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 角色状态系统的全部可调数值。
 *
 * <p>写成 {@code SERVER} 配置：只在服务端生效、自动同步给客户端，
 * 因此不会被客户端改数值作弊。改完重新进入世界生效。
 *
 * <p>文件位置：{@code <实例>/config/ew-server.toml}。
 * 想给某个存档单独一套数值，把该文件复制到 {@code <存档>/serverconfig/ew-server.toml} 覆盖即可。
 */
public final class EWConfig {

    public static final ModConfigSpec SPEC;

    // ------------------------------------------------------------ 精神力
    public static final ModConfigSpec.DoubleValue MANA_BASE_MAX;
    public static final ModConfigSpec.DoubleValue MANA_REGEN_PERCENT_PER_HOUR;
    public static final ModConfigSpec.BooleanValue MANA_REGEN_REQUIRES_IDLE;
    public static final ModConfigSpec.DoubleValue MANA_RESPAWN_PERCENT;
    public static final ModConfigSpec.DoubleValue OVERDRAFT_SANITY_PER_MANA_PERCENT;
    public static final ModConfigSpec.BooleanValue OVERDRAFT_SINGLE_CAST_CAP;
    public static final ModConfigSpec.DoubleValue OVERDRAFT_MIN_SANITY;

    // ------------------------------------------------------------ 理智值
    public static final ModConfigSpec.DoubleValue SANITY_MAX;
    public static final ModConfigSpec.DoubleValue SANITY_START;
    public static final ModConfigSpec.DoubleValue SANITY_REGEN_PER_HOUR;
    public static final ModConfigSpec.DoubleValue SANITY_REGEN_ABOVE;
    public static final ModConfigSpec.DoubleValue SANITY_DRUG_MIN;
    public static final ModConfigSpec.DoubleValue SANITY_LOCK_BELOW;
    public static final ModConfigSpec.BooleanValue SANITY_LOCK_ENABLED;
    public static final ModConfigSpec.DoubleValue SANITY_DECAY_BELOW;
    public static final ModConfigSpec.DoubleValue SANITY_DECAY_PER_SECOND;
    public static final ModConfigSpec.DoubleValue SANITY_DEATH_PENALTY;
    public static final ModConfigSpec.BooleanValue SANITY_DEATH_PENALTY_PERCENT;
    public static final ModConfigSpec.DoubleValue SANITY_DEATH_FLOOR;
    public static final ModConfigSpec.BooleanValue SANITY_RESET_ON_DEATH;

    // ------------------------------------------------------------ 怪物化
    public static final ModConfigSpec.BooleanValue MONSTER_ENABLED;
    public static final ModConfigSpec.DoubleValue MONSTER_ATTACK_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue MONSTER_SPEED_MULTIPLIER;
    public static final ModConfigSpec.IntValue MONSTER_TARGET_RANGE;
    public static final ModConfigSpec.DoubleValue MONSTER_ATTACK_RANGE;
    public static final ModConfigSpec.IntValue MONSTER_ATTACK_INTERVAL;
    public static final ModConfigSpec.DoubleValue MONSTER_STOP_DISTANCE;
    public static final ModConfigSpec.DoubleValue MONSTER_TURN_RATE;
    public static final ModConfigSpec.DoubleValue MONSTER_ANCHOR_TOLERANCE;

    // ------------------------------------------------------------ AI 手感
    public static final ModConfigSpec.DoubleValue AI_SPRINT_DISTANCE;
    public static final ModConfigSpec.IntValue AI_STUCK_GIVE_UP_TICKS;
    public static final ModConfigSpec.IntValue AI_IGNORED_TARGET_TICKS;
    public static final ModConfigSpec.IntValue AI_RETARGET_TICKS;
    public static final ModConfigSpec.DoubleValue AI_AVOID_STRAFE;
    public static final ModConfigSpec.IntValue MONSTER_BROADCAST_RANGE;
    public static final ModConfigSpec.IntValue MONSTER_FREEZE_TICKS;
    public static final ModConfigSpec.BooleanValue MONSTER_KEEP_CHAT;
    public static final ModConfigSpec.DoubleValue MONSTER_RECOVERY_SANITY;
    public static final ModConfigSpec.DoubleValue MONSTER_RECOVERY_MANA_PERCENT;
    public static final ModConfigSpec.IntValue MONSTER_RECOVERY_COOLDOWN_TICKS;
    public static final ModConfigSpec.BooleanValue MONSTER_PERMANENT_ON_SECOND_DEATH;

    // ------------------------------------------------------------ 低语
    public static final ModConfigSpec.BooleanValue WHISPER_ENABLED;
    public static final ModConfigSpec.IntValue WHISPER_INTERVAL_TICKS;
    public static final ModConfigSpec.DoubleValue WHISPER_VOLUME;
    public static final ModConfigSpec.DoubleValue WHISPER_TEXT_CHANCE;
    public static final ModConfigSpec.BooleanValue WHISPER_ON_LOW_SANITY;
    public static final ModConfigSpec.DoubleValue WHISPER_LOW_SANITY_BELOW;
    public static final ModConfigSpec.BooleanValue WHISPER_USE_PLAYER_NAMES;
    public static final ModConfigSpec.DoubleValue WHISPER_CAVE_CHANCE;
    public static final ModConfigSpec.DoubleValue WHISPER_SELF_SPEAKER_CHANCE;

    // ------------------------------------------------------------ 施法
    public static final ModConfigSpec.BooleanValue CAST_ENABLED;
    public static final ModConfigSpec.BooleanValue CAST_REQUIRE_STAFF;
    public static final ModConfigSpec.IntValue CAST_TIER_MAX;
    public static final ModConfigSpec.IntValue CAST_BASE_TIER;
    public static final ModConfigSpec.DoubleValue CAST_COST_SCALE;
    public static final ModConfigSpec.DoubleValue CAST_DAMAGE_SCALE;
    public static final ModConfigSpec.DoubleValue CAST_SANITY_SCALE;
    public static final ModConfigSpec.DoubleValue CAST_MAX_RANGE;

    public static final ModConfigSpec.BooleanValue FX_RUNE_ENABLED;
    public static final ModConfigSpec.DoubleValue FX_RUNE_DENSITY;
    public static final ModConfigSpec.BooleanValue FX_CUSTOM_SOUNDS;
    public static final ModConfigSpec.DoubleValue DEBUG_CAST_TIME_SCALE;
    public static final ModConfigSpec.IntValue DEBUG_FORCED_TIER;
    public static final ModConfigSpec.BooleanValue CAST_INTERRUPT_ON_DAMAGE;
    public static final ModConfigSpec.ConfigValue<String> CAST_OVERDRAFT_MODE;

    // ------------------------------------------------------------ 调试
    public static final ModConfigSpec.BooleanValue DEBUG_COMMANDS;
    public static final ModConfigSpec.BooleanValue DEBUG_ACTIONBAR;
    public static final ModConfigSpec.IntValue DEBUG_ACTIONBAR_INTERVAL;
    public static final ModConfigSpec.BooleanValue DEBUG_LOG;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();

        b.comment("============ 配置版本 ============",
                        "不要手改这一项：它表示配置结构版本，升级时会用来做迁移。",
                        "当前版本：" + ConfigMigrator.CURRENT_VERSION)
                .defineInRange("configVersion", ConfigMigrator.CURRENT_VERSION, 0, 999);

        b.comment("============ 精神力 / Mana ============").push("mana");

        MANA_BASE_MAX = b
                .comment("精神力上限的基准值。真正的上限 = 属性 ew:max_mana + (本值 - 100)，",
                        "因此装备/天命可以叠加修饰，而本项只影响基准。")
                .defineInRange("baseMax", 100.0D, 0.0D, 1024.0D);

        MANA_REGEN_PERCENT_PER_HOUR = b
                .comment("自然回复：每游戏小时回复「上限的百分之几」。",
                        "1 游戏小时 = 1000 tick = 50 秒。15.0 即满蓝约 5.6 分钟（0.3 点/秒）。",
                        "改小到 5 会回到「放两发等 80 秒」的时代，改大到 30 会让透支失去意义。")
                .defineInRange("regenPercentPerGameHour", 15.0D, 0.0D, 100.0D);

        MANA_REGEN_REQUIRES_IDLE = b
                .comment("自然回复是否要求「静止不动」。默认 false（不要求），",
                        "否则法师会被迫站桩。")
                .define("regenRequiresIdle", false);

        MANA_RESPAWN_PERCENT = b
                .comment("重生后精神力占上限的百分比。")
                .defineInRange("respawnPercent", 20.0D, 0.0D, 100.0D);

        OVERDRAFT_SANITY_PER_MANA_PERCENT = b
                .comment("透支换算：缺少一整条精神力时损失的理智点数。",
                        "10.0 表示 1% 理智可抵 10% 上限的蓝（设定书默认值）。")
                .defineInRange("overdraftSanityPerManaPercent", 10.0D, 0.1D, 100.0D);

        OVERDRAFT_SINGLE_CAST_CAP = b
                .comment("单次施法的理智损失是否受「当前理智 - 1」限制。",
                        "开启后无法一次施法把自己打进怪物化。")
                .define("overdraftSingleCastCap", true);

        OVERDRAFT_MIN_SANITY = b
                .comment("允许透支所需的最低剩余理智（低于此值直接拒绝施法）。")
                .defineInRange("overdraftMinSanity", 1.0D, 0.0D, 100.0D);

        b.pop();

        b.comment("============ 理智值 / Sanity ============").push("sanity");

        SANITY_MAX = b.comment("理智上限（恒为百分比刻度，一般不要改）。")
                .defineInRange("max", 100.0D, 1.0D, 100.0D);

        SANITY_START = b.comment("新角色的初始理智。")
                .defineInRange("startValue", 100.0D, 0.0D, 100.0D);

        SANITY_REGEN_PER_HOUR = b
                .comment("自然回复：每游戏小时回复多少点。仅在高于 regenAbove 时生效。",
                        "0.5 即 16.7 分钟回 10 点。")
                .defineInRange("regenPerGameHour", 0.5D, 0.0D, 100.0D);

        SANITY_REGEN_ABOVE = b.comment("自然回复的启用阈值。")
                .defineInRange("regenAbove", 90.0D, 0.0D, 100.0D);

        SANITY_DRUG_MIN = b.comment("药物可用的下界（低于此值药物永久失效）。")
                .defineInRange("drugRangeMin", 70.0D, 0.0D, 100.0D);

        SANITY_LOCK_BELOW = b.comment("跌破此值即永久锁定（写入 locked 标记）。")
                .defineInRange("lockBelow", 70.0D, 0.0D, 100.0D);

        SANITY_LOCK_ENABLED = b.comment("是否启用「不可逆锁定」。关掉后理智变成普通资源条。")
                .define("lockEnabled", true);

        SANITY_DECAY_BELOW = b.comment("低理智衰减的起始阈值。")
                .defineInRange("decayBelow", 30.0D, 0.0D, 100.0D);

        SANITY_DECAY_PER_SECOND = b.comment("低于 decayBelow 后每秒损失的点数。")
                .defineInRange("decayPerSecond", 0.02D, 0.0D, 10.0D);

        SANITY_DEATH_PENALTY = b
                .comment("死亡扣除的理智（默认 0.5）。",
                        "若 deathPenaltyIsPercentOfCurrent 为 true，则按当前理智的百分比扣除。")
                .defineInRange("deathPenalty", 0.5D, 0.0D, 100.0D);

        SANITY_DEATH_PENALTY_PERCENT = b
                .comment("deathPenalty 的含义：false = 固定点数，true = 当前理智的百分比。")
                .define("deathPenaltyIsPercentOfCurrent", false);

        SANITY_DEATH_FLOOR = b
                .comment("死亡扣理智后的保底值（防止玩家用自杀把理智清空）。")
                .defineInRange("deathFloor", 5.0D, 0.0D, 100.0D);

        SANITY_RESET_ON_DEATH = b
                .comment("是否在死亡时把理智重置为 startValue（默认 false，即保留并只扣 penalty）。")
                .define("resetOnDeath", false);

        b.pop();

        b.comment("============ 怪物化 / Monsterization ============").push("monster");

        MONSTER_ENABLED = b.comment("理智归零是否触发怪物化。")
                .define("enabled", true);

        MONSTER_ATTACK_MULTIPLIER = b.comment("怪物态攻击力倍率。")
                .defineInRange("attackMultiplier", 2.0D, 1.0D, 10.0D);

        MONSTER_SPEED_MULTIPLIER = b.comment("怪物态移动速度倍率。")
                .defineInRange("speedMultiplier", 1.3D, 1.0D, 10.0D);

        MONSTER_TARGET_RANGE = b.comment("怪物态的索敌半径（格）。")
                .defineInRange("targetRange", 16, 1, 128);

        MONSTER_ATTACK_RANGE = b.comment("怪物态的出手距离（格）。")
                .defineInRange("attackRange", 3.0D, 1.0D, 8.0D);

        MONSTER_ATTACK_INTERVAL = b.comment("两次出手之间的**最小**间隔（tick）。",
                "真正的出手节奏由武器攻速决定（等到攻击蓄力满才打），",
                "所以 4 表示「武器一好就打」；设成 20 会把所有武器都压成每秒一下。")
                .defineInRange("attackInterval", 4, 1, 200);

        MONSTER_STOP_DISTANCE = b.comment("走到离目标多近就停下来（格）。太小会一直顶着目标，太大会打不到。")
                .defineInRange("stopDistance", 2.2D, 1.0D, 6.0D);

        MONSTER_TURN_RATE = b.comment("转身速度（度/tick）。20 tick 转一圈约 360/每秒；",
                        "设成 0 表示瞬间对准（会显得很僵硬）。")
                .defineInRange("turnRate", 18.0D, 0.0D, 90.0D);

        MONSTER_ANCHOR_TOLERANCE = b.comment("转化中「被钉住」的容差（格）：偏离超过这个距离就拽回锚点。")
                .defineInRange("anchorTolerance", 0.5D, 0.1D, 4.0D);

        MONSTER_BROADCAST_RANGE = b.comment("触发时向多少格内玩家广播。")
                .defineInRange("broadcastRange", 64, 0, 512);

        MONSTER_FREEZE_TICKS = b.comment("转化过程中冻结输入的时长（tick）。")
                .defineInRange("freezeTicks", 20, 0, 200);

        MONSTER_KEEP_CHAT = b.comment("怪物态是否保留聊天（设定书推荐保留）。")
                .define("keepChat", true);

        MONSTER_RECOVERY_SANITY = b.comment("被救赎后恢复到的理智值。")
                .defineInRange("recoverySanity", 30.0D, 0.0D, 100.0D);

        MONSTER_RECOVERY_MANA_PERCENT = b.comment("被救赎后精神力占上限的百分比。")
                .defineInRange("recoveryManaPercent", 50.0D, 0.0D, 100.0D);

        MONSTER_RECOVERY_COOLDOWN_TICKS = b
                .comment("救赎后的免触发冷却（tick，6000 = 5 分钟）。")
                .defineInRange("recoveryCooldownTicks", 6000, 0, 240000);

        MONSTER_PERMANENT_ON_SECOND_DEATH = b
                .comment("极端设定：怪物态下再次死亡且无人救赎则永久怪物化。默认关闭。")
                .define("permanentOnSecondDeath", false);

        b.pop();

        b.comment("============ 怪物 AI 手感 ============",
                        "只影响客户端「怎么走」，不影响伤害数值。")
                .push("ai");

        AI_SPRINT_DISTANCE = b.comment("离目标超过这个距离就冲刺（格）。")
                .defineInRange("sprintDistance", 6.0D, 1.0D, 64.0D);

        AI_STUCK_GIVE_UP_TICKS = b.comment("卡住多少 tick 就放弃当前目标（60 = 3 秒）。")
                .defineInRange("stuckGiveUpTicks", 60, 20, 1200);

        AI_IGNORED_TARGET_TICKS = b.comment("放弃一个目标后，多少 tick 内不再选它。")
                .defineInRange("ignoredTargetTicks", 200, 20, 12000);

        AI_RETARGET_TICKS = b.comment("隔多少 tick 重新挑一次目标（越大越不抖）。")
                .defineInRange("retargetTicks", 10, 1, 200);

        AI_AVOID_STRAFE = b.comment("卡住时侧移的力度（0 = 只跳不侧移，1 = 全力侧移）。")
                .defineInRange("avoidStrafe", 0.9D, 0.0D, 1.0D);

        b.pop();

        b.comment("============ 低语 / Whisper ============").push("whisper");

        WHISPER_ENABLED = b.comment("是否启用低语（音效 + 聊天栏幻听）。")
                .define("enabled", true);

        WHISPER_INTERVAL_TICKS = b.comment("低语间隔（tick，600 = 30 秒）。")
                .defineInRange("intervalTicks", 600, 40, 12000);

        WHISPER_VOLUME = b.comment("音效音量（0.1 ~ 1.0）。0.35 大约是「若有若无」。")
                .defineInRange("volume", 0.35D, 0.0D, 1.0D);

        WHISPER_TEXT_CHANCE = b.comment("每次低语播聊天栏幻听的概率（1.0 = 每次都发）。")
                .defineInRange("textChance", 0.5D, 0.0D, 1.0D);

        WHISPER_ON_LOW_SANITY = b.comment("低理智时也播低语（不只是怪物态）。")
                .define("alsoOnLowSanity", true);

        WHISPER_LOW_SANITY_BELOW = b.comment("低于这个理智值就开始听见低语。")
                .defineInRange("lowSanityBelow", 30.0D, 0.0D, 100.0D);

        WHISPER_USE_PLAYER_NAMES = b.comment("幻听是否冒用真实玩家名（包括你自己）。",
                        "关掉后说话人显示为「???」。")
                .define("usePlayerNames", true);

        WHISPER_CAVE_CHANCE = b.comment("音效里用「洞穴环境音」的概率，剩下的是压低音调的末影人。")
                .defineInRange("caveSoundChance", 0.7D, 0.0D, 1.0D);

        WHISPER_SELF_SPEAKER_CHANCE = b.comment("幻听说话人是「你自己」的概率。")
                .defineInRange("selfSpeakerChance", 0.3D, 0.0D, 1.0D);

        b.pop();

        b.comment("============ 施法 / Casting ============",
                "阶段 1：按住 R 蓄势、滚轮/方括号调档、松手施放。",
                "服务端是唯一权威：客户端只发「槽位 + 档位」，扣多少蓝、打没打中全部在这里算。").push("cast");

        CAST_ENABLED = b.comment("是否允许施法。关掉后客户端按 R 没有任何反应。")
                .define("enabled", true);

        CAST_REQUIRE_STAFF = b.comment("是否必须手持法杖才能施法（设定书：装备是容器）。")
                .define("requireStaff", true);

        CAST_TIER_MAX = b.comment("全局最高可用档位（0 = 白，1 = 蓝，2 = 紫，3 = 橙，4 = 红，5 = 金，6 = 黑）。",
                "阶段 1 默认封在紫档；改成 3 就能放橙档，数值表已经在代码里填好了。")
                .defineInRange("tierMax", 2, 0, 6);

        CAST_BASE_TIER = b.comment("按住时从哪一档起步。0 = 白。",
                "实际起点会夹在构式的 tier_range 内，所以不会出现「起步就在一个放不出去的档位」。")
                .defineInRange("baseTier", 0, 0, 6);

        CAST_COST_SCALE = b.comment("蓝耗全局倍率。1.0 = 按公式算；0.8 = 全部便宜两成。")
                .defineInRange("costScale", 1.0D, 0.0D, 5.0D);

        CAST_DAMAGE_SCALE = b.comment("法术伤害全局倍率。")
                .defineInRange("damageScale", 1.0D, 0.0D, 10.0D);

        CAST_SANITY_SCALE = b.comment("高阶反噬（扣理智）全局倍率。0 = 关掉反噬。")
                .defineInRange("sanityScale", 1.0D, 0.0D, 5.0D);

        CAST_MAX_RANGE = b.comment("施法距离的硬上限（格）。构式自己的 range 超过这个值会被压下来。")
                .defineInRange("maxRange", 32.0D, 1.0D, 128.0D);

        CAST_INTERRUPT_ON_DAMAGE = b.comment("前摇期间受到伤害是否打断施法（打断会全额退还蓝和理智，且不进冷却）。")
                .define("interruptOnDamage", true);

        CAST_OVERDRAFT_MODE = b.comment("蓝不够时的处理方式：",
                "REFUSE  = 直接拒绝，绝不透支（最安全）",
                "CONFIRM = 释放瞬间按住 Shift 才允许透支（默认，二次确认）",
                "AUTO    = 自动透支（最爽快，但玩家会在不知不觉中跌破理智锁定线）")
                .define("overdraftMode", "CONFIRM");

        b.pop();

        b.comment("============ 特效 / FX ============").push("fx");

        FX_RUNE_ENABLED = b.comment("施法时在脚下、以及投掷物出手点画符文法阵。",
                        "粒子走服务端广播，所以别的玩家也看得见。")
                .define("runeEnabled", true);

        FX_CUSTOM_SOUNDS = b.comment("使用内置施法音效，关闭后使用原版音效。").define("customSounds", true);

        FX_RUNE_DENSITY = b.comment("符文密度倍率。1.0 = 每圈约 26 颗，0.5 = 一半（低配建议 0.5）。")
                .defineInRange("runeDensity", 1.0D, 0.2D, 3.0D);

        b.pop();

        b.comment("============ 调试 / Debug ============").push("debug");

        DEBUG_FORCED_TIER = b.comment("强制所有施法使用指定档位（-1 = 关闭）。",
                        "快捷施法默认永远走最低档，测试高档法阵时用这个覆盖。",
                        "0=白 1=蓝 2=紫 3=橙 4=红 5=金 6=黑")
                .defineInRange("forcedTier", -1, -1, 6);

        DEBUG_CAST_TIME_SCALE = b.comment("前摇时长的缩放倍率，只影响观感调试，默认 1.0。",
                        "0.05 = 黑档 60 秒的法阵 3 秒画完，方便快速看效果。")
                .defineInRange("castTimeScale", 1.0D, 0.01D, 1.0D);

        DEBUG_COMMANDS = b.comment("是否注册 /ew 调试命令（需要权限等级 2）。")
                .define("enableCommands", true);

        DEBUG_ACTIONBAR = b.comment("是否在动作栏持续显示精神力和理智（调试用）。")
                .define("actionbar", false);

        DEBUG_ACTIONBAR_INTERVAL = b.comment("动作栏刷新间隔（tick）。")
                .defineInRange("actionbarInterval", 10, 1, 200);

        DEBUG_LOG = b.comment("是否在控制台打印理智/精神力的关键变化。")
                .define("logEvents", false);

        b.pop();

        SPEC = b.build();
    }

    private EWConfig() {
    }

    /**
     * 安全取值：配置尚未加载（或当前端没有这份配置）时回退到 spec 里的默认值，而不是抛异常。
     *
     * <p>主要给客户端用：客户端在收到服务端同步之前读 {@code SERVER} 配置，宁可先用默认值，
     * 也不能因为一次读取把游戏搞崩。服务端一旦同步过来，读到的就是服务端的值。
     */
    public static <T> T safe(ModConfigSpec.ConfigValue<T> value) {
        try {
            return value.get();
        } catch (IllegalStateException notLoaded) {
            return value.getDefault();
        }
    }
}
