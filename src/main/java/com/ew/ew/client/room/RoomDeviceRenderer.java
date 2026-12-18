package com.ew.ew.client.room;

import com.ew.ew.EWMod;
import com.ew.ew.client.RuneGeometry;
import com.ew.ew.client.enemy.EnemyEffects;
import com.ew.ew.enemy.BossBrain;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.TrialHumanoid;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomDevices.DeviceState;
import com.ew.ew.trial.room.RoomDevices.DeviceView;
import com.ew.ew.trial.room.RoomPlan;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.List;

/**
 * S26.3 房间装置的世界空间 3D 几何渲染器（纯客户端表现，只读 {@link ClientRoomStore}）。
 *
 * <p>严格沿用 26.1.2 实机验证过的双通道绘制规范：
 * <ul>
 *   <li>Pass 1：{@code RenderTypes.debugQuads()}（4 顶点 QUADS，标准 Alpha 混合：阵列核心实体面 / 终端全息屏底面）；</li>
 *   <li>Pass 2：{@code RenderTypes.dragonRays()}（6 顶点 TRIANGLES，全部经 {@link RuneGeometry#quad} 或 3D 三角条带提交：
 *       R1 观测旋转环、R2 切角菱形线框与地面四态供能光流、M12 扫描线与低理智内部残影）。</li>
 * </ul>
 * 所有动画统一使用 {@code gameTime + partialTick} 帧间插值，按距离裁剪（<= 42 格），零房间扫描。
 */
@EventBusSubscriber(modid = EWMod.MODID, value = Dist.CLIENT)
public final class RoomDeviceRenderer {

    private static final double CULL_DIST_SQ = 42.0D * 42.0D;

    private RoomDeviceRenderer() {
    }

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent.AfterTranslucentParticles event) {
        if (!ClientRoomStore.active()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        LocalPlayer player = minecraft.player;
        if (level == null || player == null) {
            return;
        }
        CameraRenderState camera = event.getLevelRenderState().cameraRenderState;
        PoseStack pose = event.getPoseStack();
        if (camera == null || camera.pos == null || pose == null) {
            return;
        }

        List<DeviceView> devices = ClientRoomStore.devices();
        if (devices.isEmpty()) {
            return;
        }

        float partialTick = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        double continuousTick = level.getGameTime() + partialTick;
        double seconds = continuousTick / 20.0D;
        Vec3 cam = camera.pos;
        Vec3 playerPos = player.getPosition(partialTick);

        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();

        // ---------------- Pass 1：半透明面片（R2 核心内面 + M12 终端全息屏底面）
        VertexConsumer quadVc = buffers.getBuffer(RenderTypes.debugQuads());
        for (DeviceView d : devices) {
            if (distSqTo(cam, d) > CULL_DIST_SQ) {
                continue;
            }
            switch (d.type()) {
                case R3_RECORD_TERMINAL -> drawRecord(quadVc, pose, cam, d, continuousTick, false);
                case R2_POWER_ARRAY -> drawPowerCoreFaces(quadVc, pose, cam, d, continuousTick, seconds);
                case M12_TERMINAL -> drawTerminalScreenFace(quadVc, pose, cam, playerPos, d, continuousTick);
                case R5_PRAYER_ALTAR -> drawPrayerAltar(quadVc, pose, cam, d, continuousTick, seconds, false);
                case R5_INNER_BASIN -> drawInnerBasin(quadVc, pose, cam, d, continuousTick, false);
                case EVENT_OPTION -> drawEventOption(quadVc, pose, cam, d, continuousTick, seconds, false);
                case R4_TEMP_CACHE -> drawTempCache(quadVc, pose, cam, d, continuousTick, seconds, false);
                case B1_MODULE_TERMINAL -> drawArbiterTerminal(quadVc, pose, cam, d, continuousTick, seconds, false);
                case B2_MANA_NODE -> drawPrayerManaNode(quadVc, pose, cam, level, d, continuousTick, seconds, partialTick, false);
                default -> {
                }
            }
        }
        buffers.endBatch(RenderTypes.debugQuads());

        // ---------------- Pass 2：锐利发光线条 / 圆环 / 光流 / 全息扫描 / 异常感知内部残影
        VertexConsumer lineVc = buffers.getBuffer(RenderTypes.dragonRays());
        boolean perceptionOn = EnemyEffects.isPerceptionActive();
        float perceptionPulse = EnemyEffects.currentPerceptionPulse();

        for (DeviceView d : devices) {
            if (distSqTo(cam, d) > CULL_DIST_SQ) {
                continue;
            }
            switch (d.type()) {
                case R1_OBSERVATION -> drawObservationGeometry(lineVc, pose, cam, d, seconds);
                case R2_POWER_ARRAY -> drawPowerArrayGeometry(lineVc, pose, cam, level, d,
                        continuousTick, seconds, partialTick);
                case M12_TERMINAL -> drawTerminalGeometry(lineVc, pose, cam, playerPos, d,
                        continuousTick, seconds, perceptionOn, perceptionPulse);
                case R3_RECORD_TERMINAL -> drawRecord(lineVc, pose, cam, d, continuousTick, true);
                case R5_PRAYER_ALTAR -> drawPrayerAltar(lineVc, pose, cam, d, continuousTick, seconds, true);
                case R5_INNER_BASIN -> drawInnerBasin(lineVc, pose, cam, d, continuousTick, true);
                case EVENT_OPTION -> drawEventOption(lineVc, pose, cam, d, continuousTick, seconds, true);
                case R4_BREAKABLE -> drawBreakableCue(lineVc, pose, cam, d, seconds);
                case R4_TEMP_CACHE -> drawTempCache(lineVc, pose, cam, d, continuousTick, seconds, true);
                case R6_HIDDEN_SWITCH -> drawHiddenSwitch(lineVc, pose, cam, playerPos, d,
                        seconds, perceptionOn, perceptionPulse);
                case SCOUT_PING -> drawScoutPing(lineVc, pose, cam, d, seconds);
                case B1_MODULE_TERMINAL -> drawArbiterTerminal(lineVc, pose, cam, d, continuousTick, seconds, true);
                case B1_COVER_PILLAR -> drawArbiterCoverPillar(lineVc, pose, cam, d, seconds);
                case B2_MANA_NODE -> drawPrayerManaNode(lineVc, pose, cam, level, d, continuousTick, seconds, partialTick, true);
            }
        }
        // S28 R5 内外环地面清晰界环（存在未中断祭坛时显示；玩家踏出外环即轻脉动淡紫提示进内环）。
        if (ClientRoomStore.roomKind() == RoomPlan.RoomKind.R5_PRAYER_HALL) {
            boolean altarActive = false;
            for (DeviceView d : devices) {
                if (d.type() == RoomDevices.DeviceType.R5_PRAYER_ALTAR && d.state() != DeviceState.DISABLED) {
                    altarActive = true;
                    break;
                }
            }
            if (altarActive) {
                drawR5BoundaryRing(lineVc, pose, cam, playerPos, seconds);
            }
        }
        buffers.endBatch(RenderTypes.dragonRays());
    }

    private static void drawRecord(VertexConsumer vc, PoseStack pose, Vec3 cam, DeviceView d,
                                   double tick, boolean edges) {
        pose.pushPose();
        pose.translate(d.x() + 0.5 - cam.x, d.y() + 2.035 - cam.y, d.z() + 0.5 - cam.z);
        if (d.state() == DeviceState.RECORD_COLLECTED) {
            if (edges) drawHorizontalRing(vc, pose.last(), 0.16, 0.012, 0x505D65, 0.48F, 24);
            pose.popPose();
            return;
        }
        float breath = (float) Math.sin(tick * 0.095 + d.id());
        if (edges) {
            for (int i = 0; i < 3; i++) {
                double a = tick * 0.035 + i * Math.PI * 2 / 3;
                drawHorizontalArc(vc, pose.last(), a, a + 1.75, 0.41, 0.434, 12,
                        0x89EDFF, 0.62F + 0.16F * breath);
            }
        }
        pose.translate(0, 0.43 + breath * 0.035, 0);
        pose.mulPose(Axis.YP.rotation((float) Math.atan2(facingX(d.facingOrdinal()), facingZ(d.facingOrdinal()))));
        pose.mulPose(Axis.XP.rotationDegrees(-90));
        PoseStack.Pose mat = pose.last();
        if (!edges) {
            debugQuad3D(vc, mat, -0.43,0,-0.27, 0.43,0,-0.27, 0.43,0,0.27, -0.43,0,0.27,
                    0x87E6F9, 0.26F);
        } else {
            int rim = RuneGeometry.color(0xC6F9FF, 0.86);
            for (int sign : new int[]{-1, 1}) {
                double x = sign * 0.43, z = sign * 0.27;
                RuneGeometry.quad(vc, mat, -0.44,z-0.009, 0.44,z-0.009, 0.44,z+0.009, -0.44,z+0.009, rim);
                RuneGeometry.quad(vc, mat, x-0.009,-0.27, x+0.009,-0.27, x+0.009,0.27, x-0.009,0.27, rim);
            }
            for (int i = 0; i < 3; i++) {
                double z = 0.12 - i * 0.12, end = 0.31 - i * 0.11;
                RuneGeometry.quad(vc, mat, -0.31,z-0.014, end,z-0.014, end,z+0.014, -0.31,z+0.014, rim);
            }
        }
        pose.popPose();
    }

    // ================================================================ S28 R5 祭坛 / 补给钵 / 界环 / 事件菱碑

    private static void drawPrayerAltar(VertexConsumer vc, PoseStack pose, Vec3 cam, DeviceView d,
                                        double tick, double seconds, boolean edges) {
        pose.pushPose();
        pose.translate(d.x() + 0.5D - cam.x, d.y() + 2.30D - cam.y, d.z() + 0.5D - cam.z);
        if (d.state() == DeviceState.DISABLED) {
            if (edges) {
                drawHorizontalRing(vc, pose.last(), 0.28D, 0.016D, 0x5B6F82, 0.52F, 24);
                drawHorizontalRing(vc, pose.last(), 0.14D, 0.010D, 0x8BA6BA, 0.42F, 16);
            }
            pose.popPose();
            return;
        }
        boolean channeling = d.state() == DeviceState.CHANNELING;
        float prog = d.durationTicks() > 0
                ? Mth.clamp(d.interactionTicks() / (float) d.durationTicks(), 0.0F, 1.0F)
                : 0.0F;
        double bob = Math.sin(tick * 0.10D + d.id()) * 0.055D;
        int mainRgb = channeling ? 0x73ECF3 : 0xD8EEFF;
        int accentRgb = channeling ? 0xFFFFFF : 0x8CCCF0;

        if (edges) {
            // 外层三段旋转祷告钟环
            double spin = seconds * (channeling ? 2.4D : 0.95D);
            for (int i = 0; i < 3; i++) {
                double a0 = spin + i * (Math.PI * 2.0D / 3.0D);
                drawHorizontalArc(vc, pose.last(), a0, a0 + 1.45D, 0.56D, 0.595D, 10, mainRgb, 0.80F);
            }
            // 引导打断期间：清晰青白填充弧
            if (channeling && prog > 0.01F) {
                drawHorizontalArc(vc, pose.last(), 0.0D, Math.PI * 2.0D * prog,
                        0.40D, 0.465D, 24, 0x5CEBF5, 0.95F);
            } else {
                drawHorizontalRing(vc, pose.last(), 0.36D, 0.014D, accentRgb, 0.55F, 24);
            }
            // 中央立起小香炉菱晶线框（世界坐标提交给 drawRibbon，保证任意视角与坐标下都面向镜头）
            pose.popPose();
            pose.pushPose();
            pose.translate(-cam.x, -cam.y, -cam.z);
            PoseStack.Pose wMat = pose.last();
            double cx = d.x() + 0.5D;
            double cy = d.y() + 2.42D + bob;
            double cz = d.z() + 0.5D;
            double rot = seconds * 1.1D + d.id();
            double r = 0.22D;
            double h = 0.36D;
            for (int i = 0; i < 4; i++) {
                double a = rot + i * Math.PI * 0.5D;
                double b = a + Math.PI * 0.5D;
                double ax = cx + Math.cos(a) * r, az = cz + Math.sin(a) * r;
                double bx = cx + Math.cos(b) * r, bz = cz + Math.sin(b) * r;
                drawRibbon(vc, wMat, cam, ax, cy, az, cx, cy + h, cz, 0.016D, mainRgb, 0.88D);
                drawRibbon(vc, wMat, cam, ax, cy, az, cx, cy - h, cz, 0.016D, accentRgb, 0.72D);
                drawRibbon(vc, wMat, cam, ax, cy, az, bx, cy, bz, 0.014D, mainRgb, 0.76D);
            }
        } else {
            pose.translate(0.0D, 0.12D + bob, 0.0D);
            pose.mulPose(Axis.YP.rotation((float) (seconds * 1.1D + d.id())));
            PoseStack.Pose cMat = pose.last();
            debugQuad3D(vc, cMat, -0.18D, 0.0D, 0.0D, 0.0D, 0.30D, 0.0D,
                    0.18D, 0.0D, 0.0D, 0.0D, -0.30D, 0.0D, mainRgb, 0.28F);
            debugQuad3D(vc, cMat, 0.0D, 0.0D, -0.18D, 0.0D, 0.30D, 0.0D,
                    0.0D, 0.0D, 0.18D, 0.0D, -0.30D, 0.0D, mainRgb, 0.28F);
        }
        pose.popPose();
    }

    private static void drawInnerBasin(VertexConsumer vc, PoseStack pose, Vec3 cam, DeviceView d,
                                       double tick, boolean edges) {
        pose.pushPose();
        pose.translate(d.x() + 0.5D - cam.x, d.y() + 1.18D - cam.y, d.z() + 0.5D - cam.z);
        if (d.state() != DeviceState.BASIN_READY) {
            if (edges) {
                drawHorizontalRing(vc, pose.last(), 0.24D, 0.010D, 0x566470, 0.32F, 16);
            }
            pose.popPose();
            return;
        }
        double wave = (tick * 0.032D + d.id() * 0.37D) % 1.0D;
        if (edges) {
            drawHorizontalRing(vc, pose.last(), 0.36D, 0.020D, 0x7CF2E8, 0.85F, 24);
            double rippleR = 0.18D + 0.34D * wave;
            drawHorizontalRing(vc, pose.last(), rippleR, 0.014D, 0xC8FFF8, (float) ((1.0D - wave) * 0.78D), 24);
        } else {
            debugQuad3D(vc, pose.last(),
                    -0.28D, 0.0D, -0.28D, 0.28D, 0.0D, -0.28D,
                    0.28D, 0.0D, 0.28D, -0.28D, 0.0D, 0.28D,
                    0x6CEAE0, 0.30F);
        }
        pose.popPose();
    }

    private static void drawEventOption(VertexConsumer vc, PoseStack pose, Vec3 cam, DeviceView d,
                                        double tick, double seconds, boolean edges) {
        int optIdx = RoomDevices.decodeEventOptionIndex(d.visualFlags());
        boolean chosen = d.state() == DeviceState.EVENT_CHOSEN;
        boolean locked = d.state() == DeviceState.EVENT_LOCKED;
        int mainRgb = chosen ? 0xFFE699 : locked ? 0x5B6673 : switch (optIdx) {
            case 0 -> 0x73ECF3;
            case 1 -> 0xC2E8FF;
            default -> 0x9FF5D0;
        };
        float alpha = locked ? 0.32F : (chosen ? 0.96F : 0.84F);
        double bob = locked ? 0.0D : Math.sin(tick * 0.095D + optIdx * 1.4D) * 0.05D;

        pose.pushPose();
        pose.translate(d.x() + 0.5D - cam.x, d.y() + 2.38D + bob - cam.y, d.z() + 0.5D - cam.z);
        if (edges) {
            // 底部选项环 + 对应索引刻度段（1/2/3 段直观区分选项 A/B/C）
            int segs = Math.min(3, optIdx + 1);
            double spin = seconds * (chosen ? 1.8D : 0.7D);
            for (int i = 0; i < segs; i++) {
                double a0 = spin + i * (Math.PI * 2.0D / segs);
                drawHorizontalArc(vc, pose.last(), a0, a0 + (Math.PI * 1.3D / segs),
                        0.42D, 0.455D, 10, mainRgb, alpha);
            }
            if (chosen) {
                drawHorizontalRing(vc, pose.last(), 0.56D, 0.022D, 0xFFF4C2, 0.90F, 28);
            }
            // 面向玩家的极简 Tale 悬浮选项碑框
            pose.translate(0.0D, 0.34D, 0.0D);
            pose.mulPose(Axis.YP.rotation((float) Math.atan2(facingX(d.facingOrdinal()), facingZ(d.facingOrdinal()))));
            pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
            PoseStack.Pose mat = pose.last();
            int rim = RuneGeometry.color(mainRgb, alpha);
            for (int sign : new int[]{-1, 1}) {
                double x = sign * 0.34D, z = sign * 0.44D;
                RuneGeometry.quad(vc, mat, -0.35D, z - 0.012D, 0.35D, z - 0.012D,
                        0.35D, z + 0.012D, -0.35D, z + 0.012D, rim);
                RuneGeometry.quad(vc, mat, x - 0.012D, -0.44D, x + 0.012D, -0.44D,
                        x + 0.012D, 0.44D, x - 0.012D, 0.44D, rim);
            }
            // 内框刻度横线表示选项序号
            for (int i = 0; i < segs; i++) {
                double z = 0.16D - i * 0.16D;
                RuneGeometry.quad(vc, mat, -0.20D, z - 0.016D, 0.20D, z - 0.016D,
                        0.20D, z + 0.016D, -0.20D, z + 0.016D, rim);
            }
        } else if (!locked) {
            pose.translate(0.0D, 0.34D, 0.0D);
            pose.mulPose(Axis.YP.rotation((float) Math.atan2(facingX(d.facingOrdinal()), facingZ(d.facingOrdinal()))));
            pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
            debugQuad3D(vc, pose.last(),
                    -0.33D, 0.0D, -0.43D, 0.33D, 0.0D, -0.43D,
                    0.33D, 0.0D, 0.43D, -0.33D, 0.0D, 0.43D,
                    mainRgb, chosen ? 0.34F : 0.22F);
        }
        pose.popPose();
    }

    private static void drawR5BoundaryRing(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                           Vec3 playerPos, double seconds) {
        double dist = Math.hypot(playerPos.x - 0.5D, playerPos.z - 0.5D);
        boolean outside = dist > RoomPlan.R5_INNER_RADIUS;
        float pulse = outside ? (0.55F + 0.35F * (float) Math.sin(seconds * 5.2D)) : 0.34F;
        int rgb = outside ? 0xC696FF : 0x9ED8E8;
        pose.pushPose();
        pose.translate(0.5D - cam.x, RoomPlan.FLOOR_Y + 1.06D - cam.y, 0.5D - cam.z);
        drawHorizontalRing(vc, pose.last(), RoomPlan.R5_INNER_RADIUS, outside ? 0.065D : 0.036D,
                rgb, pulse, 64);
        pose.popPose();
    }

    // ================================================================ S29 R4 白名单脆弱结构 & 临时资源箱

    /** 预设可破坏脆弱结构：完好时在朝向面浮现琥珀黄结构裂纹与破拆菱标，清晰引导玩家诱使 M10 砸穿。 */
    private static void drawBreakableCue(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                         DeviceView d, double seconds) {
        if (d.state() != DeviceState.STRUCTURE_INTACT) {
            return;
        }
        int fx = facingX(d.facingOrdinal());
        int fz = facingZ(d.facingOrdinal());
        float pulse = 0.62F + 0.30F * (float) Math.sin(seconds * 3.2D + d.id());
        pose.pushPose();
        pose.translate(d.x() + 0.5D + fx * 0.56D - cam.x,
                d.y() + 1.55D - cam.y,
                d.z() + 0.5D + fz * 0.56D - cam.z);
        pose.mulPose(Axis.YP.rotation((float) Math.atan2(fx, fz)));
        pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
        PoseStack.Pose mat = pose.last();
        int amber = RuneGeometry.color(0xFFC857, pulse);
        int bright = RuneGeometry.color(0xFFF0B3, pulse);
        // 工业破拆菱形警示框（宽 1.6 × 高 1.6）+ 两条断裂锯齿纹
        RuneGeometry.quad(vc, mat, -0.78D, -0.82D, 0.78D, -0.82D, 0.78D, -0.76D, -0.78D, -0.76D, amber);
        RuneGeometry.quad(vc, mat, -0.78D, 0.76D, 0.78D, 0.76D, 0.78D, 0.82D, -0.78D, 0.82D, amber);
        RuneGeometry.quad(vc, mat, -0.82D, -0.78D, -0.76D, -0.78D, -0.76D, 0.78D, -0.82D, 0.78D, amber);
        RuneGeometry.quad(vc, mat, 0.76D, -0.78D, 0.82D, -0.78D, 0.82D, 0.78D, 0.76D, 0.78D, amber);
        // 内部对角断裂斜线（直观表达「可破拆脆弱点」）
        RuneGeometry.quad(vc, mat, -0.42D, -0.45D, -0.35D, -0.45D, 0.42D, 0.45D, 0.35D, 0.45D, bright);
        RuneGeometry.quad(vc, mat, 0.35D, -0.45D, 0.42D, -0.45D, -0.35D, 0.45D, -0.42D, 0.45D, bright);
        pose.popPose();
    }

    /** 临时资源点：AVAILABLE 浮现金青跃动晶核；SEALED 呈暗青封存框；被抢夺或拾取后沉静熄灭。 */
    private static void drawTempCache(VertexConsumer vc, PoseStack pose, Vec3 cam, DeviceView d,
                                      double tick, double seconds, boolean edges) {
        boolean avail = d.state() == DeviceState.CACHE_AVAILABLE;
        boolean sealed = d.state() == DeviceState.CACHE_SEALED;
        boolean stolen = d.state() == DeviceState.CACHE_CONSUMED_BY_MOB;
        if (!avail && !sealed) {
            if (edges) {
                pose.pushPose();
                pose.translate(d.x() + 0.5D - cam.x, d.y() + 1.08D - cam.y, d.z() + 0.5D - cam.z);
                drawHorizontalRing(vc, pose.last(), 0.28D, 0.012D, stolen ? 0xA86B24 : 0x566470, 0.38F, 18);
                pose.popPose();
            }
            return;
        }
        int mainRgb = avail ? 0xFFD966 : 0x6D8AA0;
        int rimRgb = avail ? 0x73ECF3 : 0x8FA9BD;
        double bob = avail ? Math.sin(tick * 0.12D + d.id()) * 0.08D : 0.0D;

        if (edges) {
            pose.pushPose();
            pose.translate(d.x() + 0.5D - cam.x, d.y() + 1.15D - cam.y, d.z() + 0.5D - cam.z);
            double spin = seconds * (avail ? 2.2D : 0.45D);
            for (int i = 0; i < 3; i++) {
                double a0 = spin + i * (Math.PI * 2.0D / 3.0D);
                drawHorizontalArc(vc, pose.last(), a0, a0 + 1.30D, 0.42D, 0.46D, 10, rimRgb, avail ? 0.90F : 0.45F);
            }
            pose.popPose();

            pose.pushPose();
            pose.translate(-cam.x, -cam.y, -cam.z);
            PoseStack.Pose wMat = pose.last();
            double cx = d.x() + 0.5D;
            double cy = d.y() + 1.56D + bob;
            double cz = d.z() + 0.5D;
            double r = avail ? 0.24D : 0.18D;
            double h = avail ? 0.34D : 0.24D;
            for (int i = 0; i < 4; i++) {
                double a = spin + i * Math.PI * 0.5D;
                double b = a + Math.PI * 0.5D;
                double ax = cx + Math.cos(a) * r, az = cz + Math.sin(a) * r;
                double bx = cx + Math.cos(b) * r, bz = cz + Math.sin(b) * r;
                drawRibbon(vc, wMat, cam, ax, cy, az, cx, cy + h, cz, 0.018D, mainRgb, avail ? 0.92D : 0.48D);
                drawRibbon(vc, wMat, cam, ax, cy, az, cx, cy - h, cz, 0.018D, rimRgb, avail ? 0.80D : 0.40D);
                drawRibbon(vc, wMat, cam, ax, cy, az, bx, cy, bz, 0.016D, mainRgb, avail ? 0.84D : 0.42D);
            }
            pose.popPose();
        } else {
            pose.pushPose();
            pose.translate(d.x() + 0.5D - cam.x, d.y() + 1.56D + bob - cam.y, d.z() + 0.5D - cam.z);
            pose.mulPose(Axis.YP.rotation((float) (seconds * (avail ? 2.2D : 0.45D))));
            PoseStack.Pose cMat = pose.last();
            float a = avail ? 0.36F : 0.18F;
            debugQuad3D(vc, cMat, -0.20D, 0.0D, 0.0D, 0.0D, 0.28D, 0.0D,
                    0.20D, 0.0D, 0.0D, 0.0D, -0.28D, 0.0D, mainRgb, a);
            debugQuad3D(vc, cMat, 0.0D, 0.0D, -0.20D, 0.0D, 0.28D, 0.0D,
                    0.0D, 0.0D, 0.20D, 0.0D, -0.28D, 0.0D, mainRgb, a);
            pose.popPose();
        }
    }

    // ================================================================ S30 R6 双层认知隐藏机关 & 低理智共享标点

    /**
     * R6 隐藏认知机关（单套服务端碰撞，纯客户端高低理智双视野表现）：
     * <ul>
     *   <li>未触发且高理智：仅极近处（≤5 格）隐约可见极淡暗纹，不破坏秘密感；</li>
     *   <li>未触发且低理智（异常感知激活）：浮现鲜明紫青几何错位框 + 地面侧廊引导双箭头指向机关；</li>
     *   <li>任意队友触发后（SWITCH_TRIGGERED）：全员可见清亮青白已激活印记。</li>
     * </ul>
     */
    private static void drawHiddenSwitch(VertexConsumer vc, PoseStack pose, Vec3 cam, Vec3 playerPos,
                                         DeviceView d, double seconds,
                                         boolean perceptionOn, float perceptionPulse) {
        int fx = facingX(d.facingOrdinal());
        int fz = facingZ(d.facingOrdinal());
        if (d.state() == DeviceState.SWITCH_TRIGGERED) {
            pose.pushPose();
            pose.translate(d.x() + 0.5D - cam.x, d.y() + 2.25D - cam.y, d.z() + 0.5D - cam.z);
            drawHorizontalRing(vc, pose.last(), 0.36D, 0.018D, 0x73ECF3, 0.85F, 24);
            pose.popPose();
            return;
        }
        double dist = Math.hypot((d.x() + 0.5D) - playerPos.x, (d.z() + 0.5D) - playerPos.z);
        if (!perceptionOn) {
            // 高理智仅在贴近 ≤5 格时给一丝极淡暗灰微纹，留出纯靠观察发现的公平性。
            if (dist > 5.0D) {
                return;
            }
            pose.pushPose();
            pose.translate(d.x() + 0.5D + fx * 0.54D - cam.x, d.y() + 1.25D - cam.y, d.z() + 0.5D + fz * 0.54D - cam.z);
            pose.mulPose(Axis.YP.rotation((float) Math.atan2(fx, fz)));
            pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
            int subtle = RuneGeometry.color(0x9CB2C4, 0.20D);
            RuneGeometry.quad(vc, pose.last(), -0.18D, -0.015D, 0.18D, -0.015D, 0.18D, 0.015D, -0.18D, 0.015D, subtle);
            pose.popPose();
            return;
        }
        // 低理智异常感知视野：墙面几何错位紫青框 + 侧廊地面导向双箭头！
        float intensity = 0.58F + 0.42F * Math.max(perceptionPulse, (float) (0.5D + 0.5D * Math.sin(seconds * 3.8D)));
        double jitter = Math.sin(seconds * 7.0D + d.id()) * 0.04D;
        pose.pushPose();
        pose.translate(d.x() + 0.5D + fx * 0.58D - cam.x,
                d.y() + 1.25D + jitter - cam.y,
                d.z() + 0.5D + fz * 0.58D - cam.z);
        pose.mulPose(Axis.YP.rotation((float) Math.atan2(fx, fz)));
        pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
        PoseStack.Pose mat = pose.last();
        int violet = RuneGeometry.color(0xC696FF, intensity * 0.90F);
        int cyan = RuneGeometry.color(0x73ECF3, intensity * 0.95F);
        for (int s : new int[]{-1, 1}) {
            double o = s * 0.44D;
            RuneGeometry.quad(vc, mat, -0.45D, o - 0.016D, 0.45D, o - 0.016D, 0.45D, o + 0.016D, -0.45D, o + 0.016D, violet);
            RuneGeometry.quad(vc, mat, o - 0.016D, -0.45D, o + 0.016D, -0.45D, o + 0.016D, 0.45D, o - 0.016D, 0.45D, violet);
        }
        // 错位内菱形
        RuneGeometry.quad(vc, mat, -0.22D, -0.02D, 0.22D, -0.02D, 0.22D, 0.02D, -0.22D, 0.02D, cyan);
        RuneGeometry.quad(vc, mat, -0.02D, -0.22D, 0.02D, -0.22D, 0.02D, 0.22D, -0.02D, 0.22D, cyan);
        pose.popPose();

        // 地面认知路径引导环（沿同侧走廊 z = +3 与 z = -6 放两枚脉动光环，引导低理智侦察位走向机关）
        for (int gz : new int[]{4, -6}) {
            pose.pushPose();
            pose.translate(d.x() + 0.5D - cam.x, RoomPlan.FLOOR_Y + 1.05D - cam.y, gz + 0.5D - cam.z);
            drawHorizontalRing(vc, pose.last(), 0.52D, 0.032D, 0xC696FF, intensity * 0.72F, 20);
            pose.popPose();
        }
    }

    /** S30 低理智手动侦察标点：全队共享的高可见度 3D 棱锥光柱与剩余时间底环（只共享判断，不共享低理智视野）。 */
    private static void drawScoutPing(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                      DeviceView d, double seconds) {
        float ratio = d.durationTicks() > 0
                ? Mth.clamp(d.interactionTicks() / (float) d.durationTicks(), 0.0F, 1.0F)
                : 1.0F;
        int rgb = switch (d.visualFlags() & 3) {
            case 1 -> 0xFF6688; // 即将异化
            case 2 -> 0x5CEBF5; // 异常装置
            default -> 0xFFB866; // 可疑目标
        };
        double cx = d.x() + 0.5D;
        double cy = d.y() + 0.08D;
        double cz = d.z() + 0.5D;
        float fade = Math.min(1.0F, ratio * 4.0F);

        // 垂直细光柱 + 空中旋转菱标
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose wMat = pose.last();
        drawRibbon(vc, wMat, cam, cx, cy, cz, cx, cy + 3.2D, cz, 0.038D, rgb, 0.42D * fade);
        drawRibbon(vc, wMat, cam, cx, cy, cz, cx, cy + 3.2D, cz, 0.014D, 0xFFFFFF, 0.78D * fade);
        double dy = cy + 2.45D + Math.sin(seconds * 4.5D) * 0.12D;
        double spin = seconds * 2.6D;
        double r = 0.28D;
        double h = 0.42D;
        for (int i = 0; i < 4; i++) {
            double a = spin + i * Math.PI * 0.5D;
            double b = a + Math.PI * 0.5D;
            double ax = cx + Math.cos(a) * r, az = cz + Math.sin(a) * r;
            double bx = cx + Math.cos(b) * r, bz = cz + Math.sin(b) * r;
            drawRibbon(vc, wMat, cam, ax, dy, az, cx, dy + h, cz, 0.022D, rgb, 0.94D * fade);
            drawRibbon(vc, wMat, cam, ax, dy, az, cx, dy - h, cz, 0.022D, rgb, 0.94D * fade);
            drawRibbon(vc, wMat, cam, ax, dy, az, bx, dy, bz, 0.018D, 0xFFFFFF, 0.85D * fade);
        }
        pose.popPose();

        // 地面倒计时弧环
        pose.pushPose();
        pose.translate(cx - cam.x, cy - cam.y, cz - cam.z);
        drawHorizontalArc(vc, pose.last(), 0.0D, Math.PI * 2.0D * ratio,
                0.54D, 0.62D, 24, rgb, 0.85F * fade);
        pose.popPose();
    }

    // ================================================================ S31 双 Boss 专属装置渲染

    /**
     * S31 B1 三座外围模块封锁终端：
     * 按 visualFlags（0=HEAVY 琥珀 / 1=STRIKER 青蓝 / 2=BOW 银白）呈现对应全息图标；
     * LOCK_ACTIVE 期间浮现清晰收缩倒计时外环（240t = 12s）。
     */
    private static void drawArbiterTerminal(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                            DeviceView d, double tick, double seconds, boolean edges) {
        int modIdx = d.visualFlags() & 3;
        boolean locked = d.state() == DeviceState.LOCK_ACTIVE;
        int modRgb = switch (modIdx) {
            case 1 -> 0x5CEBF5; // STRIKER
            case 2 -> 0xB8E6FF; // BOW
            default -> 0xFFB84D; // HEAVY
        };
        int mainRgb = locked ? 0xFFD966 : modRgb;
        double bob = Math.sin(tick * 0.11D + d.id()) * 0.05D;
        double cx = d.x() + 0.5D;
        double cy = d.y() + 2.38D + bob;
        double cz = d.z() + 0.5D;

        if (!edges) {
            pose.pushPose();
            pose.translate(cx - cam.x, cy - cam.y, cz - cam.z);
            pose.mulPose(Axis.YP.rotation((float) Math.atan2(facingX(d.facingOrdinal()), facingZ(d.facingOrdinal()))));
            pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
            debugQuad3D(vc, pose.last(),
                    -0.36D, 0.0D, -0.36D, 0.36D, 0.0D, -0.36D,
                    0.36D, 0.0D, 0.36D, -0.36D, 0.0D, 0.36D,
                    mainRgb, locked ? 0.34F : 0.22F);
            pose.popPose();
            return;
        }

        // 水平状态环 / 封锁倒计时收缩弧
        pose.pushPose();
        pose.translate(cx - cam.x, (d.y() + 2.02D) - cam.y, cz - cam.z);
        if (locked) {
            float rem = Mth.clamp(d.interactionTicks() / (float) BossBrain.Arbiter.LOCKOUT_TICKS, 0.0F, 1.0F);
            drawHorizontalRing(vc, pose.last(), 0.52D, 0.020D, 0x566470, 0.48F, 24);
            if (rem > 0.01F) {
                drawHorizontalArc(vc, pose.last(), 0.0D, Math.PI * 2.0D * rem,
                        0.56D, 0.64D, 28, 0xFFD966, 0.95F);
            }
        } else {
            double spin = seconds * 1.35D;
            for (int i = 0; i < 3; i++) {
                double a0 = spin + i * (Math.PI * 2.0D / 3.0D);
                drawHorizontalArc(vc, pose.last(), a0, a0 + 1.32D, 0.46D, 0.51D, 10, modRgb, 0.85F);
            }
        }
        pose.popPose();

        // 面向中庭的模块几何符号框
        pose.pushPose();
        pose.translate(cx - cam.x, cy - cam.y, cz - cam.z);
        pose.mulPose(Axis.YP.rotation((float) Math.atan2(facingX(d.facingOrdinal()), facingZ(d.facingOrdinal()))));
        pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
        PoseStack.Pose mat = pose.last();
        int rim = RuneGeometry.color(mainRgb, 0.92D);
        for (int s : new int[]{-1, 1}) {
            double o = s * 0.36D;
            RuneGeometry.quad(vc, mat, -0.37D, o - 0.014D, 0.37D, o - 0.014D, 0.37D, o + 0.014D, -0.37D, o + 0.014D, rim);
            RuneGeometry.quad(vc, mat, o - 0.014D, -0.37D, o + 0.014D, -0.37D, o + 0.014D, 0.37D, o - 0.014D, 0.37D, rim);
        }
        if (locked) {
            // 封锁 X 锁标
            RuneGeometry.quad(vc, mat, -0.22D, -0.24D, -0.16D, -0.24D, 0.22D, 0.24D, 0.16D, 0.24D, rim);
            RuneGeometry.quad(vc, mat, 0.16D, -0.24D, 0.22D, -0.24D, -0.16D, 0.24D, -0.22D, 0.24D, rim);
        } else if (modIdx == 0) {
            // HEAVY：粗竖剑柱 + 横护手
            RuneGeometry.quad(vc, mat, -0.04D, -0.24D, 0.04D, -0.24D, 0.04D, 0.24D, -0.04D, 0.24D, rim);
            RuneGeometry.quad(vc, mat, -0.20D, -0.08D, 0.20D, -0.08D, 0.20D, -0.02D, -0.20D, -0.02D, rim);
        } else if (modIdx == 1) {
            // STRIKER：双斜疾驰尖刃
            RuneGeometry.quad(vc, mat, -0.22D, -0.16D, -0.14D, -0.16D, 0.06D, 0.20D, -0.02D, 0.20D, rim);
            RuneGeometry.quad(vc, mat, 0.02D, -0.16D, 0.10D, -0.16D, 0.24D, 0.20D, 0.16D, 0.20D, rim);
        } else {
            // BOW：准星菱心 + 十字
            RuneGeometry.quad(vc, mat, -0.22D, -0.02D, 0.22D, -0.02D, 0.22D, 0.02D, -0.22D, 0.02D, rim);
            RuneGeometry.quad(vc, mat, -0.02D, -0.22D, 0.02D, -0.22D, 0.02D, 0.22D, -0.02D, 0.22D, rim);
        }
        pose.popPose();
    }

    /** S31 B1 六根白名单掩体柱：完好时呈现克制的顶部琥珀战术定位环，破拆后零残留。 */
    private static void drawArbiterCoverPillar(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                               DeviceView d, double seconds) {
        if (d.state() != DeviceState.STRUCTURE_INTACT) {
            return;
        }
        float pulse = 0.40F + 0.16F * (float) Math.sin(seconds * 2.2D + d.id());
        pose.pushPose();
        pose.translate(d.x() + 0.5D - cam.x, d.y() + 3.06D - cam.y, d.z() + 0.5D - cam.z);
        drawHorizontalRing(vc, pose.last(), 0.48D, 0.020D, 0xE6B866, pulse, 16);
        pose.popPose();
    }

    /**
     * S31 B2 三座三角精神力补给节点：
     * 存活时悬浮圣瓷冷青晶核，并直接向场上活着的未异化 B2 胸口发射流动的供能光丝！
     * 引导断供时显示青白读条环；断供完成后彻底熄灭断链。
     */
    private static void drawPrayerManaNode(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                           ClientLevel level, DeviceView d,
                                           double tick, double seconds, float partialTick, boolean edges) {
        double cx = d.x() + 0.5D;
        double cy = d.y() + 2.48D;
        double cz = d.z() + 0.5D;
        if (d.state() == DeviceState.NODE_DISRUPTED) {
            if (edges) {
                pose.pushPose();
                pose.translate(cx - cam.x, (d.y() + 2.06D) - cam.y, cz - cam.z);
                drawHorizontalRing(vc, pose.last(), 0.30D, 0.016D, 0x556372, 0.42F, 20);
                pose.popPose();
            }
            return;
        }
        boolean channeling = d.state() == DeviceState.CHANNELING;
        float prog = d.durationTicks() > 0
                ? Mth.clamp(d.interactionTicks() / (float) d.durationTicks(), 0.0F, 1.0F)
                : 0.0F;
        double bob = Math.sin(tick * 0.10D + d.id() * 1.7D) * 0.06D;
        int mainRgb = channeling ? 0x5CEBF5 : 0xD8F4FF;
        int accentRgb = channeling ? 0xFFFFFF : 0x73ECF3;

        if (!edges) {
            pose.pushPose();
            pose.translate(cx - cam.x, cy + bob - cam.y, cz - cam.z);
            pose.mulPose(Axis.YP.rotation((float) (seconds * 1.4D + d.id())));
            PoseStack.Pose cMat = pose.last();
            debugQuad3D(vc, cMat, -0.22D, 0.0D, 0.0D, 0.0D, 0.36D, 0.0D,
                    0.22D, 0.0D, 0.0D, 0.0D, -0.36D, 0.0D, mainRgb, 0.34F);
            debugQuad3D(vc, cMat, 0.0D, 0.0D, -0.22D, 0.0D, 0.36D, 0.0D,
                    0.0D, 0.0D, 0.22D, 0.0D, -0.36D, 0.0D, mainRgb, 0.34F);
            pose.popPose();
            return;
        }

        // 1. 节点三段圣环 + 断供读条弧
        pose.pushPose();
        pose.translate(cx - cam.x, (d.y() + 2.10D) - cam.y, cz - cam.z);
        double spin = seconds * (channeling ? 2.8D : 1.05D);
        for (int i = 0; i < 3; i++) {
            double a0 = spin + i * (Math.PI * 2.0D / 3.0D);
            drawHorizontalArc(vc, pose.last(), a0, a0 + 1.40D, 0.56D, 0.61D, 10, mainRgb, 0.86F);
        }
        if (channeling && prog > 0.01F) {
            drawHorizontalArc(vc, pose.last(), 0.0D, Math.PI * 2.0D * prog,
                    0.40D, 0.48D, 24, 0x5CEBF5, 0.96F);
        }
        pose.popPose();

        // 2. 悬浮晶核 3D 线框 + 直连 B2 胸口的流动供能光丝！
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose wMat = pose.last();
        double py = cy + bob;
        double r = 0.26D;
        double h = 0.42D;
        for (int i = 0; i < 4; i++) {
            double a = spin + i * Math.PI * 0.5D;
            double b = a + Math.PI * 0.5D;
            double ax = cx + Math.cos(a) * r, az = cz + Math.sin(a) * r;
            double bx = cx + Math.cos(b) * r, bz = cz + Math.sin(b) * r;
            drawRibbon(vc, wMat, cam, ax, py, az, cx, py + h, cz, 0.018D, mainRgb, 0.92D);
            drawRibbon(vc, wMat, cam, ax, py, az, cx, py - h, cz, 0.018D, accentRgb, 0.80D);
            drawRibbon(vc, wMat, cam, ax, py, az, bx, py, bz, 0.016D, mainRgb, 0.84D);
        }

        // 查找活着的未异化 B2_PRAYER，拉出圣瓷青白供能流丝（让玩家 1 秒懂节点在给 Boss 无限回蓝！）
        TrialHumanoid prayerBoss = null;
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof TrialHumanoid th && th.isAlive()
                    && th.getKind() == EnemyKind.B2_PRAYER && !th.isPrayerMutated()) {
                prayerBoss = th;
                break;
            }
        }
        if (prayerBoss != null) {
            Vec3 bp = prayerBoss.getPosition(partialTick);
            double tx = bp.x;
            double ty = bp.y + 1.55D;
            double tz = bp.z;
            drawRibbon(vc, wMat, cam, cx, py, cz, tx, ty, tz, 0.068D, 0x73ECF3, 0.30D);
            drawRibbon(vc, wMat, cam, cx, py, cz, tx, ty, tz, 0.022D, 0xF0FAFF, 0.92D);
            for (int i = 0; i < 3; i++) {
                double t0 = (seconds * 0.82D + i / 3.0D + d.id() * 0.17D) % 1.0D;
                double t1 = Math.min(1.0D, t0 + 0.10D);
                double p0x = Mth.lerp(t0, cx, tx), p0y = Mth.lerp(t0, py, ty), p0z = Mth.lerp(t0, cz, tz);
                double p1x = Mth.lerp(t1, cx, tx), p1y = Mth.lerp(t1, py, ty), p1z = Mth.lerp(t1, cz, tz);
                drawRibbon(vc, wMat, cam, p0x, p0y, p0z, p1x, p1y, p1z, 0.062D, 0xFFFFFF, 0.94D);
            }
        }
        pose.popPose();
    }

    private static double distSqTo(Vec3 cam, DeviceView d) {
        double dx = (d.x() + 0.5D) - cam.x;
        double dy = (d.y() + 1.5D) - cam.y;
        double dz = (d.z() + 0.5D) - cam.z;
        return dx * dx + dy * dy + dz * dz;
    }

    // ================================================================ 1. R1 观测装置

    private static void drawObservationGeometry(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                                DeviceView d, double seconds) {
        double cx = d.x() + 0.5D;
        double cy = d.y() + 2.55D;
        double cz = d.z() + 0.5D;

        pose.pushPose();
        pose.translate(cx - cam.x, cy - cam.y, cz - cam.z);
        PoseStack.Pose mat = pose.last();

        switch (d.state()) {
            case ACTIVE -> {
                // 半径 1.15 格双层断续琥珀旋转环（28 段），绝不抢 M7 弓梢红线优先级。
                double spinOuter = seconds * 0.95D;
                double spinInner = -seconds * 1.45D;
                for (int i = 0; i < 4; i++) {
                    double a0 = spinOuter + i * (Math.PI * 0.5D);
                    drawHorizontalArc(vc, mat, a0, a0 + 1.12D, 1.11D, 1.19D, 7, 0xFFC24B, 0.78F);
                }
                for (int i = 0; i < 3; i++) {
                    double a0 = spinInner + i * (Math.PI * 2.0D / 3.0D);
                    drawHorizontalArc(vc, mat, a0, a0 + 1.35D, 0.80D, 0.86D, 7, 0xFFE08A, 0.58F);
                }
                // 每 4 秒短暂扫过一次极薄的琥珀扇面（持续 0.6 秒），克制表达观测感。
                double cycle = seconds % 4.0D;
                if (cycle < 0.60D) {
                    float fade = (float) Math.sin((cycle / 0.60D) * Math.PI);
                    double sweepAngle = Math.PI * 0.5D + (cycle / 0.60D - 0.5D) * 1.1D;
                    drawHorizontalArc(vc, mat, sweepAngle - 0.22D, sweepAngle + 0.22D,
                            0.45D, 1.85D, 8, 0xFFC24B, 0.26F * fade);
                }
            }
            case CHANNELING -> {
                // 20 tick 读条中：外环停转变冷白，内环随进度从 1.10 收缩闭合至 0.35！
                float prog = d.durationTicks() > 0
                        ? Mth.clamp(d.interactionTicks() / (float) d.durationTicks(), 0.0F, 1.0F)
                        : 0.0F;
                drawHorizontalRing(vc, mat, 1.15D, 0.042D, 0xE6F7FF, 0.88F, 28);
                double innerR = Mth.lerp(prog, 1.08D, 0.32D);
                drawHorizontalRing(vc, mat, innerR, 0.052D, 0x50EBF2, 0.94F, 28);
                // 已闭合进度弧（亮青白）
                if (prog > 0.02F) {
                    drawHorizontalArc(vc, mat, 0.0D, Math.PI * 2.0D * prog,
                            1.22D, 1.30D, 24, 0x73ECF3, 0.92F);
                }
            }
            case DISABLED -> {
                // 已关闭：暗灰极淡静止小环，表示彻底离线。
                drawHorizontalRing(vc, mat, 0.55D, 0.024D, 0x6A7685, 0.34F, 20);
            }
            default -> {
            }
        }
        pose.popPose();
    }

    // ================================================================ 2. R2 过载供能阵列

    private static void drawPowerCoreFaces(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                           DeviceView d, double continuousTick, double seconds) {
        if (d.state() == DeviceState.POWER_DESTROYED) {
            return;
        }
        double cx = d.x() + 0.5D;
        double cy = d.y() + 2.15D + Math.sin(seconds * 2.2D) * 0.07D;
        double cz = d.z() + 0.5D;
        double spin = d.state() == DeviceState.POWER_CUT ? 0.35D
                : d.state() == DeviceState.POWER_TRANSFER ? -seconds * 1.4D : seconds * 1.1D;

        int rgb = switch (d.state()) {
            case POWER_CUT -> 0x4A5B70;
            case POWER_TRANSFER -> 0xD4FAFF;
            default -> 0x50EBF2;
        };
        float alpha = d.state() == DeviceState.POWER_CUT ? 0.16F : 0.30F;

        pose.pushPose();
        pose.translate(cx - cam.x, cy - cam.y, cz - cam.z);
        PoseStack.Pose mat = pose.last();

        double r = 0.56D;
        double h = 0.88D;
        for (int i = 0; i < 4; i++) {
            double a0 = spin + i * (Math.PI * 0.5D);
            double a1 = a0 + Math.PI * 0.5D;
            double x0 = Math.cos(a0) * r, z0 = Math.sin(a0) * r;
            double x1 = Math.cos(a1) * r, z1 = Math.sin(a1) * r;
            // 上四面 + 下四面（切角八面菱形半透明实体面）
            debugQuad3D(vc, mat, x0, 0.0D, z0, x1, 0.0D, z1, 0.0D, h, 0.0D, 0.0D, h, 0.0D, rgb, alpha);
            debugQuad3D(vc, mat, x1, 0.0D, z1, x0, 0.0D, z0, 0.0D, -h, 0.0D, 0.0D, -h, 0.0D, rgb, alpha * 0.85F);
        }
        pose.popPose();
    }

    private static void drawPowerArrayGeometry(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                               ClientLevel level, DeviceView d,
                                               double continuousTick, double seconds, float partialTick) {
        double cx = d.x() + 0.5D;
        double cy = d.y() + 2.15D;
        double cz = d.z() + 0.5D;
        DeviceState state = d.state();

        // ---- 1) 中央悬浮三维切角菱形线框 + 上下反向断环（48 段）
        if (state == DeviceState.POWER_DESTROYED) {
            drawPowerDestroyedShards(vc, pose, cam, cx, cy, cz, continuousTick - d.stateStartTick());
            return;
        }

        double bob = state == DeviceState.POWER_CUT ? 0.0D : Math.sin(seconds * 2.2D) * 0.07D;
        double spin = switch (state) {
            case POWER_CUT -> 0.35D;
            case POWER_TRANSFER -> -seconds * 1.4D;
            default -> seconds * 1.1D;
        };
        int coreRgb = switch (state) {
            case POWER_CUT -> 0x5B6E84;
            case POWER_TRANSFER -> 0xDCF8FF;
            default -> 0x50EBF2;
        };
        double coreAlpha = state == DeviceState.POWER_CUT ? 0.45D : 0.92D;

        // 3D 菱形 12 条棱
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose worldMat = pose.last();
        double r = 0.60D;
        double h = 0.92D;
        double py = cy + bob;
        for (int i = 0; i < 4; i++) {
            double a0 = spin + i * (Math.PI * 0.5D);
            double a1 = a0 + Math.PI * 0.5D;
            double x0 = cx + Math.cos(a0) * r, z0 = cz + Math.sin(a0) * r;
            double x1 = cx + Math.cos(a1) * r, z1 = cz + Math.sin(a1) * r;
            drawRibbon(vc, worldMat, cam, x0, py, z0, x1, py, z1, 0.024D, coreRgb, coreAlpha);
            drawRibbon(vc, worldMat, cam, x0, py, z0, cx, py + h, cz, 0.022D, coreRgb, coreAlpha);
            drawRibbon(vc, worldMat, cam, x0, py, z0, cx, py - h, cz, 0.022D, coreRgb, coreAlpha);
        }

        // ---- 2) 四条对角地面供能光流（HOLD 外流至四柱 / TRANSFER 逆向汇入中央并连向受益玩家 / CUT 静止熄灭）
        if (state == DeviceState.POWER_HOLD || state == DeviceState.POWER_TRANSFER) {
            boolean outward = state == DeviceState.POWER_HOLD;
            int flowRgb = outward ? 0x50EBF2 : 0xD8FAFF;
            for (RoomPlan.Point pillar : RoomPlan.R2_PILLARS) {
                double sx = Math.signum(pillar.x());
                double sz = Math.signum(pillar.z());
                double ax = cx + sx * 3.2D;
                double az = cz + sz * 3.2D;
                double bx = pillar.x() + 0.5D - sx * 0.8D;
                double bz = pillar.z() + 0.5D - sz * 0.8D;
                double fy = RoomPlan.FLOOR_Y + 1.06D;
                // 底轨细光丝
                drawRibbon(vc, worldMat, cam, ax, fy, az, bx, fy, bz, 0.022D, flowRgb, 0.34D);
                // 3 段移动能量节明确表达流向
                for (int p = 0; p < 3; p++) {
                    double rawT = (seconds * 0.72D + p / 3.0D) % 1.0D;
                    double t0 = outward ? rawT : (1.0D - rawT);
                    double t1 = outward ? Math.min(1.0D, t0 + 0.14D) : Math.max(0.0D, t0 - 0.14D);
                    double p0x = Mth.lerp(t0, ax, bx), p0z = Mth.lerp(t0, az, bz);
                    double p1x = Mth.lerp(t1, ax, bx), p1z = Mth.lerp(t1, az, bz);
                    drawRibbon(vc, worldMat, cam, p0x, fy, p0z, p1x, fy, p1z, 0.055D, flowRgb, 0.86D);
                }
            }
        }

        // 转移态：连向受益玩家的柔和白青能量丝。
        if (state == DeviceState.POWER_TRANSFER && d.targetEntityId() > 0) {
            Entity beneficiary = level.getEntity(d.targetEntityId());
            if (beneficiary != null) {
                Vec3 tp = beneficiary.getPosition(partialTick).add(0.0D, 1.10D, 0.0D);
                drawRibbon(vc, worldMat, cam, cx, py, cz, tp.x, tp.y, tp.z, 0.048D, 0xD8FAFF, 0.34D);
                drawRibbon(vc, worldMat, cam, cx, py, cz, tp.x, tp.y, tp.z, 0.018D, 0x73ECF3, 0.88D);
            }
        }
        pose.popPose();

        // ---- 3) 上下两组水平断环（48 段）+ 转移储能外弧 + 破坏确认脉冲框
        double upperSpin = state == DeviceState.POWER_CUT ? 0.0D : seconds * 0.85D;
        double lowerSpin = state == DeviceState.POWER_CUT ? 0.0D : -seconds * 1.15D;
        pose.pushPose();
        pose.translate(cx - cam.x, (py + 0.72D) - cam.y, cz - cam.z);
        PoseStack.Pose upperMat = pose.last();
        int segCount = state == DeviceState.POWER_CUT ? 4 : 3;
        double arcSpan = state == DeviceState.POWER_CUT ? 0.72D : 1.55D;
        for (int i = 0; i < segCount; i++) {
            double a0 = upperSpin + i * (Math.PI * 2.0D / segCount);
            drawHorizontalArc(vc, upperMat, a0, a0 + arcSpan, 1.24D, 1.32D, 12, coreRgb,
                    state == DeviceState.POWER_CUT ? 0.42F : 0.84F);
        }
        pose.popPose();

        pose.pushPose();
        pose.translate(cx - cam.x, (py - 0.68D) - cam.y, cz - cam.z);
        PoseStack.Pose lowerMat = pose.last();
        for (int i = 0; i < segCount; i++) {
            double a0 = lowerSpin + i * (Math.PI * 2.0D / segCount);
            drawHorizontalArc(vc, lowerMat, a0, a0 + arcSpan, 1.36D, 1.44D, 12, coreRgb,
                    state == DeviceState.POWER_CUT ? 0.36F : 0.76F);
        }
        // 转移态储能环（按 energyRatio 收缩弧长）
        if (state == DeviceState.POWER_TRANSFER && d.energyRatio() > 0.01F) {
            drawHorizontalArc(vc, lowerMat, 0.0D, Math.PI * 2.0D * d.energyRatio(),
                    1.56D, 1.65D, 32, 0xFFFFFF, 0.90F);
        }
        // 等待第二次破坏确认时：琥珀白提醒外环
        if ((d.visualFlags() & RoomDevices.FLAG_DESTROY_CONFIRM) != 0) {
            float flash = 0.65F + 0.35F * Mth.sin((float) (seconds * 12.0D));
            drawHorizontalRing(vc, lowerMat, 1.72D, 0.055D, 0xFFC24B, 0.90F * flash, 40);
        }
        pose.popPose();
    }

    /** 破坏态一次性 18 tick 碎片坠落崩解，之后静置为暗色断裂结构（绝不循环放爆炸或红光）。 */
    private static void drawPowerDestroyedShards(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                                 double cx, double cy, double cz, double ageTicks) {
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose mat = pose.last();
        if (ageTicks >= 0.0D && ageTicks < 18.0D) {
            double t = ageTicks / 18.0D;
            double fall = 1.6D * t * t;
            double spread = 0.35D + 1.25D * t;
            double alpha = (1.0D - t) * 0.92D;
            for (int i = 0; i < 8; i++) {
                double a = i * (Math.PI * 0.25D) + 0.3D;
                double sx = cx + Math.cos(a) * spread;
                double sy = cy + 0.4D - fall + (i % 3) * 0.18D;
                double sz = cz + Math.sin(a) * spread;
                drawRibbon(vc, mat, cam, sx - 0.14D, sy, sz, sx + 0.14D, sy - 0.16D, sz + 0.10D,
                        0.036D, i % 2 == 0 ? 0x9BB2C8 : 0x50EBF2, alpha);
            }
        }
        // 残留暗灰断裂骨架（低存在感、清楚表达永久失效）
        drawRibbon(vc, mat, cam, cx - 0.38D, cy - 0.55D, cz - 0.20D,
                cx + 0.22D, cy - 0.10D, cz + 0.30D, 0.020D, 0x4E5B69, 0.45D);
        drawRibbon(vc, mat, cam, cx + 0.35D, cy - 0.60D, cz - 0.28D,
                cx - 0.15D, cy - 0.20D, cz + 0.25D, 0.020D, 0x4E5B69, 0.40D);
        pose.popPose();
    }

    // ================================================================ 3. M12 拟态接入终端

    private static void drawTerminalScreenFace(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                               Vec3 playerPos, DeviceView d, double continuousTick) {
        if (d.state() != DeviceState.TERMINAL_IDLE && d.state() != DeviceState.TERMINAL_ARMED) {
            return;
        }
        boolean anomaly = (d.visualFlags() & RoomDevices.FLAG_ANOMALY_CUE) != 0;
        double wakeRange = anomaly ? 5.2D : 3.2D; // 破绽之一：拟态终端在 5 格处就提前亮屏！
        double dist = playerPos.distanceTo(new Vec3(d.x() + 0.5D, d.y() + 1.4D, d.z() + 0.5D));
        float wake = Mth.clamp((float) ((wakeRange + 1.0D - dist) / 1.8D), 0.18F, 1.0F);

        int fx = facingX(d.facingOrdinal());
        int fz = facingZ(d.facingOrdinal());
        int rx = -fz;
        int rz = fx;
        double sx = d.x() + 0.5D + fx * 0.56D;
        double sy = d.y() + 1.55D;
        double sz = d.z() + 0.5D + fz * 0.56D;

        int rgb = d.state() == DeviceState.TERMINAL_ARMED ? 0xFFC24B : 0x4AE0F0;
        pose.pushPose();
        pose.translate(sx - cam.x, sy - cam.y, sz - cam.z);
        PoseStack.Pose mat = pose.last();
        double hw = 0.40D;
        double hh = 0.34D;
        debugQuad3D(vc, mat,
                -rx * hw, -hh, -rz * hw,
                rx * hw, -hh, rz * hw,
                rx * hw, hh, rz * hw,
                -rx * hw, hh, -rz * hw,
                rgb, 0.22F * wake);
        pose.popPose();
    }

    private static void drawTerminalGeometry(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                             Vec3 playerPos, DeviceView d,
                                             double continuousTick, double seconds,
                                             boolean perceptionOn, float perceptionPulse) {
        boolean anomaly = (d.visualFlags() & RoomDevices.FLAG_ANOMALY_CUE) != 0;
        int fx = facingX(d.facingOrdinal());
        int fz = facingZ(d.facingOrdinal());
        int rx = -fz;
        int rz = fx;

        double dist = playerPos.distanceTo(new Vec3(d.x() + 0.5D, d.y() + 1.4D, d.z() + 0.5D));
        double wakeRange = anomaly ? 5.2D : 3.2D;
        float wake = Mth.clamp((float) ((wakeRange + 1.0D - dist) / 1.8D), 0.20F, 1.0F);

        if (d.state() == DeviceState.TERMINAL_IDLE || d.state() == DeviceState.TERMINAL_ARMED) {
            // 拟态破绽（辅助信号）：玩家靠近 5 格内全息屏轻微偏转约 4° 面向玩家。
            double tilt = (anomaly && dist < 5.2D) ? 0.055D * Math.sin(seconds * 2.4D) : 0.0D;
            double sx = d.x() + 0.5D + fx * (0.57D + tilt);
            double sy = d.y() + 1.55D;
            double sz = d.z() + 0.5D + fz * (0.57D + tilt);
            double hw = 0.42D;
            double hh = 0.36D;
            int rgb = d.state() == DeviceState.TERMINAL_ARMED ? 0xFFC24B : 0x5CEBF5;

            pose.pushPose();
            pose.translate(-cam.x, -cam.y, -cam.z);
            PoseStack.Pose mat = pose.last();
            // 全息屏外框四边
            double lx = sx - rx * hw, lz = sz - rz * hw;
            double px = sx + rx * hw, pz = sz + rz * hw;
            drawRibbon(vc, mat, cam, lx, sy + hh, lz, px, sy + hh, pz, 0.016D, rgb, 0.85D * wake);
            drawRibbon(vc, mat, cam, lx, sy - hh, lz, px, sy - hh, pz, 0.016D, rgb, 0.85D * wake);
            drawRibbon(vc, mat, cam, lx, sy - hh, lz, lx, sy + hh, lz, 0.016D, rgb, 0.85D * wake);
            drawRibbon(vc, mat, cam, px, sy - hh, pz, px, sy + hh, pz, 0.016D, rgb, 0.85D * wake);

            // 核心破绽：正常终端恒定自上而下扫描；拟态终端每第三次「自下而上」逆向扫描！
            double cyclePeriod = 26.0D;
            long cycleIdx = (long) Math.floor(continuousTick / cyclePeriod);
            double cycleT = (continuousTick % cyclePeriod) / cyclePeriod;
            boolean reverseScan = anomaly && (Math.floorMod(cycleIdx, 3) == 2);
            double scanY = reverseScan
                    ? Mth.lerp(cycleT, sy - hh + 0.04D, sy + hh - 0.04D)
                    : Mth.lerp(cycleT, sy + hh - 0.04D, sy - hh + 0.04D);
            drawRibbon(vc, mat, cam, lx + rx * 0.04D, scanY, lz + rz * 0.04D,
                    px - rx * 0.04D, scanY, pz - rz * 0.04D, 0.022D, 0xD8FAFF, 0.90D * wake);

            // 状态指示灯：正常每 40 tick 稳闪一次；拟态偶尔连续双闪！
            double blinkPhase = continuousTick % 40.0D;
            boolean blinkOn = blinkPhase < 10.0D
                    || (anomaly && Math.floorMod((long) (continuousTick / 40.0D), 3) == 1
                        && blinkPhase >= 14.0D && blinkPhase < 21.0D);
            if (blinkOn) {
                double dotX = sx + rx * 0.28D;
                double dotY = sy - hh - 0.14D;
                double dotZ = sz + rz * 0.28D;
                drawRibbon(vc, mat, cam, dotX - rx * 0.05D, dotY, dotZ - rz * 0.05D,
                        dotX + rx * 0.05D, dotY, dotZ + rz * 0.05D, 0.032D, rgb, 0.92D * wake);
            }
            pose.popPose();
        }

        // 背面已布设陷阱态（TERMINAL_ARMED）：背面维护口旋转琥珀环，清晰告诉玩家「已设伏」。
        if (d.state() == DeviceState.TERMINAL_ARMED) {
            double bx = d.x() + 0.5D - fx * 1.05D;
            double by = d.y() + 1.50D;
            double bz = d.z() + 0.5D - fz * 1.05D;
            pose.pushPose();
            pose.translate(bx - cam.x, by - cam.y, bz - cam.z);
            PoseStack.Pose mat = pose.last();
            double spin = seconds * 2.2D;
            for (int i = 0; i < 3; i++) {
                double a0 = spin + i * (Math.PI * 2.0D / 3.0D);
                drawHorizontalArc(vc, mat, a0, a0 + 1.25D, 0.52D, 0.58D, 8, 0xFFC24B, 0.88F);
            }
            pose.popPose();
        }

        // 低理智异常感知命中拟态终端：短暂在机身内浮现蜷缩暗紫人形轮廓（复刻 S26.2 逆向扫描美学）。
        if (anomaly && perceptionOn && perceptionPulse > 0.05F
                && d.state() == DeviceState.TERMINAL_IDLE && dist <= 16.5D) {
            float yawDeg = switch (d.facingOrdinal() & 3) {
                case 0 -> 180.0F;
                case 1 -> -90.0F;
                case 2 -> 0.0F;
                default -> 90.0F;
            };
            EnemyEffects.drawReverseScanSilhouette(vc, pose, cam,
                    d.x() + 0.5D, d.y() + 0.05D, d.z() + 0.5D,
                    yawDeg, 0.78F, perceptionPulse * 0.92F, 0xC696FF);
        }
    }

    // ================================================================ 公共几何小工具

    private static int facingX(int ordinal) {
        return switch (ordinal & 3) {
            case 1 -> 1;
            case 3 -> -1;
            default -> 0;
        };
    }

    private static int facingZ(int ordinal) {
        return switch (ordinal & 3) {
            case 0 -> -1;
            case 2 -> 1;
            default -> 0;
        };
    }

    private static void drawHorizontalRing(VertexConsumer vc, PoseStack.Pose mat,
                                           double radius, double halfWidth, int rgb, float alpha, int segs) {
        drawHorizontalArc(vc, mat, 0.0D, Math.PI * 2.0D, Math.max(0.05D, radius - halfWidth),
                radius + halfWidth, segs, rgb, alpha);
    }

    private static void drawHorizontalArc(VertexConsumer vc, PoseStack.Pose mat,
                                          double start, double end, double r0, double r1,
                                          int segs, int rgb, float alpha) {
        int argb = RuneGeometry.color(rgb, alpha);
        double step = (end - start) / segs;
        for (int i = 0; i < segs; i++) {
            double a0 = start + i * step;
            double a1 = a0 + step;
            double c0 = Math.cos(a0), s0 = Math.sin(a0);
            double c1 = Math.cos(a1), s1 = Math.sin(a1);
            RuneGeometry.quad(vc, mat,
                    c0 * r0, s0 * r0,
                    c0 * r1, s0 * r1,
                    c1 * r1, s1 * r1,
                    c1 * r0, s1 * r0,
                    argb);
        }
    }

    private static void debugQuad3D(VertexConsumer vc, PoseStack.Pose mat,
                                    double x0, double y0, double z0,
                                    double x1, double y1, double z1,
                                    double x2, double y2, double z2,
                                    double x3, double y3, double z3,
                                    int rgb, float alpha) {
        int a = Mth.clamp(Math.round(alpha * 255.0F), 0, 255);
        if (a <= 0) {
            return;
        }
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        vc.addVertex(mat, (float) x0, (float) y0, (float) z0).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x1, (float) y1, (float) z1).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x2, (float) y2, (float) z2).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x3, (float) y3, (float) z3).setColor(r, g, b, a);
    }

    private static void drawRibbon(VertexConsumer vc, PoseStack.Pose mat, Vec3 cam,
                                   double ax, double ay, double az,
                                   double bx, double by, double bz,
                                   double halfWidth, int rgb, double alpha) {
        double dx = bx - ax, dy = by - ay, dz = bz - az;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0E-6D) {
            return;
        }
        dx /= len;
        dy /= len;
        dz /= len;
        double vx = cam.x - (ax + bx) * 0.5D;
        double vy = cam.y - (ay + by) * 0.5D;
        double vz = cam.z - (az + bz) * 0.5D;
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
        int argb = RuneGeometry.color(rgb, alpha);
        int a = (argb >>> 24) & 0xFF;
        if (a <= 0) {
            return;
        }
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;

        double p0x = ax + sx, p0y = ay + sy, p0z = az + sz;
        double p1x = ax - sx, p1y = ay - sy, p1z = az - sz;
        double p2x = bx - sx, p2y = by - sy, p2z = bz - sz;
        double p3x = bx + sx, p3y = by + sy, p3z = bz + sz;
        // 双面 6 顶点三角形（dragonRays TRIANGLES 通道专用）
        tri(vc, mat, p0x, p0y, p0z, p1x, p1y, p1z, p2x, p2y, p2z, r, g, b, a);
        tri(vc, mat, p0x, p0y, p0z, p2x, p2y, p2z, p3x, p3y, p3z, r, g, b, a);
        tri(vc, mat, p0x, p0y, p0z, p2x, p2y, p2z, p1x, p1y, p1z, r, g, b, a);
        tri(vc, mat, p0x, p0y, p0z, p3x, p3y, p3z, p2x, p2y, p2z, r, g, b, a);
    }

    private static void tri(VertexConsumer vc, PoseStack.Pose mat,
                            double x0, double y0, double z0,
                            double x1, double y1, double z1,
                            double x2, double y2, double z2,
                            int r, int g, int b, int a) {
        vc.addVertex(mat, (float) x0, (float) y0, (float) z0).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x1, (float) y1, (float) z1).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x2, (float) y2, (float) z2).setColor(r, g, b, a);
    }
}
