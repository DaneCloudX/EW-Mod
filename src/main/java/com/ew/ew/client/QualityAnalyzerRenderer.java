package com.ew.ew.client;


import com.ew.ew.block.QualityAnalyzerBlockEntity;
import com.ew.ew.player.ItemQuality;

import java.util.List;
import com.ew.ew.player.QualityScore;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 检测台的渲染器。
 *
 * <p>它不再局限在一个格子里：台座上方伸出**三条铰接机械臂**，各自绕轴扫动、
 * 肘部弯折，尖端带指示灯；扫描时它们转得更快、并压低身体。
 *
 * <p>光环改成**带缺口的扇形弧**——整圈旋转在视觉上是静止的（旋转对称），
 * 只有不对称的弧段才看得出在转。
 *
 * <p>几何全部自绘：{@code submitCustomGeometry} + 手写四边形，
 * 因为 26.x 的方块模型不能逐帧变形。
 */
public class QualityAnalyzerRenderer
        implements BlockEntityRenderer<QualityAnalyzerBlockEntity, QualityAnalyzerRenderState> {

    private static final double ITEM_Y = 1.15D;
    /** 文字锚点高度（格），刚好在悬浮物品上方。 */
    private static final double TEXT_Y = 2.10D;

    /** 世界空间字号。名牌大致是 0.025，这里略小一点。 */
    private static final float TEXT_SCALE = 0.018F;

    private static final int METAL = 0xE6EBF2;
    private static final int METAL_DARK = 0x9AA3B2;
    private static final int CYAN = 0x5FD9E8;
    private static final int CYAN_BRIGHT = 0xA6F2FA;

    /** 机械臂：上臂 / 前臂的长度、粗细。 */
    private static final float ARM_LEN1 = 0.52F;
    private static final float ARM_LEN2 = 0.44F;
    private static final float ARM_W = 0.075F;
    private static final float ARM_MOUNT_Y = 0.80F;

    @Override
    public QualityAnalyzerRenderState createRenderState() {
        return new QualityAnalyzerRenderState();
    }

    /** 机械臂伸到格子外面了，必须放大渲染包围盒，否则走到侧后方会被剔除。 */
    @Override
    public AABB getRenderBoundingBox(QualityAnalyzerBlockEntity entity) {
        return new AABB(entity.getBlockPos()).inflate(1.6D).expandTowards(0.0D, 1.8D, 0.0D);
    }

    @Override
    public void extractRenderState(QualityAnalyzerBlockEntity entity, QualityAnalyzerRenderState state,
                                   float partialTick, Vec3 cameraPos,
                                   ModelFeatureRenderer.CrumblingOverlay breakProgress) {
        BlockEntityRenderer.super.extractRenderState(entity, state, partialTick, cameraPos, breakProgress);

        state.item.clear();
        ItemStack stack = entity.getItem(0);
        state.ticks = entity.getLevel() == null ? 0.0F
                : entity.getLevel().getGameTime() + partialTick;

        if (!stack.isEmpty()) {
            Minecraft.getInstance().getItemModelResolver().updateForTopItem(
                    state.item, stack, ItemDisplayContext.FIXED, entity.getLevel(), null, 0);
        }

        // 进度与结果都在客户端算：评分是纯函数，时间戳已经同步过来了
        long startedAt = entity.startedAt();
        long now = entity.getLevel() == null ? 0L : entity.getLevel().getGameTime();
        int elapsed = startedAt <= 0L ? QualityAnalyzerBlockEntity.SCAN_TICKS
                : (int) Math.max(0L, now - startedAt);
        state.progress = Mth.clamp(elapsed / (float) QualityAnalyzerBlockEntity.SCAN_TICKS,
                0.0F, 1.0F);
        state.occupied = !stack.isEmpty();
        ItemQuality result = state.occupied && state.progress >= 1.0F
                ? ItemQuality.of(stack) : null;
        state.hasResult = result != null && result.kind() != ItemQuality.Kind.NONE;
        state.scanning = state.occupied && !state.hasResult;

        // 第三行：这件物品带哪些判定
        if (state.hasResult) {
            List<String> judges = com.ew.ew.judge.JudgeRoll.get(stack);
            if (!ClientJudgeTable.synced()) {
                // 定义表还没到：名字查不到，但「有没有判定」是读组件得到的，可以直接说
                state.line3 = judges.isEmpty()
                        ? Component.translatable("ew.judge.none")
                        : Component.translatable("ew.judge.unsynced");
            } else if (judges.isEmpty()) {
                state.line3 = Component.translatable("ew.judge.none");
            } else {
                StringBuilder sb = new StringBuilder();
                for (String id : judges) {
                    if (sb.length() > 0) {
                        sb.append(" · ");
                    }
                    sb.append(ClientJudgeTable.displayName(id));
                }
                state.line3 = Component.literal(sb.toString());
            }
        } else {
            state.line3 = Component.empty();
        }

        if (state.hasResult) {
            state.line1 = result.tier().displayName().copy()
                    .append(Component.literal("  " + result.score()));
            QualityScore weapon = result.weapon();
            state.line2 = weapon != null
                    ? Component.literal(String.format("伤害 %.1f  攻速 %.1f",
                            weapon.attackDamage(), weapon.attackSpeed()))
                    : Component.translatable("ew.quality.kind.staff");
        } else if (state.occupied) {
            state.line1 = Component.translatable("ew.quality.scanning");
            state.line2 = Component.empty();
        } else {
            state.line1 = Component.empty();
            state.line2 = Component.empty();
        }
    }

    @Override
    public void submit(QualityAnalyzerRenderState state, PoseStack pose,
                       SubmitNodeCollector collector, CameraRenderState camera) {
        if (!(collector instanceof SubmitNodeStorage storage)) {
            return;
        }

        final float t = state.ticks;
        final float pulse = state.scanning
                ? 0.65F + 0.35F * Mth.sin(t * 0.55F)
                : (state.occupied ? 0.40F + 0.12F * Mth.sin(t * 0.12F) : 0.26F);

        storage.submitCustomGeometry(pose, RenderTypes.debugQuads(),
                (PoseStack.Pose p, VertexConsumer vc) ->
                        drawArcs(vc, p, t, pulse, state.hasResult));
        storage.submitCustomGeometry(pose, RenderTypes.lightning(),
                (PoseStack.Pose p, VertexConsumer vc) -> {
                    drawGlow(vc, p, t, pulse, state.scanning, state.progress);
                });

        if (!state.item.isEmpty()) {
            pose.pushPose();
            pose.translate(0.5D, ITEM_Y + Mth.sin(t * 0.06F) * 0.045D, 0.5D);
            pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees((t * 1.6F) % 360.0F));
            pose.scale(0.80F, 0.80F, 0.80F);
            state.item.submit(pose, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
            pose.popPose();
        }

        if (!state.line1.getString().isEmpty()
                && camera.pos.distanceToSqr(state.blockPos.getX() + 0.5D,
                        state.blockPos.getY() + TEXT_Y, state.blockPos.getZ() + 0.5D) < 32.0D * 32.0D) {
            // 固定世界尺寸：和名牌一样，远了自然变小。
            // 之前按距离补偿想要"恒定屏幕大小"，结果越远越大，方向反了。
            pose.pushPose();
            pose.translate(0.5D, TEXT_Y, 0.5D);
            pose.mulPose(camera.orientation);
            pose.scale(TEXT_SCALE, -TEXT_SCALE, TEXT_SCALE);
            drawLine(collector, pose, state.line1, 0.0F, 0xFFEFE6FF);
            if (!state.line2.getString().isEmpty()) {
                // 注意颜色必须带 alpha：0xA79ECC 是 6 位，alpha = 0，整行完全透明看不见
                drawLine(collector, pose, state.line2, 11.0F, 0xFFA79ECC);
            }
            if (!state.line3.getString().isEmpty()) {
                drawLine(collector, pose, state.line3, 22.0F, 0xFF6FD8E8);
            }
            pose.popPose();
        }
    }

    // ================================================================ 弧段光环

    /**
     * 带缺口的弧段。整圈环旋转是看不出来的（旋转对称），
     * 所以每条弧只画 70/90 度，留出空档——扫过去的时候缺口位置在变。
     */
    private static void drawArcs(VertexConsumer vc, PoseStack.Pose pose, float t,
                                 float pulse, boolean hasResult) {
        int color = hasResult ? CYAN_BRIGHT : CYAN;
        arc(vc, pose, 0.80F, t * 1.6F, 0.60F, 0.665F, 3, 70.0F, color, 0.85F * pulse);
        arc(vc, pose, 1.55F, -t * 1.05F, 0.52F, 0.575F, 2, 90.0F, color, 0.60F * pulse);
    }

    private static void arc(VertexConsumer vc, PoseStack.Pose pose, float y, float spinDeg,
                            float inner, float outer, int count, float arcDeg,
                            int rgb, float alpha) {
        int r = rgb >> 16 & 0xFF;
        int g = rgb >> 8 & 0xFF;
        int b = rgb & 0xFF;
        float step = 360.0F / count;
        for (int i = 0; i < count; i++) {
            float a0 = (float) Math.toRadians(spinDeg + i * step);
            float a1 = a0 + (float) Math.toRadians(arcDeg);
            int segs = 10;
            for (int s = 0; s < segs; s++) {
                float t0 = a0 + (a1 - a0) * s / segs;
                float t1 = a0 + (a1 - a0) * (s + 1) / segs;
                float x0i = 0.5F + Mth.cos(t0) * inner;
                float z0i = 0.5F + Mth.sin(t0) * inner;
                float x1i = 0.5F + Mth.cos(t1) * inner;
                float z1i = 0.5F + Mth.sin(t1) * inner;
                float x0o = 0.5F + Mth.cos(t0) * outer;
                float z0o = 0.5F + Mth.sin(t0) * outer;
                float x1o = 0.5F + Mth.cos(t1) * outer;
                float z1o = 0.5F + Mth.sin(t1) * outer;
                flat(vc, pose, x0i, y, z0i, x0o, y, z0o, x1o, y, z1o, x1i, y, z1i, r, g, b, alpha);
                flat(vc, pose, x0i, y, z0i, x1i, y, z1i, x1o, y, z1o, x0o, y, z0o, r, g, b, alpha);
            }
        }
    }

    // ================================================================ 发光部分

    private static void drawGlow(VertexConsumer vc, PoseStack.Pose pose, float t, float pulse,
                                 boolean scanning, float progress) {
        if (scanning) {
            float h = 1.9F * progress;
            beam(vc, pose, h, 0.035F, CYAN_BRIGHT, 0.28F * pulse);
        }

        arc(vc, pose, 0.02F, 0.0F, 0.30F, 0.46F, 1, 360.0F, CYAN, 0.20F * pulse);
    }

    private static void beam(VertexConsumer vc, PoseStack.Pose pose, float height, float w,
                             int rgb, float alpha) {
        int r = rgb >> 16 & 0xFF;
        int g = rgb >> 8 & 0xFF;
        int b = rgb & 0xFF;
        for (int i = 0; i < 2; i++) {
            float dx = i == 0 ? w : 0.0F;
            float dz = i == 0 ? 0.0F : w;
            flat(vc, pose, 0.5F - dx, 0.30F, 0.5F - dz, 0.5F + dx, 0.30F, 0.5F + dz,
                    0.5F + dx, 0.30F + height, 0.5F + dz, 0.5F - dx, 0.30F + height, 0.5F - dz,
                    r, g, b, alpha);
            flat(vc, pose, 0.5F - dx, 0.30F, 0.5F - dz, 0.5F - dx, 0.30F + height, 0.5F - dz,
                    0.5F + dx, 0.30F + height, 0.5F + dz, 0.5F + dx, 0.30F, 0.5F + dz,
                    r, g, b, alpha);
        }
    }

    private static void flat(VertexConsumer vc, PoseStack.Pose pose,
                             float x0, float y0, float z0, float x1, float y1, float z1,
                             float x2, float y2, float z2, float x3, float y3, float z3,
                             int r, int g, int b, float a) {
        vc.addVertex(pose, x0, y0, z0).setColor(r / 255.0F, g / 255.0F, b / 255.0F, a);
        vc.addVertex(pose, x1, y1, z1).setColor(r / 255.0F, g / 255.0F, b / 255.0F, a);
        vc.addVertex(pose, x2, y2, z2).setColor(r / 255.0F, g / 255.0F, b / 255.0F, a);
        vc.addVertex(pose, x3, y3, z3).setColor(r / 255.0F, g / 255.0F, b / 255.0F, a);
    }

    private static void drawLine(SubmitNodeCollector collector, PoseStack pose,
                                 Component text, float y, int color) {
        Font font = Minecraft.getInstance().font;
        int width = font.width(text);
        collector.submitText(pose, -width / 2.0F, y, text.getVisualOrderText(), true,
                Font.DisplayMode.NORMAL, 0xF000F0, color, 0, 0);
    }
}
