package com.ew.ew.command;

import com.ew.ew.enemy.EnemyProfile;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.TrialHumanoid;
import com.ew.ew.registry.EWEntities;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;

import java.util.List;

/**
 * S26.2 试手小怪的快捷刷怪命令（挂在 {@code /ew debug enemy} 下）。
 *
 * <pre>
 * /ew debug enemy &lt;m1_feral|m1_disguised|m2_heavy|m2_opportunist|m4_caster|m4_overdraft|m5_support|m7_archer&gt;
 * /ew debug enemy pair1  重刃 + 假重刃（绕背 / 拖剑 / 反手）
 * /ew debug enemy pair2  零理智异化体 + 伪装清醒体（头身错位 / 扑杀）
 * /ew debug enemy pair3  透支施法体 + 重刃（逆转缺口法阵 → 烧干原地异化互殴）
 * /ew debug enemy pair4  圣典辅策体 + 透支施法体 + 重刃（金白减伤 + 青蓝回蓝延缓异化）
 * /ew debug enemy clear  清理 64 格内带 ew_debug_enemy 的试手怪
 * </pre>
 */
public final class TrialDebug {

    public static final String TAG = "ew_debug_enemy";
    public static final double CLEAR_RADIUS = 64.0D;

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
        if (kind == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "未知或本轮未实装的小怪 id：" + raw + "；可用："
                            + String.join(", ", EnemyProfile.playableIds())));
            return 0;
        }
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        double forward = switch (kind) {
            case M1_DISGUISED -> 10.0D;
            case M7_ARCHER -> 12.0D;
            case M5_SUPPORT -> 6.0D;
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
        mob.setCustomName(Component.translatable("entity.ew.trial_humanoid." + kind.id()));
        mob.setCustomNameVisible(true);
        mob.setPersistenceRequired();
        if (!level.addFreshEntity(mob)) {
            return null;
        }
        mob.setTarget(player);
        return mob;
    }
}
