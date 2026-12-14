package com.ew.ew.client;

import com.ew.ew.spell.SpellDef.Modifier;
import com.ew.ew.spell.SpellDef.Element;
import com.ew.ew.spell.Sigil;

import java.util.Collection;

import com.ew.ew.EWMod;
import com.ew.ew.net.RunePayload;
import com.ew.ew.spell.RuneSchedule;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;

/**
 * 法阵的几何渲染：细线、分段绘制、双环反向旋转、加法自发光。
 *
 * <p>绘制被拆成若干段，按全局进度 {@code p} 依次长出：
 * <pre>
 *   外环 → 内环（反向） → 六芒星两笔 → 分级刻度 → 符文带（金档） → 中心花环 → 元素徽记
 * </pre>
 *
 * <p>档位决定结构复杂度：白/绿单环，蓝~红加内环与六芒星，金/黑再加符文带与第二颗六芒星。
 * 元素决定中心徽记。
 *
 * <p>所有四边形都双面提交：DRAGON_RAYS 管线带背面剔除，单面提交时贴地那半圈会整片消失。
 */
@EventBusSubscriber(modid = EWMod.MODID, value = Dist.CLIENT)
public final class RuneRenderer {

    /** 圆环分段数。72 段在 1.35 半径下肉眼已经看不出折线。 */
    private static final int RING_SEGMENTS = 72;

    private static final double TAU = Math.PI * 2.0D;

    /** 芯线总宽的一半：0.025 → 总宽 0.050 格，约 3 像素。 */
    private static final double CORE_HALF = 0.025D;

    /** 原初方向 90°（文档 §1 的 θ₀）。 */
    private static final double THETA0 = Math.PI / 2.0D;

    /**
     * 文档里的线宽以 R 为单位（0.008~0.060），直接换算成世界单位只有 0.01 格上下，
     * 在 2 格外看是亚像素、等于看不见。这里统一放大，保证细但可见。
     */
    private static final double LINE_SCALE = 3.0D;

    /**
     * 蓝档六辐的咬合起始角（文档 §4 离线解出的 103.05°）。
     * W3 三角在 t=0.26s 出生、转 +0.125 rev/s，到 0.55s 时实际角 = 90° + 0.125×360×0.29 = 103.05°。
     * 这一帧六辐正好三落顶点、三落边中点——之后永不复合。
     */
    private static final double BLUE_ENGAGE = Math.toRadians(103.05D);

    /**
     * 橙档五角星的起始角 137.508°（黄金角）。
     * {5/2} 顶点集每 72° 重复，137.508 mod 72 = 65.508°，换算下来**离正上方 24.49°**。
     * 转速是 ω_q 的整数倍，所以它每 0.2 秒精确回到这个角度——不是偏了一次，是永远偏。
     */
    private static final double ORANGE_STAR_A = Math.toRadians(137.508D);

    /** 出手点法阵里徽记开始出现的进度（这是爆发动画的内部节奏，与档位阶段无关）。 */
    private static final double IMPACT_SIGIL_FROM = 0.55D;

    private static final int ELEMENT_FIRE = 1;
    private static final int ELEMENT_ICE = 2;
    private static final int ELEMENT_THUNDER = 3;
    private static final int ELEMENT_SHADOW = 4;
    private static final int ELEMENT_HOLY = 5;

    // ---------------------------------------------------------------- 主循环

    private static final int[][] FACES={{0,2,3,1},{4,5,7,6},{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3}};
    private static void cuboid(VertexConsumer v,PoseStack p,double x,double y,double z,double w,double h,double d,int c){
        for(int i=0;i<6;i++){
            double f=i==5?1:i==4?.57:i<2?.9:.74;
            for(int k:FACES[i])v.addVertex(p.last(),(float)(x+((k&1)-.5)*w),(float)(y+(((k>>1)&1)-.5)*h),(float)(z+((k>>2)-.5)*d))
                .setColor((int)((c>>16&255)*f),(int)((c>>8&255)*f),(int)((c&255)*f),c>>>24);
        }
    }
    private static void gallery(VertexConsumer v,PoseStack p,Vec3 cam,double t){
        p.pushPose();
        p.translate(.5-cam.x,0-cam.y,.5-cam.z);
        for(int sign:new int[]{-1,1}){
            for(int i=0;i<=(sign>0?34:39);i++){
                double z=i*sign;
                if(i>=17){
                    cuboid(v,p,0,1.025,z,.12,.03,1,0xff8bd6eb);
                    cuboid(v,p,0,1.039,z,.34,.03,.28,Math.sin(i*sign+t*3)>.35?0xffedffff:0xff3593ad);
                }
            }
        }
        for(int n=0;n<128;n++){
            double angle=TAU*n/128;
            p.pushPose();
            p.mulPose(new Quaternionf().rotateY((float)angle));
            cuboid(v,p,0,1.025,16,.82,.03,.1,0xff66d7ef);
            if(n%4==0)cuboid(v,p,0,1.04,16,.32,.04,.32,0xffdbffff);
            cuboid(v,p,0,.023,9,.46,.03,.06,0xff95d6e7);
            p.popPose();
        }
        for(int a=-7;a<=7;a++)for(int b=-7;b<=7;b++){
            if(a*a+b*b>50)continue;
            double h=11+Math.sin(a*78+b*23)*4;
            cuboid(v,p,a,48-h*.5,b,.97,h,.97,0x0348dfff);
        }
        p.translate(0,23.2+.18*Math.sin(t),0);
        TaleCore.draw(v,p,t);
        p.popPose();
    }

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent.AfterTranslucentParticles event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        long now = Util.getMillis();
        Collection<ClientRunes.Rune> runes = ClientRunes.snapshot(now);
        boolean hall=minecraft.level.dimension().identifier().toString().equals("ew:gallery");
        if (runes.isEmpty() && !hall) {
            return;
        }
        CameraRenderState camera = event.getLevelRenderState().cameraRenderState;
        if (camera == null || camera.pos == null) {
            return;
        }
        Vec3 cam = camera.pos;

        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        PoseStack pose = event.getPoseStack();

        // ---- 黑档「减法底衬」
        // 加法混合画不出比背景更暗的像素，所以先换一条**普通 alpha 混合**的管线
        // 铺一层近黑圆盘，再让加法线叠在上面：背景被乘暗，线不被乘暗。
        // debugQuads() 是原版公开的 POSITION_COLOR + alpha 混合，不需要自建管线。
        VertexConsumer back = buffers.getBuffer(RenderTypes.debugQuads());
        boolean anyBacking = hall;
        if(hall) gallery(back,pose,cam,now/1000.0);
        for (ClientRunes.Rune rune : runes) {
            if (rune.tier >= 6 && rune.kind == RunePayload.KIND_GROUND) {
                drawBacking(back, pose, cam, rune, now);
                anyBacking = true;
            }
        }
        if (anyBacking) {
            buffers.endBatch(RenderTypes.debugQuads());
        }

        // 注意顺序：**必须等底衬画完并 flush 之后**再取 dragonRays 的句柄。
        // BufferSource 在切换渲染类型时会结束上一个 builder，
        // 如果先取 vc 再去取 back，vc 会变成 "Not building!"，一画就崩。
        VertexConsumer vc = buffers.getBuffer(RenderTypes.dragonRays());
        
        for (ClientRunes.Rune rune : runes) {
            drawRune(vc, pose, cam, rune, now);
        }

        buffers.endBatch(RenderTypes.dragonRays());
    }

    /**
     * 黑档的减法底衬：一层近黑圆盘，把背景乘暗，让上面的加法线"有地方可亮"。
     *
     * <p>为什么必须换管线：当前法阵走 {@code dragonRays()} 的加法混合，
     * 叠得越多越亮，永远画不出比背景更暗的像素。黑档要的是"吞噬"，只能靠这条普通混合的底衬。
     */
    private static void drawBacking(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                    ClientRunes.Rune rune, long now) {
        double alpha = rune.alpha(now);
        if (alpha <= 0.01D) {
            return;
        }
        double radius = rune.radius * rune.expand(now) * 1.22D;
        Vec3 normal = rune.normal;
        if (normal == null || normal.lengthSqr() < 1.0E-6D) {
            normal = new Vec3(0.0D, 1.0D, 0.0D);
        }

        pose.pushPose();
        pose.translate(rune.center.x - cam.x, rune.center.y - cam.y, rune.center.z - cam.z);
        pose.mulPose(new org.joml.Quaternionf().rotateTo(0.0F, 1.0F, 0.0F,
                (float) normal.x, (float) normal.y, (float) normal.z));
        PoseStack.Pose last = pose.last();

        // 底衬**逐渐扩大**：60 秒里从圆心往外长，而不是一开始就铺满。
        // 黑暗是长出来的，和法阵的绘制同步推进——压迫感随时间加码。
        double progress = Math.min(1.0D, rune.progress(now));
        double grow = 0.18D + 1.04D * (progress * progress);
        double r = radius * grow;

        // 三层由外向内递增：最外淡（过渡到地面）、中间过渡、核心最实（吞噬区）
        backingDisc(vc, last, r, color(0x0A0A12, (0.30D + 0.25D * progress) * alpha));
        backingDisc(vc, last, r * 0.82D, color(0x08080F, (0.45D + 0.28D * progress) * alpha));
        backingDisc(vc, last, r * 0.60D, color(0x05050A, (0.62D + 0.30D * progress) * alpha));
        pose.popPose();
    }

    private static void drawRune(VertexConsumer vc, PoseStack pose, Vec3 cam,
                                 ClientRunes.Rune rune, long now) {
        double baseAlpha = rune.alpha(now);
        if (baseAlpha <= 0.01D) {
            return;
        }

        boolean frozen = rune.frozen();
        double progress = rune.progress(now);
        double seconds = rune.seconds(now);

        // 呼吸：alpha ±5%，半径 ±2%。冻结时完全静止。
        double breath = frozen ? 0.0D : Math.sin(seconds * TAU * 0.55D);
        double alpha = baseAlpha * (1.0D + 0.05D * breath);
        double radius = rune.radius * rune.expand(now) * (1.0D + 0.02D * breath);

        pose.pushPose();
        pose.translate(rune.center.x - cam.x, rune.center.y - cam.y, rune.center.z - cam.z);

        // 法阵平面垂直于 normal：平躺用 (0,1,0)，出手点用弹道方向。
        // 零向量会让 JOML 产出 NaN 四元数并污染整帧，所以先兜底。
        Vec3 normal = rune.normal;
        if (normal == null || normal.lengthSqr() < 1.0E-6D) {
            normal = new Vec3(0.0D, 1.0D, 0.0D);
        }
        pose.mulPose(new Quaternionf().rotateTo(0.0F, 1.0F, 0.0F,
                (float) normal.x, (float) normal.y, (float) normal.z));

        // ---- 黑档终局（文档 §9）：57 秒之后没有人再画东西。
        // 每 0.667 秒全体挪 0.022R（≈0.8°），挪三次；59 秒停住；59.4 秒后只剩中心那颗点。
        // 简化：用整体旋转近似「弧长恒定」，视觉上是同一次呼吸。
        double elapsedNow = progress * rune.drawMs;
        if (rune.tier >= 6 && elapsedNow >= 57000.0D) {
            int step = Math.min(2, (int) ((elapsedNow - 57000.0D) / 667.0D));
            pose.mulPose(new org.joml.Quaternionf()
                    .rotateY((float) Math.toRadians(0.8D * step)));
        }

        PoseStack.Pose last = pose.last();

        // 颜色规则（用户定稿）：
        //   新出现的元素 → **直接是它自己那一档的完成色**，不做渐变；
        //   以前档位已经画好的元素 → 进入下一档后逐渐褪成**浅色版**，给新元素让位。
        double elapsedMs = progress * rune.drawMs;

        Pen pen = new Pen();
        if (rune.kind == RunePayload.KIND_IMPACT) {
            Color c = colorFor(elapsedMs, rune.drawMs, rune.tier, rune.tier,
                    rune.drawMs);
            drawImpact(vc, last, radius, progress, alpha, c.core(), c.mid(), c.glow(),
                    rune.element, pen);
        } else {
            drawGround(vc, last, radius, progress, alpha, elapsedMs, rune.drawMs,
                    rune.tier, rune.element, frozen, pen);
        }

        if (rune.kind==RunePayload.KIND_GROUND && !frozen) {
            signature(vc,last,radius,progress,alpha,elapsedNow,rune.style,rune.element,rune.tier);
        }

        if (pen.active) {
            if (frozen) {
                // 断点：用近白色，和法阵本身的色彩语言区分开——它表达「被掐断」这个事件
                double bp = rune.breakpointFade(now);
                if (bp > 0.01D) {
                    dot(vc, last, pen.x, pen.z, 0.055D, Math.min(1.0D, bp * 1.2D), 0xFFFFFF);
                }
            } else {
                dot(vc, last, pen.x, pen.z, 0.05D, Math.min(1.0D, alpha * 1.4D), 0xFFFFFF);
            }
        }

        pose.popPose();
    }

    // ---------------------------------------------------------------- 地面法阵

    /**
     * 按 {@link RuneSchedule} 的阶段窗口绘制。
     *
     * <p>低档位的阶段在所有档位都保留、并且先画；高档位只是在后面追加。
     * 所以同一档位的前几个阶段看起来完全一样，画到后面才分叉。
     */
    // Inner glyph uses the element palette. Outer geometry retains the tier palette.
    private static void signature(VertexConsumer vc,PoseStack.Pose pose,double r,double p,double alpha,
                                  double ms,int style,int element,int tier) {
        if (element<0 || element>=Element.values().length || p<=0) return;
        int ink=Sigil.tint(Element.values()[element]);
        double turn=ms*0.0007;
        double size=Sigil.has(style,Modifier.AREA)?0.41:0.33;
        double k=r*size;
        double a=alpha*Math.min(1,p*4);
        if (Sigil.has(style,Modifier.CHARGE)) k*=0.8+0.35*p;
        if (Sigil.has(style,Modifier.RAPID)) turn*=2;
        if (Sigil.has(style,Modifier.DELAY)) turn=-turn;
        int n=Sigil.sectors(style);
        for(int j=0;j<n;j++) {
            double start=turn+j*TAU/n;
            double sweep=TAU/n*0.82*p;
            arc(vc,pose,k*0.92,k*1.08,start,sweep,0.22*a,ink);
            arc(vc,pose,k*0.98,k*1.02,start,sweep,a,ink);
            dot(vc,pose,k*Math.cos(start),k*Math.sin(start),r*0.024,a,ink);
        }
        if (tier<6) emblem(vc,pose,element,0,k*0.74,p,a,ink,new Pen());
        if (tier>=1) {
            int marks=6+3*tier;
            for(int j=0;j<marks;j++)
                tick(vc,pose,TAU*j/marks-turn,k*1.11,k*(j%3==0?1.25:1.18),r*0.005,a,ink);
        }
        // Each modifier has a stable clock position and its own pattern of notches.
        for(Modifier m:Modifier.values()) {
            if (!Sigil.has(style,m)) continue;
            double angle=m.ordinal()*TAU/Modifier.values().length-Math.PI/2;
            int pigment=m==Modifier.LIFESTEAL?0xFF335B:ink;
            double orbit=r*0.91;
            arc(vc,pose,orbit-r*0.014,orbit+r*0.014,angle-0.14,0.28*p,a,pigment);
            for(int j=0;j<=m.ordinal()%3;j++)
                tick(vc,pose,angle+0.055*(j-(m.ordinal()%3)*0.5),orbit-r*0.045,orbit+r*0.045,r*0.009,a,pigment);
        }
    }

    private static void drawGround(VertexConsumer vc, PoseStack.Pose last,
                                   double radius, double p, double alpha,
                                   double elapsedMs, int drawMs,
                                   int tier, int element,
                                   boolean frozen, Pen pen) {
        double seconds = elapsedMs / 1000.0D;
        int core = 0;
        int mid = 0;
        int glow = 0;
        boolean simple = tier <= 1;
        boolean grand = tier >= 5;

        // ---- 地光：跟着整体进度一起亮起来
        double pool = Math.min(1.0D, p * 1.6D);
        disc(vc, last, radius * 1.15D, withAlpha(glow, 0.012D * alpha * pool));
        disc(vc, last, radius * 0.78D, withAlpha(glow, 0.030D * alpha * pool));

        double spinOut = Math.toRadians(60.0D * seconds);
        double spinIn = -Math.toRadians(45.0D * seconds);
        double starSpin = Math.toRadians(12.0D * seconds);

        double starR = radius * 0.70D;
        double[] triA = triangle(starSpin, starR);
        double[] triB = triangle(starSpin + Math.PI / 3.0D, starR);
        double[] triC = triangle(starSpin + Math.PI / 6.0D, starR);
        double[] triD = triangle(starSpin + Math.PI / 6.0D + Math.PI / 3.0D, starR);

        for (RuneSchedule.Window window : RuneSchedule.windows(tier)) {
            double lp = local(p, window.start(), window.end());
            if (lp <= 0.0D) {
                continue;
            }
            // 全场统一色：颜色由时间决定，与元素属于哪一档无关（避免交界处跳变）
            Color c = colorFor(elapsedMs, drawMs, tier, window.tier(),
                    window.end() * drawMs);
            core = c.core();
            mid = c.mid();
            glow = c.glow();
            switch (window.id()) {
                // ---------------- 白档「空」：定义闭合、居中、对称（文档 §3）
                case "w_ring" -> {
                    // W1 界环：1.000R，静止，从 θ₀=90° 逆时针扫一圈
                    double sweep = lp * TAU;
                    double w = 0.014D * LINE_SCALE;
                    halo(vc, last, radius - 0.055D, radius + 0.055D, THETA0, sweep, 0.13D * alpha, glow);
                    arc(vc, last, radius - w, radius + w, THETA0, sweep, 0.95D * alpha, core);
                    pen.set(Math.cos(THETA0 + sweep) * radius, Math.sin(THETA0 + sweep) * radius, alpha);
                }
                case "w_inner" -> {
                    // W2 内环：0.618R，反向起笔（与 W1 有 0.10s 重叠）
                    double r = radius * 0.618D;
                    double sweep = lp * TAU;
                    double w = 0.010D * LINE_SCALE;
                    halo(vc, last, r - 0.035D, r + 0.035D, THETA0, sweep, 0.09D * alpha, glow);
                    arc(vc, last, r - w, r + w, THETA0 - sweep, sweep, 0.80D * alpha, mid);
                    pen.set(Math.cos(THETA0 - sweep) * r, Math.sin(THETA0 - sweep) * r, alpha);
                }
                case "w_tris" -> {
                    // W3 内接三角：三个顶点落在 W2 上，顺时针缓慢转
                    double r = radius * 0.618D;
                    double spin = seconds * 0.125D * TAU;
                    double[] pts = new double[6];
                    for (int i = 0; i < 3; i++) {
                        double a = THETA0 + spin + TAU * i / 3.0D;
                        pts[i * 2] = Math.cos(a) * r;
                        pts[i * 2 + 1] = Math.sin(a) * r;
                    }
                    polyline(vc, last, pts, true, lp, 0.010D * LINE_SCALE * 0.5D,
                            0.90D * alpha, core, pen);
                }
                // ---------------- 蓝档「名」：法阵开始数自己（文档 §4）
                case "b_spokes" -> {
                    // B2 六辐：六支笔同时亮起，从 0.382R 推到 0.618R，精确停在内环上。
                    // 起始角 103.05° 是离线解出的咬合角：三条落在三角形顶点、三条落在边中点。
                    double r0 = radius * 0.382D;
                    double r1 = radius * 0.618D;
                    double outer = r0 + (r1 - r0) * lp;
                    double spin = seconds * -0.250D * TAU;
                    double half = 0.012D * LINE_SCALE * 0.5D;
                    for (int i = 0; i < 6; i++) {
                        double a = BLUE_ENGAGE + spin + TAU * i / 6.0D;
                        tick(vc, last, a, r0, outer, half, 0.78D * alpha, mid);
                    }
                    double pa = BLUE_ENGAGE + spin;
                    pen.set(Math.cos(pa) * outer, Math.sin(pa) * outer, alpha);
                }
                case "b_core" -> {
                    // B1 心点：法阵第一次有"我"
                    disc(vc, last, radius * 0.055D * (0.4D + 0.6D * lp), color(core, 0.85D * alpha));
                }
                // ---------------- 紫档「价」：在中心把白档缩小重画（文档 §5）
                case "p_copy_outer" -> {
                    // P1 复本外环 0.382R —— 本档第一次从里往外长
                    double r = radius * 0.382D;
                    double sweep = lp * TAU;
                    double hw = 0.009D * LINE_SCALE * 0.5D;
                    arc(vc, last, r - hw, r + hw, THETA0, sweep, 0.80D * alpha, core);
                    pen.set(Math.cos(THETA0 + sweep) * r, Math.sin(THETA0 + sweep) * r, alpha);
                }
                case "p_copy_inner" -> {
                    // P2 复本内环 0.236R，反向
                    double r = radius * 0.236D;
                    double sweep = lp * TAU;
                    double hw = 0.008D * LINE_SCALE * 0.5D;
                    arc(vc, last, r - hw, r + hw, THETA0 - sweep, sweep, 0.72D * alpha, mid);
                    pen.set(Math.cos(THETA0 - sweep) * r, Math.sin(THETA0 - sweep) * r, alpha);
                }
                case "p_copy_tri" -> {
                    // P3 复本三角
                    double r = radius * 0.236D;
                    double spin = seconds * 0.250D * TAU;
                    double[] pts = new double[6];
                    for (int i = 0; i < 3; i++) {
                        double a = THETA0 + spin + TAU * i / 3.0D;
                        pts[i * 2] = Math.cos(a) * r;
                        pts[i * 2 + 1] = Math.sin(a) * r;
                    }
                    polyline(vc, last, pts, true, lp, 0.008D * LINE_SCALE * 0.5D,
                            0.75D * alpha, core, pen);
                }
                case "p_12gon" -> {
                    // P4 正十二边 0.809R —— 最慢的一笔
                    double r = radius * 0.809D;
                    double spin = seconds * 0.125D * TAU;
                    double[] pts = new double[24];
                    for (int i = 0; i < 12; i++) {
                        double a = THETA0 + spin + TAU * i / 12.0D;
                        pts[i * 2] = Math.cos(a) * r;
                        pts[i * 2 + 1] = Math.sin(a) * r;
                    }
                    polyline(vc, last, pts, true, lp, 0.009D * LINE_SCALE * 0.5D,
                            0.82D * alpha, mid, pen);
                }
                case "p_ticks12" -> {
                    // P5 十二刻：从十二个顶点同时向外推到 1.000R
                    double inner = radius * 0.809D;
                    double outer = inner + (radius - inner) * lp;
                    double spin = seconds * 0.125D * TAU;
                    double half = 0.010D * LINE_SCALE * 0.5D;
                    for (int i = 0; i < 12; i++) {
                        double a = THETA0 + spin + TAU * i / 12.0D;
                        tick(vc, last, a, inner, outer, half, 0.70D * alpha, core);
                    }
                }
                case "p_eye" -> {
                    // P6 偏心瞳：不在中心，离中心 0.035R
                    double off = radius * 0.035D;
                    double ea = THETA0 - Math.PI / 3.0D;
                    discAt(vc, last, Math.cos(ea) * off, Math.sin(ea) * off,
                            radius * 0.055D * (0.3D + 0.7D * lp), color(core, 0.9D * alpha));
                }
                // ---------------- 橙档「应」：对称塌陷 + 第一个缺口（文档 §6）
                case "o_16gon" -> {
                    // O1 正十六边 0.707R，顺时针 —— gcd(3,16)=1，旋转对称从 3 重掉到 1 重
                    double r = radius * 0.707D;
                    double spin = seconds * -0.250D * TAU;
                    double[] pts = new double[32];
                    for (int i = 0; i < 16; i++) {
                        double a = THETA0 + spin + TAU * i / 16.0D;
                        pts[i * 2] = Math.cos(a) * r;
                        pts[i * 2 + 1] = Math.sin(a) * r;
                    }
                    polyline(vc, last, pts, true, lp, 0.009D * LINE_SCALE * 0.5D,
                            0.80D * alpha, core, pen);
                }
                case "o_16ticks" -> {
                    // O2 十六刻：同时外推到 0.809R
                    double inner = radius * 0.707D;
                    double outer = inner + (radius * 0.809D - inner) * lp;
                    double spin = seconds * -0.250D * TAU;
                    double half = 0.009D * LINE_SCALE * 0.5D;
                    for (int i = 0; i < 16; i++) {
                        double a = THETA0 + spin + TAU * i / 16.0D;
                        tick(vc, last, a, inner, outer, half, 0.62D * alpha, mid);
                    }
                }
                case "o_chords" -> {
                    // O3 五弦：从心点射到 0.382R，先把星的位置标出来（星还不在）
                    double inner = radius * 0.055D;
                    double outer = inner + (radius * 0.382D - inner) * lp;
                    double half = 0.008D * LINE_SCALE * 0.5D;
                    for (int i = 0; i < 5; i++) {
                        double a = ORANGE_STAR_A + TAU * i / 5.0D;
                        tick(vc, last, a, inner, outer, half, 0.55D * alpha, mid);
                    }
                }
                case "o_sector" -> {
                    // O4 扇盘：0.146R–0.236R 跨 137.508°，第一个实心
                    double spin = seconds * 0.375D * TAU;
                    ringSector(vc, last, radius * 0.146D, radius * 0.236D,
                            spin, Math.toRadians(137.508D * lp), color(core, 0.55D * alpha));
                }
                case "o_broken" -> {
                    // O5 断环：5 段各 63°，留 5 道 9° 缝 —— 第一个缺口
                    double r = radius * 0.530D;
                    double spin = seconds * 0.375D * TAU;
                    double half = 0.008D * LINE_SCALE * 0.5D;
                    double seg = Math.toRadians(63.0D) * lp;
                    // 缝隙阶梯第 1 级：9 度。步距必须是 72 度（360/5），
                    // 之前多加了 gap*i 的漂移，把缝撑成 18 度、相邻段还重叠 27 度。
                    for (int i = 0; i < 5; i++) {
                        double a0 = spin + TAU * i / 5.0D;
                        arc(vc, last, r - half, r + half, a0, seg, 0.80D * alpha, core);
                    }
                }
                case "o_star" -> {
                    // O6 五角星：五顶点落在 0.382R，起始 137.508° —— 永远偏正上方 24.49°
                    double r = radius * 0.382D;
                    double spin = seconds * 1.000D * TAU;
                    double[] pts = new double[10];
                    for (int i = 0; i < 5; i++) {
                        int idx = (i * 2) % 5;
                        double a = ORANGE_STAR_A + spin + TAU * idx / 5.0D;
                        pts[i * 2] = Math.cos(a) * r;
                        pts[i * 2 + 1] = Math.sin(a) * r;
                    }
                    polyline(vc, last, pts, true, lp, 0.011D * LINE_SCALE * 0.5D,
                            0.90D * alpha, core, pen);
                }
                // ---------------- 红档「见」：长出一只眼（文档 §7）
                case "r_hept_a" -> {
                    // R1 七边A：0.500R，转速 +phi^-1*omega = 0.0773 —— 非周期，60 秒内不回初始相位
                    polygon(vc, last, 7, radius * 0.500D, seconds * 0.077254D * TAU,
                            0.010D, lp, 0.80D * alpha, core, pen);
                }
                case "r_hept_b" -> {
                    // R2 七边B：0.309R（白三角内切圆半径），反向
                    polygon(vc, last, 7, radius * 0.309D, -seconds * 0.077254D * TAU,
                            0.008D, lp, 0.70D * alpha, mid, pen);
                }
                case "r_iris" -> {
                    // R3 虹膜环：圆心不是中心，而是紫档那颗偏了 0.035R 的偏心瞳
                    double off = radius * 0.035D;
                    double ea = THETA0 - Math.PI / 3.0D;
                    double cx = Math.cos(ea) * off;
                    double cz = Math.sin(ea) * off;
                    double hw = 0.020D * LINE_SCALE * 0.5D;
                    arcAt(vc, last, cx, cz, radius * 0.160D - hw, radius * 0.160D + hw,
                            0.0D, lp * TAU, 0.85D * alpha, core);
                }
                case "r_iris_fib" -> {
                    // R4 虹膜纹：8 根，从 0.070R 到 0.150R
                    double off = radius * 0.035D;
                    double ea = THETA0 - Math.PI / 3.0D;
                    double cx = Math.cos(ea) * off;
                    double cz = Math.sin(ea) * off;
                    for (int i = 0; i < 8; i++) {
                        if (i / 8.0D > lp) {
                            break;
                        }
                        tickAt(vc, last, cx, cz, TAU * i / 8.0D, radius * 0.070D, radius * 0.150D,
                                0.008D * LINE_SCALE * 0.5D, 0.60D * alpha, mid);
                    }
                }
                case "r_lids" -> {
                    // R5 上下睑：两段 180 度，各 0.340R，反向合上
                    double r = radius * 0.340D;
                    double hw = 0.016D * LINE_SCALE * 0.5D;
                    double sweep = Math.PI * lp;
                    arc(vc, last, r - hw, r + hw, THETA0, sweep, 0.80D * alpha, core);
                    arc(vc, last, r - hw, r + hw, THETA0 + Math.PI, -sweep, 0.80D * alpha, core);
                }
                case "r_lashes" -> {
                    // R6 睫：6 根从 0.340R 伸到 0.400R
                    double spin = seconds * 0.125D * TAU;
                    for (int i = 0; i < 6; i++) {
                        if (i / 6.0D > lp) {
                            break;
                        }
                        tick(vc, last, THETA0 + spin + TAU * i / 6.0D,
                                radius * 0.340D, radius * 0.400D,
                                0.008D * LINE_SCALE * 0.5D, 0.65D * alpha, mid);
                    }
                }
                case "r_trace1" -> {
                    // R7 复描·界环：整圈，但偏了 1.6 度，转速 0
                    double hw = 0.012D * LINE_SCALE * 0.5D;
                    arc(vc, last, radius - hw, radius + hw, THETA0 + Math.toRadians(1.6D),
                            lp * TAU, 0.55D * alpha, mid);
                }
                case "r_trace2" -> {
                    // R8 复描·内环：0.618R，偏 2.2 度
                    double r = radius * 0.618D;
                    double hw = 0.010D * LINE_SCALE * 0.5D;
                    arc(vc, last, r - hw, r + hw, THETA0 + Math.toRadians(2.2D),
                            lp * TAU, 0.55D * alpha, mid);
                }
                case "r_trace3" -> {
                    // R9 复描·三角：偏 2.6 度，且带 +0.004 转速差 —— 只有它会动
                    polygon(vc, last, 3, radius * 0.618D,
                            Math.toRadians(2.6D) + seconds * 0.004D * TAU,
                            0.008D, lp, 0.60D * alpha, mid, pen);
                }
                case "r_teeth" -> {
                    // R10 内齿：12 根向外，1.000R -> 1.140R（越界）
                    double inner = radius;
                    double outer = inner + radius * 0.140D * lp;
                    double spin = seconds * -0.500D * TAU;
                    for (int i = 0; i < 12; i++) {
                        tick(vc, last, THETA0 + spin + TAU * i / 12.0D, inner, outer,
                                0.008D * LINE_SCALE * 0.5D, 0.70D * alpha, core);
                    }
                }
                case "r_skyring" -> {
                    // R11 断天环：1.618R，6 段各 54 度，留 6 度缝 —— 第一次跑到自己外面
                    double r = radius * 1.618D;
                    double spin = seconds * 0.125D * TAU;
                    double hw = 0.010D * LINE_SCALE * 0.5D;
                    double seg = Math.toRadians(54.0D) * lp;
                    // 缝隙阶梯第 2 级：6 度。步距 60 度（360/6），不再叠加额外漂移。
                    for (int i = 0; i < 6; i++) {
                        double a0 = spin + TAU * i / 6.0D;
                        arc(vc, last, r - hw, r + hw, a0, seg, 0.75D * alpha, mid);
                    }
                }
                case "r_sutures" -> {
                    // R12 缝合弦：跨过六道缝
                    double r = radius * 1.618D;
                    double spin = seconds * 0.125D * TAU;
                    int drawn = (int) Math.ceil(lp * 6.0D);
                    for (int i = 0; i < drawn; i++) {
                        double a0 = spin + TAU * i / 6.0D + Math.toRadians(54.0D);
                        double a1 = spin + TAU * (i + 1) / 6.0D + Math.toRadians(6.0D);
                        double mid2 = (a0 + a1) * 0.5D;
                        double half = (a1 - a0) * 0.5D;
                        double cx = Math.cos(a0) * r;
                        double cz = Math.sin(a0) * r;
                        double dx = Math.cos(a1) * r - cx;
                        double dz = Math.sin(a1) * r - cz;
                        // 弦的两个端点按径向宽度画成一条细带
                        double nx = -dz;
                        double nz = dx;
                        double len = Math.hypot(nx, nz);
                        if (len < 1.0E-6D) {
                            continue;
                        }
                        double w = 0.004D;
                        nx = nx / len * w;
                        nz = nz / len * w;
                        quad(vc, last,
                                cx - nx, cz - nz,
                                cx + dx - nx, cz + dz - nz,
                                cx + dx + nx, cz + dz + nz,
                                cx + nx, cz + nz,
                                color(core, 0.60D * alpha));
                    }
                }
                case "r_stitches" -> {
                    // R13 针脚：扎在弦上
                    double r = radius * 1.618D;
                    double spin = seconds * 0.125D * TAU;
                    int drawn = (int) Math.ceil(lp * 6.0D);
                    for (int i = 0; i < drawn; i++) {
                        double a = spin + TAU * i / 6.0D + Math.toRadians(30.0D);
                        tick(vc, last, a, r * 0.94D, r * 1.03D,
                                0.008D * LINE_SCALE * 0.5D, 0.70D * alpha, core);
                    }
                }
                // ---------------- 金档「时」：三个时间尺度同框（文档 §8）
                case "g_hept17" -> {
                    // G1 十七边：0.707R，第一顶点压在十六边 0 度顶点上 —— 共顶点只存在一帧
                    polygonAt(vc, last, 17, radius * 0.707D, 0.0D, seconds * 0.077254D * TAU,
                            0.012D, lp, 0.85D * alpha, core, pen);
                }
                case "g_sec59" -> {
                    // G2 五十九根秒针：一次铺满 1.560-1.680R 环带
                    double spin = seconds * -0.250D * TAU;
                    for (int i = 0; i < 59; i++) {
                        if (i / 59.0D > lp) {
                            break;
                        }
                        tick(vc, last, spin + TAU * i / 59.0D, radius * 1.560D, radius * 1.680D,
                                0.008D * LINE_SCALE * 0.5D, 0.55D * alpha, mid);
                    }
                }
                case "g_min12" -> {
                    // G3 十二根分针：1.680-1.780R
                    double spin = seconds * -0.250D * TAU;
                    for (int i = 0; i < 12; i++) {
                        if (i / 12.0D > lp) {
                            break;
                        }
                        tick(vc, last, spin + TAU * i / 12.0D, radius * 1.680D, radius * 1.780D,
                                0.010D * LINE_SCALE * 0.5D, 0.65D * alpha, core);
                    }
                }
                case "g_sweep" -> {
                    // G4 逆秒针：0.055R 直划到 1.900R，+1 rev/s，穿过前面每一条线
                    double spin = seconds * 1.000D * TAU;
                    tick(vc, last, spin, radius * 0.055D, radius * 1.900D,
                            0.012D * LINE_SCALE * 0.5D, 0.75D * alpha, core);
                }
                case "g_slowring" -> {
                    // G5 极慢环：1.900R，扫 357 度，留 3 度缝 —— 167 秒一圈，本档只走 64.8 度。
                    // 缝固定落在 90 度方向：这是缝隙阶梯的第 3 级，也是黑档那道缝的上一级参照。
                    double spin = seconds * 0.006D * TAU;
                    double hw = 0.020D * LINE_SCALE * 0.5D;
                    arc(vc, last, radius * 1.900D - hw, radius * 1.900D + hw,
                            THETA0 + spin, Math.toRadians(357.0D) * lp, 0.70D * alpha, mid);
                }
                case "g_seals" -> {
                    // G6 三印：0.620R，边长 0.34/0.46/0.58，转角 0 / +3.7 / -6.1
                    double[] len = {0.34D, 0.46D, 0.58D};
                    double[] rot = {0.0D, 3.7D, -6.1D};
                    for (int i = 0; i < 3; i++) {
                        double half = radius * len[i] * 0.5D;
                        double rotA = Math.toRadians(rot[i]);
                        double[] pts = new double[8];
                        for (int k = 0; k < 4; k++) {
                            double a = THETA0 + rotA + TAU * k / 4.0D + Math.PI / 4.0D;
                            pts[k * 2] = Math.cos(a) * half * 1.4142D;
                            pts[k * 2 + 1] = Math.sin(a) * half * 1.4142D;
                        }
                        polyline(vc, last, pts, true, lp, 0.016D * LINE_SCALE * 0.5D,
                                0.70D * alpha, core, pen);
                    }
                }
                case "g_ropes" -> {
                    // G7 印绳：两条 12 度短弧，落在 1.000R
                    double hw = 0.010D * LINE_SCALE * 0.5D;
                    double seg = Math.toRadians(12.0D) * lp;
                    arc(vc, last, radius - hw, radius + hw, 0.0D, seg, 0.55D * alpha, mid);
                    arc(vc, last, radius - hw, radius + hw, Math.PI, seg, 0.55D * alpha, mid);
                }
                case "g_eyes" -> {
                    // G8 复眼：三只 0.055R，落在 1.360 / 1.460 / 1.620，互不对称、永不同步
                    double[] rr = {1.360D, 1.460D, 1.620D};
                    double[] aa = {0.9D, 2.7D, 4.8D};
                    for (int i = 0; i < 3; i++) {
                        double pulse = 0.7D + 0.3D * Math.sin(seconds * (1.7D + i * 0.9D) + i);
                        double cx = Math.cos(aa[i]) * radius * rr[i];
                        double cz = Math.sin(aa[i]) * radius * rr[i];
                        discAt(vc, last, cx, cz, radius * 0.055D * lp,
                                color(core, (0.55D + 0.35D * pulse) * alpha));
                    }
                }
                // ---------------- 黑档「谁」：不打碎秩序，只把每条线挪一点点（文档 §9）
                case "k_arc12" -> {
                    // K1 十二断弧：1.996R（+线宽正好压 2.000 边），每段 29 度，缝 1 度
                    double r = radius * 1.996D;
                    double spin = seconds * 0.125D * TAU;
                    double hw = 0.008D * LINE_SCALE * 0.5D;
                    double seg = Math.toRadians(29.0D) * lp;
                    // 缝隙阶梯最后一格：1 度。步距 30 度（360/12），缝均匀。
                    for (int i = 0; i < 12; i++) {
                        double a0 = spin + TAU * i / 12.0D;
                        arcAt(vc, last, 0.0D, 0.0D, r - hw, r + hw, a0, seg, 0.70D * alpha, mid);
                    }
                }
                case "k_teeth36" -> {
                    // K2 三十六齿：1.382 -> 1.520，不在任何梯上
                    double inner = radius * 1.382D;
                    double outer = inner + (radius * 0.138D) * lp;
                    double spin = seconds * -0.250D * TAU;
                    for (int i = 0; i < 36; i++) {
                        tick(vc, last, spin + TAU * i / 36.0D, inner, outer,
                                0.008D * LINE_SCALE * 0.5D, 0.55D * alpha, mid);
                    }
                }
                case "k_inner36" -> {
                    // K3 三十六内齿：0.200 -> 0.260
                    double inner = radius * 0.200D;
                    double outer = inner + (radius * 0.060D) * lp;
                    double spin = seconds * -0.375D * TAU;
                    for (int i = 0; i < 36; i++) {
                        tick(vc, last, spin + TAU * i / 36.0D, inner, outer,
                                0.008D * LINE_SCALE * 0.5D, 0.55D * alpha, core);
                    }
                }
                case "k_sig7" -> {
                    // K4 第二签名：七笔，每笔末带 0.040R 的短钩（全场唯一带钩的东西）
                    double r = radius * 0.480D;
                    double spin = seconds * -0.250D * TAU;
                    double hw = 0.014D * LINE_SCALE * 0.5D;
                    for (int i = 0; i < 7; i++) {
                        if (i / 7.0D > lp) {
                            break;
                        }
                        double a = spin + TAU * i / 7.0D;
                        double x0 = Math.cos(a) * r;
                        double z0 = Math.sin(a) * r;
                        double x1 = Math.cos(a) * (r * 0.72D);
                        double z1 = Math.sin(a) * (r * 0.72D);
                        double hx = x1 + Math.cos(a + 1.1D) * radius * 0.040D;
                        double hz = z1 + Math.sin(a + 1.1D) * radius * 0.040D;
                        double[] pts = {x0, z0, x1, z1, hx, hz};
                        polyline(vc, last, pts, false, 1.0D, hw, 0.70D * alpha, core, pen);
                    }
                }
                case "k_sigrev" -> {
                    // K5 倒写签名：同一只手反着再写一遍
                    double r = radius * 0.480D;
                    double spin = seconds * -0.250D * TAU;
                    double hw = 0.014D * LINE_SCALE * 0.5D;
                    for (int i = 6; i >= 0; i--) {
                        double a = spin + TAU * i / 7.0D;
                        double x0 = Math.cos(a) * r;
                        double z0 = Math.sin(a) * r;
                        double x1 = Math.cos(a) * (r * 0.72D);
                        double z1 = Math.sin(a) * (r * 0.72D);
                        double[] pts = {x1, z1, x0, z0};
                        polyline(vc, last, pts, false, lp, hw, 0.55D * alpha, mid, pen);
                    }
                }
                case "k_recopy4" -> {
                    // K6 复描四层：1.000 / 0.707 / 0.618 / 三角，各偏 1.4~2.6 度
                    double hw = 0.010D * LINE_SCALE * 0.5D;
                    double[] rr = {1.000D, 0.707D, 0.618D};
                    double[] dd = {1.4D, 2.0D, 2.6D};
                    for (int i = 0; i < 3; i++) {
                        if (lp <= i / 4.0D) {
                            break;
                        }
                        double r = radius * rr[i];
                        arc(vc, last, r - hw, r + hw, THETA0 + Math.toRadians(dd[i]),
                                lp * TAU, 0.55D * alpha, mid);
                    }
                    polygonAt(vc, last, 3, radius * 0.618D, Math.toRadians(2.6D),
                            seconds * 0.125D * TAU, 0.010D, Math.max(0.0D, lp - 0.75D) * 4.0D,
                            0.55D * alpha, mid, pen);
                }
                case "k_nameless" -> {
                    // K7 无名符 + 影：全场最粗的线（0.020），读不出是什么字
                    double r = radius * 0.340D;
                    double w = 0.020D * LINE_SCALE * 0.5D;
                    double[] pts = {
                            -r * 0.5D, -r * 0.3D, r * 0.2D, -r * 0.5D,
                            r * 0.5D, r * 0.1D, -r * 0.1D, r * 0.5D, -r * 0.5D, r * 0.2D
                    };
                    polyline(vc, last, pts, false, lp, w, 0.75D * alpha, core, pen);
                    // 影子：整体偏移 (+0.006, +0.006)
                    double off = radius * 0.006D;
                    for (int i = 0; i < pts.length; i += 2) {
                        pts[i] += off;
                        pts[i + 1] += off;
                    }
                    polyline(vc, last, pts, false, lp, 0.014D * LINE_SCALE * 0.5D,
                            0.35D * alpha, mid, pen);
                }
                case "k_door" -> {
                    // K8 门：0.620R 开 90 度的口，两侧立框 + 门楣 + 门里一个点
                    double r = radius * 0.620D;
                    double hw = 0.018D * LINE_SCALE * 0.5D;
                    double half = Math.toRadians(45.0D);
                    double open = Math.min(1.0D, lp * 2.0D);
                    arc(vc, last, r - hw, r + hw, THETA0 + half, Math.toRadians(82.0D) * open,
                            0.70D * alpha, core);
                    arc(vc, last, r - hw, r + hw, THETA0 - half - Math.toRadians(82.0D) * open,
                            Math.toRadians(82.0D) * open, 0.70D * alpha, core);
                    if (lp > 0.5D) {
                        double f = (lp - 0.5D) * 2.0D;
                        tick(vc, last, THETA0 + half, r * 1.02D, r * 1.16D, hw,
                                0.65D * alpha * f, mid);
                        tick(vc, last, THETA0 - half, r * 1.02D, r * 1.16D, hw,
                                0.65D * alpha * f, mid);
                        disc(vc, last, radius * 0.050D * f, color(core, 0.85D * alpha * f));
                    }
                }
                case "k_pin" -> {
                    // K9 贯针：从 0.005 直穿到 1.990R，−0.750 rev/s
                    double spin = seconds * -0.750D * TAU;
                    tick(vc, last, spin, radius * 0.005D, radius * 1.990D,
                            0.010D * LINE_SCALE * 0.5D, 0.80D * alpha, core);
                }
                case "k_jitter12" -> {
                    // K10 抖针：十二根 1.100→1.140，端点各偏 ±1.2 度
                    for (int i = 0; i < 12; i++) {
                        if (i / 12.0D > lp) {
                            break;
                        }
                        double jit = Math.toRadians(1.2D) * Math.sin(i * 2.399D);
                        tick(vc, last, THETA0 + TAU * i / 12.0D + jit,
                                radius * 1.100D, radius * 1.140D,
                                0.008D * LINE_SCALE * 0.5D, 0.60D * alpha, mid);
                    }
                }
                case "k_rings12" -> {
                    // K11 十二层同心环：0.180 → 0.400，间距 0.020R（= 2.5 倍线宽，层能看见、数不清）
                    double hw = 0.008D * LINE_SCALE * 0.5D;
                    int drawn = (int) Math.ceil(lp * 12.0D);
                    for (int i = 0; i < drawn && i < 12; i++) {
                        double r = radius * (0.180D + 0.020D * i);
                        arc(vc, last, r - hw, r + hw, THETA0, TAU * 0.98D,
                                0.45D * alpha, mid);
                    }
                }
                case "k_ink9" -> {
                    // K12 九点墨渍：散在 0.30-1.20 之间
                    double[] rr = {0.32D, 0.47D, 0.58D, 0.71D, 0.83D, 0.95D, 1.06D, 1.14D, 1.20D};
                    for (int i = 0; i < 9; i++) {
                        if (i / 9.0D > lp) {
                            break;
                        }
                        double a = i * 2.399D;
                        double cx = Math.cos(a) * radius * rr[i];
                        double cz = Math.sin(a) * radius * rr[i];
                        discAt(vc, last, cx, cz, radius * 0.030D, color(core, 0.55D * alpha));
                    }
                }
                case "outer_ring" -> {
                    double sweep = lp * TAU;
                    // 高档位叠同心环：档位越高环越多、交替反向、越外层越淡。
                    // 黑档 7 层，视觉上已经不是"一个圈"而是一组结构。
                    int rings = 1 + Math.min(6, tier);
                    for (int i = 0; i < rings; i++) {
                        double rr = radius * (1.0D + 0.075D * i);
                        double dir = (i % 2 == 0) ? 1.0D : -0.72D;
                        double sp = spinOut * dir;
                        double fade = 1.0D / (1.0D + 0.45D * i);
                        halo(vc, last, rr - 0.11D, rr + 0.11D, sp, sweep, 0.15D * fade * alpha, glow);
                        arc(vc, last, rr - CORE_HALF, rr + CORE_HALF, sp, sweep, 0.95D * fade * alpha, core);
                    }
                    pen.set(Math.cos(spinOut + sweep) * radius, Math.sin(spinOut + sweep) * radius, alpha);
                }
                case "ticks" -> {
                    for (int i = 0; i < 12; i++) {
                        double appear = i / 12.0D;
                        if (lp < appear) {
                            break;
                        }
                        double a = spinOut + TAU * i / 12.0D;
                        tick(vc, last, a, radius * 0.79D, radius * 0.96D, 0.014D,
                                0.75D * alpha * tickFade(lp, appear), core);
                    }
                }
                case "sigil" -> {
                    double rEmb = radius * (simple ? 0.45D : 0.32D);
                    emblem(vc, last, element, -starSpin * 0.5D, rEmb, lp, 0.70D * alpha, core, pen);
                }
                case "inner_ring" -> {
                    double rIn = radius * 0.80D;
                    double sweep = lp * TAU;
                    halo(vc, last, rIn - 0.08D, rIn + 0.08D, spinIn, sweep, 0.10D * alpha, glow);
                    arc(vc, last, rIn - 0.020D, rIn + 0.020D, spinIn, sweep, 0.62D * alpha, mid);
                    pen.set(Math.cos(spinIn + sweep) * rIn, Math.sin(spinIn + sweep) * rIn, alpha);
                }
                case "hexagram_a" -> polyline(vc, last, triA, true, lp, 0.017D, 0.58D * alpha, mid, pen);
                case "hexagram_b" -> polyline(vc, last, triB, true, lp, 0.017D, 0.58D * alpha, mid, pen);
                case "minor_ticks" -> {
                    for (int i = 0; i < 24; i++) {
                        double appear = i / 24.0D;
                        if (lp < appear) {
                            break;
                        }
                        double a = spinOut + TAU * (i + 0.5D) / 24.0D;
                        tick(vc, last, a, radius * 0.855D, radius * 0.905D, 0.008D,
                                0.45D * alpha * tickFade(lp, appear), mid);
                    }
                }
                case "flower" -> {
                    double rRose = radius * 0.20D;
                    arc(vc, last, rRose - 0.014D, rRose + 0.014D, -starSpin, lp * TAU, 0.68D * alpha, core);
                    for (int i = 0; i < 6; i++) {
                        double a = -starSpin + TAU * i / 6.0D;
                        tick(vc, last, a, rRose * 1.15D, rRose * 1.95D, 0.009D,
                                0.50D * alpha * tickFade(lp, i / 6.0D * 0.7D), mid);
                    }
                }
                case "rune_marks" -> {
                    for (int i = 0; i < 24; i++) {
                        double appear = i / 24.0D;
                        if (lp < appear) {
                            break;
                        }
                        double a = spinOut * 0.5D + TAU * i / 24.0D;
                        glyph(vc, last, a, radius * 1.06D, radius * 0.030D,
                                i % 3, 0.55D * alpha * tickFade(lp, appear));
                    }
                }
                case "second_hex" -> {
                    polyline(vc, last, triC, true, lp, 0.012D, 0.34D * alpha, mid, pen);
                    if (lp > 0.5D) {
                        polyline(vc, last, triD, true, (lp - 0.5D) * 2.0D, 0.012D, 0.34D * alpha, mid, pen);
                    }
                }
                case "surge" -> {
                    // 黑档收束：一圈从 0.9R 外扩到 1.12R 的薄环
                    double r = radius * (0.90D + 0.22D * lp);
                    arc(vc, last, r - 0.018D, r + 0.018D, spinOut, TAU, 0.55D * alpha * (1.0D - lp), core);
                }
                default -> {
                }
            }
        }

        // 画完之后：一圈缓慢扫过的高光
        if (!frozen && p >= 0.999D) {
            double sweepAngle = spinOut + (seconds * 1.1D % 1.0D) * TAU;
            arc(vc, last, radius - 0.032D, radius + 0.032D, sweepAngle, 0.55D, 0.55D * alpha, core);
        }
    }

    // ---------------------------------------------------------------- 出手点

    private static void drawImpact(VertexConsumer vc, PoseStack.Pose last,
                                   double radius, double p, double alpha,
                                   int core, int mid, int glow, int element, Pen pen) {
        double sweep = Math.max(0.0D, Math.min(1.0D, p)) * TAU;
        halo(vc, last, radius - 0.07D, radius + 0.07D, 0.0D, sweep, 0.18D * alpha, glow);
        arc(vc, last, radius - 0.022D, radius + 0.022D, 0.0D, sweep, 0.90D * alpha, core);

        for (int i = 0; i < 4; i++) {
            double a = TAU * i / 4.0D;
            if (a > sweep) {
                break;
            }
            tick(vc, last, a, radius * 0.62D, radius * 0.86D, 0.011D, 0.55D * alpha, mid);
        }

        // 出手点法阵不走 RuneSchedule（它不是档位阶段，是 140ms 的一次性爆开）
        double pEmb = local(p, IMPACT_SIGIL_FROM, 1.0D);
        if (pEmb > 0.0D) {
            emblem(vc, last, element, 0.0D, radius * 0.42D, pEmb, 0.65D * alpha, core, pen);
        }
        pen.set(Math.cos(sweep) * radius, Math.sin(sweep) * radius, alpha);
    }

    // ---------------------------------------------------------------- 元素徽记

    /**
     * 中心徽记：每个元素 2~8 条线。
     *
     * <p>六芒星已经占了 0.70R，徽记放在最内层（完整档 0.30R、简化档 0.45R），
     * 负责「这是哪个元素」，而档位负责「有多强」。
     */
    private static void emblem(VertexConsumer vc, PoseStack.Pose pose, int element,
                               double spin, double r, double progress, double alpha,
                               int rgb, Pen pen) {
        switch (element) {
            case ELEMENT_FIRE -> polyline(vc, pose, triangle(spin + Math.PI / 2.0D, r), true,
                    progress, 0.016D, alpha, rgb, pen);
            case ELEMENT_ICE -> polyline(vc, pose, polygon(spin, r, 6), true,
                    progress, 0.014D, alpha, rgb, pen);
            case ELEMENT_THUNDER -> polyline(vc, pose, new double[] {
                    -r * 0.35D, r * 0.95D,
                    r * 0.30D, r * 0.15D,
                    -r * 0.10D, -r * 0.05D,
                    r * 0.45D, -r * 0.95D
            }, false, progress, 0.014D, alpha, rgb, pen);
            case ELEMENT_SHADOW -> polyline(vc, pose, triangle(spin + Math.PI * 1.5D, r), true,
                    progress, 0.016D, alpha, rgb, pen);
            case ELEMENT_HOLY -> polyline(vc, pose, star4(spin, r), true,
                    progress, 0.013D, alpha, rgb, pen);
            default -> polyline(vc, pose, new double[] {
                    0.0D, r,
                    r * 0.62D, 0.0D,
                    0.0D, -r,
                    -r * 0.62D, 0.0D
            }, true, progress, 0.016D, alpha, rgb, pen);
        }
    }

    /** 正多边形顶点。 */
    private static double[] polygon(double start, double r, int sides) {
        double[] pts = new double[sides * 2];
        for (int i = 0; i < sides; i++) {
            double a = start + TAU * i / sides;
            pts[i * 2] = Math.cos(a) * r;
            pts[i * 2 + 1] = Math.sin(a) * r;
        }
        return pts;
    }

    /** 四角星：内外半径交替的 8 个点。 */
    private static double[] star4(double start, double r) {
        double[] pts = new double[16];
        for (int i = 0; i < 8; i++) {
            double a = start + TAU * i / 8.0D;
            double rr = (i % 2 == 0) ? r : r * 0.42D;
            pts[i * 2] = Math.cos(a) * rr;
            pts[i * 2 + 1] = Math.sin(a) * rr;
        }
        return pts;
    }

    /** 三角形顶点：外接圆半径 r，起始角 start。 */
    private static double[] triangle(double start, double r) {
        return polygon(start, r, 3);
    }

    /** 外圈符文记号：三种两笔的小符号，轮流使用。 */
    private static void glyph(VertexConsumer vc, PoseStack.Pose pose, double angle, double radius,
                              double size, int variant, double alpha) {
        double cx = Math.cos(angle) * radius;
        double cz = Math.sin(angle) * radius;
        double nx = Math.cos(angle);
        double nz = Math.sin(angle);
        double tx = -nz;
        double tz = nx;
        int argb = color(0xFFFFFF, alpha);

        switch (variant) {
            case 0 -> {
                segment(vc, pose, cx - tx * size, cz - tz * size,
                        cx + tx * size, cz + tz * size, 0.006D, argb);
                segment(vc, pose, cx - nx * size * 0.6D + tx * size * 0.5D,
                        cz - nz * size * 0.6D + tz * size * 0.5D,
                        cx + nx * size * 0.6D + tx * size * 0.5D,
                        cz + nz * size * 0.6D + tz * size * 0.5D, 0.006D, argb);
            }
            case 1 -> {
                segment(vc, pose, cx - nx * size, cz - nz * size,
                        cx + nx * size, cz + nz * size, 0.006D, argb);
                segment(vc, pose, cx + nx * size, cz + nz * size,
                        cx + tx * size, cz + tz * size, 0.006D, argb);
            }
            default -> {
                segment(vc, pose, cx - tx * size, cz - tz * size,
                        cx + nx * size * 0.8D, cz + nz * size * 0.8D, 0.006D, argb);
                segment(vc, pose, cx + nx * size * 0.8D, cz + nz * size * 0.8D,
                        cx + tx * size, cz + tz * size, 0.006D, argb);
            }
        }
    }

    // ---------------------------------------------------------------- 图元

    /**
     * 沿折线画一段（按周长比例）。
     *
     * @param closed 是否闭合（最后一段接回起点）
     */
    private static void polyline(VertexConsumer vc, PoseStack.Pose pose, double[] pts,
                                 boolean closed, double progress, double halfWidth,
                                 double alpha, int rgb, Pen pen) {
        int n = pts.length / 2;
        if (n < 2 || progress <= 0.0D) {
            return;
        }
        int edges = closed ? n : n - 1;
        double total = 0.0D;
        for (int i = 0; i < edges; i++) {
            int j = (i + 1) % n;
            total += Math.hypot(pts[j * 2] - pts[i * 2], pts[j * 2 + 1] - pts[i * 2 + 1]);
        }
        double budget = total * Math.min(1.0D, progress);
        int argb = color(rgb, alpha);

        for (int i = 0; i < edges && budget > 1.0E-6D; i++) {
            int j = (i + 1) % n;
            double x0 = pts[i * 2];
            double z0 = pts[i * 2 + 1];
            double x1 = pts[j * 2];
            double z1 = pts[j * 2 + 1];
            double len = Math.hypot(x1 - x0, z1 - z0);
            if (len <= 1.0E-9D) {
                continue;
            }
            double take = Math.min(1.0D, budget / len);
            double ex = x0 + (x1 - x0) * take;
            double ez = z0 + (z1 - z0) * take;
            segment(vc, pose, x0, z0, ex, ez, halfWidth, argb);
            budget -= len * take;
            pen.set(ex, ez, alpha);
            if (take < 1.0D) {
                break;
            }
        }
    }

    /** 一条直线段，按长度细分，保证线宽一致。 */
    private static void segment(VertexConsumer vc, PoseStack.Pose pose,
                                double x0, double z0, double x1, double z1,
                                double halfWidth, int argb) {
        double dx = x1 - x0;
        double dz = z1 - z0;
        double len = Math.hypot(dx, dz);
        if (len <= 1.0E-9D) {
            return;
        }
        int steps = Math.max(1, Math.min(10, (int) Math.ceil(len / 0.08D)));
        for (int i = 0; i < steps; i++) {
            double t0 = i / (double) steps;
            double t1 = (i + 1) / (double) steps;
            double ax = x0 + dx * t0;
            double az = z0 + dz * t0;
            double bx = x0 + dx * t1;
            double bz = z0 + dz * t1;
            double nx = -dz / len * halfWidth;
            double nz = dx / len * halfWidth;
            quad(vc, pose, ax + nx, az + nz, bx + nx, bz + nz, bx - nx, bz - nz, ax - nx, az - nz, argb);
        }
    }

    /** 圆环带上的一段（芯线层）。 */
    private static void arc(VertexConsumer vc, PoseStack.Pose pose, double inner, double outer,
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

    /** 光晕层：比芯线宽、比芯线淡，加法混合下会被压成柔光。 */
    private static void halo(VertexConsumer vc, PoseStack.Pose pose, double inner, double outer,
                             double startAngle, double sweep, double alpha, int rgb) {
        arc(vc, pose, inner, outer, startAngle, sweep, alpha, rgb);
    }

    /** 地面光池。 */
    /** 圆环的一段（内外半径 + 起止角），橙档扇盘用。 */
    private static void ringSector(VertexConsumer vc, PoseStack.Pose pose,
                                   double inner, double outer, double startAngle, double sweep,
                                   int argb) {
        if (sweep <= 1.0E-5D || outer <= inner) {
            return;
        }
        int steps = Math.max(2, (int) Math.ceil(RING_SEGMENTS * sweep / TAU));
        double stepAngle = sweep / steps;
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

    /** 圆心可偏移的圆盘（紫档的「偏心瞳」要用）。 */
    private static void discAt(VertexConsumer vc, PoseStack.Pose pose, double cx, double cz,
                               double radius, int argb) {
        for (int i = 0; i < RING_SEGMENTS; i++) {
            double a0 = TAU * i / RING_SEGMENTS;
            double a1 = TAU * (i + 1) / RING_SEGMENTS;
            tri(vc, pose,
                    cx, cz,
                    cx + Math.cos(a0) * radius, cz + Math.sin(a0) * radius,
                    cx + Math.cos(a1) * radius, cz + Math.sin(a1) * radius,
                    argb);
        }
    }

    /** 起点角可指定的正多边形。 */
    private static void polygonAt(VertexConsumer vc, PoseStack.Pose pose, int n, double r,
                                  double baseAngle, double spin, double width, double progress,
                                  double alpha, int rgb, Pen pen) {
        double[] pts = new double[n * 2];
        for (int i = 0; i < n; i++) {
            double a = baseAngle + spin + TAU * i / n;
            pts[i * 2] = Math.cos(a) * r;
            pts[i * 2 + 1] = Math.sin(a) * r;
        }
        polyline(vc, pose, pts, true, progress, width * LINE_SCALE * 0.5D, alpha, rgb, pen);
    }

    /** 正多边形（闭合折线），按绘制进度逐段落笔。 */
    private static void polygon(VertexConsumer vc, PoseStack.Pose pose, int n, double r,
                                double spin, double width, double progress, double alpha,
                                int rgb, Pen pen) {
        double[] pts = new double[n * 2];
        for (int i = 0; i < n; i++) {
            double a = THETA0 + spin + TAU * i / n;
            pts[i * 2] = Math.cos(a) * r;
            pts[i * 2 + 1] = Math.sin(a) * r;
        }
        polyline(vc, pose, pts, true, progress, width * LINE_SCALE * 0.5D, alpha, rgb, pen);
    }

    /** 圆心可偏移的圆环段。 */
    private static void arcAt(VertexConsumer vc, PoseStack.Pose pose, double cx, double cz,
                              double inner, double outer, double start, double sweep, double alpha,
                              int rgb) {
        if (sweep <= 1.0E-5D) {
            return;
        }
        int steps = Math.max(2, (int) Math.ceil(RING_SEGMENTS * sweep / TAU));
        double step = sweep / steps;
        int argb = color(rgb, alpha);
        for (int i = 0; i < steps; i++) {
            double a0 = start + step * i;
            double a1 = a0 + step;
            quad(vc, pose,
                    cx + Math.cos(a0) * inner, cz + Math.sin(a0) * inner,
                    cx + Math.cos(a1) * inner, cz + Math.sin(a1) * inner,
                    cx + Math.cos(a1) * outer, cz + Math.sin(a1) * outer,
                    cx + Math.cos(a0) * outer, cz + Math.sin(a0) * outer,
                    argb);
        }
    }

    /** 圆心可偏移的刻度。 */
    private static void tickAt(VertexConsumer vc, PoseStack.Pose pose, double cx, double cz,
                               double angle, double from, double to, double halfWidth,
                               double alpha, int rgb) {
        double dx = Math.cos(angle);
        double dz = Math.sin(angle);
        double nx = -dz;
        double nz = dx;
        int argb = color(rgb, alpha);
        quad(vc, pose,
                cx + dx * from - nx * halfWidth, cz + dz * from - nz * halfWidth,
                cx + dx * to - nx * halfWidth, cz + dz * to - nz * halfWidth,
                cx + dx * to + nx * halfWidth, cz + dz * to + nz * halfWidth,
                cx + dx * from + nx * halfWidth, cz + dz * from + nz * halfWidth,
                argb);
    }

    private static void disc(VertexConsumer vc, PoseStack.Pose pose, double radius, int argb) {
        for (int i = 0; i < RING_SEGMENTS; i++) {
            double a0 = TAU * i / RING_SEGMENTS;
            double a1 = TAU * (i + 1) / RING_SEGMENTS;
            tri(vc, pose,
                    0.0D, 0.0D,
                    Math.cos(a0) * radius, Math.sin(a0) * radius,
                    Math.cos(a1) * radius, Math.sin(a1) * radius,
                    argb);
        }
    }

    /** 一根径向刻度。 */
    private static void tick(VertexConsumer vc, PoseStack.Pose pose, double angle,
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
    private static void dot(VertexConsumer vc, PoseStack.Pose pose, double x, double z,
                            double size, double alpha, int rgb) {
        int argb = color(rgb, alpha);
        tri(vc, pose, x - size, z, x + size, z, x, z - size, argb);
        tri(vc, pose, x - size, z, x + size, z, x, z + size, argb);
    }

    private static void tri(VertexConsumer vc, PoseStack.Pose pose,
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

    /**
     * 平放在 y=0 的四边形。
     *
     * <p>正反各提交一次：DRAGON_RAYS 管线带背面剔除，单面提交时只要绕序不对，
     * 贴地的那半圈就会整片消失（这个坑踩了十几轮）。
     */
    private static void quad(VertexConsumer vc, PoseStack.Pose pose,
                             double x0, double z0, double x1, double z1,
                             double x2, double z2, double x3, double z3, int argb) {
        tri(vc,pose,x0,z0,x1,z1,x2,z2,argb);
        tri(vc,pose,x0,z0,x2,z2,x3,z3,argb);
    }

    // The dark backing stays on the vanilla alpha-blended QUADS pipeline.
    private static void backingDisc(VertexConsumer vc,PoseStack.Pose pose,double radius,int argb) {
        for(int i=0;i<RING_SEGMENTS;i++) {
            double a=TAU*i/RING_SEGMENTS,b=TAU*(i+1)/RING_SEGMENTS;
            backingQuad(vc,pose,0,0,Math.cos(a)*radius,Math.sin(a)*radius,
                    Math.cos(b)*radius,Math.sin(b)*radius,0,0,argb);
        }
    }

    private static void backingQuad(VertexConsumer vc, PoseStack.Pose pose,
                             double x0, double z0, double x1, double z1,
                             double x2, double z2, double x3, double z3, int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        int a = (argb >>> 24) & 0xFF;
        vertex(vc, pose, x3, z3, r, g, b, a);
        vertex(vc, pose, x2, z2, r, g, b, a);
        vertex(vc, pose, x1, z1, r, g, b, a);
        vertex(vc, pose, x0, z0, r, g, b, a);

        vertex(vc, pose, x0, z0, r, g, b, a);
        vertex(vc, pose, x1, z1, r, g, b, a);
        vertex(vc, pose, x2, z2, r, g, b, a);
        vertex(vc, pose, x3, z3, r, g, b, a);
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose pose, double x, double z,
                               int r, int g, int b, int a) {
        vc.addVertex(pose, (float) x, 0.0F, (float) z).setColor(r, g, b, a);
    }

    // ---------------------------------------------------------------- 工具

    /** 把全局进度 p 映射到某个元素的局部进度。 */
    private static double local(double p, double start, double end) {
        if (p <= start) {
            return 0.0D;
        }
        if (p >= end) {
            return 1.0D;
        }
        return (p - start) / (end - start);
    }

    /** 元素逐个点亮时的淡入系数。 */
    private static double tickFade(double progress, double appearAt) {
        double d = progress - appearAt;
        if (d <= 0.0D) {
            return 0.0D;
        }
        return Math.min(1.0D, d / 0.04D);
    }

    private static int color(int rgb, double alpha) {
        int a = (int) Math.round(Math.max(0.0D, Math.min(1.0D, alpha)) * 255.0D);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    private static int brighten(int rgb, double amount) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        r = (int) Math.round(r + (255 - r) * amount);
        g = (int) Math.round(g + (255 - g) * amount);
        b = (int) Math.round(b + (255 - b) * amount);
        return (r << 16) | (g << 8) | b;
    }

    /** 缓入缓出，让颜色变化不那么机械。 */
    private static double smoothstep(double t) {
        double x = Math.max(0.0D, Math.min(1.0D, t));
        return x * x * (3.0D - 2.0D * x);
    }

    /** 起笔 0.5 秒保持纯白（画基础法阵），之后在剩余时间里把整体颜色推到档位色。 */
    private static final double WHITE_HOLD_MS = 500.0D;

    /** 调色板：tier 0 是白，之后每档一色，与 SpellTier 顺序一致。 */
    private static final int[] PALETTE = {
            0xF2F2F2, 0x2F5FA8, 0x8A5AC8, 0xD08A3C, 0xC43A3A, 0xD4B24A, 0x101014
    };

    /** 一个元素的三个颜色层（芯线 / 中层 / 光晕）。 */
    private record Color(int core, int mid, int glow) {
    }

    /**
     * 算某个元素此刻的颜色。
     *
     * <p>规则（用户定稿）：
     * <ol>
     *   <li><b>自己那一档还没结束</b>：恒定用那一档的**完成色**，不提前变色
     *       —— 新画出来的线在进入下一阶段之前一直是完成色</li>
     *   <li><b>之后的每一段</b>：逐段向下一档颜色平滑过渡（smoothstep，交界处连续）</li>
     * </ol>
     *
     * <p>关键边界：白档的段是 {@code [0, tierMs(0)]}，所以它在 0.5 秒开始变色；
     * 之前误用 {@code tierMs(own+1)} 会让白档元素一直保持到 1 秒，
     * 导致「蓝档完全没有渐变」。
     */
    private static Color colorFor(double elapsedMs, int drawMs, int tier, int ownTier,
                                  double windowEndMs) {
        int target = Math.max(0, Math.min(PALETTE.length - 1, tier));
        int own = Math.max(0, Math.min(target, ownTier));

        // 自己这一档的结束时刻
        double ownEnd = RuneSchedule.tierMs(own);
        if (own >= target || elapsedMs <= ownEnd) {
            return layers(PALETTE[own]);
        }

        // 逐段往前推进
        int j = own;
        double t0 = ownEnd;
        while (j < target - 1) {
            double segEnd = RuneSchedule.tierMs(j + 1);
            if (elapsedMs < segEnd) {
                break;
            }
            j++;
            t0 = segEnd;
        }
        int next = Math.min(j + 1, target);
        double t1 = RuneSchedule.tierMs(next);
        double f = Math.max(0.0D, Math.min(1.0D, (elapsedMs - t0) / Math.max(1.0D, t1 - t0)));
        double e = f * f * (3.0D - 2.0D * f);
        return layers(lerpColor(PALETTE[j], PALETTE[next], e));
    }

    /** 全局调色板曲线：tier k 那一段内，从 PALETTE[k] 平滑过渡到 PALETTE[k+1]。 */
    private static int globalColorAt(double elapsedMs, int target) {
        int base = PALETTE[0];
        double t0 = 0.0D;
        for (int k = 0; k < target; k++) {
            double t1 = RuneSchedule.tierMs(k + 1);
            if (elapsedMs < t1) {
                double f = Math.max(0.0D, Math.min(1.0D, (elapsedMs - t0) / Math.max(1.0D, t1 - t0)));
                double e = f * f * (3.0D - 2.0D * f);
                return lerpColor(PALETTE[k], PALETTE[k + 1], e);
            }
            t0 = t1;
            base = PALETTE[k + 1];
        }
        return base;
    }

    /** 把一个基色展开成三层（芯线 / 中层 / 光晕）。 */
    private static Color layers(int base) {
        return new Color(
                deepen(brighten(base, 0.16D), 0.64D),
                deepen(brighten(base, 0.06D), 0.54D),
                deepen(base, 0.46D));
    }

    /** 两个 RGB 之间线性插值。 */
    private static int lerpColor(int from, int to, double t) {
        double x = Math.max(0.0D, Math.min(1.0D, t));
        int r = (int) Math.round(((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * x);
        int g = (int) Math.round(((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * x);
        int b = (int) Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * x);
        return (r << 16) | (g << 8) | b;
    }

    /**
     * 压暗并提纯：加法混合会把叠上去的几层压成白色，所以每层先按比例压暗，
     * 叠完才回到目标色附近。{@code keep} 越小越深。
     */
    private static int deepen(int rgb, double keep) {
        int r = (int) Math.round(((rgb >> 16) & 0xFF) * keep);
        int g = (int) Math.round(((rgb >> 8) & 0xFF) * keep);
        int b = (int) Math.round((rgb & 0xFF) * keep);
        return (r << 16) | (g << 8) | b;
    }

    private static int withAlpha(int rgb, double alpha) {
        return color(rgb, alpha);
    }

    /** 笔尖位置。画到哪儿，亮点就在哪儿。 */
    private static final class Pen {
        boolean active;
        double x;
        double z;

        void set(double x, double z, double alpha) {
            this.x = x;
            this.z = z;
            this.active = alpha > 0.05D;
        }
    }

    private RuneRenderer() {
    }
}
