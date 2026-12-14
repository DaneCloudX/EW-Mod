package com.ew.ew.client;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.ew.ew.EWMod;
import com.ew.ew.config.EWConfig;
import com.ew.ew.registry.EWAttachments;
import com.ew.ew.system.MonsterTargets;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 怪物态的客户端"身体控制"：平滑转身、锁定准星、走到停步距离、撞墙跳、绕障、挥右手。
 *
 * <p>没有寻路，所以用三层兜底来避免「卡在树后面一辈子」：
 * 撞墙先跳 → 还不动就侧移绕 → 3 秒还没靠近就放弃这个目标，换个近的。
 */
public final class MonsterSteering {

    /** -Dew.log.ai=true 时每秒打一行诊断（散步卡住时看这个）。 */
    private static final boolean DEBUG = Boolean.getBoolean("ew.log.ai");

    /** 目标粘性：避免每 tick 重选导致左右摇摆。 */
    private static LivingEntity cachedTarget;
    private static int retargetCooldown;

    /** 上一 tick 是否在挥手：用来抓「刚开始挥」那一帧，把本地攻击蓄力清零。 */
    private static boolean wasSwinging;

    private static BotInput.Mode lastMode = BotInput.Mode.STOP;

    // ---- 卡住检测 ----
    /** 被判定为「够不着」的目标，暂时不再选它。 */
    private static final Map<UUID, Long> IGNORED_UNTIL = new HashMap<>();
    private static double lastDistance = Double.MAX_VALUE;
    private static int stuckTicks;
    private static int strafeSign = 1;

    public static void tick(LocalPlayer player) {
        if (!player.getData(EWAttachments.MONSTER)) {
            release();
            return;
        }

        long now = player.tickCount;
        IGNORED_UNTIL.entrySet().removeIf(entry -> entry.getValue() <= now);

        LivingEntity target = pickTarget(player, now);
        if (target == null) {
            setMode(BotInput.Mode.STOP);
            BotInput.setStrafe(0.0F);

            debug(player, null, 0.0D);
            return;
        }

        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        double stopDistance = EWConfig.safe(EWConfig.MONSTER_STOP_DISTANCE);
        float turn = EWConfig.safe(EWConfig.MONSTER_TURN_RATE).floatValue();

        // ---- 朝向：平滑转到目标，俯仰一起对准（准星锁在生物身上） ----
        if (horizontal > 1.0E-4D) {
            float targetYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
            float yaw = turn == 0.0F ? targetYaw : approach(player.getYRot(), targetYaw, turn);
            player.setYRot(yaw);
            player.yHeadRot = yaw;
            player.yBodyRot = yaw;
        }

        double targetEye = target.getY() + target.getBbHeight() * 0.5D;
        double playerEye = player.getY() + player.getEyeHeight();
        float targetPitch = horizontal < 1.0E-4D
                ? player.getXRot()
                : (float) -Math.toDegrees(Math.atan2(targetEye - playerEye, horizontal));
        float pitch = turn == 0.0F ? targetPitch : approach(player.getXRot(), targetPitch, turn);
        player.setXRot(Mth.clamp(pitch, -90.0F, 90.0F));

        // ---- 卡住检测 ----
        updateStuck(player, target, horizontal, now);

        // ---- 移动 ----
        boolean far = horizontal > stopDistance;
        if (!far) {
            setMode(BotInput.Mode.STOP);
            BotInput.setStrafe(0.0F);
        } else if (stuckTicks >= 10) {
            // 贴墙了：侧移绕一下，同时继续往前
            setMode(BotInput.Mode.WALK);
            BotInput.setStrafe((float) (strafeSign * EWConfig.safe(EWConfig.AI_AVOID_STRAFE)));
        } else {
            setMode(horizontal > EWConfig.safe(EWConfig.AI_SPRINT_DISTANCE)
                    ? BotInput.Mode.SPRINT : BotInput.Mode.WALK);
            BotInput.setStrafe(0.0F);
        }

        // ---- 起跳 ----
        // 只在「要往前走」的时候跳，站住了就不跳（否则贴着目标原地蹦）。
        // 只跳「一格高、上面是空的」那种坎：撞两格墙还一直蹦会很难看，
        // 而且真上不去，交给下面的卡住检测去换目标。
        if (far && player.onGround() && canStepUp(player, dx, dz, horizontal)) {
            BotInput.requestJump(4);
        }

        // ---- 挥手动画：交给服务端广播，客户端只管把攻击指示条对齐 ----
        // 客户端自己调 swing() 会发包，服务端收到后把攻击蓄力清零，
        // 结果就是 AI 永远蓄不满、永远出不了手（踩过这个坑）。
        // 现在服务端打完会正式 swing，客户端收到动画后把本地蓄力清零，
        // 准星上的攻击指示条就会跟着一涨一落。
        boolean swinging = player.swinging;
        if (swinging && !wasSwinging) {
            player.resetAttackStrengthTicker();
        }
        wasSwinging = swinging;

        debug(player, target, horizontal);
    }

    /**
     * 正前方是不是「一格高、能跳上去」的坎。
     *
     * <p>判法：把脚所在高度往前探 0.8 格 ——
     * <ul>
     *   <li>那一格有碰撞 → 有东西挡路；</li>
     *   <li>它上面一格**没有**碰撞 → 只有一格高，跳得上去；</li>
     *   <li>上面也有碰撞（两格墙、栅栏 1.5 高）→ 跳不上去，别浪费体力。</li>
     * </ul>
     * 这比「等撞墙了再跳」可靠：撞墙那一帧往往已经在原地磨了几 tick。
     */
    private static boolean canStepUp(LocalPlayer player, double dx, double dz, double horizontal) {
        if (horizontal < 1.0E-4D) {
            return false;
        }
        Level level = player.level();
        double aheadX = player.getX() + dx / horizontal * 0.8D;
        double aheadZ = player.getZ() + dz / horizontal * 0.8D;
        BlockPos feet = BlockPos.containing(aheadX, player.getY() + 0.1D, aheadZ);
        BlockState state = level.getBlockState(feet);
        if (state.getCollisionShape(level, feet).isEmpty()) {
            return false;
        }
        BlockPos head = feet.above();
        return level.getBlockState(head).getCollisionShape(level, head).isEmpty();
    }

    /** 距离长时间没有实质缩短 → 判为够不着，放弃这个目标。 */    private static void updateStuck(LocalPlayer player, LivingEntity target, double distance, long now) {
        boolean walking = lastMode != BotInput.Mode.STOP;
        if (!walking) {
            stuckTicks = 0;
            lastDistance = distance;
            return;
        }
        if (distance < lastDistance - 0.15D) {
            stuckTicks = 0;
            lastDistance = distance;
            strafeSign = -strafeSign; // 下次卡住换一边绕
            return;
        }
        stuckTicks++;
        lastDistance = Math.min(lastDistance, distance);
        if (stuckTicks > EWConfig.safe(EWConfig.AI_STUCK_GIVE_UP_TICKS) && target != null) {
            // 3 秒还没靠近：拉黑 10 秒，换目标
            IGNORED_UNTIL.put(target.getUUID(),
                    now + EWConfig.safe(EWConfig.AI_IGNORED_TARGET_TICKS));
            cachedTarget = null;
            retargetCooldown = 0;
            stuckTicks = 0;
            lastDistance = Double.MAX_VALUE;
            if (DEBUG) {
                EWMod.LOGGER.info("[EW] 放弃目标 {}", target.getName().getString());
            }
        }
    }

    private static LivingEntity pickTarget(LocalPlayer player, long now) {
        if (retargetCooldown > 0 && cachedTarget != null && cachedTarget.isAlive()
                && !IGNORED_UNTIL.containsKey(cachedTarget.getUUID())) {
            retargetCooldown--;
            return cachedTarget;
        }
        LivingEntity previous = cachedTarget;
        cachedTarget = MonsterTargets.find(
                player.level(), player, EWConfig.safe(EWConfig.MONSTER_TARGET_RANGE),
                living -> !IGNORED_UNTIL.containsKey(living.getUUID()));
        retargetCooldown = EWConfig.safe(EWConfig.AI_RETARGET_TICKS);
        // 只有「换了目标」才清空卡住计数。
        // 以前每 10 tick 重选一次就清一次，导致卡住检测永远攒不满 ——
        // 既不会侧移绕障，也永远不会放弃够不着的目标。
        if (cachedTarget != null && cachedTarget != previous) {
            lastDistance = Double.MAX_VALUE;
            stuckTicks = 0;
        }
        return cachedTarget;
    }

    /** 把 current 以最大步长转向 target（角度制，处理跨 ±180）。 */
    private static float approach(float current, float target, float maxStep) {
        float delta = Mth.wrapDegrees(target - current);
        if (delta > maxStep) {
            delta = maxStep;
        } else if (delta < -maxStep) {
            delta = -maxStep;
        }
        return current + delta;
    }

    private static void setMode(BotInput.Mode mode) {
        lastMode = mode;
        BotInput.setMode(mode);
    }

    private static void debug(LocalPlayer player, LivingEntity target, double distance) {
        if (!DEBUG || player.tickCount % 20 != 0) {
            return;
        }
        EWMod.LOGGER.info("[EW] 转向: target={} dist={} mode={} stuck={} collide={} ground={} jump={} pos=({},{},{}) yaw={}",
                target == null ? "无" : target.getName().getString(),
                String.format("%.2f", distance),
                lastMode,
                stuckTicks,
                player.horizontalCollision,
                player.onGround(),
                BotInput.isJumping(),
                String.format("%.1f", player.getX()),
                String.format("%.1f", player.getY()),
                String.format("%.1f", player.getZ()),
                String.format("%.1f", player.getYRot()));
    }

    public static void release() {
        BotInput.reset();
        lastMode = BotInput.Mode.STOP;
        cachedTarget = null;
        retargetCooldown = 0;

        stuckTicks = 0;
        lastDistance = Double.MAX_VALUE;
        IGNORED_UNTIL.clear();
    }

    private MonsterSteering() {
    }
}
