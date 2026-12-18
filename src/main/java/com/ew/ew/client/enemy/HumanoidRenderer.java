package com.ew.ew.client.enemy;

import com.ew.ew.EWMod;
import com.ew.ew.enemy.EnemyProfile;
import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.EnemyVitals;
import com.ew.ew.enemy.EnemyVitals.SanityStage;
import com.ew.ew.enemy.TrialHumanoid;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/**
 * {@code ew:trial_humanoid} 的客户端渲染器。
 *
 * <p>先用当前版本的 {@code HumanoidMobRenderer} 拿到人形 RenderState 与手持物品
 * 解析（父类 extract 会填 yRot / bodyRot / 双手物品状态）；然后把同步过来的
 * 自定义字段（kind / pose / poseAge / 两个比例 / flags）完整覆盖到
 * {@link HumanoidState}。状态里绝不保存实体引用。
 *
 * <p>理智条不走 HUD：它是一块**头顶世界空间广告牌**（与名牌同一朝向），
 * 满理智不画；只有「透支体」或理智 &lt; 70% 才出现，并且由当前理智阶段上色。
 */
public final class HumanoidRenderer
        extends HumanoidMobRenderer<TrialHumanoid, HumanoidState, HumanoidModel> {

    private static final Identifier FERAL = texture("trial_feral");
    private static final Identifier DISGUISED = texture("trial_disguised");
    private static final Identifier RELC = texture("trial_relc");
    private static final Identifier CASTER = texture("trial_caster");
    private static final Identifier SUPPORT = texture("trial_support");
    private static final Identifier ARCHER = texture("trial_archer");
    private static final Identifier WARDEN = texture("trial_warden");
    private static final Identifier STRIKER = texture("trial_striker");
    private static final Identifier PATIENT = texture("trial_patient");
    private static final Identifier ERODER = texture("trial_eroder");
    private static final Identifier HOLLOW = texture("trial_hollow");
    private static final Identifier SUFFERER = texture("trial_sufferer");
    private static final Identifier BREAKER = texture("trial_breaker");
    private static final Identifier SCAVENGER = texture("trial_scavenger");
    private static final Identifier ANALYZER = texture("trial_analyzer");
    private static final Identifier ARBITER = texture("trial_arbiter");
    private static final Identifier PRAYER_BOSS = texture("trial_prayer_boss");

    public HumanoidRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel(context.bakeLayer(HumanoidModel.LAYER_LOCATION)), 0.52F);
        // 父类默认的 ItemInHandLayer 会被换成放大巨剑的 EnemyWeaponLayer（同一持握点）。
        this.layers.removeIf(layer -> layer instanceof ItemInHandLayer);
        this.addLayer(new EnemyWeaponLayer(this));
    }

    private static Identifier texture(String name) {
        return Identifier.fromNamespaceAndPath(EWMod.MODID, "textures/entity/" + name + ".png");
    }

    @Override
    public HumanoidState createRenderState() {
        return new HumanoidState();
    }

    @Override
    public void extractRenderState(TrialHumanoid entity, HumanoidState state, float partialTicks) {
        // 先调父类：要它填 bodyRot / yRot / 双手物品 / 行走相位。
        super.extractRenderState(entity, state, partialTicks);

        // 再完整覆写自定义字段（全是值，不存实体）。
        EnemyKind kind = entity.getKind();
        EnemyProfile.Entry profile = EnemyProfile.of(kind);
        state.kind = kind;
        state.pose = entity.getCombatPose();
        state.poseAge = Math.max(0.0F, entity.tickCount - entity.getPoseStartTick()) + partialTicks;
        state.windupTicks = profile.windupTicks();
        state.manaRatio = entity.getManaRatio();
        state.sanityRatio = entity.getSanityRatio();
        state.hasSanity = profile.sanityMax() > 0.0D;
        state.sanityStage = EnemyVitals.stageOf(
                state.sanityRatio * (float) profile.sanityMax(), (float) profile.sanityMax());
        state.flags = entity.getFlags();
        state.targetEntityId = entity.getTargetEntityId();
        state.lockStage = entity.getLockStage();
        state.lockProgress = entity.getLockProgress();
        state.lockTargetId = entity.getLockTargetId();
        state.overdraft = kind == EnemyKind.M4_OVERDRAFT;
        state.enraged = (state.flags & TrialHumanoid.FLAG_ENRAGED) != 0;
        state.mutated = (state.flags & TrialHumanoid.FLAG_MUTATED) != 0;
        state.casting = state.pose.isCast();
        state.guarding = entity.isGuarding();
        state.bossPhase = entity.getBossPhase();
        state.arbiterModule = entity.getArbiterModule();
        state.prayerMutated = entity.isPrayerMutated();
        state.prayerOverdrafting = entity.isPrayerOverdrafting();
        double yaw = Math.toRadians(entity.yBodyRot);
        state.slideSide = entity.getDeltaMovement().x * Math.cos(yaw)
                + entity.getDeltaMovement().z * Math.sin(yaw) < 0 ? -1F : 1F;

        if (kind == EnemyKind.M1_DISGUISED && state.pose == CombatPose.DISGUISED_STALK) {
            // 父类给的是夹在 ±75° 内的头角；伪装体要把「头死锁目标」放大到一眼可见。
            state.yRot = Mth.clamp(state.yRot * 1.65F, -115.0F, 115.0F);
        }
    }

    @Override
    public Identifier getTextureLocation(HumanoidState state) {
        return switch (state.kind) {
            case M1_FERAL -> FERAL;
            case M1_DISGUISED -> DISGUISED;
            case M2_HEAVY, M2_OPPORTUNIST -> RELC;
            case M4_CASTER, M4_OVERDRAFT -> CASTER;
            case M5_SUPPORT -> SUPPORT;
            case M7_ARCHER, M7_EMPTY_STRING -> ARCHER;
            case M13_WARDEN -> WARDEN;
            case M3_STRIKER -> STRIKER;
            case PASSIVE_PATIENT -> PATIENT;
            case M6_ERODER -> ERODER;
            case M6_HOLLOW -> HOLLOW;
            case M9_SUFFERER -> SUFFERER;
            case M10_BREAKER -> BREAKER;
            case M11_SCAVENGER -> SCAVENGER;
            case M8_ANALYZER -> ANALYZER;
            case B1_ARBITER -> ARBITER;
            case B2_PRAYER -> PRAYER_BOSS;
            default -> RELC;
        };
    }

    /**
     * S26.2 M5 圣典辅策体的「浮空」只发生在客户端渲染层：约 0.5 格 + 轻度上下脉冲。
     * 碰撞箱 / 受击判定仍用接地坐标，近战玩家在平地可以直接砍中。
     */
    public static float hoverOffset(HumanoidState state) {
        if (state.kind == EnemyKind.M5_SUPPORT) {
            return 0.5F + 0.06F * Mth.sin(state.ageInTicks * 0.12F);
        }
        if (state.kind == EnemyKind.B2_PRAYER && !state.prayerMutated) {
            // B2 未异化时离地微浮展现静默圣职威严；异化瞬间落地变为俯冲狂袭姿态。
            return 0.18F + 0.05F * Mth.sin(state.ageInTicks * 0.10F);
        }
        return 0.0F;
    }

    // ------------------------------------------------------------ 头顶理智条

    @Override
    public void submit(HumanoidState state, PoseStack poseStack, SubmitNodeCollector collector,
                       CameraRenderState camera) {
        float hover = hoverOffset(state);
        poseStack.pushPose();
        if (hover != 0.0F) {
            poseStack.translate(0.0D, hover, 0.0D);
        }
        super.submit(state, poseStack, collector, camera);
        poseStack.popPose();
        if (!shouldDrawSanityBar(state)) {
            return;
        }
        final float ratio = Mth.clamp(state.sanityRatio, 0.0F, 1.0F);
        final SanityStage stage = state.sanityStage;
        final boolean overdraft = state.overdraft;

        poseStack.pushPose();
        // 放在头顶 +0.26（名牌在 +0.50 以上），彻底错开不和头顶文字重叠。
        poseStack.translate(0.0D, state.boundingBoxHeight + 0.26D + hover, 0.0D);
        poseStack.mulPose(camera.orientation);
        poseStack.scale(0.016F, -0.016F, 0.016F);
        collector.submitCustomGeometry(poseStack, RenderTypes.debugQuads(),
                (PoseStack.Pose pose, VertexConsumer vc) ->
                        drawSanityBar(vc, pose, ratio, stage));
        poseStack.popPose();
    }

    /**
     * 满理智不画（包括透支施法体尚未开始烧理智之前，避免还没施法就靠头顶条直接暴露身份）；
     * 一旦理智开始掉落（透支体 < 99.5%，或常规体 < 70%）即清晰显示。
     */
    public static boolean shouldDrawSanityBar(HumanoidState state) {
        if (state.isInvisible || !state.hasSanity || state.kind.isBoss()) {
            return false;
        }
        if (state.overdraft) {
            return state.sanityRatio < 0.995F;
        }
        return state.sanityRatio < (float) EnemyVitals.STABLE_RATIO;
    }

    private static void drawSanityBar(VertexConsumer vc, PoseStack.Pose pose, float ratio,
                                      SanityStage stage) {
        final float left = -28.0F;
        final float right = 28.0F;
        final float top = -3.0F;
        final float bottom = 3.0F;
        final float innerL = left + 1.0F;
        final float innerR = right - 1.0F;
        final float innerT = top + 1.0F;
        final float innerB = bottom - 1.0F;
        final int frame = 0xE8060B14;

        // 100% 互不重叠的平面拼接几何：
        // DEBUG_QUADS 会按四边形质心到相机距离做半透明排序；若把填充画在整块底板前方，
        // 实体位于屏幕左侧时左半段质心离相机更远，排序会把底板压在填充上面导致消失！
        // 拆成四条 1px 边框 + 左填充 + 右空槽 + 上下外凸 70% 刻度，零重叠面、任意视角永不遮挡。
        rect(vc, pose, left, top, right, innerT, 0.0F, frame);          // 上边框
        rect(vc, pose, left, innerB, right, bottom, 0.0F, frame);       // 下边框
        rect(vc, pose, left, innerT, innerL, innerB, 0.0F, frame);      // 左边框
        rect(vc, pose, innerR, innerT, right, innerB, 0.0F, frame);     // 右边框

        float fillX = Mth.lerp(ratio, innerL, innerR);
        if (fillX > innerL + 0.1F) {
            rect(vc, pose, innerL, innerT, fillX, innerB, 0.0F, stageColor(stage));
        }
        if (fillX < innerR - 0.1F) {
            rect(vc, pose, fillX, innerT, innerR, innerB, 0.0F, 0xCC162030);
        }
        // 70% 阈值刻线：画在边框上下外沿（不叠在条内），永不产生半透明排序打架。
        float notch = Mth.lerp((float) EnemyVitals.STABLE_RATIO, innerL, innerR);
        rect(vc, pose, notch - 0.55F, top - 1.4F, notch + 0.55F, top, 0.0F, 0xE6FFFFFF);
        rect(vc, pose, notch - 0.55F, bottom, notch + 0.55F, bottom + 1.4F, 0.0F, 0xE6FFFFFF);
    }

    private static int stageColor(SanityStage stage) {
        return switch (stage) {
            case STABLE -> 0xFF63D6E8;
            case STRAINED -> 0xFFC696FF;
            case CRITICAL -> 0xFFFFBC57;
            case COLLAPSED -> 0xFFFF565E;
        };
    }

    /** 单面 4 顶点四边形（RenderTypes.debugQuads 已关闭背面剔除，无需重复提交反面避免自重叠）。 */
    private static void rect(VertexConsumer vc, PoseStack.Pose pose,
                             float x0, float y0, float x1, float y1, float z, int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        vc.addVertex(pose, x0, y0, z).setColor(r, g, b, a);
        vc.addVertex(pose, x0, y1, z).setColor(r, g, b, a);
        vc.addVertex(pose, x1, y1, z).setColor(r, g, b, a);
        vc.addVertex(pose, x1, y0, z).setColor(r, g, b, a);
    }
}
