package com.ew.ew.command;

import com.ew.ew.EWMod;
import com.ew.ew.enemy.EnemyProfile;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.TrialHumanoid;
import com.ew.ew.player.PlayerStats;
import com.ew.ew.registry.EWEntities;
import com.ew.ew.trial.RunEventState;
import com.ew.ew.trial.RunBuildState;
import com.ew.ew.trial.TrialRun;
import com.ew.ew.trial.Trials;
import com.ew.ew.trial.room.RoomBuilder;
import com.ew.ew.trial.room.RoomPlan;
import com.ew.ew.trial.room.RoomRuntime;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.ThreatBudget;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/**
 * S26.2 试手小怪的快捷刷怪命令（挂在 {@code /ew debug enemy} 下）。
 *
 * <pre>
 * /ew debug enemy &lt;m1_feral|m1_disguised|m2_heavy|m2_opportunist|m4_caster|m4_overdraft|m5_support|m7_archer&gt;
 * /ew debug enemy pair1  重刃 + 假重刃（绕背 / 拖剑 / 反手）
 * /ew debug enemy pair2  零理智异化体 + 伪装清醒体（头身错位 / 扑杀）
 * /ew debug enemy pair3  透支施法体 + 重刃（逆转缺口法阵 → 烧干原地异化互殴）
 * /ew debug enemy pair4  圣典辅策体 + 透支施法体 + 重刃（金白减伤 + 青蓝回蓝延缓异化）
 * /ew debug enemy pair5  M13 长剑监察体 + M3 速袭试验体（格挡 / 侧滑二连）
 * /ew debug enemy pair6  M7 长弓手 + 空弦（假锁 / 真锁）
 * /ew debug enemy ward    被动病患 + 伪装清醒体（误伤惩罚对照组）
 * /ew debug enemy clear  清理 64 格内带 ew_debug_enemy 的试手怪
 * </pre>
 */
public final class TrialDebug {

    public static final String TAG = "ew_debug_enemy";
    public static final double CLEAR_RADIUS = 64.0D;

    // ------------------------------------------------------------ S26.3 独立调试房间

    private static final ResourceKey<Level> TRIAL_DIM = ResourceKey.create(Registries.DIMENSION,
            Identifier.fromNamespaceAndPath(EWMod.MODID, "trial"));
    private static RoomRuntime debugRoom;
    private static UUID debugOwnerId;
    /** S28：调试房之间保留的跨房事件状态；清场 / 显式 clear 才清理。 */
    private static final RunEventState debugEventState = new RunEventState();
    /** S29：调试房之间保留的四流派构筑（/ew debug build ... 调整，clear 指令显式清零）。 */
    private static final RunBuildState debugBuildState = new RunBuildState();

    private TrialDebug() {
    }

    /** 由 EWCommands 的 debug 节点挂上。 */
    public static LiteralArgumentBuilder<CommandSourceStack> enemyNode() {
        return Commands.literal("enemy")
                .then(Commands.literal("pair1").executes(ctx ->
                        pair(ctx, EnemyKind.M2_HEAVY, EnemyKind.M2_OPPORTUNIST, "重刃 + 假重刃")))
                .then(Commands.literal("pair2").executes(ctx ->
                        pair(ctx, EnemyKind.M1_FERAL, EnemyKind.M1_DISGUISED, "零理智异化体 + 伪装清醒体", 9.5D)))
                .then(Commands.literal("pair3").executes(ctx ->
                        pair(ctx, EnemyKind.M4_OVERDRAFT, EnemyKind.M2_HEAVY, "透支施法体 + 普通重刃")))
                .then(Commands.literal("pair4").executes(TrialDebug::trioSupport))
                .then(Commands.literal("pair5").executes(ctx ->
                        pair(ctx, EnemyKind.M13_WARDEN, EnemyKind.M3_STRIKER,
                                "长剑监察体 + 速袭试验体")))
                .then(Commands.literal("pair6").executes(ctx ->
                        pair(ctx, EnemyKind.M7_ARCHER, EnemyKind.M7_EMPTY_STRING,
                                "观测长弓手 + 空弦", 13.0D)))
                .then(Commands.literal("pair7").executes(ctx ->
                        pair(ctx, EnemyKind.M6_ERODER, EnemyKind.M6_HOLLOW,
                                "蚀理信徒 + 虚刃狂信徒", 6.0D)))
                .then(Commands.literal("pair8").executes(ctx ->
                        pair(ctx, EnemyKind.M9_SUFFERER, EnemyKind.M4_OVERDRAFT,
                                "受难者 + 透支施法体", 6.0D)))
                .then(Commands.literal("pair9").executes(ctx ->
                        pair(ctx, EnemyKind.M10_BREAKER, EnemyKind.M11_SCAVENGER,
                                "崩解者 + 拾取者", 6.0D)))
                .then(Commands.literal("pair10").executes(ctx ->
                        pair(ctx, EnemyKind.M8_ANALYZER, EnemyKind.M13_WARDEN,
                                "解析者 + 长剑监察体", 6.0D)))
                .then(Commands.literal("ward").executes(ctx ->
                        pair(ctx, EnemyKind.PASSIVE_PATIENT, EnemyKind.M1_DISGUISED,
                                "静默病患 + 伪装清醒体", 8.0D)))
                .then(Commands.literal("clear").executes(TrialDebug::clear))
                .then(Commands.argument("kind", StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            for (String id : EnemyProfile.playableIds()) {
                                builder.suggest(id);
                            }
                            return builder.buildFuture();
                        })
                        .executes(TrialDebug::spawnNamed));
    }

    /**
     * {@code /ew debug room <r1|r2|r3|clear>} 与 {@code /ew debug room r3 <seed>}。
     * <ul>
     *   <li>r1 / r2 / r3：在 {@code ew:trial} 维度中心直接建房、刷怪、开独立 {@link RoomRuntime}，
     *       并把执行命令的玩家送到 (0.5, 65.0, 12.5) 朝北——不需要先 /trial start；</li>
     *   <li>clear：停掉调试运行时，清掉调试状态和所有带 {@code ew_trial} 标签的残余怪。</li>
     * </ul>
     */
    public static LiteralArgumentBuilder<CommandSourceStack> roomNode() {
        return Commands.literal("room")
                .then(Commands.literal("r1").executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.R1_OBSERVATION)))
                .then(Commands.literal("r2").executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.R2_POWER)))
                .then(Commands.literal("r3")
                        .executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.R3_SILENT_WARD))
                        .then(Commands.argument("seed", LongArgumentType.longArg())
                                .executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.R3_SILENT_WARD,
                                        LongArgumentType.getLong(ctx, "seed")))))
                .then(Commands.literal("r5")
                        .executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.R5_PRAYER_HALL))
                        .then(Commands.argument("seed", LongArgumentType.longArg())
                                .executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.R5_PRAYER_HALL,
                                        LongArgumentType.getLong(ctx, "seed")))))
                .then(Commands.literal("r4")
                        .executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.R4_FREIGHT_SHAFT))
                        .then(Commands.argument("seed", LongArgumentType.longArg())
                                .executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.R4_FREIGHT_SHAFT,
                                        LongArgumentType.getLong(ctx, "seed")))))
                .then(Commands.literal("r6")
                        .executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.R6_COGNITION_CORRIDOR))
                        .then(Commands.argument("seed", LongArgumentType.longArg())
                                .executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.R6_COGNITION_CORRIDOR,
                                        LongArgumentType.getLong(ctx, "seed")))))
                .then(Commands.literal("clear").executes(TrialDebug::clearRoom));
    }

    /** S31：/ew debug boss <b1|b2> [seed] 直达双 Boss 专属场地（kind 显式覆盖，不改 forSite CORE）。 */
    public static LiteralArgumentBuilder<CommandSourceStack> bossNode() {
        return Commands.literal("boss")
                .then(Commands.literal("b1")
                        .executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.BOSS_ARBITER))
                        .then(Commands.argument("seed", LongArgumentType.longArg())
                                .executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.BOSS_ARBITER,
                                        LongArgumentType.getLong(ctx, "seed")))))
                .then(Commands.literal("b2")
                        .executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.BOSS_PRAYER))
                        .then(Commands.argument("seed", LongArgumentType.longArg())
                                .executes(ctx -> startRoom(ctx, RoomPlan.RoomKind.BOSS_PRAYER,
                                        LongArgumentType.getLong(ctx, "seed")))));
    }

    /** S28：/ew debug event <overdraft|observe|last_cast|experiment> 进入事件房。 */
    public static LiteralArgumentBuilder<CommandSourceStack> eventNode() {
        return Commands.literal("event")
                .then(Commands.argument("kind", StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            for (RunEventState.EventKind kind : RunEventState.EventKind.values()) {
                                builder.suggest(kind.id());
                            }
                            return builder.buildFuture();
                        })
                        .executes(TrialDebug::startEventRoom));
    }

    /** S29：/ew debug build <melee|spell|sanity|sustain|status|clear>。 */
    public static LiteralArgumentBuilder<CommandSourceStack> buildNode() {
        return Commands.literal("build")
                .then(Commands.literal("melee")
                        .executes(ctx -> addBuildRank(ctx, RunBuildState.Archetype.COUNTER_MELEE)))
                .then(Commands.literal("spell")
                        .executes(ctx -> addBuildRank(ctx, RunBuildState.Archetype.SPELL_CYCLE)))
                .then(Commands.literal("sanity")
                        .executes(ctx -> addBuildRank(ctx, RunBuildState.Archetype.LOW_SANITY)))
                .then(Commands.literal("sustain")
                        .executes(ctx -> addBuildRank(ctx, RunBuildState.Archetype.SUSTAIN_GUARD)))
                .then(Commands.literal("status").executes(ctx -> buildStatus(ctx)))
                .then(Commands.literal("clear").executes(ctx -> clearBuild(ctx)));
    }

    /** S30：/ew ping <target|mutation|device>（根命令，普通玩家可用）。 */
    public static LiteralArgumentBuilder<CommandSourceStack> pingNode() {
        return Commands.literal("ping")
                .then(Commands.argument("kind", StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            for (RoomDevices.PingKind kind : RoomDevices.PingKind.values()) {
                                builder.suggest(kind.id());
                            }
                            return builder.buildFuture();
                        })
                        .executes(TrialDebug::scoutPing));
    }

    /** S30：/ew debug budget <1..64> 只读输出 ThreatBudget.Plan。 */
    public static LiteralArgumentBuilder<CommandSourceStack> budgetNode() {
        return Commands.literal("budget")
                .then(Commands.argument("teamSize", IntegerArgumentType.integer(1, 64))
                        .executes(ctx -> {
                            int size = IntegerArgumentType.getInteger(ctx, "teamSize");
                            ThreatBudget.Plan plan = ThreatBudget.forTeamSize(size);
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "威胁预算 team=" + plan.teamSize()
                                            + " · 同屏 " + plan.minConcurrent() + ".."
                                            + plan.maxConcurrent()
                                            + " · 总量 " + plan.totalThreatUnits()
                                            + " · 首波 " + plan.initialWaveSize()
                                            + " · 增援 " + plan.reinforcementWaves()
                                            + " · 血量 x" + String.format(java.util.Locale.ROOT, "%.2f",
                                            plan.enemyHealthScale())
                                            + " · 特殊家族<=" + plan.maxSpecialFamilies()
                                            + " · 并行目标 " + plan.parallelObjectives()), false);
                            return 1;
                        }));
    }

    private static RoomRuntime debugRoomRuntimeFor(ServerPlayer player) {
        RoomRuntime room = debugRoom;
        if (room == null || room.stopped() || player == null
                || !room.ownedBy(player) || player.level() != room.level()) {
            return null;
        }
        return room;
    }

    private static int scoutPing(CommandContext<CommandSourceStack> ctx)
            throws CommandSyntaxException {
        RoomDevices.PingKind kind = RoomDevices.PingKind.byId(
                StringArgumentType.getString(ctx, "kind"));
        if (kind == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "未知标点类型；可用：target, mutation, device"));
            return 0;
        }
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        double sanityRatio = PlayerStats.sanity(player)
                / Math.max(1.0E-9D, com.ew.ew.config.EWConfig.SANITY_MAX.get());
        if (!Double.isFinite(sanityRatio)
                || sanityRatio >= RoomDevices.SCOUT_SANITY_THRESHOLD) {
            ctx.getSource().sendFailure(Component.literal(
                    "仅理智低于 70% 的低理智侦察位可放置异常标点"));
            return 0;
        }
        RoomRuntime room = Trials.roomRuntimeFor(player);
        if (room == null) {
            room = debugRoomRuntimeFor(player);
        }
        if (room == null) {
            ctx.getSource().sendFailure(Component.literal("当前没有可标点的活动房间"));
            return 0;
        }
        HitResult hit = player.pick(24.0D, 0.0F, false);
        Vec3 target;
        if (hit != null && hit.getType() != HitResult.Type.MISS) {
            target = hit.getLocation();
        } else {
            Vec3 look = player.getViewVector(1.0F);
            double horizontal = Math.hypot(look.x, look.z);
            double dx = horizontal < 1.0E-4D ? 0.0D : look.x / horizontal;
            double dz = horizontal < 1.0E-4D ? -1.0D : look.z / horizontal;
            target = new Vec3(player.getX() + dx * 3.0D, player.getY(),
                    player.getZ() + dz * 3.0D);
        }
        int x = (int) Math.floor(target.x);
        int y = (int) Math.floor(target.y);
        int z = (int) Math.floor(target.z);
        if (!room.addScoutPing(player.getId(), kind, x, y, z, sanityRatio)) {
            ctx.getSource().sendFailure(Component.literal("标点失败：请靠近活动房间或降低理智"));
            return 0;
        }
        for (ServerPlayer viewer : room.level().players()) {
            viewer.sendSystemMessage(Component.literal("§b侦察标点 §8· §f" + kind.title()
                    + " §7(" + x + ", " + y + ", " + z + ") · 8 秒 · 不共享低理智视野"));
        }
        return 1;
    }

    private static int addBuildRank(CommandContext<CommandSourceStack> ctx,
                                    RunBuildState.Archetype archetype) {
        int rank = debugBuildState.addRank(archetype);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "调试构筑 · " + archetype.title() + " Lv." + rank + " · "
                        + debugBuildState.summary()), false);
        return rank;
    }

    private static int buildStatus(CommandContext<CommandSourceStack> ctx) {
        ctx.getSource().sendSuccess(() -> Component.literal(
                "调试构筑 · 总计 " + debugBuildState.totalRanks() + " 级 · "
                        + debugBuildState.summary()), false);
        return debugBuildState.totalRanks();
    }

    private static int clearBuild(CommandContext<CommandSourceStack> ctx) {
        debugBuildState.reset();
        ctx.getSource().sendSuccess(() -> Component.literal("调试构筑已清空 · "
                + debugBuildState.summary()), false);
        return 1;
    }

    private static int startRoom(CommandContext<CommandSourceStack> ctx, RoomPlan.RoomKind kind)
            throws CommandSyntaxException {
        long seed = switch (kind) {
            case R3_SILENT_WARD -> RoomPlan.r3DebugSeed();
            case R5_PRAYER_HALL -> RoomPlan.r5DebugSeed();
            case R4_FREIGHT_SHAFT -> RoomPlan.r4DebugSeed();
            case R6_COGNITION_CORRIDOR -> RoomPlan.r6DebugSeed();
            case BOSS_ARBITER -> RoomPlan.b1DebugSeed();
            case BOSS_PRAYER -> RoomPlan.b2DebugSeed();
            default -> ctx.getSource().getPlayerOrException().getRandom().nextLong();
        };
        return startRoom(ctx, kind, seed);
    }

    private static int startRoom(CommandContext<CommandSourceStack> ctx, RoomPlan.RoomKind kind,
                                 long seed) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (Trials.trialInProgress()) {
            ctx.getSource().sendFailure(Component.literal("正式试炼进行中；先 /trial leave 再开调试房间"));
            return 0;
        }
        ServerLevel level = Trials.trialLevel(ctx.getSource().getServer());
        if (level == null) {
            ctx.getSource().sendFailure(Component.literal("ew:trial 维度不存在"));
            return 0;
        }
        // 重开：先停旧调试运行时，再清掉上一次的残余怪。
        resetDebugRoom();
        clearTrialMobs(level);

        TrialRun.Room site = switch (kind) {
            case R1_OBSERVATION -> TrialRun.Room.RELAY;
            case R2_POWER -> TrialRun.Room.VAULT;
            case R3_SILENT_WARD -> TrialRun.Room.INFIRMARY;
            case R5_PRAYER_HALL -> TrialRun.Room.NEST;
            case R4_FREIGHT_SHAFT -> TrialRun.Room.VAULT;
            case R6_COGNITION_CORRIDOR -> TrialRun.Room.RELAY;
            case BOSS_ARBITER, BOSS_PRAYER -> TrialRun.Room.CORE;
            default -> throw new IllegalArgumentException("No debug trial site for room kind " + kind);
        };
        RoomPlan.Spec spec = switch (kind) {
            case R4_FREIGHT_SHAFT -> RoomPlan.freightSpec(seed);
            case R6_COGNITION_CORRIDOR -> RoomPlan.cognitionSpec(seed);
            case BOSS_ARBITER, BOSS_PRAYER -> RoomPlan.bossSpec(kind, seed);
            default -> new RoomPlan.Spec(site, seed);
        };
        RoomRuntime room = RoomRuntime.create(level, spec, player);
        room.setAllowPostClearInteract(true);
        room.setEventState(debugEventState);
        room.setBuildState(debugBuildState);
        debugEventState.activateForNextCombat();
        if (kind == RoomPlan.RoomKind.R5_PRAYER_HALL) {
            room.setActProgress01(0.75D);
        } else if (kind == RoomPlan.RoomKind.R4_FREIGHT_SHAFT) {
            room.setActProgress01(0.5D);
        } else if (kind == RoomPlan.RoomKind.R6_COGNITION_CORRIDOR) {
            room.setActProgress01(0.5D);
        } else if (kind == RoomPlan.RoomKind.BOSS_ARBITER
                || kind == RoomPlan.RoomKind.BOSS_PRAYER) {
            room.setActProgress01(1.0D);
        }
        // Keep the arena chunks loaded while the player changes dimension.
        level.getChunkSource().addTicketWithRadius(net.minecraft.server.level.TicketType.ENDER_PEARL,
                new net.minecraft.world.level.ChunkPos(0, 0), 3);
        RoomBuilder.buildRoom(level, spec, room.devices().views());
        room.spawnWave();
        if (!player.teleportTo(level, RoomPlan.SPAWN_X, RoomPlan.SPAWN_Y, RoomPlan.SPAWN_Z,
                java.util.Set.of(), RoomPlan.SPAWN_YAW, 0.0F, true)) {
            room.stop();
            ctx.getSource().sendFailure(Component.literal("传送到调试房间失败"));
            return 0;
        }
        debugRoom = room;
        debugOwnerId = player.getUUID();
        // 传送进入 ew:trial 维度后再发快照，避免客户端切维清理把第一帧快照冲掉。
        room.sendSnapshot(player);
        ctx.getSource().sendSuccess(() -> Component.literal("调试房间 " + kind + " 已就绪 · seed=" + seed
                + " · 站到装置前右键 / 发动作包 · /ew debug room clear 清理"), false);
        return 1;
    }

    /** S28：进入指定类型的事件房；选择后跨房修正写入 debugEventState，待下一个调试房激活。 */
    private static int startEventRoom(CommandContext<CommandSourceStack> ctx)
            throws CommandSyntaxException {
        String raw = StringArgumentType.getString(ctx, "kind");
        RunEventState.EventKind kind = RunEventState.EventKind.byId(raw);
        if (kind == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "未知事件：" + raw + "；可用：overdraft, observe, last_cast, experiment, "
                            + "containment, redirect, record, supply"));
            return 0;
        }
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (Trials.trialInProgress()) {
            ctx.getSource().sendFailure(Component.literal("正式试炼进行中；先 /trial leave 再开调试事件房"));
            return 0;
        }
        ServerLevel level = Trials.trialLevel(ctx.getSource().getServer());
        if (level == null) {
            ctx.getSource().sendFailure(Component.literal("ew:trial 维度不存在"));
            return 0;
        }
        resetDebugRoom();
        clearTrialMobs(level);
        debugEventState.reset();
        long seed = player.getRandom().nextLong();
        debugEventState.startEvent(kind);
        RoomRuntime room = RoomRuntime.createEvent(level, seed, player, kind, debugEventState);
        room.setAllowPostClearInteract(true);
        room.setBuildState(debugBuildState);
        level.getChunkSource().addTicketWithRadius(net.minecraft.server.level.TicketType.ENDER_PEARL,
                new net.minecraft.world.level.ChunkPos(0, 0), 3);
        RoomBuilder.buildRoom(level, RoomPlan.eventSpec(seed), room.devices().views());
        room.spawnWave();
        if (!player.teleportTo(level, RoomPlan.SPAWN_X, RoomPlan.SPAWN_Y, RoomPlan.SPAWN_Z,
                java.util.Set.of(), RoomPlan.SPAWN_YAW, 0.0F, true)) {
            room.stop();
            ctx.getSource().sendFailure(Component.literal("传送到调试事件房失败"));
            return 0;
        }
        debugRoom = room;
        debugOwnerId = player.getUUID();
        room.sendSnapshot(player);
        ctx.getSource().sendSuccess(() -> Component.literal("事件房 " + kind.id()
                + " 已就绪 · 右键选项 · 然后 /ew debug room r5 [seed] 实测跨房修正"), false);
        return 1;
    }

    private static int clearRoom(CommandContext<CommandSourceStack> ctx) {
        if (Trials.trialInProgress()) {
            ctx.getSource().sendFailure(Component.literal("正式试炼进行中，不能用调试清理"));
            return 0;
        }
        ServerLevel level = Trials.trialLevel(ctx.getSource().getServer());
        resetDebugRoom();
        debugEventState.reset();
        int removed = level == null ? 0 : clearTrialMobs(level);
        final int count = removed;
        ctx.getSource().sendSuccess(() -> Component.literal("已清理调试房间状态与 " + count + " 只残余试炼怪"), false);
        return count;
    }

    /** 清掉房间里带 ew_trial 标签的残余怪（正式试炼与调试房间共用此标签）。 */
    private static int clearTrialMobs(ServerLevel level) {
        int count = 0;
        for (Mob mob : level.getEntitiesOfClass(Mob.class, RoomPlan.clearBounds())) {
            if (mob.entityTags().contains("ew_trial")) {
                mob.discard();
                count++;
            }
        }
        return count;
    }

    // ---- 由 Trials 的每 tick / 伤害事件转发（同一服务端 tick 循环，不再另起订阅者） ----

    public static void tickDebugRoom() {
        RoomRuntime room = debugRoom;
        if (room == null || room.stopped()) {
            return;
        }
        if (room.level().getGameTime() % 20L == 0L) {
            double regen = debugEventState.extraManaRegenPerSecond()
                    + debugBuildState.extraManaRegenPerSecond();
            ServerPlayer owner = debugOwner(room.level());
            if (owner != null && regen > 0.0D) {
                PlayerStats.addMana(owner, regen);
            }
        }
        RoomRuntime.Outcome outcome = room.tick();
        if (outcome == RoomRuntime.Outcome.CLEARED) {
            double eventClearMana = debugEventState.onCombatCleared();
            ServerPlayer owner = debugOwner(room.level());
            if (owner != null && eventClearMana > 0.0D) {
                PlayerStats.addMana(owner, eventClearMana);
            }
            if (owner != null) {
                float buildHeal = debugBuildState.clearBonusHealth();
                if (buildHeal > 0.0F) {
                    owner.heal(buildHeal);
                }
                double buildSanity = debugBuildState.clearBonusSanity();
                if (buildSanity > 0.0D) {
                    PlayerStats.addSanity(owner, buildSanity);
                }
            }
            if (room.kind() == RoomPlan.RoomKind.BOSS_PRAYER) {
                if (room.bossEndingRoute()
                        == com.ew.ew.enemy.BossBrain.Prayer.EndingRoute.FULL_MUTATION) {
                    notifyOwner(room, "第一幕终局 · 彻底异化（称号：弑信者）· 获裂信残核 · 断供节点 "
                            + Math.max(0, 3 - room.bossEndingNodes()));
                } else {
                    notifyOwner(room, "第一幕终局 · 清醒终止（称号：止祷者）· 获静祷遗核 · 剩余理智 "
                            + String.format(java.util.Locale.ROOT, "%.1f",
                            room.bossEndingSanity()));
                }
                if (owner != null) {
                    String report = room.bossEndingRoute()
                            == com.ew.ew.enemy.BossBrain.Prayer.EndingRoute.FULL_MUTATION
                            ? "第一幕终局：彻底异化／弑信者／裂信残核（断供节点 "
                            + Math.max(0, 3 - room.bossEndingNodes()) + "）"
                            : "第一幕终局：清醒终止／止祷者／静祷遗核（剩余理智 "
                            + String.format(java.util.Locale.ROOT, "%.1f",
                            room.bossEndingSanity()) + "，节点 " + room.bossEndingNodes() + "）";
                    var saved = owner.getPersistentData().getCompoundOrEmpty(
                            net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
                    saved.putString("ew:last_trial", report);
                    owner.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG,
                            saved);
                }
            } else if (room.kind() == RoomPlan.RoomKind.BOSS_ARBITER) {
                notifyOwner(room, "第一幕终局 · 仲裁终止（B1 Relc 终端仲裁机已停摆）");
                if (owner != null) {
                    var saved = owner.getPersistentData().getCompoundOrEmpty(
                            net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
                    saved.putString("ew:last_trial",
                            "第一幕终局：仲裁终止／B1 Relc 终端仲裁机");
                    owner.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG,
                            saved);
                }
            } else {
                notifyOwner(room, "调试房间通关");
            }
        } else if (outcome == RoomRuntime.Outcome.FAILED) {
            notifyOwner(room, "敌人异常离场");
        }
    }

    public static boolean debugBlockUse(ServerPlayer player, BlockPos pos) {
        RoomRuntime room = debugRoom;
        if (room == null || room.stopped() || player.level() != room.level() || !room.ownedBy(player)) {
            return false;
        }
        room.interact(player, pos);
        return true;
    }

    public static boolean debugRoomAction(ServerPlayer player, int deviceId, int actionOrdinal) {
        RoomRuntime room = debugRoom;
        if (room == null || room.stopped() || player.level() != room.level() || !room.ownedBy(player)) {
            return false;
        }
        return room.onAction(player, deviceId, actionOrdinal);
    }

    public static void debugOnPlayerDamaged(ServerPlayer player) {
        RoomRuntime room = debugRoom;
        if (room != null && !room.stopped() && room.ownedBy(player)) {
            room.onPlayerDamaged(player);
        }
    }

    public static double debugIncomingDamageMultiplier(ServerPlayer player) {
        RoomRuntime room = debugRoom;
        if (room == null || room.stopped() || player == null || !room.ownedBy(player)) {
            return 1.0D;
        }
        return debugEventState.incomingDamageMultiplier()
                * debugBuildState.incomingDamageMultiplier();
    }

    public static double debugOutgoingDamageMultiplier(ServerPlayer player,
                                                       net.minecraft.world.entity.Entity target,
                                                       boolean spell) {
        RoomRuntime room = debugRoom;
        if (room == null || room.stopped() || player == null || target == null
                || !room.ownedBy(player) || !room.ownsMob(target)) {
            return 1.0D;
        }
        double sanityRatio = PlayerStats.sanity(player)
                / Math.max(1.0E-9D, com.ew.ew.config.EWConfig.SANITY_MAX.get());
        double multiplier = debugEventState.outgoingDamageMultiplier(spell)
                * debugBuildState.lowSanityDamageMultiplier(sanityRatio);
        if (!spell) {
            boolean punishable = target instanceof TrialHumanoid humanoid
                    && humanoid.isPunishable();
            multiplier *= debugBuildState.meleeDamageMultiplier(punishable);
        }
        return multiplier;
    }

    /** 调试房法术命中敌怪时的 SPELL_CYCLE MP 返还（只读，不改实战数据）。 */
    public static float debugSpellHitManaRefund(ServerPlayer player,
                                                net.minecraft.world.entity.Entity target) {
        RoomRuntime room = debugRoom;
        if (room == null || room.stopped() || player == null || target == null
                || !room.ownedBy(player) || !room.ownsMob(target)) {
            return 0.0F;
        }
        return debugBuildState.spellHitManaRefund();
    }

    private static ServerPlayer debugOwner(ServerLevel level) {
        if (debugOwnerId == null) {
            return null;
        }
        for (ServerPlayer player : level.players()) {
            if (player.getUUID().equals(debugOwnerId)) {
                return player;
            }
        }
        return null;
    }

    /** S27：正式伤害事件在调试房间里的误伤被动人形转发。 */
    public static boolean debugOnPassiveHarmed(ServerPlayer attacker, TrialHumanoid patient) {
        RoomRuntime room = debugRoom;
        if (room == null || room.stopped() || attacker == null || patient == null
                || attacker.level() != room.level() || !room.ownsPassive(patient)) {
            return false;
        }
        return room.onPassiveHarmed(attacker, patient);
    }

    public static boolean isDebugRoomActive() {
        return debugRoom != null && !debugRoom.stopped();
    }

    public static boolean ownsDebugPlayer(ServerPlayer player) {
        return debugRoom != null && player != null && player.getUUID().equals(debugOwnerId);
    }

    /** 停掉调试运行时（不清理方块；下次 r1/r2 会重新 buildRoom）。 */
    public static void resetDebugRoom() {
        RoomRuntime room = debugRoom;
        debugRoom = null;
        debugOwnerId = null;
        if (room != null) {
            room.stop();
        }
    }

    /** 服务器停止 / 显式 clear 才清理跨房调试事件状态；重开房间本身不清 pending。 */
    public static void resetDebugEventState() {
        debugEventState.reset();
    }

    /** 服务器停止 / 显式 /ew debug build clear 才清理调试构筑。 */
    public static void resetDebugBuildState() {
        debugBuildState.reset();
    }

    private static void notifyOwner(RoomRuntime room, String message) {
        if (debugOwnerId == null) {
            return;
        }
        for (ServerPlayer player : room.level().players()) {
            if (player.getUUID().equals(debugOwnerId)) {
                player.sendSystemMessage(Component.literal("§6调试房间 §8· §f" + message));
            }
        }
    }

    // ------------------------------------------------------------ 单个

    private static int spawnNamed(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        String raw = StringArgumentType.getString(ctx, "kind");
        EnemyKind kind = null;
        for (EnemyKind candidate : EnemyKind.values()) {
            if (candidate.implemented() && candidate.id().equals(raw)) {
                kind = candidate;
                break;
            }
        }
        if (kind == null && "m8".equals(raw)) {
            kind = EnemyKind.M8_ANALYZER;
        }
        if (kind == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "未知或本轮未实装的小怪 id：" + raw + "；可用："
                            + String.join(", ", EnemyProfile.playableIds())));
            return 0;
        }
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        double forward = switch (kind) {
            case M1_DISGUISED -> 10.0D;
            case M7_ARCHER, M7_EMPTY_STRING -> 12.0D;
            case M8_ANALYZER -> 10.0D;
            case B1_ARBITER, B2_PRAYER -> 10.0D;
            case M5_SUPPORT -> 6.0D;
            case M3_STRIKER -> 6.0D;
            default -> 4.0D;
        };
        TrialHumanoid mob = spawn(player, kind, 0.0D, forward);
        if (mob == null) {
            ctx.getSource().sendFailure(Component.literal("刷怪失败：实体创建被拒绝"));
            return 0;
        }
        final EnemyKind spawnedKind = kind;
        final int distInt = (int) Math.round(forward);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "已在前方 " + distInt + " 格刷出 " + spawnedKind.id() + "（标签 " + TAG + "）"), false);
        return 1;
    }

    // ------------------------------------------------------------ 对照组

    private static int pair(CommandContext<CommandSourceStack> ctx, EnemyKind leftKind,
                            EnemyKind rightKind, String label) throws CommandSyntaxException {
        return pair(ctx, leftKind, rightKind, label, 5.0D);
    }

    private static int pair(CommandContext<CommandSourceStack> ctx, EnemyKind leftKind,
                            EnemyKind rightKind, String label, double forward) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        // 并排站：离玩家 forward 格，左右各 1.7 格（含伪装清醒体时放远避免一刷出就触发 ≤4.5 格暴走）。
        TrialHumanoid left = spawn(player, leftKind, -1.7D, forward);
        TrialHumanoid right = spawn(player, rightKind, 1.7D, forward);
        if (left == null || right == null) {
            ctx.getSource().sendFailure(Component.literal("刷怪失败：实体创建被拒绝"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(
                "已刷出 " + label + "：左 " + leftKind.id() + " / 右 " + rightKind.id()
                        + "（前方 " + forward + " 格，标签 " + TAG + "）"), false);
        return 2;
    }

    // ------------------------------------------------------------ S26.2 三人组

    /**
     * pair4：M5 圣典辅策体 + M4 透支施法体 + M2 重刃。
     * 站成一排（左辅策 / 中透支 / 右重刃），一键体验金白减伤丝 + 青蓝回蓝丝延缓异化，
     * 先切掉 M5 让回蓝断掉，异化会立刻加速。
     */
    private static int trioSupport(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        double forward = 6.0D;
        TrialHumanoid support = spawn(player, EnemyKind.M5_SUPPORT, -3.2D, forward);
        TrialHumanoid overdraft = spawn(player, EnemyKind.M4_OVERDRAFT, 0.0D, forward);
        TrialHumanoid heavy = spawn(player, EnemyKind.M2_HEAVY, 3.2D, forward);
        if (support == null || overdraft == null || heavy == null) {
            ctx.getSource().sendFailure(Component.literal("刷怪失败：实体创建被拒绝"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(
                "已刷出 pair4 圣典辅策体 + 透支施法体 + 重刃：左 m5_support / 中 m4_overdraft / 右 m2_heavy"
                        + "（前方 6 格，标签 " + TAG + "）"), false);
        return 3;
    }

    // ------------------------------------------------------------ 清理

    private static int clear(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel level = (ServerLevel) player.level();
        List<TrialHumanoid> targets = level.getEntitiesOfClass(TrialHumanoid.class,
                player.getBoundingBox().inflate(CLEAR_RADIUS),
                mob -> mob.entityTags().contains(TAG));
        int count = targets.size();
        for (TrialHumanoid mob : targets) {
            mob.discard();
        }
        ctx.getSource().sendSuccess(() -> Component.literal(
                "已清理 64 格内 " + count + " 只试手怪（标签 " + TAG + "）"), false);
        return count;
    }

    // ------------------------------------------------------------ 刷怪本体

    private static TrialHumanoid spawn(ServerPlayer player, EnemyKind kind, double sideways,
                                       double forward) {
        ServerLevel level = (ServerLevel) player.level();
        TrialHumanoid mob = EWEntities.TRIAL_HUMANOID.get().create(level, EntitySpawnReason.COMMAND);
        if (mob == null) {
            return null;
        }
        // 先定种类 → 属性上限 / 主手武器 / 资源表都切过去，再回满血。
        mob.setKind(kind);
        mob.setHealth(mob.getMaxHealth());

        double yaw = Math.toRadians(player.getYRot());
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double sx = fz;
        double sz = -fx;
        double x = player.getX() + fx * forward + sx * sideways;
        double z = player.getZ() + fz * forward + sz * sideways;
        double y = player.getY();
        float facing = (float) (Math.toDegrees(Math.atan2(player.getZ() - z, player.getX() - x)) - 90.0D);
        mob.snapTo(x, y, z, facing, 0.0F);
        mob.addTag(TAG);
        mob.setCustomName(TrialHumanoid.initialDisplayName(kind));
        mob.setCustomNameVisible(true);
        mob.setPersistenceRequired();
        if (!level.addFreshEntity(mob)) {
            return null;
        }
        // 被动人形永远不主动仇恨玩家（S27 的有限误伤惩罚只由房间结算）。
        if (kind != EnemyKind.PASSIVE_PATIENT) {
            mob.setTarget(player);
        }
        return mob;
    }
}
