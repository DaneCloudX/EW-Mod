package com.ew.ew.client.enemy;

import com.ew.ew.EWMod;
import com.ew.ew.client.ClientStats;
import com.ew.ew.client.RuneGeometry;
import com.ew.ew.enemy.AdaptiveArmor;
import com.ew.ew.enemy.BossBrain;
import com.ew.ew.enemy.EnemyLinks;
import com.ew.ew.enemy.EnemyLock;
import com.ew.ew.enemy.EnemyProfile;
import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.Perception;
import com.ew.ew.enemy.TrialHumanoid;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 敌方施法体身前的阶位法阵（世界空间，加法自发光）。
 *
 * <p>几何来自 {@link RuneGeometry}（从玩家 {@code RuneRenderer} 抽出的同一套
 * arc / tick / dot；玩家法阵那些调用现在也委托到同一份实现）。颜色只由
 * {@code EnemyProfile.Entry.tierCap()} 决定——两只术士都是蓝阶（1），所以：
 * <ul>
 *   <li>m4_caster：外环正常顺时针、整圈闭合、颜色 = 蓝档真实色；</li>
 *   <li>m4_overdraft：外环**反向**转 + 82° 缺口，外套环碎成三段，缺口两侧
 *       各有长警示刻——颜色仍是同一个蓝档色，绝不改成红色。</li>
 * </ul>
 *
 * <p>状态全部来自 {@code SynchedEntityData}：{@code combatPose} 判断是否正在
 * 施法前摇，{@code poseStartTick} 算 0..1 的展开进度，{@code kind} 取真实阶位。
 */
@EventBusSubscriber(modid = EWMod.MODID, value = Dist.CLIENT)
public final class EnemyEffects {

    /** S26.2 低理智「异常感知」回差状态机（纯逻辑；客户端只维护这一个状态实例）。 */
    private static final Perception PERCEPTION = new Perception();
    private static float lastPerceptionPulse;
    private static long lastPulseCycle = Long.MIN_VALUE;

    private EnemyEffects() {
    }

    /** 供 EnemyHudLayer 读取同一份回差状态，避免双端/双处状态分叉。 */
    public static boolean isPerceptionActive() {
        return PERCEPTION.active();
    }

    /** 供 EnemyHudLayer 同步屏角呼吸强度。 */
    public static float currentPerceptionPulse() {
        return lastPerceptionPulse;
    }

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent.AfterTranslucentParticles event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || minecraft.player == null) {
            PERCEPTION.reset();
            lastPerceptionPulse = 0.0F;
            lastPulseCycle = Long.MIN_VALUE;
            return;
        }
        CameraRenderState camera = event.getLevelRenderState().cameraRenderState;
        if (camera == null || camera.pos == null) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        if (pose == null) {
            return;
        }

        float partialTick = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        double seconds = (Util.getMillis() % 7_200_000L) / 1000.0D;
        Vec3 playerPos = minecraft.player.getPosition(partialTick);

        java.util.List<TrialHumanoid> telegraphs = null;
        java.util.List<TrialHumanoid> casters = null;
        java.util.List<TrialHumanoid> supports = null;
        java.util.List<TrialHumanoid> archers = null;
        java.util.List<TrialHumanoid> buffedScavengers = null;
        java.util.List<TrialHumanoid> analyzers = null;
        java.util.List<TrialHumanoid> bosses = null;
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof TrialHumanoid humanoid) || !humanoid.isAlive()) {
                continue;
            }
            CombatPose poseNow = humanoid.getCombatPose();
            if (humanoid.isBoss()) {
                if (bosses == null) {
                    bosses = new ArrayList<>();
                }
                bosses.add(humanoid);
            }
            if (humanoid.getKind() == EnemyKind.M8_ANALYZER) {
                if (analyzers == null) {
                    analyzers = new ArrayList<>();
                }
                analyzers.add(humanoid);
            }
            if (humanoid.getKind() == EnemyKind.M11_SCAVENGER && humanoid.isScavengerBuffed()) {
                if (buffedScavengers == null) {
                    buffedScavengers = new ArrayList<>();
                }
                buffedScavengers.add(humanoid);
            }
            if (poseNow == CombatPose.CAST_NORMAL || poseNow == CombatPose.CAST_OVERDRAFT
                    || poseNow == CombatPose.ANALYZER_CAST
                    || poseNow == CombatPose.PRAYER_CHANT
                    || poseNow == CombatPose.PRAYER_RING
                    || poseNow == CombatPose.PRAYER_SACRIFICE) {
                if (casters == null) {
                    casters = new java.util.ArrayList<>();
                }
                casters.add(humanoid);
            }
            if (needsTelegraph(humanoid, poseNow)) {
                if (telegraphs == null) {
                    telegraphs = new java.util.ArrayList<>();
                }
                telegraphs.add(humanoid);
            }
            if ((humanoid.getKind() == EnemyKind.M5_SUPPORT || humanoid.getKind() == EnemyKind.M9_SUFFERER)
                    && (humanoid.getLinkAId() > 0 || humanoid.getLinkBId() > 0)) {
                if (supports == null) {
                    supports = new ArrayList<>();
                }
                supports.add(humanoid);
            }
            if ((humanoid.getKind() == EnemyKind.M7_ARCHER
                    || humanoid.getKind() == EnemyKind.M7_EMPTY_STRING
                    || humanoid.getKind() == EnemyKind.B1_ARBITER)
                    && (feintAge(humanoid, partialTick) < 8F
                    || (humanoid.getLockStage() != EnemyLock.Stage.IDLE
                    && humanoid.getLockStage() != EnemyLock.Stage.RECOVER
                    && humanoid.getLockTargetId() > 0))) {
                if (archers == null) {
                    archers = new ArrayList<>();
                }
                archers.add(humanoid);
            }
        }

        // ---- S26.2 玩家低理智「异常感知」：回差状态机 + 连续帧间插值脉冲波（纯逻辑在 Perception）。
        double sanityRatio = ClientStats.sanity(minecraft.player)
                / Math.max(1.0E-9D, ClientStats.maxSanity());
        boolean perceptionOn = PERCEPTION.update(sanityRatio);
        double continuousTick = level.getGameTime() + partialTick;
        float pulse = perceptionOn ? Perception.pulseIntensity(continuousTick) : 0.0F;
        float wave = perceptionOn ? Perception.scanWaveProgress(continuousTick) : 0.0F;
        lastPerceptionPulse = pulse;

        List<TrialHumanoid> residuals = null;
        if (perceptionOn && pulse > 0.0F) {
            List<Perception.Candidate> candidates = new ArrayList<>();
            Map<Integer, TrialHumanoid> byId = new HashMap<>();
            for (Entity entity : level.entitiesForRendering()) {
                if (!(entity instanceof TrialHumanoid humanoid) || !humanoid.isAlive()) {
                    continue;
                }
                double distance = Math.sqrt(humanoid.distanceToSqr(minecraft.player));
                boolean enraged = (humanoid.getFlags() & TrialHumanoid.FLAG_ENRAGED) != 0;
                boolean mutated = humanoid.isMutated() || humanoid.getKind() == EnemyKind.M1_FERAL;
                candidates.add(new Perception.Candidate(humanoid.getId(), humanoid.getKind(),
                        distance, enraged, mutated));
                byId.put(humanoid.getId(), humanoid);
            }
            for (Perception.Candidate selected : Perception.selectTargets(candidates)) {
                TrialHumanoid humanoid = byId.get(selected.entityId());
                if (humanoid != null) {
                    if (residuals == null) {
                        residuals = new ArrayList<>();
                    }
                    residuals.add(humanoid);
                }
            }
            // 新一轮感知脉冲起波时：给一声极轻的低频回响，让玩家清楚是自己的低理智扫出了异常。
            long cycle = Math.floorDiv(level.getGameTime(), Perception.PULSE_PERIOD_TICKS);
            long phase = Math.floorMod(level.getGameTime(), Perception.PULSE_PERIOD_TICKS);
            if (phase < 3 && cycle != lastPulseCycle) {
                lastPulseCycle = cycle;
                float vol = (residuals != null && !residuals.isEmpty()) ? 0.30F : 0.14F;
                level.playLocalSound(playerPos.x, playerPos.y + 1.0D, playerPos.z,
                        SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.AMBIENT,
                        vol, 0.52F, false);
            }
        }

        boolean drawWave = perceptionOn && wave > 0.0F && wave < 1.0F;
        if (telegraphs == null && casters == null && supports == null && archers == null
                && buffedScavengers == null && analyzers == null && bosses == null
                && residuals == null && !drawWave) {
            return;
        }

        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();

        // Pass 1：半透明地面危险底面 —— 使用 RenderTypes.debugQuads()（标准 QUADS + 正常 Alpha 混合，不发白、不乱连三角形）
        if (telegraphs != null) {
            VertexConsumer fillVc = buffers.getBuffer(RenderTypes.debugQuads());
            for (TrialHumanoid humanoid : telegraphs) {
                drawTelegraphFill(fillVc, pose, camera.pos, humanoid, humanoid.getCombatPose(), partialTick);
            }
            buffers.endBatch(RenderTypes.debugQuads());
        }

        // Pass 2：清晰发光边框 / 进度线 / 敌方法阵 / 光丝 / 观测光束 / 异常感知 —— RenderTypes.dragonRays()（TRIANGLES，6 顶点）
        VertexConsumer lineVc = buffers.getBuffer(RenderTypes.dragonRays());
        if (telegraphs != null) {
            for (TrialHumanoid humanoid : telegraphs) {
                drawTelegraphBorder(lineVc, pose, camera.pos, humanoid, humanoid.getCombatPose(), partialTick);
            }
        }
        if (casters != null) {
            for (TrialHumanoid humanoid : casters) {
                CombatPose cPose = humanoid.getCombatPose();
                drawSeal(lineVc, pose, camera.pos, humanoid,
                        cPose == CombatPose.CAST_OVERDRAFT || cPose == CombatPose.PRAYER_SACRIFICE, seconds);
            }
        }
        // S26.2 M5 双光丝（金白 #FFE699 / 青蓝 #50EBF2）：全程 partialTick 插值。
        if (supports != null) {
            for (TrialHumanoid support : supports) {
                drawLinks(lineVc, pose, camera.pos, level, support, seconds, partialTick);
            }
        }
        // S26.2 M7 观测长弓手：世界空间弓梢观测光束（CONFIRMED 阶段凝固为固定红线，可横移走出弹道）。
        if (archers != null) {
            for (TrialHumanoid archer : archers) {
                drawArcherSightBeam(lineVc, pose, camera.pos, level, archer, seconds, partialTick);
                float age = feintAge(archer, partialTick);
                if (age < 8F) {
                    Vec3 pos = archer.getPosition(partialTick).subtract(camera.pos);
                    pose.pushPose();
                    pose.translate(pos.x, pos.y + archer.getEyeHeight() + 0.17, pos.z);
                    pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partialTick, archer.yBodyRotO, archer.yBodyRot)));
                    pose.translate(-0.23, 0, 0.63);
                    pose.mulPose(Axis.XP.rotationDegrees(-90));
                    double radius = 0.07 + 0.036 * age;
                    for (int i = 0; i < 6; i++) {
                        double a = i * Math.PI / 3 + age * 0.09;
                        drawTriArc(lineVc, pose.last(), a, a + 0.79, radius, radius + 0.024,
                                5, i % 2 == 0 ? 0xFFDC98 : 0xFFFFF3, 1F - age / 8F);
                    }
                    pose.popPose();
                }
            }
        }
        // S29 M11 拾取者抢夺资源后的金黄高光强化环（提醒玩家：现在击杀拿双倍奖励！）
        if (buffedScavengers != null) {
            for (TrialHumanoid scav : buffedScavengers) {
                drawScavengerBuffAura(lineVc, pose, camera.pos, scav, seconds, partialTick);
            }
        }
        // S30 M8 解析者背后 3 枚悬浮自适应几何棱晶（按解析类别与层数 0..3 点亮对应枚数）。
        if (analyzers != null) {
            for (TrialHumanoid analyzer : analyzers) {
                drawAnalyzerShards(lineVc, pose, camera.pos, analyzer, seconds, partialTick, 1.0D);
            }
        }
        // S31 双多阶段 Boss 专属世界空间光效（B1 模块光环/3D光弓/P2解析棱晶/P3破损火花；B2 圣瓷断环/异化暗紫狂气）。
        if (bosses != null) {
            for (TrialHumanoid boss : bosses) {
                if (boss.getKind() == EnemyKind.B1_ARBITER) {
                    drawArbiterVisuals(lineVc, pose, camera.pos, boss, seconds, partialTick);
                } else if (boss.getKind() == EnemyKind.B2_PRAYER) {
                    drawPrayerVisuals(lineVc, pose, camera.pos, boss, seconds, partialTick);
                }
            }
        }
        // S26.2 低理智异常感知：玩家脚下扩散的淡紫扫描波 + 差异化异常真身残影（保留深度测试，不穿墙）。
        if (drawWave) {
            drawPerceptionWave(lineVc, pose, camera.pos, playerPos, wave);
        }
        if (residuals != null) {
            double waveRadius = wave * Perception.RADIUS;
            for (TrialHumanoid humanoid : residuals) {
                Vec3 mobPos = humanoid.getPosition(partialTick);
                double dist = mobPos.distanceTo(playerPos);
                if (dist > waveRadius + 1.5D) {
                    continue;
                }
                float reveal = Mth.clamp((float) ((waveRadius + 1.5D - dist) / 2.5D), 0.0F, 1.0F);
                float alpha = pulse * reveal;
                if (alpha <= 0.01F) {
                    continue;
                }
                float bodyYaw = Mth.rotLerp(partialTick, humanoid.yBodyRotO, humanoid.yBodyRot);
                switch (humanoid.getKind()) {
                    case M7_EMPTY_STRING -> drawEmptyPhantom(lineVc, pose, camera.pos, mobPos, bodyYaw, alpha);
                    case M6_HOLLOW -> drawHollowPhantom(lineVc, pose, camera.pos, mobPos, bodyYaw, alpha, seconds);
                    case M4_OVERDRAFT -> drawOverdraftLeak(lineVc, pose, camera.pos, mobPos, alpha, seconds);
                    case M2_OPPORTUNIST -> drawOpportunistPhantom(lineVc, pose, camera.pos,
                            mobPos, bodyYaw, alpha, seconds);
                    default -> drawDisguisedPhantom(lineVc, pose, camera.pos,
                            mobPos, bodyYaw, alpha, seconds);
                }
            }
        }
        buffers.endBatch(RenderTypes.dragonRays());
    }

    private static float feintAge(TrialHumanoid mob, float partial) {
        int tick = mob.getLockFeintPulse();
        return tick > 0 && mob.tickCount >= tick ? mob.tickCount - tick + partial : Float.MAX_VALUE;
    }

    private static void drawEmptyPhantom(VertexConsumer vc, PoseStack pose, Vec3 cam, Vec3 pos,
                                         float yaw, float alpha) {
        pose.pushPose();
        pose.translate(pos.x - cam.x, pos.y - cam.y, pos.z - cam.z);
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.translate(0.63, 0, 0);
        pose.mulPose(Axis.YP.rotationDegrees(-55));
        pose.mulPose(Axis.XP.rotationDegrees(-90));
        PoseStack.Pose m = pose.last();
        int lilac = 0xDBB5FF;
        drawTriSegment(vc,m,0,0.72,0,1.46,0.085,lilac,alpha * 0.62F);
        for (int sign = -1; sign <= 1; sign += 2) {
            drawTriSegment(vc,m,0,0.77,sign * 0.18,0.05,0.047,lilac,alpha);
            double tip = 1.36 + sign * 0.54;
            drawTriSegment(vc,m,0.48,tip,0.69,1.36,0.026,lilac,alpha);
            drawTriSegment(vc,m,0.48,tip,0.25,1.36 + sign * 0.17,0.014,0xF3DEFF,alpha);
        }
        drawTriSegment(vc,m,-0.2,1.37,0.69,1.36,0.044,lilac,alpha);
        drawTriSegment(vc,m,-0.2,1.37,0.13,1.47,0.035,lilac,alpha);
        pose.translate(0,0,1.65);
        drawTriRing(vc,pose.last(),0.17,0.035,lilac,alpha,16);
        pose.popPose();
    }

    private static boolean needsTelegraph(TrialHumanoid humanoid, CombatPose poseNow) {
        if (humanoid.isGuarding() || poseNow == CombatPose.WARDEN_SLASH
                || poseNow == CombatPose.STRIKER_SIDESTEP || poseNow == CombatPose.STRIKER_FLURRY
                || poseNow == CombatPose.ERODER_SLASH || poseNow == CombatPose.HOLLOW_CLEAVE
                || poseNow == CombatPose.BREAKER_SLAM || poseNow == CombatPose.SCAVENGER_STRIKE
                || poseNow == CombatPose.ARBITER_HEAVY_SWEEP || poseNow == CombatPose.ARBITER_STRIKER_DASH
                || poseNow == CombatPose.ARBITER_FEINT_SHIFT
                || poseNow == CombatPose.PRAYER_RING || poseNow == CombatPose.PRAYER_SACRIFICE) {
            return true;
        }
        if (poseNow == CombatPose.PRAYER_FERAL_RAMPAGE) {
            return humanoid.isTelegraphing();
        }
        if (poseNow == CombatPose.HEAVY_WINDUP) {
            return true;
        }
        if (poseNow == CombatPose.OPPORTUNIST_SWEEP) {
            int age = Math.max(0, humanoid.tickCount - humanoid.getPoseStartTick());
            return age <= 10;
        }
        return humanoid.isTelegraphing() || humanoid.isSlashWindup();
    }

    /** Pass 1：标准 Alpha 混合的干净地面危险填充（坐标参数与服务端 EnemyBrain.inSector / inLane 100% 一致）。 */
    // EnemyGoals keeps the two hit angles private. Both passes share one projection.
    private static void drawWardCue(VertexConsumer vc, PoseStack pose, TrialHumanoid mob,
                                    CombatPose action, double yaw, float ageF, boolean edge) {
        EnemyProfile.Entry p = EnemyProfile.of(mob.getKind());
        if (mob.isGuarding()) {
            // 平滑展开（0..5t）→ 稳态脉冲（5..15t）→ 收拢消散（15..18t）；受击瞬间外扩闪白！
            float unfold = (float) smooth(Mth.clamp(ageF / 5.0F, 0.0F, 1.0F));
            float fold = 1.0F - (float) smooth(Mth.clamp((ageF - 15.0F) / 3.0F, 0.0F, 1.0F));
            float open = Mth.clamp(unfold * fold, 0.02F, 1.0F);
            float hitFlash = mob.hurtTime > 0 ? Mth.clamp(mob.hurtTime / 10.0F, 0.0F, 1.0F) : 0.0F;
            double radius = (0.14D + 0.44D * open) + 0.12D * hitFlash;
            double spin = ageF * 0.09D;

            pose.mulPose(Axis.YP.rotation((float) -yaw));
            pose.translate(-0.10D, 1.15D, 0.74D + 0.10D * open + 0.08D * hitFlash);
            pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
            pose.scale(0.86F, 1.0F, 1.0F);
            PoseStack.Pose shieldMat = pose.last();

            int fillRgb = hitFlash > 0.1F ? 0xE6FFFF : 0x73ECF3;
            int rimRgb = hitFlash > 0.1F ? 0xFFFFFF : 0xCEFFFF;
            if (edge) {
                double sweep = 1.32D * open;
                drawTriArc(vc, shieldMat, -sweep, sweep, radius - 0.032D, radius + 0.014D,
                        24, rimRgb, (0.85F + 0.15F * hitFlash) * open);
                drawTriArc(vc, shieldMat, Math.PI - sweep, Math.PI + sweep, radius - 0.032D, radius + 0.014D,
                        24, 0x8CEAF7, 0.75F * open);
                // 旋转内环与纵横能源骨架（展开完成后清晰浮现）
                double innerR = radius * 0.62D;
                for (int i = 0; i < 3; i++) {
                    double a0 = spin + i * (Math.PI * 2.0D / 3.0D);
                    drawTriArc(vc, shieldMat, a0, a0 + 1.15D * open, innerR - 0.018D, innerR + 0.018D,
                            8, 0xA8F7FF, 0.68F * open);
                }
                drawTriSegment(vc, shieldMat, -radius * 0.78D, 0.0D, radius * 0.78D, 0.0D,
                        0.014D, rimRgb, 0.50F * open);
                drawTriSegment(vc, shieldMat, 0.0D, -radius * 0.78D, 0.0D, radius * 0.78D,
                        0.014D, rimRgb, 0.50F * open);
                // 受击格挡瞬间：外圈白色冲击波纹
                if (hitFlash > 0.05F) {
                    double shockR = radius + (1.0D - hitFlash) * 0.34D;
                    drawTriRing(vc, shieldMat, shockR, 0.028D, 0xFFFFFF, hitFlash * 0.90F, 28);
                }
            } else {
                float fillA = (0.17F + 0.22F * hitFlash) * open;
                for (int i = 0; i < 24; i++) {
                    double a = i * (Math.PI * 2.0D / 24.0D);
                    double b = a + (Math.PI * 2.0D / 24.0D);
                    debugQuad(vc, shieldMat, 0, 0,
                            radius * Math.sin(a), radius * Math.cos(a),
                            radius * Math.sin(b), radius * Math.cos(b),
                            0, 0, fillRgb, fillA);
                }
            }
            return;
        }
        PoseStack.Pose mat = pose.last();
        float progress = Mth.clamp(ageF / (float) Math.max(1, p.windupTicks()), 0F, 1F);
        if (action == CombatPose.STRIKER_SIDESTEP) {
            if (edge) borderLane(vc,mat,yaw,0.18,p.reach(),0.48,progress,0xFFBB92,0.86F);
            else fillLane(vc,mat,yaw,0.18,p.reach(),0.48,progress,0xFF644D,0.15F,0.34F);
            return;
        }
        boolean flurry = action == CombatPose.STRIKER_FLURRY;
        if (flurry) progress = Math.min(1F, (ageF > 4F ? ageF - 4F : ageF) / 4F);
        double angle = Math.toRadians(65);
        if (edge) borderSector(vc,mat,yaw,p.reach(),angle,progress,0xFFE4AC,0.9F);
        else fillSector(vc,mat,yaw,p.reach(),angle,progress,0xFF864A,0.17F,0.36F);
    }

    private static void drawTelegraphFill(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                          TrialHumanoid humanoid, CombatPose poseNow, float partialTick) {
        EnemyProfile.Entry profile = EnemyProfile.of(humanoid.getKind());
        int age = Math.max(0, humanoid.tickCount - humanoid.getPoseStartTick());
        float ageF = age + partialTick;
        Vec3 pos = humanoid.getPosition(partialTick);
        double yawRad = Math.toRadians(Mth.rotLerp(partialTick, humanoid.yBodyRotO, humanoid.yBodyRot));

        pose.pushPose();
        pose.translate(pos.x - cam.x, pos.y - cam.y + 0.04D, pos.z - cam.z);
        PoseStack.Pose mat = pose.last();

        if (humanoid.getKind() == EnemyKind.M13_WARDEN || humanoid.getKind() == EnemyKind.M3_STRIKER) {
            drawWardCue(vc, pose, humanoid, poseNow, yawRad, ageF, false);
        } else if (poseNow == CombatPose.HEAVY_WINDUP) {
            float p = Mth.clamp(age / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, profile.reach(), Math.toRadians(55.0D), p, 0xFF9F2E, 0.22F, 0.42F);
        } else if (poseNow == CombatPose.OPPORTUNIST_SWEEP) {
            float p = Mth.clamp(age / 10.0F, 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, profile.reach(), Math.toRadians(95.0D), p, 0xFF3E4D, 0.22F, 0.44F);
        } else if (humanoid.getKind() == EnemyProfile.EnemyKind.M1_FERAL && humanoid.isTelegraphing()) {
            float p = Mth.clamp(age / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            fillLane(vc, mat, yawRad, 0.25D, profile.reach(), 0.85D, p, 0xC026D3, 0.20F, 0.42F);
        } else if (poseNow == CombatPose.ERODER_SLASH) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, profile.reach(), Math.toRadians(60.0D), p, 0x9B4DFF, 0.20F, 0.42F);
        } else if (poseNow == CombatPose.HOLLOW_CLEAVE) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, profile.reach(), Math.toRadians(80.0D), p, 0xFF3E3E, 0.22F, 0.46F);
        } else if (poseNow == CombatPose.BREAKER_SLAM) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, profile.reach(), Math.toRadians(65.0D), p, 0xFF8C1A, 0.22F, 0.46F);
        } else if (poseNow == CombatPose.SCAVENGER_STRIKE) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, profile.reach(), Math.toRadians(60.0D), p, 0xFFCA3A, 0.20F, 0.42F);
        } else if (poseNow == CombatPose.ARBITER_HEAVY_SWEEP) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, profile.reach(), Math.toRadians(75.0D), p, 0xFF8C1A, 0.22F, 0.48F);
        } else if (poseNow == CombatPose.ARBITER_STRIKER_DASH) {
            float p = Mth.clamp((ageF % 8.0F) / 8.0F, 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, profile.reach(), Math.toRadians(55.0D), p, 0xFF6B3D, 0.16F, 0.36F);
        } else if (poseNow == CombatPose.PRAYER_RING) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            fillDisc(vc, mat, 4.8D, p, 0x9B6BFF, 0.14F, 0.34F);
        } else if (poseNow == CombatPose.PRAYER_FERAL_RAMPAGE && humanoid.isTelegraphing()) {
            float p = Mth.clamp((ageF % 12.0F) / 12.0F, 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, 3.2D, Math.toRadians(60.0D), p, 0xD9265A, 0.20F, 0.45F);
        } else if (humanoid.getKind() == EnemyProfile.EnemyKind.M1_DISGUISED && humanoid.isSlashWindup()) {
            float p = Mth.clamp(age / 7.0F, 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, profile.reach(), Math.toRadians(60.0D), p, 0xFF3E4D, 0.20F, 0.42F);
        }

        pose.popPose();
    }

    /** Pass 2：高对比度发光边界线与前沿进度线（抬高 +0.015 防止和底面 Z-fighting）。 */
    private static void drawTelegraphBorder(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                            TrialHumanoid humanoid, CombatPose poseNow, float partialTick) {
        EnemyProfile.Entry profile = EnemyProfile.of(humanoid.getKind());
        int age = Math.max(0, humanoid.tickCount - humanoid.getPoseStartTick());
        float ageF = age + partialTick;
        Vec3 pos = humanoid.getPosition(partialTick);
        double yawRad = Math.toRadians(Mth.rotLerp(partialTick, humanoid.yBodyRotO, humanoid.yBodyRot));

        pose.pushPose();
        pose.translate(pos.x - cam.x, pos.y - cam.y + 0.055D, pos.z - cam.z);
        PoseStack.Pose mat = pose.last();

        if (humanoid.getKind() == EnemyKind.M13_WARDEN || humanoid.getKind() == EnemyKind.M3_STRIKER) {
            drawWardCue(vc, pose, humanoid, poseNow, yawRad, ageF, true);
        } else if (poseNow == CombatPose.HEAVY_WINDUP) {
            float p = Mth.clamp(age / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            borderSector(vc, mat, yawRad, profile.reach(), Math.toRadians(55.0D), p, 0xFFD97D, 0.90F);
        } else if (poseNow == CombatPose.OPPORTUNIST_SWEEP) {
            float p = Mth.clamp(age / 10.0F, 0.0F, 1.0F);
            borderSector(vc, mat, yawRad, profile.reach(), Math.toRadians(95.0D), p, 0x73ECF3, 0.92F);
        } else if (humanoid.getKind() == EnemyProfile.EnemyKind.M1_FERAL && humanoid.isTelegraphing()) {
            float p = Mth.clamp(age / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            borderLane(vc, mat, yawRad, 0.25D, profile.reach(), 0.85D, p, 0xF472B6, 0.92F);
        } else if (poseNow == CombatPose.ERODER_SLASH) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            borderSector(vc, mat, yawRad, profile.reach(), Math.toRadians(60.0D), p, 0xD8A8FF, 0.90F);
        } else if (poseNow == CombatPose.HOLLOW_CLEAVE) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            borderSector(vc, mat, yawRad, profile.reach(), Math.toRadians(80.0D), p, 0xFFBB66, 0.94F);
        } else if (poseNow == CombatPose.BREAKER_SLAM) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            borderSector(vc, mat, yawRad, profile.reach(), Math.toRadians(65.0D), p, 0xFFE066, 0.94F);
        } else if (poseNow == CombatPose.SCAVENGER_STRIKE) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            borderSector(vc, mat, yawRad, profile.reach(), Math.toRadians(60.0D), p, 0xFFF2A6, 0.90F);
        } else if (poseNow == CombatPose.ARBITER_HEAVY_SWEEP) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            borderSector(vc, mat, yawRad, profile.reach(), Math.toRadians(75.0D), p, 0xFFE49E, 0.96F);
            if (humanoid.getBossPhase() == BossBrain.Phase.PHASE_3) {
                // P3 破柱重劈：外沿额外一圈破拆警戒弧
                drawTriArc(vc, mat, yawRad - Math.toRadians(75.0D), yawRad + Math.toRadians(75.0D),
                        profile.reach() + 0.14D, profile.reach() + 0.24D, 28, 0xFF7B32, 0.85F);
            }
        } else if (poseNow == CombatPose.ARBITER_STRIKER_DASH) {
            float p = Mth.clamp((ageF % 8.0F) / 8.0F, 0.0F, 1.0F);
            borderSector(vc, mat, yawRad, profile.reach(), Math.toRadians(55.0D), p, 0x73ECF3, 0.92F);
        } else if (poseNow == CombatPose.ARBITER_FEINT_SHIFT) {
            // P3 假前摇切招闪烁虚环（与真实实心扇面明确区分）
            float p = Mth.clamp(ageF / 8.0F, 0.0F, 1.0F);
            double r = Mth.lerp(p, 2.8D, 1.4D);
            for (int i = 0; i < 6; i++) {
                double a0 = i * (Math.PI / 3.0D) + ageF * 0.25D;
                drawTriArc(vc, mat, a0, a0 + 0.62D, r - 0.04D, r + 0.04D, 6, 0xB8E6FF, 0.88F);
            }
        } else if (poseNow == CombatPose.PRAYER_RING) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            drawTriRing(vc, mat, 4.8D, 0.065D, 0xD8B4FE, 0.92F, 48);
            double waveR = Math.max(0.4D, 4.8D * smooth(p));
            drawTriRing(vc, mat, waveR, 0.085D, 0x73ECF3, 0.96F, 48);
        } else if (poseNow == CombatPose.PRAYER_SACRIFICE) {
            float p = Mth.clamp(ageF / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            double shrinkR = Mth.lerp(p, 2.6D, 0.75D);
            drawTriRing(vc, mat, 2.6D, 0.045D, 0x9B6BFF, 0.62F, 36);
            drawTriRing(vc, mat, shrinkR, 0.075D, 0xF3DEFF, 0.95F, 36);
        } else if (poseNow == CombatPose.PRAYER_FERAL_RAMPAGE && humanoid.isTelegraphing()) {
            float p = Mth.clamp((ageF % 12.0F) / 12.0F, 0.0F, 1.0F);
            borderSector(vc, mat, yawRad, 3.2D, Math.toRadians(60.0D), p, 0xFF7AA2, 0.94F);
        } else if (humanoid.getKind() == EnemyProfile.EnemyKind.M1_DISGUISED && humanoid.isSlashWindup()) {
            float p = Mth.clamp(age / 7.0F, 0.0F, 1.0F);
            borderSector(vc, mat, yawRad, profile.reach(), Math.toRadians(60.0D), p, 0xFF8A93, 0.90F);
        } else if (humanoid.getKind() == EnemyProfile.EnemyKind.M1_DISGUISED && humanoid.isTelegraphing()) {
            float p = Mth.clamp(age / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            double outerR = 2.4D;
            double shrinkR = Mth.lerp(p, outerR, 0.90D);
            drawTriRing(vc, mat, outerR, 0.05D, 0xFF565E, 0.55F, 36);
            drawTriRing(vc, mat, shrinkR, 0.08D, 0xFF9EA6, 0.92F, 36);
        }

        pose.popPose();
    }

    private static void fillSector(VertexConsumer vc, PoseStack.Pose mat,
                                   double yawRad, double radius, double halfAngle,
                                   float progress, int rgb, float baseAlpha, float fillAlpha) {
        int segs = 24;
        double start = yawRad - halfAngle;
        double step = (halfAngle * 2.0D) / segs;
        double rInner = 0.20D;
        double rFill = Math.max(rInner + 0.04D, radius * smooth(progress));
        for (int i = 0; i < segs; i++) {
            double a0 = start + i * step;
            double a1 = a0 + step;
            double fx0 = -Math.sin(a0), fz0 = Math.cos(a0);
            double fx1 = -Math.sin(a1), fz1 = Math.cos(a1);
            // 先画扩张进度内区，再画未填满的外区，两者严格不重叠、无闪烁！
            debugQuad(vc, mat,
                    fx0 * rInner, fz0 * rInner,
                    fx0 * rFill, fz0 * rFill,
                    fx1 * rFill, fz1 * rFill,
                    fx1 * rInner, fz1 * rInner,
                    rgb, fillAlpha);
            if (rFill < radius - 0.02D) {
                debugQuad(vc, mat,
                        fx0 * rFill, fz0 * rFill,
                        fx0 * radius, fz0 * radius,
                        fx1 * radius, fz1 * radius,
                        fx1 * rFill, fz1 * rFill,
                        rgb, baseAlpha);
            }
        }
    }

    /** 360° 全向圆形地面危险底面（供 B2 PRAYER_RING 使用，严格内外分层零重叠）。 */
    private static void fillDisc(VertexConsumer vc, PoseStack.Pose mat,
                                 double radius, float progress,
                                 int rgb, float baseAlpha, float fillAlpha) {
        int segs = 40;
        double step = (Math.PI * 2.0D) / segs;
        double rInner = 0.35D;
        double rFill = Math.max(rInner + 0.06D, radius * smooth(progress));
        for (int i = 0; i < segs; i++) {
            double a0 = i * step;
            double a1 = a0 + step;
            double c0 = Math.cos(a0), s0 = Math.sin(a0);
            double c1 = Math.cos(a1), s1 = Math.sin(a1);
            debugQuad(vc, mat,
                    c0 * rInner, s0 * rInner,
                    c0 * rFill, s0 * rFill,
                    c1 * rFill, s1 * rFill,
                    c1 * rInner, s1 * rInner,
                    rgb, fillAlpha);
            if (rFill < radius - 0.02D) {
                debugQuad(vc, mat,
                        c0 * rFill, s0 * rFill,
                        c0 * radius, s0 * radius,
                        c1 * radius, s1 * radius,
                        c1 * rFill, s1 * rFill,
                        rgb, baseAlpha);
            }
        }
    }

    private static void fillLane(VertexConsumer vc, PoseStack.Pose mat,
                                 double yawRad, double minFwd, double maxFwd, double halfW,
                                 float progress, int rgb, float baseAlpha, float fillAlpha) {
        double fx = -Math.sin(yawRad), fz = Math.cos(yawRad);
        double rx = Math.cos(yawRad), rz = Math.sin(yawRad);
        double fillFwd = minFwd + (maxFwd - minFwd) * smooth(progress);
        debugLaneQuad(vc, mat, fx, fz, rx, rz, minFwd, fillFwd, halfW, rgb, fillAlpha);
        if (fillFwd < maxFwd - 0.02D) {
            debugLaneQuad(vc, mat, fx, fz, rx, rz, fillFwd, maxFwd, halfW, rgb, baseAlpha);
        }
    }

    private static void borderSector(VertexConsumer vc, PoseStack.Pose mat,
                                     double yawRad, double radius, double halfAngle,
                                     float progress, int rgb, float alpha) {
        int segs = 24;
        double start = yawRad - halfAngle;
        double end = yawRad + halfAngle;
        double rInner = 0.20D;
        double rFill = Math.max(rInner + 0.04D, radius * smooth(progress));
        double lw = 0.045D;
        drawTriArc(vc, mat, start, end, radius - lw, radius + lw, segs, rgb, alpha);
        drawTriArc(vc, mat, start, end, Math.max(rInner, rFill - lw * 0.8D), rFill, segs, rgb, alpha * 0.85F);
        drawTriSegment(vc, mat, -Math.sin(start) * rInner, Math.cos(start) * rInner,
                -Math.sin(start) * radius, Math.cos(start) * radius, lw, rgb, alpha);
        drawTriSegment(vc, mat, -Math.sin(end) * rInner, Math.cos(end) * rInner,
                -Math.sin(end) * radius, Math.cos(end) * radius, lw, rgb, alpha);
    }

    private static void borderLane(VertexConsumer vc, PoseStack.Pose mat,
                                   double yawRad, double minFwd, double maxFwd, double halfW,
                                   float progress, int rgb, float alpha) {
        double fx = -Math.sin(yawRad), fz = Math.cos(yawRad);
        double rx = Math.cos(yawRad), rz = Math.sin(yawRad);
        double fillFwd = minFwd + (maxFwd - minFwd) * smooth(progress);
        double lw = 0.045D;

        double sxL = fx * minFwd - rx * halfW, szL = fz * minFwd - rz * halfW;
        double sxR = fx * minFwd + rx * halfW, szR = fz * minFwd + rz * halfW;
        double exL = fx * maxFwd - rx * halfW, ezL = fz * maxFwd - rz * halfW;
        double exR = fx * maxFwd + rx * halfW, ezR = fz * maxFwd + rz * halfW;
        double pxL = fx * fillFwd - rx * halfW, pzL = fz * fillFwd - rz * halfW;
        double pxR = fx * fillFwd + rx * halfW, pzR = fz * fillFwd + rz * halfW;

        drawTriSegment(vc, mat, sxL, szL, exL, ezL, lw, rgb, alpha);
        drawTriSegment(vc, mat, sxR, szR, exR, ezR, lw, rgb, alpha);
        drawTriSegment(vc, mat, sxL, szL, sxR, szR, lw, rgb, alpha * 0.7F);
        drawTriSegment(vc, mat, exL, ezL, exR, ezR, lw, rgb, alpha);
        drawTriSegment(vc, mat, pxL, pzL, pxR, pzR, lw * 0.9D, rgb, alpha * 0.9F);

        double tipX = fx * (maxFwd + 0.40D), tipZ = fz * (maxFwd + 0.40D);
        drawTriSegment(vc, mat, exL, ezL, tipX, tipZ, lw, rgb, alpha);
        drawTriSegment(vc, mat, exR, ezR, tipX, tipZ, lw, rgb, alpha);
    }

    private static void debugLaneQuad(VertexConsumer vc, PoseStack.Pose mat,
                                      double fx, double fz, double rx, double rz,
                                      double d0, double d1, double halfW, int rgb, float alpha) {
        debugQuad(vc, mat,
                fx * d0 - rx * halfW, fz * d0 - rz * halfW,
                fx * d1 - rx * halfW, fz * d1 - rz * halfW,
                fx * d1 + rx * halfW, fz * d1 + rz * halfW,
                fx * d0 + rx * halfW, fz * d0 + rz * halfW,
                rgb, alpha);
    }

    /** 标准 4 顶点 QUADS（仅供 RenderTypes.debugQuads 使用）。 */
    private static void debugQuad(VertexConsumer vc, PoseStack.Pose mat,
                                  double x0, double z0, double x1, double z1,
                                  double x2, double z2, double x3, double z3,
                                  int rgb, float alpha) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        int a = Mth.clamp(Math.round(alpha * 255.0F), 0, 255);
        if (a <= 0) {
            return;
        }
        vc.addVertex(mat, (float) x0, 0.0F, (float) z0).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x1, 0.0F, (float) z1).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x2, 0.0F, (float) z2).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x3, 0.0F, (float) z3).setColor(r, g, b, a);

        vc.addVertex(mat, (float) x3, 0.0F, (float) z3).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x2, 0.0F, (float) z2).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x1, 0.0F, (float) z1).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x0, 0.0F, (float) z0).setColor(r, g, b, a);
    }

    /** 6 顶点双面三角形条带（供 RenderTypes.dragonRays 使用，彻底避免 QUADS 塞进 TRIANGLES 的顶点错位）。 */
    private static void drawTriRing(VertexConsumer vc, PoseStack.Pose mat,
                                    double radius, double halfWidth, int rgb, float alpha, int segs) {
        drawTriArc(vc, mat, 0.0D, Math.PI * 2.0D, Math.max(0.05D, radius - halfWidth),
                radius + halfWidth, segs, rgb, alpha);
    }

    private static void drawTriArc(VertexConsumer vc, PoseStack.Pose mat,
                                   double start, double end, double r0, double r1,
                                   int segs, int rgb, float alpha) {
        int argb = RuneGeometry.color(rgb, alpha);
        double step = (end - start) / segs;
        for (int i = 0; i < segs; i++) {
            double a0 = start + i * step;
            double a1 = a0 + step;
            double fx0 = -Math.sin(a0), fz0 = Math.cos(a0);
            double fx1 = -Math.sin(a1), fz1 = Math.cos(a1);
            RuneGeometry.quad(vc, mat,
                    fx0 * r0, fz0 * r0,
                    fx0 * r1, fz0 * r1,
                    fx1 * r1, fz1 * r1,
                    fx1 * r0, fz1 * r0,
                    argb);
        }
    }

    private static void drawTriSegment(VertexConsumer vc, PoseStack.Pose mat,
                                       double x0, double z0, double x1, double z1,
                                       double halfWidth, int rgb, float alpha) {
        double dx = x1 - x0;
        double dz = z1 - z0;
        double len = Math.hypot(dx, dz);
        if (len < 1.0E-5D) {
            return;
        }
        double nx = -dz / len * halfWidth;
        double nz = dx / len * halfWidth;
        RuneGeometry.quad(vc, mat,
                x0 - nx, z0 - nz,
                x1 - nx, z1 - nz,
                x1 + nx, z1 + nz,
                x0 + nx, z0 + nz,
                RuneGeometry.color(rgb, alpha));
    }

    private static void drawSeal(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                 TrialHumanoid humanoid, boolean overdraft, double seconds) {
        EnemyProfile.Entry profile = EnemyProfile.of(humanoid.getKind());
        int windup = Math.max(1, profile.windupTicks());
        int age = Math.max(0, humanoid.tickCount - humanoid.getPoseStartTick());
        float progress = Mth.clamp(age / (float) windup, 0.0F, 1.0F);
        double grow = 0.60D + 0.40D * smooth(progress);
        double alpha = 0.22D + 0.78D * Math.min(1.0D, progress * 1.5D);

        Vec3 center = humanoid.castCircleCenter();
        Vec3 normal = humanoid.castCircleNormal();
        pose.pushPose();
        pose.translate(center.x - cam.x, center.y - cam.y, center.z - cam.z);
        // 法阵平面垂直于「身前」方向：立起来贴在脸前，正对目标。
        pose.mulPose(new Quaternionf().rotateTo(0.0F, 1.0F, 0.0F,
                (float) normal.x, (float) normal.y, (float) normal.z));
        // 10% 破绽：仅透支体给 82° 缺口；正常施法体 gap=0。颜色同用一个 tierCap（蓝档）。
        double gap = overdraft ? Math.toRadians(82.0D) : 0.0D;
        RuneGeometry.enemySeal(vc, pose.last(), 0.95D * grow, profile.tierCap(),
                seconds, overdraft, gap, alpha);
        pose.popPose();
    }

    // ============================================================ S26.2 M5 双光丝

    private static void drawLinks(VertexConsumer vc, PoseStack pose, Vec3 cam, ClientLevel level,
                                  TrialHumanoid support, double seconds, float partialTick) {
        drawLink(vc, pose, cam, level, support, support.getLinkAId(), support.getLinkAType(), seconds, partialTick);
        drawLink(vc, pose, cam, level, support, support.getLinkBId(), support.getLinkBType(), seconds, partialTick);
    }

    private static void drawLink(VertexConsumer vc, PoseStack pose, Vec3 cam, ClientLevel level,
                                 TrialHumanoid support, int targetId, EnemyLinks.LinkType type,
                                 double seconds, float partialTick) {
        if (targetId <= 0 || type == null || type == EnemyLinks.LinkType.NONE) {
            return;
        }
        Entity target = level.getEntity(targetId);
        if (target == null) {
            return;
        }
        boolean sufferer = support.getKind() == EnemyKind.M9_SUFFERER;
        // M5：护盾金白 #FFE699 / 回蓝青蓝 #50EBF2；M9 受难者：高对比冷白脉冲单束 #E6F4FF（胸口束环出发）。
        int rgb = sufferer ? 0xDCEEFF : (type == EnemyLinks.LinkType.SHIELD ? 0xFFE699 : 0x50EBF2);
        int coreRgb = sufferer ? 0xFFFFFF : rgb;
        Vec3 sp = support.getPosition(partialTick);
        Vec3 tp = target.getPosition(partialTick);
        double sy = sufferer
                ? (sp.y + 1.08D)
                : (sp.y + 1.55D + (support.getKind() == EnemyKind.M5_SUPPORT ? 0.5D : 0.0D));
        double sx = sp.x;
        double sz = sp.z;
        double ty = tp.y + 1.05D;
        double tx = tp.x;
        double tz = tp.z;

        // 中心亮线 + 半透明外沿（同为 6 顶点 TRIANGLES 通道，只走 RuneGeometry 之外的 3D 三角条带）。
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose mat = pose.last();
        drawRibbon(vc, mat, cam, sx, sy, sz, tx, ty, tz, sufferer ? 0.080D : 0.065D, rgb, sufferer ? 0.34D : 0.28D);
        drawRibbon(vc, mat, cam, sx, sy, sz, tx, ty, tz, sufferer ? 0.026D : 0.020D, coreRgb, 0.96D);
        // 沿连线移动的短能量节（M9 输蓝更快，4 枚高频冷白脉冲节）。
        int beads = sufferer ? 4 : 3;
        double speed = sufferer ? 0.95D : 0.55D;
        for (int i = 0; i < beads; i++) {
            double t0 = (seconds * speed + i / (double) beads) % 1.0D;
            double t1 = Math.min(1.0D, t0 + (sufferer ? 0.090D : 0.075D));
            if (t1 <= t0 + 1.0E-4D) {
                continue;
            }
            double ax = sx + (tx - sx) * t0;
            double ay = sy + (ty - sy) * t0;
            double az = sz + (tz - sz) * t0;
            double bx = sx + (tx - sx) * t1;
            double by = sy + (ty - sy) * t1;
            double bz = sz + (tz - sz) * t1;
            drawRibbon(vc, mat, cam, ax, ay, az, bx, by, bz, sufferer ? 0.072D : 0.060D, coreRgb, 0.92D);
        }
        pose.popPose();

        // M9 受难者胸口束环发光点：一眼看清供能源头，先杀它即可反噬断链。
        if (sufferer) {
            pose.pushPose();
            pose.translate(sx - cam.x, sy - cam.y, sz - cam.z);
            double breath = 0.34D + 0.05D * Math.sin(seconds * 5.0D);
            drawLocalRing(vc, pose.last(), breath, 0.024D, coreRgb, 0.85D, 24);
            pose.popPose();
        }

        // 目标脚下端点圆环 + 躯干端点圆环（XZ 平面，全部经 RuneGeometry.quad 提交）。
        pose.pushPose();
        pose.translate(tx - cam.x, tp.y + 0.06D - cam.y, tz - cam.z);
        PoseStack.Pose footMat = pose.last();
        drawLocalRing(vc, footMat, 0.82D, 0.038D, rgb, 0.80D, 36);
        drawLocalRing(vc, footMat, 0.58D, 0.018D, rgb, 0.42D, 28);
        pose.popPose();
        pose.pushPose();
        pose.translate(tx - cam.x, tp.y + 1.08D - cam.y, tz - cam.z);
        drawLocalRing(vc, pose.last(), 0.42D, 0.022D, rgb, 0.66D, 28);
        pose.popPose();
    }

    /**
     * 渲染类型校验结论：{@code RenderTypes.dragonRays()} 的管线是
     * {@code LESS_THAN_OR_EQUAL} 深度测试（只关深度写入，不关深度测试），
     * 所以光丝 / 缩环 / 感知残影都保留遮挡关系，不会穿实体墙。
     */
    private static void drawRibbon(VertexConsumer vc, PoseStack.Pose mat, Vec3 cam,
                                   double ax, double ay, double az,
                                   double bx, double by, double bz,
                                   double halfWidth, int rgb, double alpha) {
        double dx = bx - ax;
        double dy = by - ay;
        double dz = bz - az;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0E-6D) {
            return;
        }
        dx /= len;
        dy /= len;
        dz /= len;
        double mx = (ax + bx) * 0.5D;
        double my = (ay + by) * 0.5D;
        double mz = (az + bz) * 0.5D;
        double vx = cam.x - mx;
        double vy = cam.y - my;
        double vz = cam.z - mz;
        // side = dir × view：让条带永远面向镜头。
        double sx = dy * vz - dz * vy;
        double sy = dz * vx - dx * vz;
        double sz = dx * vy - dy * vx;
        double sl = Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (sl < 1.0E-6D) {
            sx = -dz;
            sy = 0.0D;
            sz = dx;
            sl = Math.sqrt(sx * sx + sz * sz);
            if (sl < 1.0E-6D) {
                return;
            }
        }
        sx = sx / sl * halfWidth;
        sy = sy / sl * halfWidth;
        sz = sz / sl * halfWidth;
        triQuad(vc, mat,
                ax + sx, ay + sy, az + sz,
                ax - sx, ay - sy, az - sz,
                bx - sx, by - sy, bz - sz,
                bx + sx, by + sy, bz + sz,
                RuneGeometry.color(rgb, alpha));
    }

    /** 6 顶点（两个三角形）的双面 3D 四边形，只允许提交给 TRIANGLES 管线（dragonRays）。 */
    private static void triQuad(VertexConsumer vc, PoseStack.Pose mat,
                                double ax, double ay, double az,
                                double bx, double by, double bz,
                                double cx, double cy, double cz,
                                double dx, double dy, double dz, int argb) {
        int a = (argb >>> 24) & 0xFF;
        if (a <= 0) {
            return;
        }
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        // 正面
        vc.addVertex(mat, (float) ax, (float) ay, (float) az).setColor(r, g, b, a);
        vc.addVertex(mat, (float) bx, (float) by, (float) bz).setColor(r, g, b, a);
        vc.addVertex(mat, (float) cx, (float) cy, (float) cz).setColor(r, g, b, a);
        vc.addVertex(mat, (float) ax, (float) ay, (float) az).setColor(r, g, b, a);
        vc.addVertex(mat, (float) cx, (float) cy, (float) cz).setColor(r, g, b, a);
        vc.addVertex(mat, (float) dx, (float) dy, (float) dz).setColor(r, g, b, a);
        // 反面（dragonRays 可能剔除背面）
        vc.addVertex(mat, (float) ax, (float) ay, (float) az).setColor(r, g, b, a);
        vc.addVertex(mat, (float) cx, (float) cy, (float) cz).setColor(r, g, b, a);
        vc.addVertex(mat, (float) bx, (float) by, (float) bz).setColor(r, g, b, a);
        vc.addVertex(mat, (float) ax, (float) ay, (float) az).setColor(r, g, b, a);
        vc.addVertex(mat, (float) dx, (float) dy, (float) dz).setColor(r, g, b, a);
        vc.addVertex(mat, (float) cx, (float) cy, (float) cz).setColor(r, g, b, a);
    }

    /** 平放在局部 y=0 的圆环（调用方已把 pose 平移到圆心）。 */
    private static void drawLocalRing(VertexConsumer vc, PoseStack.Pose mat,
                                      double radius, double halfWidth, int rgb, double alpha, int segs) {
        int argb = RuneGeometry.color(rgb, alpha);
        double step = Math.PI * 2.0D / segs;
        for (int i = 0; i < segs; i++) {
            double a0 = i * step;
            double a1 = a0 + step;
            double c0 = Math.cos(a0);
            double s0 = Math.sin(a0);
            double c1 = Math.cos(a1);
            double s1 = Math.sin(a1);
            RuneGeometry.quad(vc, mat,
                    c0 * (radius - halfWidth), s0 * (radius - halfWidth),
                    c0 * (radius + halfWidth), s0 * (radius + halfWidth),
                    c1 * (radius + halfWidth), s1 * (radius + halfWidth),
                    c1 * (radius - halfWidth), s1 * (radius - halfWidth),
                    argb);
        }
    }

    // ============================================================ S26.2 M7 世界空间观测光束

    /**
     * M7 观测长弓手的世界空间立体预警（配合 {@link EnemyHudLayer} 的准星外圈方向弧使用）：
     * <ul>
     *   <li>{@code DETECT}：弓梢亮起琥珀瞄准星芒；</li>
     *   <li>{@code LOCKING}：从弓梢连向目标胸口的细琥珀/橘色观测线（遇实体方块即截断）；若躲入掩体衰减，变为断续灰青闪烁；</li>
     *   <li>{@code CONFIRMED}（最后 8 tick）：立刻沿服务端冻结方向凝固为高亮红橙弹道线 + 白芯，不再跟随玩家，
     *       玩家横移一步即可肉眼看见自己走出红线轨迹！</li>
     * </ul>
     */
    private static void drawArcherSightBeam(VertexConsumer vc, PoseStack pose, Vec3 cam, ClientLevel level,
                                            TrialHumanoid archer, double seconds, float partialTick) {
        EnemyLock.Stage stage = archer.getLockStage();
        if (stage == null || stage == EnemyLock.Stage.IDLE || stage == EnemyLock.Stage.RECOVER) {
            return;
        }
        Entity target = level.getEntity(archer.getLockTargetId());
        if (target == null) {
            return;
        }

        Vec3 archerPos = archer.getPosition(partialTick);
        Vec3 targetPos = target.getPosition(partialTick);
        Vec3 eye = archerPos.add(0.0D, archer.getEyeHeight(), 0.0D);
        Vec3 targetAim = targetPos.add(0.0D, target.getBbHeight() * 0.62D, 0.0D);

        Vec3 liveDir = targetAim.subtract(eye);
        double liveDist = liveDir.length();
        if (liveDist < 1.0E-4D) {
            return;
        }
        liveDir = liveDir.scale(1.0D / liveDist);
        Vec3 bowTip = eye.add(liveDir.scale(0.55D)).add(0.0D, -0.10D, 0.0D);

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose mat = pose.last();

        final int amber = 0xFFC24B;
        final int orange = 0xFF8A3D;
        final int redOrange = 0xFF4D36;

        switch (stage) {
            case DETECT -> {
                // 弓梢亮起旋转琥珀十字星芒。
                double r = 0.22D + 0.05D * Math.sin(seconds * 12.0D);
                drawStarPoint(vc, mat, cam, bowTip, r, amber, 0.85D);
            }
            case LOCKING -> {
                float prog = Mth.clamp(archer.getLockProgress(), 0.0F, 1.0F);
                boolean decaying = archer.isLockDecaying();
                BlockHitResult clip = level.clip(new ClipContext(
                        bowTip, targetAim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, archer));
                Vec3 end = clip.getType() != HitResult.Type.MISS ? clip.getLocation() : targetAim;

                if (decaying) {
                    // 掩体遮挡双倍衰减中：光束断成冷青灰碎段，直观显示视线被挡住、正在脱锁。
                    int segs = 6;
                    for (int i = 0; i < segs; i += 2) {
                        double t0 = i / (double) segs;
                        double t1 = (i + 0.8D) / (double) segs;
                        Vec3 a = bowTip.lerp(end, t0);
                        Vec3 b = bowTip.lerp(end, t1);
                        drawRibbon(vc, mat, cam, a.x, a.y, a.z, b.x, b.y, b.z, 0.018D, 0x94CBE8, 0.55D);
                    }
                } else {
                    double outerW = Mth.lerp(prog, 0.042D, 0.020D);
                    double coreW = Mth.lerp(prog, 0.014D, 0.008D);
                    int rgb = prog < 0.55F ? amber : orange;
                    double alpha = Mth.lerp(prog, 0.36D, 0.82D);
                    drawRibbon(vc, mat, cam, bowTip.x, bowTip.y, bowTip.z, end.x, end.y, end.z,
                            outerW, rgb, alpha * 0.45D);
                    drawRibbon(vc, mat, cam, bowTip.x, bowTip.y, bowTip.z, end.x, end.y, end.z,
                            coreW, rgb, alpha);
                    drawStarPoint(vc, mat, cam, bowTip, 0.18D + 0.12D * prog, rgb, 0.90D);
                }
            }
            case CONFIRMED -> {
                // 使用服务端进入 CONFIRMED 瞬间锁死的固定方向，不再追踪玩家！
                Vec3 fixedDir = new Vec3(archer.getLockDirX(), archer.getLockDirY(), archer.getLockDirZ());
                if (fixedDir.lengthSqr() < 1.0E-5D) {
                    fixedDir = liveDir;
                } else {
                    fixedDir = fixedDir.normalize();
                }
                Vec3 origin = eye.add(fixedDir.scale(0.55D)).add(0.0D, -0.10D, 0.0D);
                Vec3 far = origin.add(fixedDir.scale(EnemyLock.DEFAULT_CONFIG.range()));
                BlockHitResult clip = level.clip(new ClipContext(
                        origin, far, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, archer));
                Vec3 end = clip.getType() != HitResult.Type.MISS ? clip.getLocation() : far;

                drawRibbon(vc, mat, cam, origin.x, origin.y, origin.z, end.x, end.y, end.z,
                        0.048D, redOrange, 0.42D);
                drawRibbon(vc, mat, cam, origin.x, origin.y, origin.z, end.x, end.y, end.z,
                        0.018D, redOrange, 0.96D);
                drawRibbon(vc, mat, cam, origin.x, origin.y, origin.z, end.x, end.y, end.z,
                        0.007D, 0xFFFFFF, 0.90D);
                drawStarPoint(vc, mat, cam, origin, 0.30D, redOrange, 0.96D);
            }
            default -> {
            }
        }
        pose.popPose();
    }

    private static void drawStarPoint(VertexConsumer vc, PoseStack.Pose mat, Vec3 cam,
                                      Vec3 center, double r, int rgb, double alpha) {
        drawRibbon(vc, mat, cam, center.x - r, center.y, center.z,
                center.x + r, center.y, center.z, 0.022D, rgb, alpha);
        drawRibbon(vc, mat, cam, center.x, center.y - r, center.z,
                center.x, center.y + r, center.z, 0.022D, rgb, alpha);
        drawRibbon(vc, mat, cam, center.x, center.y, center.z - r,
                center.x, center.y, center.z + r, 0.022D, rgb, alpha);
    }

    // ============================================================ S26.2 低理智异常感知扫描波与残影

    /** 玩家脚下扩散的淡紫细扫描环（0 → 16 格），扫过异常目标瞬间点亮它们的真实破绽残影。 */
    private static void drawPerceptionWave(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                           Vec3 playerPos, float wave) {
        double radius = Math.max(0.6D, wave * Perception.RADIUS);
        double fade = wave < 0.15F ? (wave / 0.15D) : (1.0D - (wave - 0.15D) / 0.85D);
        double alpha = Mth.clamp(fade, 0.0D, 1.0D) * 0.58D;
        if (alpha <= 0.01D) {
            return;
        }
        pose.pushPose();
        pose.translate(playerPos.x - cam.x, playerPos.y + 0.08D - cam.y, playerPos.z - cam.z);
        PoseStack.Pose mat = pose.last();
        drawLocalRing(vc, mat, radius, 0.075D, 0xC696FF, alpha, 64);
        if (radius > 1.2D) {
            drawLocalRing(vc, mat, radius - 0.55D, 0.030D, 0x9B6BFF, alpha * 0.45D, 56);
        }
        pose.popPose();
    }

    /**
     * M1_DISGUISED（未暴走伪装清醒体）的真实破绽残影：
     * 在它身侧错位闪现一帧「弓背前扑、歪头张爪、双目微红」的暗紫猎杀虚影，一眼剧透它的伪装！
     */
    private static void drawDisguisedPhantom(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                             Vec3 mobPos, float yawDegrees, float intensity,
                                             double seconds) {
        float a = Mth.clamp(intensity, 0.0F, 1.0F);
        if (a <= 0.01F) {
            return;
        }
        double yaw = Math.toRadians(yawDegrees);
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double rx = Math.cos(yaw);
        double rz = Math.sin(yaw);
        // 微微错位到身体前右方 0.42 格，像灵魂/真身迫不及待要扑出去。
        double jitter = 0.03D * Math.sin(seconds * 26.0D);
        double ox = mobPos.x + rx * 0.36D + fx * (0.28D + jitter);
        double oy = mobPos.y;
        double oz = mobPos.z + rz * 0.36D + fz * (0.28D + jitter);

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose mat = pose.last();
        int mainRgb = 0xC696FF;
        int clawRgb = 0xF472B6;
        double baseA = 0.88D * a;

        // 弓背脊柱 + 宽肩（明显前倾 35° 的扑杀姿势）
        double hipX = ox - fx * 0.12D, hipY = oy + 0.82D, hipZ = oz - fz * 0.12D;
        double shX = ox + fx * 0.28D, shY = oy + 1.38D, shZ = oz + fz * 0.28D;
        drawRibbon(vc, mat, cam, hipX, hipY, hipZ, shX, shY, shZ, 0.038D, mainRgb, baseA * 0.85D);
        double lShX = shX - rx * 0.42D, lShZ = shZ - rz * 0.42D;
        double rShX = shX + rx * 0.42D, rShZ = shZ + rz * 0.42D;
        drawRibbon(vc, mat, cam, lShX, shY, lShZ, rShX, shY, rShZ, 0.034D, mainRgb, baseA);

        // 歪头轮廓 + 一对醒目紫红眼裂
        double headX = shX + fx * 0.18D + rx * 0.08D;
        double headY = shY + 0.30D;
        double headZ = shZ + fz * 0.18D + rz * 0.08D;
        double hr = 0.24D;
        drawRibbon(vc, mat, cam, headX - rx * hr, headY + hr, headZ - rz * hr,
                headX + rx * hr, headY + hr, headZ + rz * hr, 0.026D, mainRgb, baseA);
        drawRibbon(vc, mat, cam, headX - rx * hr, headY - hr * 0.8D, headZ - rz * hr,
                headX + rx * hr, headY - hr * 0.8D, headZ + rz * hr, 0.026D, mainRgb, baseA);
        drawRibbon(vc, mat, cam, headX - rx * hr, headY - hr * 0.8D, headZ - rz * hr,
                headX - rx * hr, headY + hr, headZ - rz * hr, 0.026D, mainRgb, baseA);
        drawRibbon(vc, mat, cam, headX + rx * hr, headY - hr * 0.8D, headZ + rz * hr,
                headX + rx * hr, headY + hr, headZ + rz * hr, 0.026D, mainRgb, baseA);
        // 双目微光（朝前偏出）
        double eyeY = headY + 0.04D;
        double eyeFX = headX + fx * 0.16D, eyeFZ = headZ + fz * 0.16D;
        drawRibbon(vc, mat, cam, eyeFX - rx * 0.14D, eyeY, eyeFZ - rz * 0.14D,
                eyeFX - rx * 0.04D, eyeY + 0.03D, eyeFZ - rz * 0.04D, 0.032D, 0xFF5678, baseA);
        drawRibbon(vc, mat, cam, eyeFX + rx * 0.04D, eyeY + 0.03D, eyeFZ + rz * 0.04D,
                eyeFX + rx * 0.14D, eyeY, eyeFZ + rz * 0.14D, 0.032D, 0xFF5678, baseA);

        // 双臂向前下方张爪扑出 + 三道锋利爪痕
        double lHandX = lShX + fx * 0.72D, lHandY = oy + 0.92D, lHandZ = lShZ + fz * 0.72D;
        double rHandX = rShX + fx * 0.72D, rHandY = oy + 0.92D, rHandZ = rShZ + fz * 0.72D;
        drawRibbon(vc, mat, cam, lShX, shY, lShZ, lHandX, lHandY, lHandZ, 0.030D, mainRgb, baseA);
        drawRibbon(vc, mat, cam, rShX, shY, rShZ, rHandX, rHandY, rHandZ, 0.030D, mainRgb, baseA);
        for (int c = -1; c <= 1; c++) {
            double spread = c * 0.10D;
            drawRibbon(vc, mat, cam, lHandX, lHandY, lHandZ,
                    lHandX + fx * 0.34D + rx * spread, lHandY - 0.16D, lHandZ + fz * 0.34D + rz * spread,
                    0.024D, clawRgb, baseA);
            drawRibbon(vc, mat, cam, rHandX, rHandY, rHandZ,
                    rHandX + fx * 0.34D + rx * spread, rHandY - 0.16D, rHandZ + fz * 0.34D + rz * spread,
                    0.024D, clawRgb, baseA);
        }
        pose.popPose();
    }

    /**
     * M2_OPPORTUNIST（假重刃/投机者）的真实破绽残影：
     * 在其躯干与大剑旁闪现一道青紫「反手快扫弧刃」+ 后撤残线，剧透它并非笨重下劈而是反手横扫！
     */
    private static void drawOpportunistPhantom(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                               Vec3 mobPos, float yawDegrees, float intensity,
                                               double seconds) {
        float a = Mth.clamp(intensity, 0.0F, 1.0F);
        if (a <= 0.01F) {
            return;
        }
        double yaw = Math.toRadians(yawDegrees);
        double baseA = 0.90D * a;

        // 水平腰际的青紫反手横扫弧刃（半径 1.45 格，横跨 170°，明显区别于真重刃的正面下劈）
        pose.pushPose();
        pose.translate(mobPos.x - cam.x, mobPos.y + 1.12D - cam.y, mobPos.z - cam.z);
        PoseStack.Pose arcMat = pose.last();
        double sweepShift = Math.sin(seconds * 5.0D) * 0.18D;
        double start = yaw - Math.toRadians(85.0D) + sweepShift;
        double end = yaw + Math.toRadians(85.0D) + sweepShift;
        drawTriArc(vc, arcMat, start, end, 1.28D, 1.56D, 24, 0x73ECF3, (float) (baseA * 0.85D));
        drawTriArc(vc, arcMat, start + 0.15D, end - 0.15D, 1.06D, 1.22D, 20, 0xC696FF, (float) (baseA * 0.65D));
        pose.popPose();

        // 补两道向后的敏捷撤步残影线，提示「打完即退」特性。
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double rx = Math.cos(yaw);
        double rz = Math.sin(yaw);
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose mat = pose.last();
        for (int side = -1; side <= 1; side += 2) {
            double bx = mobPos.x + rx * side * 0.42D;
            double bz = mobPos.z + rz * side * 0.42D;
            drawRibbon(vc, mat, cam, bx, mobPos.y + 1.35D, bz,
                    bx - fx * 0.95D, mobPos.y + 1.15D, bz - fz * 0.95D,
                    0.028D, 0xC696FF, baseA * 0.78D);
        }
        pose.popPose();
    }

    /**
     * 公共逆向扫描轮廓（淡紫色 {@code #C696FF} 的头部 / 肩部 / 刃部简约线框）。
     * 同一条几何带也可供 S26.3 的 M12 拟态终端复用（把实体自身坐标与朝向传进来即可）。
     *
     * <p>所有线段都是 3D 相机朝向三角条带 + {@code dragonRays}（深度测试开启），
     * 因此只会画在实体旁侧可见的一层，不会穿实体墙、不复制实体、不描矩形红框。
     *
     * @param x         实体脚底 x
     * @param y         实体脚底 y
     * @param z         实体脚底 z
     * @param yawDegrees 实体躯干朝向（用于确定「旁侧」偏移的方向）
     * @param scale     整体缩放
     * @param intensity 0..1 脉冲强度（随它闪现 / 消散）
     * @param rgb       线框颜色（异常感知用 0xC696FF）
     */
    public static void drawReverseScanSilhouette(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                                 double x, double y, double z, float yawDegrees,
                                                 float scale, float intensity, int rgb) {
        float a = Mth.clamp(intensity, 0.0F, 1.0F);
        if (a <= 0.0F) {
            return;
        }
        double yaw = Math.toRadians(yawDegrees);
        // 旁侧微错位：实体右方 0.36 格；脉冲越弱越向上漂散。
        double ox = x + Math.cos(yaw) * 0.36D * scale;
        double oy = y + (1.0D - a) * 0.06D;
        double oz = z + Math.sin(yaw) * 0.36D * scale;

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose mat = pose.last();
        int col = RuneGeometry.color(rgb, 0.75D * a);
        double hw = 0.27D * scale;
        double top = oy + 2.02D * scale;
        double bottom = oy + 1.48D * scale;
        // 头部：上下面四边 + 四条竖棱。
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                double cx = ox + sx * hw;
                double cz = oz + sz * hw;
                drawRibbonColored(vc, mat, cam, cx, bottom, cz, cx, top, cz, 0.020D, col);
                drawRibbonColored(vc, mat, cam, ox - hw, top, cz, ox + hw, top, cz, 0.018D, col);
                drawRibbonColored(vc, mat, cam, ox - hw, bottom, cz, ox + hw, bottom, cz, 0.018D, col);
            }
        }
        // 肩线：横跨双肩 + 两条向下的上臂轮廓。
        double shoulder = oy + 1.34D * scale;
        drawRibbonColored(vc, mat, cam, ox - 0.46D * scale, shoulder, oz,
                ox + 0.46D * scale, shoulder, oz, 0.024D, col);
        drawRibbonColored(vc, mat, cam, ox - 0.46D * scale, shoulder, oz,
                ox - 0.40D * scale, oy + 0.90D * scale, oz, 0.020D, col);
        drawRibbonColored(vc, mat, cam, ox + 0.46D * scale, shoulder, oz,
                ox + 0.40D * scale, oy + 0.90D * scale, oz, 0.020D, col);
        // 刃部：从右手向下斜出的简约剑刃线。
        int bladeCol = RuneGeometry.color(rgb, 0.90D * a);
        drawRibbonColored(vc, mat, cam, ox + 0.44D * scale, oy + 1.02D * scale, oz,
                ox + 0.72D * scale, oy + 0.34D * scale, oz, 0.026D, bladeCol);
        drawRibbonColored(vc, mat, cam, ox + 0.36D * scale, oy + 0.98D * scale, oz,
                ox + 0.56D * scale, oy + 1.02D * scale, oz, 0.022D, bladeCol);
        pose.popPose();
    }

    private static void drawRibbonColored(VertexConsumer vc, PoseStack.Pose mat, Vec3 cam,
                                          double ax, double ay, double az,
                                          double bx, double by, double bz,
                                          double halfWidth, int packedArgb) {
        int a = (packedArgb >>> 24) & 0xFF;
        if (a <= 0) {
            return;
        }
        int rgb = packedArgb & 0xFFFFFF;
        drawRibbon(vc, mat, cam, ax, ay, az, bx, by, bz, halfWidth, rgb, a / 255.0D);
    }

    /** M4_OVERDRAFT：周身向下剥落的加粗紫青能量螺旋 + 两段逆向崩裂符文环，直观表达「正在透支烧脑」。 */
    private static void drawOverdraftLeak(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                          Vec3 mobPos, float intensity, double seconds) {
        float a = Mth.clamp(intensity, 0.0F, 1.0F);
        if (a <= 0.01F) {
            return;
        }
        double rx = mobPos.x;
        double ry = mobPos.y;
        double rz = mobPos.z;
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose mat = pose.last();
        for (int strand = 0; strand < 4; strand++) {
            double baseAngle = seconds * 1.15D + strand * (Math.PI * 0.5D);
            for (int dash = 0; dash < 5; dash++) {
                double t = (seconds * 0.65D + dash * 0.20D + strand * 0.08D) % 1.0D;
                double y0 = ry + 2.10D - t * 1.85D;
                double y1 = y0 - 0.22D * (1.0D - t * 0.30D);
                double angle0 = baseAngle + t * 3.4D;
                double angle1 = angle0 + 0.36D;
                double radius = 0.62D;
                double x0 = rx + Math.cos(angle0) * radius;
                double z0 = rz + Math.sin(angle0) * radius;
                double x1 = rx + Math.cos(angle1) * radius;
                double z1 = rz + Math.sin(angle1) * radius;
                int rgb = ((dash + strand) & 1) == 0 ? 0xC696FF : 0x50EBF2;
                double alpha = a * (0.94D - t * 0.35D);
                drawRibbon(vc, mat, cam, x0, y0, z0, x1, y1, z1, 0.042D, rgb, alpha);
            }
        }
        pose.popPose();

        // 胸口 / 头顶两圈逆向崩裂的微小紫青符文碎片环。
        for (int ring = 0; ring < 2; ring++) {
            pose.pushPose();
            pose.translate(rx - cam.x, ry + (ring == 0 ? 1.25D : 1.92D) - cam.y, rz - cam.z);
            PoseStack.Pose rMat = pose.last();
            double spin = -seconds * (ring == 0 ? 1.8D : 2.5D);
            double rad = ring == 0 ? 0.78D : 0.52D;
            for (int seg = 0; seg < 3; seg++) {
                double a0 = spin + seg * (Math.PI * 2.0D / 3.0D);
                drawTriArc(vc, rMat, a0, a0 + 1.15D, rad - 0.032D, rad + 0.032D, 8,
                        ring == 0 ? 0xC696FF : 0x50EBF2, a * 0.85F);
            }
            pose.popPose();
        }
    }

    /**
     * S28 M6_HOLLOW（虚刃狂信徒）的异常感知破绽残影：
     * 在其右肩上方脉冲闪现一道高举的淡紫白巨型弯月镰弧，直接揭露其「扛肩广域物理重斩」身份。
     */
    private static void drawHollowPhantom(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                          Vec3 mobPos, float yawDegrees, float intensity,
                                          double seconds) {
        float a = Mth.clamp(intensity, 0.0F, 1.0F);
        if (a <= 0.01F) {
            return;
        }
        double yaw = Math.toRadians(yawDegrees);
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double rx = Math.cos(yaw);
        double rz = Math.sin(yaw);
        double baseA = 0.90D * a;
        double lift = 0.06D * Math.sin(seconds * 4.5D);

        // 右肩斜向后上方延伸的巨镰长柄与月牙镰钩残影
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose mat = pose.last();
        double hx0 = mobPos.x + rx * 0.42D + fx * 0.35D;
        double hy0 = mobPos.y + 1.15D + lift;
        double hz0 = mobPos.z + rz * 0.42D + fz * 0.35D;
        double hx1 = mobPos.x + rx * 0.56D - fx * 0.82D;
        double hy1 = mobPos.y + 2.38D + lift;
        double hz1 = mobPos.z + rz * 0.56D - fz * 0.82D;
        drawRibbon(vc, mat, cam, hx0, hy0, hz0, hx1, hy1, hz1, 0.032D, 0xC696FF, baseA);
        // 弯月巨镰刃（两段折弧）
        double bx1 = hx1 + fx * 0.72D + rx * 0.12D;
        double by1 = hy1 + 0.12D;
        double bz1 = hz1 + fz * 0.72D + rz * 0.12D;
        double bx2 = bx1 + fx * 0.42D;
        double by2 = by1 - 0.52D;
        double bz2 = bz1 + fz * 0.42D;
        drawRibbon(vc, mat, cam, hx1, hy1, hz1, bx1, by1, bz1, 0.052D, 0xF3DEFF, baseA);
        drawRibbon(vc, mat, cam, bx1, by1, bz1, bx2, by2, bz2, 0.044D, 0xFFB5E8, baseA);
        pose.popPose();

        // 脚下 160° 广域重斩预警虚弧
        pose.pushPose();
        pose.translate(mobPos.x - cam.x, mobPos.y + 0.12D - cam.y, mobPos.z - cam.z);
        drawTriArc(vc, pose.last(), yaw - Math.toRadians(80.0D), yaw + Math.toRadians(80.0D),
                1.42D, 1.56D, 22, 0xC696FF, (float) (baseA * 0.72D));
        pose.popPose();
    }

    /** S29 M11 拾取者吞噬临时资源后的金黄过载光环（旋转双弧 + 头顶金环），提示击杀可夺双倍奖励。 */
    private static void drawScavengerBuffAura(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                              TrialHumanoid scav, double seconds, float partialTick) {
        Vec3 pos = scav.getPosition(partialTick);
        double spin = seconds * 3.6D;
        pose.pushPose();
        pose.translate(pos.x - cam.x, pos.y + 0.14D - cam.y, pos.z - cam.z);
        for (int i = 0; i < 3; i++) {
            double a0 = spin + i * (Math.PI * 2.0D / 3.0D);
            drawTriArc(vc, pose.last(), a0, a0 + 1.25D, 0.62D, 0.72D, 10, 0xFFD24D, 0.90F);
        }
        pose.popPose();

        pose.pushPose();
        pose.translate(pos.x - cam.x, pos.y + 1.98D - cam.y, pos.z - cam.z);
        double bob = 0.28D + 0.04D * Math.sin(seconds * 6.5D);
        drawTriRing(vc, pose.last(), bob, 0.024D, 0xFFF2A6, 0.88F, 22);
        pose.popPose();
    }

    /**
     * S30 M8 解析者背后 3 枚悬浮自适应几何片：
     * 未点亮呈暗石青线框；按当前解析层数（1..3）依次点亮为近战琥珀金 / 远程青蓝 / 法术紫晶，
     * 远距一眼即可判断该切哪种伤害输出！
     */
    private static void drawAnalyzerShards(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                           TrialHumanoid mob, double seconds, float partialTick,
                                           double scale) {
        Vec3 pos = mob.getPosition(partialTick);
        double yaw = Math.toRadians(Mth.rotLerp(partialTick, mob.yBodyRotO, mob.yBodyRot));
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double rx = Math.cos(yaw);
        double rz = Math.sin(yaw);
        int stacks = mob.getAdaptStacks();
        AdaptiveArmor.DamageCategory cat = mob.getAdaptCategory();
        int litRgb = switch (cat) {
            case MELEE -> 0xFFB84D;
            case RANGED -> 0x5CEBF5;
            case MAGIC -> 0xB07CFF;
            default -> 0x9BB0C8;
        };

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose mat = pose.last();
        double[] sideOffsets = {-0.58D * scale, 0.0D, 0.58D * scale};
        double[] yOffsets = {1.58D * scale, 1.94D * scale, 1.58D * scale};
        double[] backOffsets = {0.42D * scale, 0.54D * scale, 0.42D * scale};

        for (int i = 0; i < 3; i++) {
            boolean lit = i < stacks;
            int rgb = lit ? litRgb : 0x7A8BA3;
            double alpha = lit ? 0.94D : 0.46D;
            double bob = Math.sin(seconds * (lit ? 3.8D : 1.6D) + i * 2.1D) * 0.06D * scale;
            double cx = pos.x - fx * backOffsets[i] + rx * sideOffsets[i];
            double cy = pos.y + yOffsets[i] + bob;
            double cz = pos.z - fz * backOffsets[i] + rz * sideOffsets[i];
            double h = (lit ? 0.25D : 0.19D) * scale;
            double w = (lit ? 0.15D : 0.11D) * scale;
            double hw = (lit ? 0.022D : 0.015D) * Math.max(1.0D, scale * 0.85D);
            // 菱形几何棱晶 4 条主边 + 中心亮点竖脊
            double lx = cx - rx * w, lz = cz - rz * w;
            double rrx = cx + rx * w, rrz = cz + rz * w;
            drawRibbon(vc, mat, cam, cx, cy + h, cz, lx, cy, lz, hw, rgb, alpha);
            drawRibbon(vc, mat, cam, cx, cy + h, cz, rrx, cy, rrz, hw, rgb, alpha);
            drawRibbon(vc, mat, cam, cx, cy - h, cz, lx, cy, lz, hw, rgb, alpha);
            drawRibbon(vc, mat, cam, cx, cy - h, cz, rrx, cy, rrz, hw, rgb, alpha);
            if (lit) {
                drawRibbon(vc, mat, cam, cx, cy - h * 0.55D, cz, cx, cy + h * 0.55D, cz, 0.024D * scale, 0xFFFFFF, 0.85D);
            }
        }
        pose.popPose();
    }

    /**
     * S31 B1 Relc 终端仲裁机专属 3D 视觉：
     * <ul>
     *   <li>肩后三段机械模块指示环（随当前激活模块切换重刃琥珀/速袭青蓝/长弓银白）；</li>
     *   <li>BOW 模块或瞄准姿态：右手前方展开 3D 全息机械能量长弓与蓄能光弦；</li>
     *   <li>P2/P3：按 1.95x 巨型比例浮现 3 枚解析护甲棱晶；</li>
     *   <li>P3 装甲破损态：胸腹周围脉冲银琥珀高压放电弧。</li>
     * </ul>
     */
    private static void drawArbiterVisuals(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                           TrialHumanoid boss, double seconds, float partialTick) {
        Vec3 pos = boss.getPosition(partialTick);
        double yaw = Math.toRadians(Mth.rotLerp(partialTick, boss.yBodyRotO, boss.yBodyRot));
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double rx = Math.cos(yaw);
        double rz = Math.sin(yaw);
        BossBrain.Phase phase = boss.getBossPhase();
        BossBrain.Arbiter.Module mod = boss.getArbiterModule();

        int modRgb = switch (mod) {
            case HEAVY -> 0xFFB84D;
            case STRIKER -> 0x5CEBF5;
            case BOW -> 0xB8E6FF;
        };

        // 1. 巨型脚下战术定标环（半径 1.45，清晰界定 2.05x 体型锚点与当前模块色）
        pose.pushPose();
        pose.translate(pos.x - cam.x, pos.y + 0.08D - cam.y, pos.z - cam.z);
        double spin = seconds * (phase == BossBrain.Phase.PHASE_3 ? 2.2D : 1.1D);
        for (int i = 0; i < 3; i++) {
            double a0 = spin + i * (Math.PI * 2.0D / 3.0D);
            drawTriArc(vc, pose.last(), a0, a0 + 1.35D, 1.38D, 1.48D, 12, modRgb, 0.72F);
        }
        pose.popPose();

        // 2. P2/P3 背后 3 枚巨型自适应解析棱晶（与 M8 同一视觉语言，按体型放大至 1.85x）
        if (phase != BossBrain.Phase.PHASE_1) {
            drawAnalyzerShards(vc, pose, cam, boss, seconds, partialTick, 1.85D);
        }

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose mat = pose.last();

        // 3. 长弓模块：右手前方展开 3D 机械全息长弓与蓄能光弦
        if (mod == BossBrain.Arbiter.Module.BOW || boss.getCombatPose() == CombatPose.ARBITER_BOW_LOCK) {
            double bx = pos.x + fx * 1.15D - rx * 0.45D;
            double by = pos.y + 2.65D;
            double bz = pos.z + fz * 1.15D - rz * 0.45D;
            double topX = bx - fx * 0.28D, topY = by + 1.05D, topZ = bz - fz * 0.28D;
            double botX = bx - fx * 0.28D, botY = by - 1.05D, botZ = bz - fz * 0.28D;
            double midX = bx + fx * 0.24D, midZ = bz + fz * 0.24D;
            double pull = 0.22D + 0.55D * boss.getLockProgress();
            double strX = topX - fx * pull, strZ = topZ - fz * pull;
            drawRibbon(vc, mat, cam, midX, by + 0.25D, midZ, topX, topY, topZ, 0.048D, 0x73ECF3, 0.92D);
            drawRibbon(vc, mat, cam, midX, by - 0.25D, midZ, botX, botY, botZ, 0.048D, 0x73ECF3, 0.92D);
            drawRibbon(vc, mat, cam, midX, by - 0.25D, midZ, midX, by + 0.25D, midZ, 0.056D, 0xFFFFFF, 0.95D);
            drawRibbon(vc, mat, cam, topX, topY, topZ, strX, by, strZ, 0.018D, 0xFFFFFF, 0.90D);
            drawRibbon(vc, mat, cam, botX, botY, botZ, strX, by, strZ, 0.018D, 0xFFFFFF, 0.90D);
        }

        // 4. P3 装甲破损态：胸腹高压银琥珀放电火花弧
        if (phase == BossBrain.Phase.PHASE_3) {
            for (int i = 0; i < 4; i++) {
                double t = (seconds * 3.4D + i * 0.77D) % 1.0D;
                if (t > 0.45D) {
                    continue;
                }
                double a = i * 1.57D + Math.floor(seconds * 5.0D) * 0.9D;
                double y0 = pos.y + 1.5D + (i % 2) * 1.1D;
                double r0 = 0.78D;
                double x0 = pos.x + Math.cos(a) * r0, z0 = pos.z + Math.sin(a) * r0;
                double x1 = pos.x + Math.cos(a + 0.45D) * (r0 + 0.36D);
                double z1 = pos.z + Math.sin(a + 0.45D) * (r0 + 0.36D);
                drawRibbon(vc, mat, cam, x0, y0, z0, x1, y0 + 0.32D, z1, 0.028D, 0xFFD97D, 0.88D);
            }
        }
        pose.popPose();
    }

    /**
     * S31 B2 幻信仰·无声祷告者专属 3D 视觉：
     * <ul>
     *   <li>未异化：脑后悬浮三段圣瓷冷青断环（清醒时清澈柔和；断供透支/理智跌落时转为紫白颤动裂环）；</li>
     *   <li>已异化（弑信者路线）：圣环碎灭，周身涌起猩红暗紫撕裂狂气双环与爪风弧！</li>
     * </ul>
     */
    private static void drawPrayerVisuals(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                          TrialHumanoid boss, double seconds, float partialTick) {
        Vec3 pos = boss.getPosition(partialTick);
        double yaw = Math.toRadians(Mth.rotLerp(partialTick, boss.yBodyRotO, boss.yBodyRot));
        boolean mutated = boss.isPrayerMutated();
        boolean strained = boss.isPrayerOverdrafting() || boss.getSanityRatio() < 0.70F;

        if (!mutated) {
            // 脑后竖立圣瓷悬浮断环（与头部轻微错位在后方 0.25 格，庄严神圣感拉满）
            double fx = -Math.sin(yaw);
            double fz = Math.cos(yaw);
            double hover = 0.18D + 0.05D * Math.sin((boss.tickCount + partialTick) * 0.10D);
            double jitter = strained ? Math.sin(seconds * 28.0D) * 0.035D : 0.0D;
            pose.pushPose();
            pose.translate(pos.x - fx * 0.28D - cam.x,
                    pos.y + 2.38D + hover + jitter - cam.y,
                    pos.z - fz * 0.28D - cam.z);
            pose.mulPose(Axis.YP.rotation((float) -yaw));
            pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
            PoseStack.Pose haloMat = pose.last();
            int haloRgb = strained ? 0xC696FF : 0xD8F4FF;
            int accentRgb = strained ? 0xFF8CC6 : 0x73ECF3;
            double spin = seconds * (strained ? -1.8D : 0.65D);
            double span = strained ? 1.05D : 1.52D;
            for (int i = 0; i < 3; i++) {
                double a0 = spin + i * (Math.PI * 2.0D / 3.0D);
                drawTriArc(vc, haloMat, a0, a0 + span, 0.56D, 0.64D, 12, haloRgb, 0.88F);
                drawTriArc(vc, haloMat, a0 + 0.15D, a0 + span - 0.15D, 0.42D, 0.46D, 10, accentRgb, 0.65F);
            }
            pose.popPose();
        } else {
            // 异化后：脚下与胸口涌动暗红紫狂暴碎环（直观宣告进入敌我不分弑信者形态）
            for (int ring = 0; ring < 2; ring++) {
                pose.pushPose();
                pose.translate(pos.x - cam.x, pos.y + (ring == 0 ? 0.12D : 1.32D) - cam.y, pos.z - cam.z);
                double spin = seconds * (ring == 0 ? 3.2D : -4.0D);
                double rad = ring == 0 ? 1.05D : 0.82D;
                for (int i = 0; i < 4; i++) {
                    double a0 = spin + i * (Math.PI * 0.5D);
                    drawTriArc(vc, pose.last(), a0, a0 + 0.85D, rad - 0.045D, rad + 0.045D, 8,
                            (i & 1) == 0 ? 0xE03A68 : 0xB86BFF, 0.90F);
                }
                pose.popPose();
            }
        }
    }

    private static double smooth(float t) {
        double x = Mth.clamp(t, 0.0F, 1.0F);
        return x * x * (3.0D - 2.0D * x);
    }
}
