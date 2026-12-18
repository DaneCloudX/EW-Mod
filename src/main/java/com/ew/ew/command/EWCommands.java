package com.ew.ew.command;

import java.util.Collection;

import com.ew.ew.EWMod;
import com.ew.ew.config.EWConfig;
import com.ew.ew.net.CastSpellPayload;
import com.ew.ew.player.PlayerStats;
import com.ew.ew.player.ItemQuality;
import com.ew.ew.player.QualityScore;
import com.ew.ew.player.StaffQuality;
import com.ew.ew.player.QualityTier;
import com.ew.ew.registry.EWAttachments;
import com.ew.ew.system.MonsterSystem;
import com.ew.ew.spell.SpellDef;
import com.ew.ew.spell.Spells;
import com.ew.ew.system.SpellCaster;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * 调试命令树，全部需要权限等级 2。
 *
 * <pre>
 * /ew status                     当前状态
 * /ew mana get|set|add           精神力
 * /ew sanity get|set|add|lock|unlock   理智
 * /ew monster on|off             强制进入 / 解除怪物态
 * /ew debug hud on|off           动作栏持续显示状态
 * /ew config show                打印关键配置
 * </pre>
 */
@EventBusSubscriber(modid = EWMod.MODID)
public final class EWCommands {

    @FunctionalInterface
    private interface StatAction {
        int run(CommandContext<CommandSourceStack> ctx, ServerPlayer player) throws CommandSyntaxException;
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        if (!debugEnabled()) {
            return;
        }
        event.getDispatcher().register(build());
    }

    private static boolean debugEnabled() {
        try {
            return EWConfig.DEBUG_COMMANDS.get();
        } catch (IllegalStateException notLoadedYet) {
            return true; // 配置还没加载时先注册，执行期再判断
        }
    }

    /** 管理命令保持原有 GM 权限；仅根 /ew ping 对普通玩家开放。 */
    private static boolean gamemaster(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    // ------------------------------------------------------------ 构建命令树
    private static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("ew")
                .then(Commands.literal("status").requires(EWCommands::gamemaster)
                        .executes(ctx -> status(ctx, self(ctx)))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(targets((c, p) -> status(c, p)))))
                .then(Commands.literal("mana").requires(EWCommands::gamemaster)
                        .then(Commands.literal("get")
                                .executes(self((c, p) -> reportMana(c, p)))
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .executes(targets((c, p) -> reportMana(c, p)))))
                        .then(Commands.literal("set")
                                .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.0D, 1024.0D))
                                        .executes(self((c, p) -> {
                                            PlayerStats.setMana(p, DoubleArgumentType.getDouble(c, "value"));
                                            return reportMana(c, p);
                                        }))
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(targets((c, p) -> {
                                                    PlayerStats.setMana(p, DoubleArgumentType.getDouble(c, "value"));
                                                    return reportMana(c, p);
                                                })))))
                        .then(Commands.literal("add")
                                .then(Commands.argument("value", DoubleArgumentType.doubleArg(-1024.0D, 1024.0D))
                                        .executes(self((c, p) -> {
                                            PlayerStats.addMana(p, DoubleArgumentType.getDouble(c, "value"));
                                            return reportMana(c, p);
                                        }))
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(targets((c, p) -> {
                                                    PlayerStats.addMana(p, DoubleArgumentType.getDouble(c, "value"));
                                                    return reportMana(c, p);
                                                }))))))
                .then(Commands.literal("sanity").requires(EWCommands::gamemaster)
                        .then(Commands.literal("get")
                                .executes(self((c, p) -> reportSanity(c, p)))
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .executes(targets((c, p) -> reportSanity(c, p)))))
                        .then(Commands.literal("set")
                                .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.0D, 100.0D))
                                        .executes(self((c, p) -> {
                                            PlayerStats.setSanity(p, DoubleArgumentType.getDouble(c, "value"));
                                            return reportSanity(c, p);
                                        }))
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(targets((c, p) -> {
                                                    PlayerStats.setSanity(p, DoubleArgumentType.getDouble(c, "value"));
                                                    return reportSanity(c, p);
                                                })))))
                        .then(Commands.literal("add")
                                .then(Commands.argument("value", DoubleArgumentType.doubleArg(-100.0D, 100.0D))
                                        .executes(self((c, p) -> {
                                            PlayerStats.addSanity(p, DoubleArgumentType.getDouble(c, "value"));
                                            return reportSanity(c, p);
                                        }))
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(targets((c, p) -> {
                                                    PlayerStats.addSanity(p, DoubleArgumentType.getDouble(c, "value"));
                                                    return reportSanity(c, p);
                                                })))))
                        .then(Commands.literal("lock")
                                .executes(self((c, p) -> {
                                    PlayerStats.setLocked(p, true);
                                    return reportSanity(c, p);
                                }))
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .executes(targets((c, p) -> {
                                            PlayerStats.setLocked(p, true);
                                            return reportSanity(c, p);
                                        }))))
                        .then(Commands.literal("unlock")
                                .executes(self((c, p) -> {
                                    PlayerStats.setLocked(p, false);
                                    return reportSanity(c, p);
                                }))
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .executes(targets((c, p) -> {
                                            PlayerStats.setLocked(p, false);
                                            return reportSanity(c, p);
                                        })))))
                .then(Commands.literal("monster").requires(EWCommands::gamemaster)
                        .then(Commands.literal("on")
                                .executes(self((c, p) -> {
                                    MonsterSystem.trigger(p);
                                    return reportSanity(c, p);
                                }))
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .executes(targets((c, p) -> {
                                            MonsterSystem.trigger(p);
                                            return reportSanity(c, p);
                                        }))))
                        .then(Commands.literal("off")
                                .executes(self((c, p) -> {
                                    MonsterSystem.recover(p, MonsterSystem.RecoveryPath.DEBUG);
                                    return reportSanity(c, p);
                                }))
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .executes(targets((c, p) -> {
                                            MonsterSystem.recover(p, MonsterSystem.RecoveryPath.DEBUG);
                                            return reportSanity(c, p);
                                        })))))
                .then(Commands.literal("debug").requires(EWCommands::gamemaster)
                        .then(Commands.literal("hud")
                                .then(Commands.literal("on").executes(ctx -> setActionbar(ctx, true)))
                                .then(Commands.literal("off").executes(ctx -> setActionbar(ctx, false))))
                        .then(Commands.literal("overlay")
                                .then(Commands.literal("on")
                                        .executes(self((c, p) -> setPreview(c, p, true)))
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(targets((c, p) -> setPreview(c, p, true)))))
                                .then(Commands.literal("off")
                                        .executes(self((c, p) -> setPreview(c, p, false)))
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(targets((c, p) -> setPreview(c, p, false))))))
                        .then(com.ew.ew.command.TrialDebug.enemyNode())
                        .then(com.ew.ew.command.TrialDebug.roomNode())
                        .then(com.ew.ew.command.TrialDebug.eventNode())
                        .then(com.ew.ew.command.TrialDebug.buildNode())
                        .then(com.ew.ew.command.TrialDebug.bossNode())
                        .then(com.ew.ew.command.TrialDebug.budgetNode()))
                .then(com.ew.ew.command.TrialDebug.pingNode())
                .then(Commands.literal("spell").requires(EWCommands::gamemaster)
                        .then(Commands.literal("cast")
                                .then(Commands.argument("spell", StringArgumentType.word())
                                        .suggests((ctx, builder) -> {
                                            for (SpellDef def : com.ew.ew.spell.SpellRegistry.all()) {
                                                builder.suggest(def.id().substring(def.id().indexOf(':') + 1));
                                            }
                                            return builder.buildFuture();
                                        })
                                        .then(Commands.argument("tier", IntegerArgumentType.integer(0, 6))
                                                .executes(ctx -> {
                                                    ServerPlayer player = self(ctx);
                                                    String raw = StringArgumentType.getString(ctx, "spell");
                                                    // 参数是 word()，不含冒号；而构式 id 形如 ew:arc_bolt，所以补上命名空间
                                                    final String spell = raw.contains(":") ? raw : "ew:" + raw;
                                                    int tier = IntegerArgumentType.getInteger(ctx, "tier");
                                                    SpellCaster.cast(player, new CastSpellPayload(spell, tier, true));
                                                    ctx.getSource().sendSuccess(
                                                            () -> Component.literal("施法请求：" + spell + "，档位 " + tier), false);
                                                    return 1;
                                                }))))
                        .then(Commands.literal("dump").executes(ctx -> {
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "构式表：" + com.ew.ew.spell.SpellRegistry.all().size()
                                            + " 条｜来源 " + com.ew.ew.spell.SpellRegistry.source()), false);
                            for (SpellDef def : com.ew.ew.spell.SpellRegistry.all()) {
                                ctx.getSource().sendSuccess(() -> Component.literal(
                                        "  " + def.id() + "  " + def.element() + "/" + def.form()
                                                + "  蓝耗 " + String.format("%.2f", def.baseCost())
                                                + (def.pendingModifiers().isEmpty() ? ""
                                                : "  [未实现修正] " + def.pendingModifiers())), false);
                            }
                            return 1;
                        }))
                        .then(Commands.literal("reload").executes(ctx -> {
                            com.ew.ew.spell.SpellRegistry.reload();
                            for (var player : ctx.getSource().getServer().getPlayerList().getPlayers())
                                com.ew.ew.spell.Grimoire.sync(player);
                            for (String issue : com.ew.ew.spell.SpellRegistry.warnings()) {
                                ctx.getSource().sendFailure(Component.literal(issue));
                            }
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "构式表已重载：" + com.ew.ew.spell.SpellRegistry.all().size()
                                            + " 条，问题 " + com.ew.ew.spell.SpellRegistry.warnings().size()),
                                    false);
                            return 1;
                        }))
                        .then(Commands.literal("cooldown")
                                .executes(ctx -> {
                                    ServerPlayer player = self(ctx);
                                    SpellCaster.resetCooldown(player);
                                    ctx.getSource().sendSuccess(
                                            () -> Component.literal("已清空 " + player.getScoreboardName() + " 的法术冷却"), false);
                                    return 1;
                                })))
                .then(Commands.literal("staff").requires(EWCommands::gamemaster)
                        .executes(ctx -> {
                            ServerPlayer player = self(ctx);
                            player.addItem(new ItemStack(EWMod.APPRENTICE_STAFF.get()));
                            ctx.getSource().sendSuccess(
                                    () -> Component.literal("已获得学徒法杖（紫档上限）"), false);
                            return 1;
                        }))
                .then(Commands.literal("judge").requires(EWCommands::gamemaster)
                        .then(Commands.literal("dump").executes(ctx -> {
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "判定表来源：" + com.ew.ew.judge.JudgeRegistry.source()
                                            + "｜共 " + com.ew.ew.judge.JudgeRegistry.all().size() + " 条"), false);
                            com.ew.ew.judge.JudgeRegistry.all().values().stream()
                                    .sorted(java.util.Comparator.comparing(com.ew.ew.judge.JudgeDefinition::id))
                                    .forEach(d -> ctx.getSource().sendSuccess(
                                            () -> Component.literal("  " + com.ew.ew.judge.JudgeRegistry.describe(d)),
                                            false));
                            // 绑定表 + 配额检查
                            com.ew.ew.judge.JudgeRegistry.bindings().forEach((itemId, ids) -> {
                                var holder = net.minecraft.core.registries.BuiltInRegistries.ITEM
                                        .get(net.minecraft.resources.Identifier.parse(itemId));
                                if (holder.isEmpty()) {
                                    return;
                                }
                                var quality = com.ew.ew.player.ItemQuality.of(
                                        new ItemStack(holder.get()));
                                int quota = com.ew.ew.judge.JudgeRegistry.quota(quality.tier().id());
                                String flag = ids.size() > quota ? "  ⚠ 超配额 " + ids.size() + "/" + quota : "";
                                ctx.getSource().sendSuccess(() -> Component.literal(
                                        "  绑定 " + itemId + " → " + ids.size() + " 条，配额 "
                                                + quota + flag), false);
                            });
                            for (String w : com.ew.ew.judge.JudgeRegistry.warnings()) {
                                ctx.getSource().sendSuccess(
                                        () -> Component.literal("  ⚠ " + w), false);
                            }
                            return 1;
                        }))
                        .then(Commands.literal("force")
                                .then(Commands.argument("id", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            ServerPlayer player = self(ctx);
                                            String id = StringArgumentType.getString(ctx, "id");
                                            if (com.ew.ew.judge.JudgeRegistry.byId(id) == null) {
                                                ctx.getSource().sendFailure(Component.literal(
                                                        "没有这条判定：" + id));
                                                return 0;
                                            }
                                            var stack = player.getMainHandItem();
                                            if (stack.isEmpty()) {
                                                ctx.getSource().sendFailure(
                                                        Component.literal("主手是空的"));
                                                return 0;
                                            }
                                            com.ew.ew.judge.JudgeRoll.force(stack, id);
                                            ctx.getSource().sendSuccess(() -> Component.literal(
                                                    "已给 " + stack.getHoverName().getString()
                                                            + " 挂上 " + id), false);
                                            return 1;
                                        })))
                        .then(Commands.literal("sweep").executes(ctx -> {
                            ServerPlayer player = self(ctx);
                            int hit = com.ew.ew.judge.JudgeEngine.sweepAround(player, player);
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "横扫命中 " + hit + " 个目标"), false);
                            return hit;
                        }))
                        .then(Commands.literal("clear").executes(ctx -> {
                            ServerPlayer player = self(ctx);
                            var stack = player.getMainHandItem();
                            com.ew.ew.judge.JudgeRoll.clear(stack);
                            ctx.getSource().sendSuccess(
                                    () -> Component.literal("已清掉主手物品的判定"), false);
                            return 1;
                        }))
                        .then(Commands.literal("reload").executes(ctx -> {
                            com.ew.ew.judge.JudgeRegistry.reload();
                            com.ew.ew.judge.JudgeSync.broadcast();
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "判定表已重载：" + com.ew.ew.judge.JudgeRegistry.all().size()
                                            + " 条，问题 " + com.ew.ew.judge.JudgeRegistry.warnings().size()
                                            + " 个"), false);
                            return 1;
                        })))
                .then(Commands.literal("quality").requires(EWCommands::gamemaster)
                        .executes(ctx -> runQuality(ctx, java.util.List.of(self(ctx))))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(ctx -> runQuality(ctx,
                                        EntityArgument.getPlayers(ctx, "targets")))))
                .then(Commands.literal("config").requires(EWCommands::gamemaster)
                        .then(Commands.literal("show").executes(EWCommands::showConfig)));
    }

    // ------------------------------------------------------------ 执行器封装
    private static Command<CommandSourceStack> self(StatAction action) {
        return ctx -> action.run(ctx, self(ctx));
    }

    private static Command<CommandSourceStack> targets(StatAction action) {
        return ctx -> {
            Collection<ServerPlayer> players = EntityArgument.getPlayers(ctx, "targets");
            for (ServerPlayer player : players) {
                action.run(ctx, player);
            }
            return players.size();
        };
    }

    /**
     * {@code /ew quality}：把主手物品的品质逐项打出来。
     *
     * <p>先分类再评分：武器走公式，法器按 tierCap 定档，其余不参与。
     */
    private static int runQuality(CommandContext<CommandSourceStack> ctx,
                                  Collection<ServerPlayer> targets) {
        int handled = 0;
        for (ServerPlayer player : targets) {
            ItemStack held = player.getMainHandItem();
            if (held.isEmpty()) {
                ctx.getSource().sendFailure(
                        Component.translatable("ew.quality.empty", player.getDisplayName()));
                continue;
            }
            ItemQuality quality = ItemQuality.of(held);

            if (quality.kind() == ItemQuality.Kind.NONE) {
                ctx.getSource().sendSuccess(() -> Component.literal("")
                        .append(held.getHoverName())
                        .append(Component.translatable("ew.quality.none")), false);
                continue;
            }

            if (quality.kind() == ItemQuality.Kind.STAFF) {
                StaffQuality staff = quality.staff();
                ctx.getSource().sendSuccess(() -> Component.literal("")
                        .append(held.getHoverName())
                        .append(Component.literal(" → "))
                        .append(quality.tier().displayName())
                        .append(Component.literal(" " + quality.score() + " 分（法器）")), false);
                ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                        "  档位上限 %d ｜ 工艺浮动 %.0f%% ｜ 落档 %d-%d",
                        staff.tierCap(), staff.craft() * 100.0D,
                        quality.tier().min(), quality.tier().max())), false);
                handled++;
                continue;
            }

            QualityScore score = quality.weapon();
            ctx.getSource().sendSuccess(() -> Component.literal("")
                    .append(held.getHoverName())
                    .append(Component.literal(" → "))
                    .append(quality.tier().displayName())
                    .append(Component.literal(" " + quality.score() + " 分")), false);
            ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                    "  伤害 %.2f×12 = %.1f ｜ 攻速 %.2f×8 = %.1f",
                    score.attackDamage(), score.damageScore(),
                    score.attackSpeed(), score.speedScore())), false);
            ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                    "  合计 %.1f - 空手基准 %.0f = %d（原始 %.1f）",
                    score.rawTotal(), QualityScore.BASELINE, score.total(), score.rawTotal())), false);
            ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                    "  耐久 %d×0.5 = %.1f ｜ 特性 %d×25 = %.1f ｜ 材质 %d×10 = %.1f",
                    score.durability(), score.durabilityScore(),
                    score.traits(), score.traitScore(),
                    score.material(), score.materialScore())), false);
            handled++;
        }
        return handled;
    }

    private static ServerPlayer self(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return ctx.getSource().getPlayerOrException();
    }

    // ------------------------------------------------------------ 输出
    private static int status(CommandContext<CommandSourceStack> ctx, ServerPlayer player) {
        String text = String.format(
                "§b%s§r  MP §f%s/%s§r  理智 §f%s%%§r  锁定 §f%s§r  怪物态 §f%s§r  转化中 §f%s§r  冷却 §f%s§r",
                player.getScoreboardName(),
                fmt(PlayerStats.mana(player)),
                fmt(PlayerStats.maxMana(player)),
                fmt(PlayerStats.sanity(player)),
                PlayerStats.isLocked(player) ? "是" : "否",
                MonsterSystem.isMonster(player) ? "是" : "否",
                MonsterSystem.isPending(player) ? "是" : "否",
                MonsterSystem.isOnCooldown(player) ? "是" : "否");
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int reportMana(CommandContext<CommandSourceStack> ctx, ServerPlayer player) {
        String text = String.format("§b%s§r  MP §f%s/%s§r",
                player.getScoreboardName(),
                fmt(PlayerStats.mana(player)),
                fmt(PlayerStats.maxMana(player)));
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int reportSanity(CommandContext<CommandSourceStack> ctx, ServerPlayer player) {
        String text = String.format("§b%s§r  理智 §f%s%%§r  锁定 §f%s§r  怪物态 §f%s§r",
                player.getScoreboardName(),
                fmt(PlayerStats.sanity(player)),
                PlayerStats.isLocked(player) ? "是" : "否",
                MonsterSystem.isMonster(player) ? "是" : "否");
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int setPreview(CommandContext<CommandSourceStack> ctx, ServerPlayer player, boolean enabled) {
        player.setData(EWAttachments.OVERLAY_PREVIEW, enabled);
        player.syncData(EWAttachments.OVERLAY_PREVIEW);
        ctx.getSource().sendSuccess(
                () -> Component.literal("压暗层预览：" + (enabled ? "开" : "关")), false);
        return 1;
    }

    private static int setActionbar(CommandContext<CommandSourceStack> ctx, boolean enabled) {
        try {
            EWConfig.DEBUG_ACTIONBAR.set(enabled);
            EWConfig.SPEC.save();
            ctx.getSource().sendSuccess(
                    () -> Component.literal("调试动作栏：" + (enabled ? "开" : "关")), false);
            return 1;
        } catch (Exception e) {
            ctx.getSource().sendFailure(Component.literal("配置尚未加载，无法修改：" + e.getMessage()));
            return 0;
        }
    }

    private static int showConfig(CommandContext<CommandSourceStack> ctx) {
        String text = String.join("\n",
                "§6=== EW 关键配置 ===",
                String.format("mana.baseMax = %s", EWConfig.MANA_BASE_MAX.get()),
                String.format("mana.regenPercentPerGameHour = %s", EWConfig.MANA_REGEN_PERCENT_PER_HOUR.get()),
                String.format("mana.respawnPercent = %s", EWConfig.MANA_RESPAWN_PERCENT.get()),
                String.format("mana.overdraftSanityPerManaPercent = %s",
                        EWConfig.OVERDRAFT_SANITY_PER_MANA_PERCENT.get()),
                String.format("sanity.regenAbove = %s / regenPerGameHour = %s",
                        EWConfig.SANITY_REGEN_ABOVE.get(), EWConfig.SANITY_REGEN_PER_HOUR.get()),
                String.format("sanity.lockBelow = %s (enabled=%s)",
                        EWConfig.SANITY_LOCK_BELOW.get(), EWConfig.SANITY_LOCK_ENABLED.get()),
                String.format("sanity.deathPenalty = %s (percent=%s, floor=%s)",
                        EWConfig.SANITY_DEATH_PENALTY.get(),
                        EWConfig.SANITY_DEATH_PENALTY_PERCENT.get(),
                        EWConfig.SANITY_DEATH_FLOOR.get()),
                String.format("sanity.decayBelow = %s / decayPerSecond = %s",
                        EWConfig.SANITY_DECAY_BELOW.get(), EWConfig.SANITY_DECAY_PER_SECOND.get()),
                String.format("monster.enabled = %s / attack=%s / speed=%s",
                        EWConfig.MONSTER_ENABLED.get(),
                        EWConfig.MONSTER_ATTACK_MULTIPLIER.get(),
                        EWConfig.MONSTER_SPEED_MULTIPLIER.get()),
                String.format("debug.actionbar = %s", EWConfig.DEBUG_ACTIONBAR.get()));
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static String fmt(double value) {
        return String.format("%.2f", value);
    }

    private EWCommands() {
    }
}
