package com.ew.ew.client.enemy;

import com.ew.ew.EWMod;
import com.ew.ew.client.RuneGeometry;
import com.ew.ew.enemy.EnemyProfile;
import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.TrialHumanoid;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;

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

    private EnemyEffects() {
    }

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent.AfterTranslucentParticles event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || minecraft.player == null) {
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

        double seconds = (Util.getMillis() % 7_200_000L) / 1000.0D;
        java.util.List<TrialHumanoid> telegraphs = null;
        java.util.List<TrialHumanoid> casters = null;
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof TrialHumanoid humanoid) || !humanoid.isAlive()) {
                continue;
            }
            CombatPose poseNow = humanoid.getCombatPose();
            if (poseNow == CombatPose.CAST_NORMAL || poseNow == CombatPose.CAST_OVERDRAFT) {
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
        }
        if (telegraphs == null && casters == null) {
            return;
        }

        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();

        // Pass 1：半透明地面危险底面 —— 使用 RenderTypes.debugQuads()（标准 QUADS + 正常 Alpha 混合，不发白、不乱连三角形）
        if (telegraphs != null) {
            VertexConsumer fillVc = buffers.getBuffer(RenderTypes.debugQuads());
            for (TrialHumanoid humanoid : telegraphs) {
                drawTelegraphFill(fillVc, pose, camera.pos, humanoid, humanoid.getCombatPose());
            }
            buffers.endBatch(RenderTypes.debugQuads());
        }

        // Pass 2：清晰发光边框 / 进度线 / 敌方法阵 —— 使用 RenderTypes.dragonRays()（TRIANGLES，统一经 RuneGeometry.quad 提交 6 顶点）
        VertexConsumer lineVc = buffers.getBuffer(RenderTypes.dragonRays());
        if (telegraphs != null) {
            for (TrialHumanoid humanoid : telegraphs) {
                drawTelegraphBorder(lineVc, pose, camera.pos, humanoid, humanoid.getCombatPose());
            }
        }
        if (casters != null) {
            for (TrialHumanoid humanoid : casters) {
                drawSeal(lineVc, pose, camera.pos, humanoid,
                        humanoid.getCombatPose() == CombatPose.CAST_OVERDRAFT, seconds);
            }
        }
        buffers.endBatch(RenderTypes.dragonRays());
    }

    private static boolean needsTelegraph(TrialHumanoid humanoid, CombatPose poseNow) {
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
    private static void drawTelegraphFill(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                          TrialHumanoid humanoid, CombatPose poseNow) {
        EnemyProfile.Entry profile = EnemyProfile.of(humanoid.getKind());
        int age = Math.max(0, humanoid.tickCount - humanoid.getPoseStartTick());
        double yawRad = Math.toRadians(humanoid.yBodyRot);

        pose.pushPose();
        pose.translate(humanoid.getX() - cam.x, humanoid.getY() - cam.y + 0.04D, humanoid.getZ() - cam.z);
        PoseStack.Pose mat = pose.last();

        if (poseNow == CombatPose.HEAVY_WINDUP) {
            float p = Mth.clamp(age / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, profile.reach(), Math.toRadians(55.0D), p, 0xFF9F2E, 0.22F, 0.42F);
        } else if (poseNow == CombatPose.OPPORTUNIST_SWEEP) {
            float p = Mth.clamp(age / 10.0F, 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, profile.reach(), Math.toRadians(95.0D), p, 0xFF3E4D, 0.22F, 0.44F);
        } else if (humanoid.getKind() == EnemyProfile.EnemyKind.M1_FERAL && humanoid.isTelegraphing()) {
            float p = Mth.clamp(age / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            fillLane(vc, mat, yawRad, 0.25D, profile.reach(), 0.85D, p, 0xC026D3, 0.20F, 0.42F);
        } else if (humanoid.getKind() == EnemyProfile.EnemyKind.M1_DISGUISED && humanoid.isSlashWindup()) {
            float p = Mth.clamp(age / 7.0F, 0.0F, 1.0F);
            fillSector(vc, mat, yawRad, profile.reach(), Math.toRadians(60.0D), p, 0xFF3E4D, 0.20F, 0.42F);
        }

        pose.popPose();
    }

    /** Pass 2：高对比度发光边界线与前沿进度线（抬高 +0.015 防止和底面 Z-fighting）。 */
    private static void drawTelegraphBorder(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                            TrialHumanoid humanoid, CombatPose poseNow) {
        EnemyProfile.Entry profile = EnemyProfile.of(humanoid.getKind());
        int age = Math.max(0, humanoid.tickCount - humanoid.getPoseStartTick());
        double yawRad = Math.toRadians(humanoid.yBodyRot);

        pose.pushPose();
        pose.translate(humanoid.getX() - cam.x, humanoid.getY() - cam.y + 0.055D, humanoid.getZ() - cam.z);
        PoseStack.Pose mat = pose.last();

        if (poseNow == CombatPose.HEAVY_WINDUP) {
            float p = Mth.clamp(age / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            borderSector(vc, mat, yawRad, profile.reach(), Math.toRadians(55.0D), p, 0xFFD97D, 0.90F);
        } else if (poseNow == CombatPose.OPPORTUNIST_SWEEP) {
            float p = Mth.clamp(age / 10.0F, 0.0F, 1.0F);
            borderSector(vc, mat, yawRad, profile.reach(), Math.toRadians(95.0D), p, 0x73ECF3, 0.92F);
        } else if (humanoid.getKind() == EnemyProfile.EnemyKind.M1_FERAL && humanoid.isTelegraphing()) {
            float p = Mth.clamp(age / (float) Math.max(1, profile.windupTicks()), 0.0F, 1.0F);
            borderLane(vc, mat, yawRad, 0.25D, profile.reach(), 0.85D, p, 0xF472B6, 0.92F);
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

    private static double smooth(float t) {
        double x = Mth.clamp(t, 0.0F, 1.0F);
        return x * x * (3.0D - 2.0D * x);
    }
}
