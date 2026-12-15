package com.ew.ew.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * 法阵的纯几何图层（S26.1 从 {@link RuneRenderer} 抽出的那一小部分）。
 *
 * <p>只做坐标 / 顶点提交，不读 Minecraft 世界、不持有状态，所以：
 * <ul>
 *   <li>玩家施法法阵继续用同一份源码，视觉不变（RuneRenderer 的 {@code arc/tick/dot/color}
 *       现在直接委托到这里，像素结果逐顶点一致）；</li>
 *   <li>敌方施法体可以用 {@link #enemySeal} 复用同一套圆环 / 刻度 / 菱形笔触，
 *       额外支持 {@code reverseOuter}（外环逆转）与缺口。</li>
 * </ul>
 */
public final class RuneGeometry {

    /** 圆环分段数（与原 RuneRenderer 完全一致）。 */
    public static final int RING_SEGMENTS = 72;
    public static final double TAU = Math.PI * 2.0D;
    /** 原初方向 90°（原 RuneRenderer 的 θ₀）。 */
    public static final double THETA0 = Math.PI / 2.0D;

    /** 档位调色板，顺序与 RuneRenderer.PALETTE / SpellTier 一致：白蓝紫橙红金黑。 */
    public static final int[] PALETTE = {
            0xF2F2F2, 0x2F5FA8, 0x8A5AC8, 0xD08A3C, 0xC43A3A, 0xD4B24A, 0x101014
    };

    // ---------------------------------------------------------------- 基础笔触（与 RuneRenderer 原文一致）

    /** 圆环带上的一段（芯线层）。 */
    public static void arc(VertexConsumer vc, PoseStack.Pose pose, double inner, double outer,
                           double startAngle, double sweep, double alpha, int rgb) {
        if (sweep <= 1.0E-5D) {
            return;
        }
        int steps = Math.max(2, (int) Math.ceil(RING_SEGMENTS * sweep / TAU));
        double stepAngle = sweep / steps;
        int argb = color(rgb, alpha);
        for (int i = 0; i < steps; i++) {
            double a0 = startAngle + stepAngle * i;
            double a1 = a0 + stepAngle;
            quad(vc, pose,
                    Math.cos(a0) * inner, Math.sin(a0) * inner,
                    Math.cos(a1) * inner, Math.sin(a1) * inner,
                    Math.cos(a1) * outer, Math.sin(a1) * outer,
                    Math.cos(a0) * outer, Math.sin(a0) * outer,
                    argb);
        }
    }

    /** 一根径向刻度。 */
    public static void tick(VertexConsumer vc, PoseStack.Pose pose, double angle,
                            double from, double to, double halfWidth, double alpha, int rgb) {
        double dx = Math.cos(angle);
        double dz = Math.sin(angle);
        double nx = -dz;
        double nz = dx;
        quad(vc, pose,
                dx * from - nx * halfWidth, dz * from - nz * halfWidth,
                dx * to - nx * halfWidth, dz * to - nz * halfWidth,
                dx * to + nx * halfWidth, dz * to + nz * halfWidth,
                dx * from + nx * halfWidth, dz * from + nz * halfWidth,
                color(rgb, alpha));
    }

    /** 笔尖 / 断点亮点：两个三角形拼的菱形。 */
    public static void dot(VertexConsumer vc, PoseStack.Pose pose, double x, double z,
                           double size, double alpha, int rgb) {
        int argb = color(rgb, alpha);
        tri(vc, pose, x - size, z, x + size, z, x, z - size, argb);
        tri(vc, pose, x - size, z, x + size, z, x, z + size, argb);
    }

    public static void tri(VertexConsumer vc, PoseStack.Pose pose,
                           double x0, double z0, double x1, double z1, double x2, double z2, int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        int a = (argb >>> 24) & 0xFF;
        vc.addVertex(pose, (float) x2, 0.0F, (float) z2).setColor(r, g, b, a);
        vc.addVertex(pose, (float) x1, 0.0F, (float) z1).setColor(r, g, b, a);
        vc.addVertex(pose, (float) x0, 0.0F, (float) z0).setColor(r, g, b, a);
        // 反面
        vc.addVertex(pose, (float) x0, 0.0F, (float) z0).setColor(r, g, b, a);
        vc.addVertex(pose, (float) x1, 0.0F, (float) z1).setColor(r, g, b, a);
        vc.addVertex(pose, (float) x2, 0.0F, (float) z2).setColor(r, g, b, a);
    }

    /** 平放在 y=0 的四边形，正反各提交一次。 */
    public static void quad(VertexConsumer vc, PoseStack.Pose pose,
                            double x0, double z0, double x1, double z1,
                            double x2, double z2, double x3, double z3, int argb) {
        tri(vc, pose, x0, z0, x1, z1, x2, z2, argb);
        tri(vc, pose, x0, z0, x2, z2, x3, z3, argb);
    }

    public static int color(int rgb, double alpha) {
        int a = (int) Math.round(Math.max(0.0D, Math.min(1.0D, alpha)) * 255.0D);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    public static int brighten(int rgb, double amount) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        r = (int) Math.round(r + (255 - r) * amount);
        g = (int) Math.round(g + (255 - g) * amount);
        b = (int) Math.round(b + (255 - b) * amount);
        return (r << 16) | (g << 8) | b;
    }

    public static int deepen(int rgb, double keep) {
        int r = (int) Math.round(((rgb >> 16) & 0xFF) * keep);
        int g = (int) Math.round(((rgb >> 8) & 0xFF) * keep);
        int b = (int) Math.round((rgb & 0xFF) * keep);
        return (r << 16) | (g << 8) | b;
    }

    /** 档位真实颜色（白蓝紫橙红金黑）。不认识的档位夹到两端。 */
    public static int tierColor(int tier) {
        return PALETTE[Math.max(0, Math.min(PALETTE.length - 1, tier))];
    }

    // ---------------------------------------------------------------- 敌方施法法阵

    /**
     * 敌方施法体身前的法阵。
     *
     * <p><b>颜色永远来自真实阶位</b>（{@link #tierColor(int)}），不会因为透支而变红。
     * 透支破绽只体现在几何与时间里：
     * <ul>
     *   <li>{@code reverseOuter = true}：外环（含外圈刻度）反向旋转；</li>
     *   <li>同时外环缺 82° 的扇形，外套第二圈也碎成三段、缺口两侧各有一根长警示刻；
     *       内环照常转，形成「外环在倒着转」的明显对照。</li>
     * </ul>
     *
     * @param radius       外环半径（格）
     * @param tier         真实阶位（0..6）
     * @param seconds      连续时间（秒），用于旋转；调用方给同一个时钟即可
     * @param reverseOuter 是否外环逆转（OVERDRAFT 的破绽）
     * @param gap          外环缺口弧度（0 = 完整闭合；OVERDRAFT 传 82° 对应的弧度）
     * @param alpha        整体透明度
     */
    public static void enemySeal(VertexConsumer vc, PoseStack.Pose pose, double radius, int tier,
                                 double seconds, boolean reverseOuter, double gap, double alpha) {
        int base = tierColor(tier);
        int core = brighten(base, 0.42D);
        int mid = brighten(base, 0.16D);
        int glow = deepen(base, 0.62D);

        double direction = reverseOuter ? -1.0D : 1.0D;
        double outerSpin = direction * Math.toRadians(72.0D) * seconds;
        gap = Math.max(0.0D, Math.min(gap, TAU * 0.9D));
        double sweep = TAU - gap;

        // 外环：光晕 + 芯线。透支时 sweep 少 82°，缺口跟着环一起转。
        arc(vc, pose, radius - 0.13D, radius + 0.13D, outerSpin, sweep, 0.16D * alpha, glow);
        arc(vc, pose, radius - 0.034D, radius + 0.034D, outerSpin, sweep, 0.96D * alpha, core);

        // 内环：始终正常的逆时针（相对外环的反转特别显眼）。
        double innerR = radius * 0.62D;
        arc(vc, pose, innerR - 0.026D, innerR + 0.026D,
                -Math.toRadians(54.0D) * seconds, TAU, 0.82D * alpha, mid);

        // 外圈 12 刻度：跟着外环同向（透支时也倒转）。
        for (int i = 0; i < 12; i++) {
            tick(vc, pose, outerSpin + TAU * i / 12.0D,
                    radius * 0.72D, radius * 0.92D, 0.016D, 0.72D * alpha, mid);
        }
        // 内圈 6 根辐条：与内环同向。
        for (int i = 0; i < 6; i++) {
            tick(vc, pose, -Math.toRadians(54.0D) * seconds + TAU * i / 6.0D,
                    radius * 0.20D, radius * 0.48D, 0.011D, 0.55D * alpha, mid);
        }
        // 中心菱形 + 亮点。
        dot(vc, pose, 0.0D, 0.0D, radius * 0.16D, 0.86D * alpha, core);
        dot(vc, pose, 0.0D, 0.0D, radius * 0.06D, 0.95D * alpha, brighten(core, 0.35D));

        if (reverseOuter) {
            // 第二圈外套环：碎成三段，缺口与内环的完整圆形成对照。
            double outer2 = radius * 1.12D;
            for (int i = 0; i < 3; i++) {
                double a0 = outerSpin + gap + i * TAU / 3.0D + 0.12D;
                arc(vc, pose, outer2 - 0.020D, outer2 + 0.020D, a0, TAU / 3.0D - 0.34D,
                        0.62D * alpha, mid);
            }
            // 缺口两端各一根长刻：告诉玩家「这里本该连着」。
            tick(vc, pose, outerSpin - 0.05D, radius * 0.94D, radius * 1.25D,
                    0.020D, 0.9D * alpha, core);
            tick(vc, pose, outerSpin + sweep + 0.05D, radius * 0.94D, radius * 1.25D,
                    0.020D, 0.9D * alpha, core);
        }
    }

    private RuneGeometry() {
    }
}
