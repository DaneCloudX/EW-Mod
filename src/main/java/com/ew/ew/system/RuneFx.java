package com.ew.ew.system;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.ew.ew.config.EWConfig;
import com.ew.ew.net.RunePayload;
import com.ew.ew.net.RuneUpdatePayload;
import com.ew.ew.spell.SpellDef;
import com.ew.ew.spell.Sigil;
import com.ew.ew.spell.SpellTier;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 法阵的服务端侧：决定「什么时候开始画、什么时候画完、什么时候被掐断」。
 *
 * <p>三个时机：
 * <ol>
 *   <li>{@link #beginCast} —— 前摇开始，下发 DRAWING，绘制时长跟施法前摇绑定</li>
 *   <li>{@link #complete} —— 施法真正结算，下发 COMPLETE</li>
 *   <li>{@link #freeze} —— 前摇期间被打断，下发 FROZEN，客户端就地停笔</li>
 * </ol>
 *
 * <p>所有几何绘制都在客户端，这里只发状态；粒子只是点缀。
 */
public final class RuneFx {

    private static final Vec3 UP = new Vec3(0.0D, 1.0D, 0.0D);

    /** 发出去的法阵半径。 */
    private static final float GROUND_RADIUS = 1.35F;
    private static final float IMPACT_RADIUS = 0.42F;

    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);

    private static final List<Active> PARTICLE_RINGS = new ArrayList<>();

    private RuneFx() {
    }

    // ================================================================ 生命周期

    /**
     * 前摇开始：在脚下画法阵，绘制时长跟施法前摇绑定。
     *
     * @return 本次法阵的编号，后续 complete/freeze 要用
     */
    public static int beginCast(ServerPlayer player, SpellDef def, SpellTier tier, int castTimeTicks) {
        int runeId = NEXT_ID.getAndIncrement();
        if (!EWConfig.safe(EWConfig.FX_RUNE_ENABLED)) {
            return runeId;
        }
        ServerLevel level = player.level();
        Vec3 at = new Vec3(player.getX(), groundY(player) + 0.02D, player.getZ());

        // 绘制时长 = 整个前摇：画完的那一刻正好是施法触发的那一刻
        int drawMs = Math.max(1, castTimeTicks * 50);
        int lifeMs = drawMs + 1400;

        send(runeId, level, at, UP, Sigil.encode(def), GROUND_RADIUS, lifeMs, drawMs,
                RunePayload.KIND_GROUND, tier.ordinal(), def.element().ordinal(),
                RunePayload.STATE_DRAWING);

        // 粒子只做点缀：脚下一圈细火星，别和线框抢戏
        PARTICLE_RINGS.add(new Active(player.getUUID(), level, at, Sigil.tint(def.element()), 10, 1.0D, scaled(14)));
        return runeId;
    }

    /** 施法结算：法阵画完，转入收尾。 */
    public static void complete(ServerPlayer player, int runeId) {
        if (!EWConfig.safe(EWConfig.FX_RUNE_ENABLED)) {
            return;
        }
        sendUpdate(player.level(), player.position(), runeId, RunePayload.STATE_COMPLETE);
    }

    /** 前摇被打断：法阵停在当前进度。 */
    public static void freeze(ServerPlayer player, int runeId) {
        if (!EWConfig.safe(EWConfig.FX_RUNE_ENABLED)) {
            return;
        }
        sendUpdate(player.level(), player.position(), runeId, RunePayload.STATE_FROZEN);
    }

    /**
     * 投掷物出手点：法阵平面**垂直于弹道**。
     *
     * <p>只在连发的第一颗发一次——后面几颗会重新取当前朝向，法阵不该跟着跳。
     *
     * @param bolts 本次连发颗数，用来算法阵要活多久（整轮连发期间都得在）
     */
    public static void projectileRune(ServerLevel level, Vec3 origin, Vec3 direction, int color,
                                      SpellTier tier, SpellDef def, int bolts) {
        if (!EWConfig.safe(EWConfig.FX_RUNE_ENABLED)) {
            return;
        }
        Vec3 normal = direction.lengthSqr() < 1.0E-6D ? UP : direction.normalize();
        int lifeMs = Math.max(520, bolts * 2 * 50 + 320);

        send(NEXT_ID.getAndIncrement(), level, origin, normal, Sigil.encode(def), IMPACT_RADIUS, lifeMs, 140,
                RunePayload.KIND_IMPACT, tier.ordinal(), def.element().ordinal(),
                RunePayload.STATE_DRAWING);

        DustParticleOptions dust = new DustParticleOptions(color, 0.9F);
        level.sendParticles(dust, origin.x, origin.y, origin.z, 4, 0.08D, 0.08D, 0.08D, 0.02D);
    }

    // ================================================================ 网络

    private static void send(int runeId, ServerLevel level, Vec3 pos, Vec3 normal, int style,
                             float radius, int lifeMs, int drawMs, int kind, int tier,
                             int element, int state) {
        PacketDistributor.sendToPlayersNear(level, null, pos.x, pos.y, pos.z, 64.0D,
                new RunePayload(runeId, pos, normal, style, radius, lifeMs, drawMs,
                        kind, tier, element, state));
    }

    private static void sendUpdate(ServerLevel level, Vec3 around, int runeId, int state) {
        PacketDistributor.sendToPlayersNear(level, null, around.x, around.y, around.z, 64.0D,
                new RuneUpdatePayload(runeId, state));
    }

    /** 法阵崩碎：通知客户端冻结并快速淡出。资源不退——这是失败，不是打断。 */
    public static void shatter(ServerPlayer player, int runeId) {
        sendUpdate(player.level(), player.position(), runeId, RunePayload.STATE_SHATTERED);
    }

    // ================================================================ 粒子点缀

    public static void tick() {
        if (PARTICLE_RINGS.isEmpty()) {
            return;
        }
        Iterator<Active> iterator = PARTICLE_RINGS.iterator();
        while (iterator.hasNext()) {
            Active ring = iterator.next();
            ring.age++;
            if (ring.age > ring.life) {
                iterator.remove();
                continue;
            }
            if (ring.age % 2 == 0) {
                emit(ring);
            }
        }
    }

    private static void emit(Active ring) {
        double t = ring.age / (double) ring.life;
        double radius = ring.radius * (0.85D + 0.5D * t);
        int points = Math.max(6, (int) Math.round(ring.points * (1.0D - 0.5D * t)));
        DustParticleOptions dust = new DustParticleOptions(ring.color, 1.25F);
        for (int i = 0; i < points; i++) {
            double angle = Math.PI * 2.0D * i / points;
            double x = ring.center.x + Math.cos(angle) * radius;
            double z = ring.center.z + Math.sin(angle) * radius;
            ring.level.sendParticles(dust, x, ring.center.y, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        }
    }

    /** 一圈正在播放的粒子环。 */
    private static final class Active {
        final java.util.UUID owner;
        final ServerLevel level;
        final Vec3 center;
        final int color;
        final int life;
        final double radius;
        final int points;
        int age;

        Active(java.util.UUID owner, ServerLevel level, Vec3 center, int color, int life, double radius, int points) {
            this.owner = owner;
            this.level = level;
            this.center = center;
            this.color = color;
            this.life = life;
            this.radius = radius;
            this.points = points;
        }
    }

    // ================================================================ 工具

    /**
     * 从头顶向下探真实地面高度。
     *
     * <p>直接信 {@code getY()} 会在台阶/半砖上把法阵贴进地板里。
     */
    private static double groundY(ServerPlayer player) {
        ServerLevel level = player.level();
        Vec3 start = new Vec3(player.getX(), player.getY() + 1.5D, player.getZ());
        Vec3 end = new Vec3(player.getX(), player.getY() - 2.0D, player.getZ());
        var hit = level.clip(new ClipContext(start, end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.MISS) {
            return player.getY();
        }
        return hit.getLocation().y;
    }

    private static int scaled(int base) {
        double density = EWConfig.safe(EWConfig.FX_RUNE_DENSITY);
        return Math.max(6, (int) Math.round(base * density));
    }

    public static void clear(ServerPlayer player) {
        PARTICLE_RINGS.removeIf(ring -> ring.owner.equals(player.getUUID()));
    }

    public static void clearAll() { PARTICLE_RINGS.clear(); }
}
