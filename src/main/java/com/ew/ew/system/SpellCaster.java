package com.ew.ew.system;

import com.ew.ew.spell.CastRules;
import com.ew.ew.spell.CastQueue;
import com.ew.ew.spell.Volley;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.ew.ew.EWMod;
import com.ew.ew.config.EWConfig;
import com.ew.ew.entity.SpellBolt;
import com.ew.ew.item.SpellStaffItem;
import com.ew.ew.net.CastFeedbackPayload;
import com.ew.ew.net.CastSpellPayload;
import com.ew.ew.player.PlayerStats;
import com.ew.ew.registry.EWAttachments;
import com.ew.ew.spell.RuneSchedule;
import com.ew.ew.spell.SpellCost;
import com.ew.ew.spell.SpellDef;
import com.ew.ew.spell.Sigil;
import com.ew.ew.spell.SpellTier;
import com.ew.ew.spell.Spells;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 服务端施法管线：**唯一**决定一次施法是否成立的地方。
 *
 * <p>客户端发来的只有「构式 id + 档位 + 要不要透支」，其余全部在这里重新算：
 * 有没有持杖、档位在不在区间内、超没超上限、冷却好没好、蓝够不够。
 * 任何一条不满足就回一个失败原因 —— 不回报细节，免得给作弊器当探针。
 *
 * <p>时序：
 * <pre>
 * 请求 -> 校验 -> 扣蓝扣理智 -> 排队（castTime 前摇）-> 结算 -> 表现
 *                     ^                              |
 *                     +---- 被打断则全额退还 --------+
 * </pre>
 * 前摇期间扣了钱但还没出效果，所以被打断必须退还，否则「前摇」就变成了纯粹的惩罚。
 */
@EventBusSubscriber(modid = EWMod.MODID)
public final class SpellCaster {

    /** 每个玩家的冷却表：UUID -> { 构式 id -> 解禁时刻 }。 */
    private static final Map<UUID, Map<String, Long>> COOLDOWNS = new HashMap<>();

    /** 前摇中的施法：UUID -> 待结算。 */
    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    /** 连发剩下的子弹：一颗一颗按 tick 打出去。 */
    private static final List<DeferredBolt> DEFERRED = new ArrayList<>();

    /** 前摇期间逐 tick 付款，释放时固定透支授权。 */
    private static final class Pending {
        final SpellDef def;
        final SpellTier tier;
        final long readyTick;
        final int runeId;
        final double perTickMana;
        final long startTick;
        final boolean allowOverdraft;
        double manaPaid;
        double sanityPaid;

        Pending(SpellDef def, SpellTier tier, long readyTick, int runeId, double perTickMana, long startTick, boolean allowOverdraft) {
            this.startTick = startTick;
            this.allowOverdraft = allowOverdraft;
            this.def = def;
            this.tier = tier;
            this.readyTick = readyTick;
            this.runeId = runeId;
            this.perTickMana = perTickMana;
        }
    }

    /** 连发里还没打出去的一颗。 */
    /**
     * 延迟修正：整发法术推后出手。
     *
     * <p>和 {@link DeferredBolt} 的区别：那边是「连发的第 N 颗」，
     * 这边是「整发法术还没开始」。两者都用 tick 到期触发。
     */
    private record DelayedCast(ServerPlayer caster, SpellDef def, SpellTier tier) {
    }

    /** 等着到点出手的法术。 */
    private static final CastQueue<DelayedCast> DELAYED = new CastQueue<>();

    private record DeferredBolt(ServerPlayer caster, SpellDef def, SpellTier tier, long readyTick,
                                boolean first, double angle) {
    }

    // ================================================================ 入口

    public static void cast(ServerPlayer player, CastSpellPayload payload) {
        if (!EWConfig.safe(EWConfig.CAST_ENABLED)) {
            return;
        }
        if (player.getData(EWAttachments.MONSTER) || player.getData(EWAttachments.MONSTER_PENDING)) {
            return;
        }
        if (PENDING.containsKey(player.getUUID())) {
            // 前摇还没结束。以前这里是静默 return——玩家点了没反应，完全不知道原因。
            Pending running = PENDING.get(player.getUUID());
            long nowTick = player.level().getGameTime();
            reject(player, payload.spellId(), CastFeedbackPayload.Result.BUSY,
                    (int) Math.max(0L, running.readyTick - nowTick));
            return;
        }

        ItemStack held = player.getMainHandItem();
        SpellStaffItem staff = held.getItem() instanceof SpellStaffItem s ? s : null;
        if (staff == null && EWConfig.safe(EWConfig.CAST_REQUIRE_STAFF)) {
            return;
        }

        SpellDef def = com.ew.ew.spell.Grimoire.resolve(player, payload.spellId());
        if (def == null) {
            reject(player, payload.spellId(), CastFeedbackPayload.Result.INVALID, 0);
            return;
        }
        int tierIndex = Mth.clamp(payload.tier(), 0, SpellTier.count() - 1);
        // 调试：强制档位（快捷施法永远走最低档，测高档法阵要靠这个）
        int forced = com.ew.ew.config.EWConfig.safe(com.ew.ew.config.EWConfig.DEBUG_FORCED_TIER);
        if (forced >= 0) {
            tierIndex = Mth.clamp(forced, 0, SpellTier.count() - 1);
        }
        if (!def.allowsTier(tierIndex) || tierIndex > EWConfig.safe(EWConfig.CAST_TIER_MAX)) {
            reject(player, def.id(), CastFeedbackPayload.Result.INVALID, 0);
            return;
        }
        if (staff != null && tierIndex > staff.tierCap()) {
            reject(player, def.id(), CastFeedbackPayload.Result.INVALID, 0);
            return;
        }

        long now = player.level().getGameTime();
        long cooldownEnd = cooldown(player, def);
        if (cooldownEnd > now) {
            reject(player, def.id(), CastFeedbackPayload.Result.COOLDOWN, (int) (cooldownEnd - now));
            return;
        }

        SpellTier tier = SpellTier.byIndex(tierIndex);

        // ---- 黑档定价：**100% 蓝量 + 10 点理智**，不看构式基础蓝耗。
        // 原来的数值（6.0 × 17 = 102）超过了蓝量上限 100，等于永远放不出来；
        // 而这个档位本身已经够贵（60 秒站桩），用"清空蓝条"计价更干净也更有仪式感。
        double maxMana = PlayerStats.maxMana(player);
        double cost = SpellCost.castMana(def, tier, maxMana);
        double sanitySpent = SpellCost.castSanity(def, tier);
        double loss = SpellCost.overdraft(cost - PlayerStats.mana(player), maxMana);
        String mode = EWConfig.safe(EWConfig.CAST_OVERDRAFT_MODE);
        boolean allowOverdraft = CastRules.allows(mode, payload.overdraft());
        double sanity = PlayerStats.sanity(player);
        String failure = CastRules.paymentFailure(mode, payload.overdraft(), sanitySpent, sanity, loss,
                SpellCost.payable(sanity - sanitySpent, loss));
        if (failure != null) {
            // No cooldown on payment failure. Send both translated messages from the same decision.
            Component reason = Component.translatable(failure);
            player.sendOverlayMessage(reason);
            player.sendSystemMessage(reason.copy().withStyle(net.minecraft.ChatFormatting.RED));
            return;
        }
        if (sanitySpent > 0.0D) PlayerStats.addSanity(player, -sanitySpent);

        // 前摇 = 该档位法阵的绘制时间（0.5 / 1 / 3 / 10 / 20 / 30 / 60 秒）。
        // 「法阵画多久，前摇就多久」——玩家看到画到哪，就知道还要等多久。
        // 不叠加 def.castTimeTicks()：否则每一档都比标称多一截，档位表就不准了。
        double scale = com.ew.ew.config.EWConfig.safe(com.ew.ew.config.EWConfig.DEBUG_CAST_TIME_SCALE);
        int castTime = Math.max(1, (int) Math.round(RuneSchedule.castTicks(tier.ordinal()) * scale));
        castTime = SpellCost.castTime(def, castTime);

        long total = def.cooldownTicks() + castTime;
        setCooldown(player, def, now + total);
        // 法阵从**前摇开始**就画，绘制进度跟着前摇走
        EWSounds.play(player.level(),player.position(),EWSounds.DRAW,0.85F+0.07F*tier.ordinal());
        int runeId = RuneFx.beginCast(player, def, tier, castTime);
        Pending pending = new Pending(def, tier, now + castTime, runeId, cost / castTime, now, allowOverdraft);
        pending.sanityPaid = sanitySpent;
        PENDING.put(player.getUUID(), pending);

        PacketDistributor.sendToPlayer(player,
                new CastFeedbackPayload(def.id(), CastFeedbackPayload.Result.OK.id(),
                        (int) (cooldown(player, def) - now)));

        if (EWConfig.safe(EWConfig.DEBUG_LOG)) {
            EWMod.LOGGER.info("[EW] {} 施法 {} 档位={} 蓝耗={} 理智={} 前摇={}",
                    player.getScoreboardName(), def.id(), tier.id(),
                    fmt(cost), fmt(sanitySpent), castTime);
        }
    }

    // ================================================================ 前摇、连发与打断

    private static boolean active(MinecraftServer server, ServerPlayer p) {
        return p != null && server.getPlayerList().getPlayer(p.getUUID()) == p && p.isAlive()
                && !p.getData(EWAttachments.MONSTER) && !p.getData(EWAttachments.MONSTER_PENDING);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long now = server.overworld().getGameTime();

        DELAYED.tick(now, cast -> {
            ServerPlayer caster = cast.caster();
            if (active(server, caster)) {
                execute(caster, cast.def(), cast.tier());
            }
        });

        if (!PENDING.isEmpty()) {
            // During execute(), damage may synchronously interrupt another pending caster.
            for (UUID id : List.copyOf(PENDING.keySet())) {
                Pending pending = PENDING.get(id);
                if (pending == null) continue;
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (!active(server, player)) {
                    PENDING.remove(id);
                    if (player != null) RuneFx.freeze(player, pending.runeId);
                    continue;
                }

                // 蓝量跟着施法进度**逐 tick 线性扣除**；扣不出来就崩碎
                if (now <= pending.startTick) continue;
                if (!tickDrain(player, pending)) {
                    // 蓝不够导致的失效：**把已经扣掉的蓝还回去**。
                    // 玩家没有获得任何效果，不该为一次失败的仪式付费；
                    // 理智不退——那是「尝试的代价」，和蓝量性质不同。
                    double refund = pending.manaPaid;
                    if (refund > 0.0D) {
                        PlayerStats.addMana(player, refund);
                        pending.manaPaid = 0.0D;
                    }
                    if (EWConfig.safe(EWConfig.DEBUG_LOG)) {
                        EWMod.LOGGER.info("[EW] 蓝量耗尽，法阵崩碎：{} 档位={} 退还蓝={} 理智={}",
                                pending.def.id(), pending.tier.id(),
                                fmt(refund), fmt(pending.sanityPaid));
                    }
                    PENDING.remove(id);
                    RuneFx.shatter(player, pending.runeId);
                    EWSounds.play(player.level(), player.position(), EWSounds.SHATTER_BLACK);
                    reject(player, pending.def.id(), CastFeedbackPayload.Result.INSUFFICIENT,
                            (int) Math.max(0L, pending.readyTick - now));
                    continue;
                }

                if (now < pending.readyTick) {
                    continue;
                }
                PENDING.remove(id);
                int delay = pending.def.has(SpellDef.Modifier.DELAY) ? SpellCost.DELAY_TICKS : 0;
                DELAYED.release(now, delay, new DelayedCast(player, pending.def, pending.tier),
                        cast -> execute(cast.caster(), cast.def(), cast.tier()));
                RuneFx.complete(player, pending.runeId);
            }
        }

        RuneFx.tick();

        if (!DEFERRED.isEmpty()) {
            Iterator<DeferredBolt> iterator = DEFERRED.iterator();
            while (iterator.hasNext()) {
                DeferredBolt bolt = iterator.next();
                if (now < bolt.readyTick()) {
                    continue;
                }
                iterator.remove();
                if (active(server, bolt.caster())) {
                    fireOne(bolt.caster(), bolt.def(), bolt.tier(), bolt.first(), bolt.angle());
                }
            }
        }
    }

    @SubscribeEvent
    public static void stop(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        PENDING.clear();
        DEFERRED.clear();
        COOLDOWNS.clear();
        DELAYED.clear();
        RuneFx.clearAll();
        com.ew.ew.judge.JudgeEngine.clearEchoes();
    }

    // 授权在释放瞬间确定，前摇期间仍按实际剩余精神力逐 tick 结算。
    private static boolean tickDrain(ServerPlayer player, Pending pending) {
        double need = pending.perTickMana;
        double have = PlayerStats.mana(player);
        if (have >= need) {
            PlayerStats.setMana(player, have - need);
            pending.manaPaid += need;
            return true;
        }

        double sanityCost = SpellCost.overdraft(need - have, PlayerStats.maxMana(player));
        if (sanityCost > 0 && (!pending.allowOverdraft ||
                !SpellCost.payable(PlayerStats.sanity(player), sanityCost))) return false;
        PlayerStats.setMana(player, 0.0D);
        pending.manaPaid += have;
        pending.sanityPaid += sanityCost;
        PlayerStats.addSanity(player, -sanityCost);
        return true;
    }

    /** 前摇期间挨打：打断并全额退还。伤害照常结算，不替玩家挡刀。 */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!EWConfig.safe(EWConfig.CAST_INTERRUPT_ON_DAMAGE)) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        Pending pending = PENDING.remove(player.getUUID());
        if (pending == null) {
            return;
        }
        refund(player, pending);
        EWSounds.play(player.level(),player.position(),EWSounds.SHATTER_BLACK,1.35F);
        RuneFx.freeze(player, pending.runeId);
        reject(player, pending.def.id(), CastFeedbackPayload.Result.INTERRUPTED, 0);
    }

    private static void refund(ServerPlayer player, Pending pending) {
        PlayerStats.addMana(player, pending.manaPaid);
        if (pending.sanityPaid > 0.0D) {
            PlayerStats.addSanity(player, pending.sanityPaid);
        }
        // 打断不给冷却，否则「被打断」等于双重惩罚
        Map<String, Long> map = COOLDOWNS.get(player.getUUID());
        if (map != null) {
            map.remove(pending.def.id());
        }
    }

    // ================================================================ 结算

    private static void execute(ServerPlayer player, SpellDef def, SpellTier tier) {
        com.ew.ew.judge.JudgeEngine.onCast(player);
        switch (def.form()) {
            case PROJECTILE -> fireBolts(player, def, tier);
            case WAVE -> sweep(player, def, tier);
            case ARRAY -> burstArea(player, def, tier);
            case SELF -> applySelf(player, def, tier);
            case ENCHANT, SUMMON, AURA -> throw new IllegalStateException("Unregistered form " + def.form());
        }
        com.ew.ew.spell.Grimoire.practice(player,def);
        Tale.assist(player);
    }

    private static void fireBolts(ServerPlayer player, SpellDef def, SpellTier tier) {
        long now = player.level().getGameTime();
        for (Volley shot : Volley.plan(def)) {
            if (shot.delay() == 0) fireOne(player, def, tier, shot.first(), shot.angle());
            else DEFERRED.add(new DeferredBolt(player, def, tier, now + shot.delay(), false, shot.angle()));
        }
    }

    /**
     * 打出一颗弹丸，{@code spreadDeg} 是额外的水平偏转（分裂修正用）。
     */
    private static void fireOne(ServerPlayer player, SpellDef def, SpellTier tier,
                                boolean spawnRune, double spreadDeg) {
        ServerLevel level = player.level();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        if (spreadDeg != 0.0D) {
            look = look.yRot((float) Math.toRadians(spreadDeg)).normalize();
        }

        ItemStack visual = switch (def.element()) {
            case FIRE -> new ItemStack(Items.FIRE_CHARGE);
            case ICE -> new ItemStack(Items.BLUE_ICE);
            case HOLY -> new ItemStack(Items.GLOWSTONE_DUST);
            case SHADOW -> new ItemStack(Items.ENDER_PEARL);
            case THUNDER -> new ItemStack(Items.AMETHYST_SHARD);
            case NONE -> new ItemStack(Items.QUARTZ);
            default -> new ItemStack(Items.AMETHYST_SHARD);
        };

        SpellBolt bolt = new SpellBolt(level, player, visual);
        bolt.setPos(eye.x + look.x * 0.7D, eye.y + look.y * 0.7D - 0.1D, eye.z + look.z * 0.7D);
        int dur = SpellCost.duration(def);
        bolt.configure(SpellCost.damage(def, tier), SpellCost.knockback(def, tier),
                def.element() == SpellDef.Element.FIRE ? dur : 0,
                def.element() == SpellDef.Element.ICE ? dur : 0,
                def.has(SpellDef.Modifier.PIERCE) ? SpellCost.PIERCE_COUNT : 0,
                def.has(SpellDef.Modifier.HOMING),
                def.has(SpellDef.Modifier.LIFESTEAL) ? SpellCost.LIFESTEAL_RATIO : 0.0D);
        bolt.shoot(look.x, look.y, look.z, 1.6F, 0.4F);
        level.addFreshEntity(bolt);
        if (spawnRune) {
            // 法阵平面垂直于弹道：从法阵里射出去的意象
            RuneFx.projectileRune(level, bolt.position(), look, Sigil.tint(def.element()), tier, def, def.bolts());
        }
        if (spreadDeg == 0) EWSounds.play(level, player.position(), EWSounds.RELEASE_SMALL, 1.15F);
    }

    /** 波形态：从眼睛打一条线，线上所有活物都吃伤害 + 元素附加。 */
    private static void sweep(ServerPlayer player, SpellDef def, SpellTier tier) {
        ServerLevel level = player.level();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        double range = Math.min(def.range(), EWConfig.safe(EWConfig.CAST_MAX_RANGE));
        Vec3 end = eye.add(look.scale(range));

        HitResult block = level.clip(new ClipContext(
                eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (block.getType() != HitResult.Type.MISS) {
            end = block.getLocation();
        }

        float damage = SpellCost.damage(def, tier);
        double knockback = SpellCost.knockback(def, tier);
        int hits = 0;

        double width = SpellCost.radius(def);
        for (Entity entity : level.getEntities(player, new AABB(eye, end).inflate(Math.max(1.0D, width)),
                e -> e instanceof LivingEntity && e.isAlive())) {
            LivingEntity target = (LivingEntity) entity;
            if (distanceToSegment(eye, end, target.getBoundingBox().getCenter()) > target.getBbWidth() * 0.5D + width) {
                continue;
            }
            if (applyDamage(target, level, player, damage, def.has(SpellDef.Modifier.LIFESTEAL))) {
                target.push(look.x * knockback, 0.25D, look.z * knockback);
                target.hurtMarked = true;
                applyRider(target, def, player);
                hits++;
            }
        }

        beam(level, eye, end, Sigil.tint(def.element()),def.has(SpellDef.Modifier.AREA));
        if(hits>0) EWSounds.play(level,end,EWSounds.IMPACT_BELL);
        EWSounds.play(level, player.position(), EWSounds.IMPACT_LOW, 1.4F);

        if (EWConfig.safe(EWConfig.DEBUG_LOG)) {
            EWMod.LOGGER.info("[EW] 波形态命中 {} 个目标，伤害={}", hits, damage);
        }
    }

    /** 阵法形态：以自身为圆心的区域伤害 + 元素附加。 */
    private static void burstArea(ServerPlayer player, SpellDef def, SpellTier tier) {
        ServerLevel level = player.level();
        double radius = SpellCost.radius(def);
        float damage = SpellCost.damage(def, tier);

        AABB box = player.getBoundingBox().inflate(radius);
        int hits = 0;
        for (Entity entity : level.getEntities(player, box, e -> e instanceof LivingEntity && e.isAlive())) {
            LivingEntity target = (LivingEntity) entity;
            if (target.distanceTo(player) > radius) {
                continue;
            }
            if (applyDamage(target, level, player, damage, def.has(SpellDef.Modifier.LIFESTEAL))) {
                applyRider(target, def, player);
                hits++;
            }
        }

        DustParticleOptions dust = new DustParticleOptions(Sigil.tint(def.element()), 1.2F);
        int points = 64;
        for (int i = 0; i < points; i++) {
            double angle = Math.PI * 2.0D * i / points;
            double x = player.getX() + Math.cos(angle) * radius;
            double z = player.getZ() + Math.sin(angle) * radius;
            level.sendParticles(dust, x, player.getY() + 0.2D, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        }
        if(hits>0) EWSounds.play(level,player.position(),EWSounds.IMPACT_BELL);
        EWSounds.play(level, player.position(), EWSounds.RELEASE_BIG, 0.95F);

        if (EWConfig.safe(EWConfig.DEBUG_LOG)) {
            EWMod.LOGGER.info("[EW] 阵法命中 {} 个目标，半径={} 伤害={}", hits, radius, damage);
        }
    }

    /** 自身形态：护盾（吸收生命）。 */
    private static void applySelf(ServerPlayer player, SpellDef def, SpellTier tier) {
        float strength = SpellCost.damage(def, tier);
        int duration = Math.max(20, SpellCost.duration(def));
        int amplifier = Math.max(0, (int) Math.ceil(strength / 4.0D) - 1);
        player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, duration, amplifier), player);

        ServerLevel level = player.level();
        EWSounds.play(level, player.position(), EWSounds.DRAW_CHIME, 1.1F);
        DustParticleOptions dust = new DustParticleOptions(Sigil.tint(def.element()), 1.1F);
        level.sendParticles(dust, player.getX(), player.getY() + 1.0D, player.getZ(), 24, 0.4D, 0.8D, 0.4D, 0.02D);

        if (EWConfig.safe(EWConfig.DEBUG_LOG)) {
            EWMod.LOGGER.info("[EW] 自身形态：护盾强度={} 等级={} 持续={}", strength, amplifier, duration);
        }
    }

    /** 结算一次法术伤害；带吸血修正时按伤害比例回血。 */
    private static boolean applyDamage(LivingEntity target, ServerLevel level, ServerPlayer caster,
                                       float damage, boolean lifesteal) {
        boolean hit = damage > 0.0F
                && target.hurtServer(level, level.damageSources().indirectMagic(caster, caster), damage);
        if (hit && lifesteal) {
            caster.heal(damage * (float) SpellCost.LIFESTEAL_RATIO);
        }
        return hit;
    }

    /** 雷的击退力度。 */
    private static final double THUNDER_PUSH = 0.85D;
    /** 影抽走的理智点数（只对玩家生效）。 */
    private static final double SHADOW_SANITY_DRAIN = 4.0D;
    /** 圣给的吸收点数与时长。 */
    private static final double HOLY_SHIELD_POINTS = 2.0D;
    private static final int HOLY_SHIELD_TICKS = 80;

    /**
     * 元素附加效果 —— 五种元素各自一件"顺手做的事"。
     *
     * <p>这是「加一个法术只选一个元素，不写一遍效果」的落点（见 {@link SpellDef} 的注释）。
     *
     * <table border="1">
     *   <tr><th>元素</th><th>附加</th><th>依赖 duration</th></tr>
     *   <tr><td>无</td><td>纯伤害，什么都不加</td><td>—</td></tr>
     *   <tr><td>火</td><td>点燃</td><td>是（点燃时长）</td></tr>
     *   <tr><td>冰</td><td>减速 II</td><td>是（减速时长）</td></tr>
     *   <tr><td>雷</td><td>击退 + 短暂麻痹</td><td>否（固定 20 tick）</td></tr>
     *   <tr><td>影</td><td>抽目标理智；对生物改挂虚弱</td><td>否</td></tr>
     *   <tr><td>圣</td><td>给自己一层吸收</td><td>否</td></tr>
     * </table>
     *
     * <p>注意「影」对生物的处理：理智是玩家专属资源，对僵尸抽理智等于没效果。
     * 所以这里退化成**虚弱**——保证任何元素在任何目标上都不是空的。
     */
    private static void applyRider(LivingEntity target, SpellDef def, ServerPlayer caster) {
        int duration = SpellCost.duration(def);
        switch (def.element()) {
            case FIRE -> {
                if (duration > 0) {
                    target.igniteForTicks(duration);
                }
            }
            case ICE -> {
                if (duration > 0) {
                    target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, duration, 1), caster);
                }
            }
            case THUNDER -> {
                Vec3 push = target.position().subtract(caster.position());
                if (push.lengthSqr() > 1.0E-4D) {
                    push = push.normalize().scale(THUNDER_PUSH);
                    target.push(push.x, 0.32D, push.z);
                    target.hurtMarked = true;
                }
                target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 20, 4), caster);
            }
            case SHADOW -> {
                if (target instanceof ServerPlayer victim) {
                    // PvP：直接抽理智
                    PlayerStats.addSanity(victim, -SHADOW_SANITY_DRAIN);
                } else {
                    // PvE：生物没有理智，换成虚弱，保证元素不空转
                    target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,
                            Math.max(60, duration), 0), caster);
                }
            }
            case HOLY -> caster.addEffect(new MobEffectInstance(MobEffects.ABSORPTION,
                    HOLY_SHIELD_TICKS, (int) Math.max(0.0D, HOLY_SHIELD_POINTS / 2.0D - 1.0D)));
            default -> {
                // NONE：纯伤害，不加东西
            }
        }
    }

    private static void beam(ServerLevel level, Vec3 start, Vec3 end, int color,boolean wide) {
        DustParticleOptions dust = new DustParticleOptions(color, 1.1F);
        double length = start.distanceTo(end);
        Vec3 direction = end.subtract(start).normalize();
        Vec3 side=direction.cross(Math.abs(direction.y)>0.98?new Vec3(1,0,0):new Vec3(0,1,0)).normalize();
        Vec3 up=side.cross(direction);
        for (double d = 0.7D; d <= length; d += 0.7D) {
            double width=Math.min(1,d/3)*(wide?0.42:0.2);
            Vec3 p = start.add(direction.scale(d)).add(side.scale(width*Math.sin(d*1.8)))
                    .add(up.scale(width*Math.cos(d*1.8)));
            level.sendParticles(dust, p.x, p.y, p.z, 1, 0.02D, 0.02D, 0.02D, 0.0D);
        }
        level.sendParticles(dust, end.x, end.y, end.z, 14, 0.25D, 0.25D, 0.25D, 0.05D);
    }

    /** 点到线段的最短距离。 */
    private static double distanceToSegment(Vec3 start, Vec3 end, Vec3 point) {
        Vec3 ab = end.subtract(start);
        double lengthSqr = ab.lengthSqr();
        if (lengthSqr < 1.0E-8D) {
            return point.distanceTo(start);
        }
        double t = Mth.clamp(point.subtract(start).dot(ab) / lengthSqr, 0.0D, 1.0D);
        return point.distanceTo(start.add(ab.scale(t)));
    }

    // ================================================================ 杂项

    private static void reject(ServerPlayer player, String spellId, CastFeedbackPayload.Result result, int cooldown) {
        PacketDistributor.sendToPlayer(player, new CastFeedbackPayload(spellId, result.id(), cooldown));
    }

    private static long cooldown(ServerPlayer player, SpellDef def) {
        Map<String, Long> map = COOLDOWNS.get(player.getUUID());
        return map == null ? 0L : map.getOrDefault(def.id(), 0L);
    }

    private static void setCooldown(ServerPlayer player, SpellDef def, long until) {
        COOLDOWNS.computeIfAbsent(player.getUUID(), key -> new HashMap<>()).put(def.id(), until);
    }

    public static void forget(ServerPlayer player) {
        UUID id = player.getUUID();
        COOLDOWNS.remove(id);
        clearInFlight(player);
    }
    public static void clearInFlight(ServerPlayer player) {
        UUID id=player.getUUID();
        Pending pending = PENDING.remove(id);
        if (pending != null) RuneFx.freeze(player, pending.runeId);
        DEFERRED.removeIf(bolt -> bolt.caster().getUUID().equals(id));
        DELAYED.removeIf(cast -> cast.caster().getUUID().equals(id));
        com.ew.ew.judge.JudgeEngine.clearEcho(id);
        RuneFx.clear(player);
    }

    public static net.minecraft.nbt.CompoundTag saveCooldowns(ServerPlayer p) {
        var tag=new net.minecraft.nbt.CompoundTag();
        long now=p.level().getGameTime();
        COOLDOWNS.getOrDefault(p.getUUID(),Map.of()).forEach((id,end)->{
            if(end>now) tag.putLong(id,end);
        });
        return tag;
    }

    public static void restoreCooldowns(ServerPlayer p,net.minecraft.nbt.CompoundTag tag) {
        long now=p.level().getGameTime();
        for(String id:tag.keySet()){
            long end=tag.getLongOr(id,0);
            if(end<=now) continue;
            COOLDOWNS.computeIfAbsent(p.getUUID(), k->new HashMap<>()).put(id,end);
            reject(p,id,CastFeedbackPayload.Result.COOLDOWN,(int)(end-now));
        }
    }

    public static void resetCooldown(ServerPlayer player) {
        var spells = COOLDOWNS.remove(player.getUUID());
        if (spells == null) return;
        for (String id : spells.keySet()) {
            PacketDistributor.sendToPlayer(player, new CastFeedbackPayload(id,
                    CastFeedbackPayload.Result.COOLDOWN.id(), 0));
        }
    }

    private static String fmt(double value) {
        return String.format("%.2f", value);
    }

    private SpellCaster() {
    }
}
