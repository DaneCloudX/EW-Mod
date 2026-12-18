package com.ew.ew.client.enemy;

import com.ew.ew.EWMod;
import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;

import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/**
 * 六只试手小怪共用的 64×64 人形骨骼模型。
 *
 * <p>继承当前版本 {@code net.minecraft.client.model.HumanoidModel}，纹理 UV 与标准
 * 人形皮肤完全一致（头 0,0 / 身 16,16 / 臂 40,16 / 腿 0,16）。
 * {@code setupAnim} 先让父类走一遍（拿到 resetPose / walkAnimation 基准），
 * 再按 {@link HumanoidState#pose} **完整覆写**每根骨头。
 *
 * <p>辨识度关键（6~16 格可见）：
 * <ul>
 *   <li>FERAL：躯干前倾近 50°、双臂垂到身前，头抬起来盯人；</li>
 *   <li>DISGUISED：躯干正着慢走，头单独拧向目标；暴走后改成直立高频连斩；</li>
 *   <li>HEAVY：拖剑时整个人下压、右臂后拖；停步后双高举过头 20 tick 再重劈；</li>
 *   <li>OPPORTUNIST：剑永远斜举离地，不拖地；横扫时腰先扭、后撤时上身后仰；</li>
 *   <li>CASTER：右臂在 1 秒里缓缓抬到眼前；OVERDRAFT 同一动作叠加抖动。</li>
 * </ul>
 */
public class HumanoidModel extends net.minecraft.client.model.HumanoidModel<HumanoidState> {

    public static final ModelLayerLocation LAYER_LOCATION = new ModelLayerLocation(
            Identifier.fromNamespaceAndPath(EWMod.MODID, "trial_humanoid"), "main");

    private static final float DEG = (float) (Math.PI / 180.0D);
    private static final float HALF_PI = (float) (Math.PI / 2.0D);

    public HumanoidModel(ModelPart root) {
        super(root);
    }

    /** 与标准人形相同的 64×64 网格 + 标准部位 UV。 */
    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = net.minecraft.client.model.HumanoidModel.createMesh(CubeDeformation.NONE, 0.0F);
        return LayerDefinition.create(mesh, 64, 64);
    }

    @Override
    public void setupAnim(HumanoidState state) {
        // 父类先跑：它会 resetPose 并把行走 / 攻击 / 潜行的基准值填好。
        super.setupAnim(state);
        // 再完整重置一遍，确保父类留下的身体扭转 / 下蹲位移不会串到自绘姿态里。
        this.resetPose();

        this.head.xRot = state.xRot * DEG;
        this.head.yRot = state.yRot * DEG;

        float t = state.ageInTicks;
        float speed = Mth.clamp(state.walkAnimationSpeed, 0.0F, 1.0F);
        float phase = state.walkAnimationPos;
        float legSwing = Mth.cos(phase * 0.6662F) * 0.72F * speed;
        this.rightLeg.xRot = legSwing;
        this.leftLeg.xRot = -legSwing;

        EnemyKind kind = state.kind;
        CombatPose pose = state.pose;

        // ------------------------------------------------ 1. 异化体 / 伪装暴走
        if (pose == CombatPose.FERAL_CHARGE) {
            if (kind == EnemyKind.M1_DISGUISED) {
                setupBurst(state, legSwing, t);
            } else {
                setupFeral(state, legSwing);
            }
            return;
        }
        if (pose == CombatPose.DISGUISED_STALK) {
            setupStalk(state, legSwing, t);
            return;
        }

        // ------------------------------------------------ 2. 重刃 / 投机者
        switch (pose) {
            case HEAVY_DRAG -> {
                setupHeavyDrag(legSwing);
                return;
            }
            case HEAVY_WINDUP -> {
                setupHeavyWindup(state);
                return;
            }
            case HEAVY_SLAM -> {
                setupHeavySlam(state);
                return;
            }
            case OPPORTUNIST_READY -> {
                setupOpportunistReady(t, legSwing);
                return;
            }
            case OPPORTUNIST_SWEEP -> {
                setupOpportunistSweep(state, legSwing);
                return;
            }
            case CAST_NORMAL -> {
                setupCast(state, false);
                return;
            }
            case CAST_OVERDRAFT -> {
                setupCast(state, true);
                return;
            }
            case ANALYZER_CAST -> {
                // S30 M8 解析者：端庄挺立，右手平举棱晶魔导具解析采样、左手悬空微展。
                float pulse = Mth.sin(t * 0.22F);
                poseTorso(-0.04F, 0.14F);
                this.rightArm.xRot = -1.42F + 0.05F * pulse;
                this.rightArm.yRot = -0.18F;
                this.rightArm.zRot = 0.08F;
                this.leftArm.xRot = -0.88F - 0.06F * pulse;
                this.leftArm.yRot = 0.36F;
                this.leftArm.zRot = -0.22F;
                this.rightLeg.xRot = legSwing * 0.65F;
                this.leftLeg.xRot = -legSwing * 0.65F;
                return;
            }
            case SUPPORT_CHANT -> {
                setupSupport(state, legSwing, t);
                return;
            }
            case WARDEN_GUARD -> {
                // 平滑展开（0..5t）→ 沉稳举剑横格（5..15t）→ 平滑收盾（15..18t）
                float deploy = smooth(Mth.clamp(state.poseAge / 5.0F, 0.0F, 1.0F));
                float fold = 1.0F - smooth(Mth.clamp((state.poseAge - 15.0F) / 3.0F, 0.0F, 1.0F));
                float g = deploy * fold;
                poseTorso(0.05F * g, -0.22F * g);
                rightArm.xRot = Mth.lerp(g, -0.22F, -1.28F);
                rightArm.yRot = Mth.lerp(g, 0.0F, -0.44F);
                rightArm.zRot = Mth.lerp(g, 0.0F, -0.24F);
                leftArm.xRot = Mth.lerp(g, -0.10F, -0.78F);
                leftArm.yRot = Mth.lerp(g, 0.0F, 0.48F);
                leftArm.zRot = Mth.lerp(g, 0.0F, 0.16F);
                rightLeg.zRot = 0.14F * g;
                leftLeg.zRot = -0.14F * g;
                rightLeg.xRot = -0.10F * g;
                leftLeg.xRot = 0.10F * g;
            }
            case WARDEN_SLASH -> {
                float phaseTick = state.poseAge / Math.max(1, state.windupTicks);
                float lift = smooth(phaseTick / 0.72F);
                float cut = smooth((phaseTick - 0.72F) / 0.28F);
                poseTorso(-0.09F * lift + 0.34F * cut, 0.48F * lift - 0.91F * cut);
                rightArm.xRot = -0.32F - 2.38F * lift + 1.96F * cut;
                rightArm.yRot = 0.54F * lift - 1.22F * cut;
                rightArm.zRot = 0.38F * lift - 0.65F * cut;
                leftArm.xRot = -0.52F + 0.84F * cut;
                leftArm.zRot = -0.24F;
            }
            case STRIKER_SIDESTEP -> {
                poseTorso(0.38F, 0.35F * state.slideSide);
                head.xRot -= 0.23F;
                rightArm.xRot = 0.86F + 0.18F * state.slideSide;
                leftArm.xRot = 0.86F - 0.18F * state.slideSide;
                rightArm.zRot = 0.37F;
                leftArm.zRot = -0.37F;
                rightLeg.zRot = 0.31F;
                leftLeg.zRot = -0.31F;
                rightLeg.xRot = -0.31F * state.slideSide;
                leftLeg.xRot = -rightLeg.xRot;
            }
            case STRIKER_FLURRY -> {
                float first = smooth((state.poseAge - 1F) / 3F);
                float second = smooth((state.poseAge - 5F) / 3F);
                float retract = smooth((state.poseAge - 4F) / 2F);
                poseTorso(0.27F, 0.4F - 0.83F * first + 0.86F * second);
                rightArm.xRot = -1.75F + 0.61F * first + 1.55F * retract;
                rightArm.yRot = 0.87F - 1.61F * first + 0.81F * retract;
                leftArm.xRot = 0.52F - 2.27F * first + 0.61F * second;
                leftArm.yRot = -0.87F + 1.61F * second;
            }
            case PATIENT_IDLE -> {
                float breath = Mth.sin(t * 0.095F);
                poseTorso(0.012F * breath, 0F);
                head.yRot = head.yRot * 0.28F + 0.16F * Mth.sin(t * 0.041F)
                        * smooth((Mth.cos(t * 0.033F) - 0.55F) / 0.45F);
                head.xRot = head.xRot * 0.32F + 0.014F * breath;
                rightArm.xRot = -0.32F * legSwing + 0.024F * breath;
                leftArm.xRot = -rightArm.xRot;
                rightArm.zRot = 0.055F;
                leftArm.zRot = -0.055F;
            }
            case ARCHER_AIM, ARCHER_AIM_UPRIGHT -> {
                setupArcher(state, legSwing);
                return;
            }
            case ERODER_STALK -> {
                // 蚀理信徒原型：微躬身低垂镰刀拖行，脚步轻缓诡异。
                float breath = Mth.sin(t * 0.14F);
                poseTorso(0.18F + 0.02F * breath, -0.08F);
                this.head.xRot -= 0.10F;
                this.rightArm.xRot = 0.34F + 0.08F * legSwing;
                this.rightArm.yRot = -0.10F;
                this.rightArm.zRot = 0.18F;
                this.leftArm.xRot = -0.18F - 0.35F * legSwing;
                this.leftArm.zRot = -0.12F;
                this.rightLeg.xRot = legSwing * 0.95F;
                this.leftLeg.xRot = -legSwing * 0.95F;
            }
            case ERODER_SLASH -> {
                // 14t 镰斩：前 10t 低位向后蓄满，后 4t 由下至上迅猛斜收割。
                float p = Mth.clamp(state.poseAge / Math.max(1.0F, (float) state.windupTicks), 0.0F, 1.0F);
                float wind = smooth(p / 0.71F);
                float cut = smooth((p - 0.71F) / 0.29F);
                poseTorso(0.22F * wind + 0.12F * cut, -0.52F * wind + 1.05F * cut);
                this.rightArm.xRot = 0.45F + 0.65F * wind - 2.45F * cut;
                this.rightArm.yRot = -0.35F * wind + 0.95F * cut;
                this.rightArm.zRot = 0.32F * wind - 0.58F * cut;
                this.leftArm.xRot = -0.45F * wind + 0.55F * cut;
                this.leftArm.zRot = -0.22F;
            }
            case HOLLOW_CARRY -> {
                // 10% 核心破绽！双肩直立挺拔，右臂高抬将长镰斜扛于右肩之上。
                float stride = Mth.sin(t * 0.16F);
                poseTorso(-0.04F, 0.12F);
                this.rightArm.xRot = -1.68F + 0.06F * stride;
                this.rightArm.yRot = -0.22F;
                this.rightArm.zRot = 0.24F;
                this.leftArm.xRot = -0.22F - 0.45F * legSwing;
                this.leftArm.zRot = -0.14F;
                this.rightLeg.xRot = legSwing * 1.05F;
                this.leftLeg.xRot = -legSwing * 1.05F;
            }
            case HOLLOW_CLEAVE -> {
                // 16t 广域重斩（±80°）：前 10t 双手高举过顶大幅扭腰蓄力，后 6t 暴烈大弧横劈。
                float p = Mth.clamp(state.poseAge / Math.max(1.0F, (float) state.windupTicks), 0.0F, 1.0F);
                float lift = smooth(p / 0.625F);
                float swing = smooth((p - 0.625F) / 0.375F);
                poseTorso(-0.18F * lift + 0.44F * swing, 0.68F * lift - 1.48F * swing);
                this.rightArm.xRot = -1.55F - 1.25F * lift + 2.35F * swing;
                this.rightArm.yRot = 0.52F * lift - 1.55F * swing;
                this.rightArm.zRot = 0.42F * lift - 0.85F * swing;
                this.leftArm.xRot = -0.85F - 1.35F * lift + 1.85F * swing;
                this.leftArm.yRot = -0.35F * lift + 0.80F * swing;
                this.leftArm.zRot = -0.26F;
                this.rightLeg.zRot = 0.16F;
                this.leftLeg.zRot = -0.16F;
            }
            case SUFFERER_CHANNEL -> {
                // 蒙眼受难者：低头微弓背，双臂拘束交叠按于胸口束环前，随脉冲轻颤向 M4 输蓝。
                float pulse = Mth.sin(t * 0.24F);
                poseTorso(0.24F + 0.025F * pulse, 0.0F);
                this.head.xRot = 0.34F + 0.03F * pulse;
                this.head.yRot *= 0.25F;
                this.rightArm.xRot = -0.92F + 0.04F * pulse;
                this.rightArm.yRot = -0.46F;
                this.rightArm.zRot = -0.14F;
                this.leftArm.xRot = -0.92F - 0.04F * pulse;
                this.leftArm.yRot = 0.46F;
                this.leftArm.zRot = 0.14F;
                this.rightLeg.xRot = legSwing * 0.72F;
                this.leftLeg.xRot = -legSwing * 0.72F;
            }
            case BREAKER_STOMP -> {
                // S29 M10 崩解者：重装宽步踏行，双肩沉稳前倾，右手低持巨斧待砸。
                float stomp = Mth.sin(state.walkAnimationPos * 0.65F);
                poseTorso(0.16F, 0.06F * stomp);
                this.rightArm.xRot = -0.35F + 0.22F * legSwing;
                this.rightArm.zRot = 0.20F;
                this.leftArm.xRot = -0.25F - 0.30F * legSwing;
                this.leftArm.zRot = -0.22F;
                this.rightLeg.xRot = legSwing * 0.85F;
                this.leftLeg.xRot = -legSwing * 0.85F;
                this.rightLeg.zRot = 0.12F;
                this.leftLeg.zRot = -0.12F;
            }
            case BREAKER_SLAM -> {
                // S29 M10 22t 破拆重砸：前 15t 双手高举巨斧过顶后仰蓄势，后 7t 全身压重心猛烈砸地！
                float p = Mth.clamp(state.poseAge / Math.max(1.0F, (float) state.windupTicks), 0.0F, 1.0F);
                float lift = smooth(p / 0.68F);
                float slam = smooth((p - 0.68F) / 0.32F);
                poseTorso(-0.26F * lift + 0.72F * slam, 0.18F * lift - 0.22F * slam);
                this.head.xRot -= 0.15F * slam;
                this.rightArm.xRot = -0.45F - 2.45F * lift + 2.85F * slam;
                this.rightArm.yRot = -0.22F * lift;
                this.rightArm.zRot = 0.24F * lift - 0.12F * slam;
                this.leftArm.xRot = -0.40F - 2.35F * lift + 2.75F * slam;
                this.leftArm.yRot = 0.26F * lift;
                this.leftArm.zRot = -0.24F * lift + 0.12F * slam;
                this.rightLeg.zRot = 0.18F;
                this.leftLeg.zRot = -0.18F;
            }
            case SCAVENGER_SPRINT -> {
                // S29 M11 拾取者：低伏前倾高速冲向临时资源点，双臂大幅向后摆动。
                poseTorso(0.42F, 0.08F * Mth.sin(t * 0.55F));
                this.head.xRot -= 0.28F;
                this.rightArm.xRot = 0.72F + 0.26F * legSwing;
                this.rightArm.zRot = 0.22F;
                this.leftArm.xRot = 0.55F - 0.55F * legSwing;
                this.leftArm.zRot = -0.22F;
                this.rightLeg.xRot = legSwing * 1.35F;
                this.leftLeg.xRot = -legSwing * 1.35F;
            }
            case SCAVENGER_STRIKE -> {
                // S29 M11 10t 灵巧突刺斩：前 6t 压身侧蓄，后 4t 敏捷斜斩。
                float p = Mth.clamp(state.poseAge / Math.max(1.0F, (float) state.windupTicks), 0.0F, 1.0F);
                float wind = smooth(p / 0.60F);
                float cut = smooth((p - 0.60F) / 0.40F);
                poseTorso(0.28F, 0.45F * wind - 0.92F * cut);
                this.rightArm.xRot = -0.45F - 1.35F * wind + 1.85F * cut;
                this.rightArm.yRot = 0.40F * wind - 1.10F * cut;
                this.leftArm.xRot = 0.35F - 0.65F * cut;
                this.leftArm.zRot = -0.20F;
            }
            // ------------------------------------------------ S31 B1 Relc 终端仲裁机 & B2 无声祷告者
            case ARBITER_HEAVY_SWEEP -> {
                // B1 重刃大弧横劈（±75°）：前 70% 双手高举巨剑后扭腰蓄势，后 30% 重压斩落！
                float p = Mth.clamp(state.poseAge / Math.max(1.0F, (float) state.windupTicks), 0.0F, 1.0F);
                float wind = smooth(p / 0.70F);
                float slam = smooth((p - 0.70F) / 0.30F);
                poseTorso(-0.18F * wind + 0.48F * slam, 0.62F * wind - 1.32F * slam);
                this.rightArm.xRot = -0.55F - 2.15F * wind + 2.35F * slam;
                this.rightArm.yRot = 0.45F * wind - 1.35F * slam;
                this.rightArm.zRot = 0.35F * wind - 0.70F * slam;
                this.leftArm.xRot = -0.45F - 1.95F * wind + 2.10F * slam;
                this.leftArm.yRot = -0.30F * wind + 0.65F * slam;
                this.leftArm.zRot = -0.24F;
                this.rightLeg.zRot = 0.16F;
                this.leftLeg.zRot = -0.16F;
            }
            case ARBITER_STRIKER_DASH -> {
                // B1 速袭三连突进（t=8/16/24 三连斩）：前倾压低重心，双臂交替高速挥刃。
                float sub = (state.poseAge % 8.0F) / 8.0F;
                float dir = (((int) (state.poseAge / 8.0F)) & 1) == 0 ? 1.0F : -1.0F;
                float swing = smooth(sub);
                poseTorso(0.32F, dir * (0.42F - 0.88F * swing));
                this.head.xRot -= 0.18F;
                this.rightArm.xRot = -1.60F + 1.45F * swing;
                this.rightArm.yRot = dir * (0.70F - 1.45F * swing);
                this.rightArm.zRot = 0.28F;
                this.leftArm.xRot = -0.40F - 0.85F * swing;
                this.leftArm.zRot = -0.30F;
                this.rightLeg.xRot = legSwing * 1.25F;
                this.leftLeg.xRot = -legSwing * 1.25F;
            }
            case ARBITER_BOW_LOCK -> {
                // B1 长弓模块：威严机械狙击站姿，右臂前平举光弓，左臂随锁定进度拉满光弦。
                float draw = switch (state.lockStage) {
                    case DETECT -> 0.30F;
                    case LOCKING -> smooth(state.lockProgress);
                    case CONFIRMED -> 1.0F;
                    default -> 0.45F;
                };
                poseTorso(-0.10F, 0.24F);
                this.rightArm.xRot = -1.48F - 0.06F * draw;
                this.rightArm.yRot = 0.12F;
                this.rightArm.zRot = -0.05F;
                this.leftArm.xRot = Mth.lerp(draw, -1.20F, -1.52F);
                this.leftArm.yRot = Mth.lerp(draw, -0.24F, -0.58F);
                this.leftArm.zRot = Mth.lerp(draw, 0.12F, 0.34F);
                this.rightLeg.xRot = legSwing * 0.65F;
                this.leftLeg.xRot = -legSwing * 0.65F;
            }
            case ARBITER_FEINT_SHIFT -> {
                // B1 P3 假前摇切招震荡：躯干猛烈错位后仰，双肩机械展开并高频颤动！
                float jitter = Mth.sin(t * 3.4F) * 0.10F;
                float p = smooth(Mth.clamp(state.poseAge / 8.0F, 0.0F, 1.0F));
                poseTorso(-0.22F * p, 0.55F * Mth.sin(p * (float) Math.PI) + jitter);
                this.rightArm.xRot = -1.15F + jitter * 1.6F;
                this.rightArm.zRot = 0.62F * p;
                this.leftArm.xRot = -1.15F - jitter * 1.6F;
                this.leftArm.zRot = -0.62F * p;
                this.head.zRot = jitter * 1.2F;
            }
            case PRAYER_CHANT -> {
                // B2 无声圣咏：端庄挺立，双手合十抬于胸前微颤诵经。
                float pulse = Mth.sin(t * 0.18F);
                poseTorso(-0.06F + 0.02F * pulse, 0.0F);
                this.head.xRot = state.xRot * DEG + 0.12F;
                this.rightArm.xRot = -1.36F + 0.05F * pulse;
                this.rightArm.yRot = -0.48F;
                this.rightArm.zRot = -0.18F;
                this.leftArm.xRot = -1.36F + 0.05F * pulse;
                this.leftArm.yRot = 0.48F;
                this.leftArm.zRot = 0.18F;
                this.rightLeg.xRot = legSwing * 0.45F;
                this.leftLeg.xRot = -legSwing * 0.45F;
            }
            case PRAYER_RING -> {
                // B2 圣环展开（4.8 格全向判定）：仰首张开双臂，召唤同心审判光环！
                float p = smooth(Mth.clamp(state.poseAge / Math.max(1.0F, (float) state.windupTicks), 0.0F, 1.0F));
                poseTorso(-0.18F * p, 0.0F);
                this.head.xRot = -0.35F * p;
                this.rightArm.xRot = Mth.lerp(p, -1.20F, -1.65F);
                this.rightArm.zRot = Mth.lerp(p, 0.15F, 1.15F);
                this.leftArm.xRot = Mth.lerp(p, -1.20F, -1.65F);
                this.leftArm.zRot = Mth.lerp(p, -0.15F, -1.15F);
                this.rightLeg.xRot = -0.06F;
                this.leftLeg.xRot = 0.06F;
            }
            case PRAYER_SACRIFICE -> {
                // B2 断供空蓝献祭透支：剧烈仰身后弓、高频战栗，双手掩面烧理智换法力！
                float jitter = Mth.sin(t * 3.1F);
                float p = smooth(Mth.clamp(state.poseAge / Math.max(1.0F, (float) state.windupTicks), 0.0F, 1.0F));
                poseTorso(-0.26F * p + 0.03F * jitter, 0.04F * jitter);
                this.head.xRot = -0.42F * p;
                this.head.zRot = 0.11F * jitter;
                this.rightArm.xRot = -2.05F + 0.08F * jitter;
                this.rightArm.yRot = -0.42F;
                this.rightArm.zRot = 0.25F;
                this.leftArm.xRot = -2.05F - 0.08F * jitter;
                this.leftArm.yRot = 0.42F;
                this.leftArm.zRot = -0.25F;
            }
            case PRAYER_FERAL_RAMPAGE -> {
                // B2 彻底异化（弑信者路线）：落地弓背 30°、歪头狂扑，双臂交错猛烈撕抓！
                float claw = Mth.sin(t * 1.45F);
                poseTorso(0.50F, 0.24F * claw);
                this.head.xRot = state.xRot * DEG - 0.30F;
                this.head.zRot = 0.14F * Mth.sin(t * 0.9F);
                this.rightArm.xRot = -1.35F + 0.85F * claw;
                this.rightArm.yRot = 0.32F * claw;
                this.rightArm.zRot = 0.28F;
                this.leftArm.xRot = -1.35F - 0.85F * claw;
                this.leftArm.yRot = -0.32F * claw;
                this.leftArm.zRot = -0.28F;
                this.rightLeg.xRot = legSwing * 1.35F;
                this.leftLeg.xRot = -legSwing * 1.35F;
            }
            default -> {
                // IDLE：双 Boss 保留专属威严待机姿态，普通怪自然站立 / 行走。
                if (kind == EnemyKind.B2_PRAYER && !state.prayerMutated) {
                    float breath = Mth.sin(t * 0.11F);
                    poseTorso(-0.04F + 0.015F * breath, 0.0F);
                    this.rightArm.xRot = -1.08F + 0.03F * breath;
                    this.rightArm.yRot = -0.42F;
                    this.leftArm.xRot = -1.08F + 0.03F * breath;
                    this.leftArm.yRot = 0.42F;
                    this.rightLeg.xRot = legSwing * 0.40F;
                    this.leftLeg.xRot = -legSwing * 0.40F;
                } else if (kind == EnemyKind.B1_ARBITER) {
                    poseTorso(0.06F, -0.10F);
                    this.rightArm.xRot = -0.36F + 0.06F * Mth.sin(t * 0.10F);
                    this.rightArm.zRot = 0.14F;
                    this.leftArm.xRot = -0.16F - 0.22F * legSwing;
                    this.leftArm.zRot = -0.14F;
                    this.rightLeg.xRot = legSwing * 0.78F;
                    this.leftLeg.xRot = -legSwing * 0.78F;
                } else {
                    this.rightArm.xRot = 0.04F * Mth.sin(t * 0.09F);
                    this.leftArm.xRot = -0.04F * Mth.sin(t * 0.09F);
                }
            }
        }
    }

    // ---------------------------------------------------------------- 腰部铰链贴合

    /**
     * 以双腿轴心（腰部 y=12, z=0）为不动铰链前倾/后仰躯干，并同步水平扭腰。
     *
     * <p>原版 HumanoidModel 的 body 轴心在肩膀顶部 (0, 0, 0)，向下长 12 像素到腰部。
     * 只改 {@code body.xRot} 会把腰部甩离双腿；这里反推顶部偏移
     * {@code dy = 12 - 12*cos(xRot), dz = -12*sin(xRot)}，保证任意倾角下腰部严丝合缝咬在腿轴心上，
     * 头与双肩同步贴在躯干顶部，不再出现身子错位/悬空。
     */
    private void poseTorso(float xRot, float yRot) {
        this.body.xRot = xRot;
        this.body.yRot = yRot;
        float sinX = Mth.sin(xRot);
        float cosX = Mth.cos(xRot);
        float dy = 12.0F - 12.0F * cosX;
        float dz = -12.0F * sinX;

        this.body.y = dy;
        this.body.z = dz;

        this.head.y = dy;
        this.head.z = dz;

        // 肩膀在躯干局部坐标 (±5, 2, 0)，先绕 X 倾角、再按原版公式绕 Y 扭腰。
        float armY = dy + 2.0F * cosX;
        float armZBase = dz + 2.0F * sinX;
        float cosY = Mth.cos(yRot);
        float sinY = Mth.sin(yRot);

        this.rightArm.x = -5.0F * cosY;
        this.rightArm.y = armY;
        this.rightArm.z = armZBase + 5.0F * sinY;

        this.leftArm.x = 5.0F * cosY;
        this.leftArm.y = armY;
        this.leftArm.z = armZBase - 5.0F * sinY;
    }

    // ---------------------------------------------------------------- 异化体

    private void setupFeral(HumanoidState state, float legSwing) {
        // 明显前倾（约 32°）且腰部严丝合缝连着双腿；双臂自然向前下方垂落。
        poseTorso(0.55F, 0.0F);

        this.head.xRot = state.xRot * DEG - 0.35F;
        this.head.zRot = 0.06F * Mth.sin(state.ageInTicks * 0.7F);

        float sway = Mth.cos(state.walkAnimationPos * 0.8F) * 0.16F;
        this.rightArm.xRot = -0.38F + sway;
        this.leftArm.xRot = -0.32F - sway;
        this.rightArm.zRot = -0.10F;
        this.leftArm.zRot = 0.10F;
        this.rightArm.yRot = 0.05F;
        this.leftArm.yRot = -0.05F;

        this.rightLeg.xRot = legSwing * 1.25F;
        this.leftLeg.xRot = -legSwing * 1.25F;
    }

    /** 伪装清醒体暴走后的直立高频连斩（不是 FERAL 的垂臂扑杀）。 */
    private void setupBurst(HumanoidState state, float legSwing, float t) {
        poseTorso(0.24F, 0.0F);
        this.head.xRot = state.xRot * DEG - 0.18F;

        float swing = Mth.sin(t * 1.7F);
        this.rightArm.xRot = -1.25F + 0.75F * swing;
        this.rightArm.zRot = -0.20F;
        this.rightArm.yRot = 0.12F * swing;
        this.leftArm.xRot = -0.85F - 0.75F * swing;
        this.leftArm.zRot = 0.20F;
        this.leftArm.yRot = -0.12F * swing;

        this.rightLeg.xRot = legSwing * 1.15F;
        this.leftLeg.xRot = -legSwing * 1.15F;
    }

    // ---------------------------------------------------------------- 伪装清醒体

    private void setupStalk(HumanoidState state, float legSwing, float t) {
        // 90% 复用静默病患的垂手缓步站姿；仅保留 10% 破绽：头部不茫然晃动，而是近乎死盯玩家并微歪。
        float breath = Mth.sin(t * 0.095F);
        poseTorso(0.014F * breath, 0.0F);
        this.head.zRot = 0.055F * Mth.sin(t * 0.08F);
        this.rightArm.xRot = -0.32F * legSwing + 0.024F * breath;
        this.leftArm.xRot = -this.rightArm.xRot;
        this.rightArm.zRot = 0.055F;
        this.leftArm.zRot = -0.055F;
        this.rightLeg.xRot = legSwing;
        this.leftLeg.xRot = -legSwing;
    }

    // ---------------------------------------------------------------- 重刃

    private void setupHeavyDrag(float legSwing) {
        // 微前倾压低重心、右臂向后拖着大剑擦地走，腰部与双腿精确咬合。
        poseTorso(0.28F, 0.0F);
        this.head.xRot -= 0.22F;

        this.rightArm.xRot = 0.62F + 0.07F * Mth.sin(legSwing * 2.0F);
        this.rightArm.yRot = 0.10F;
        this.rightArm.zRot = -0.24F;
        this.leftArm.xRot = -0.08F;
        this.leftArm.zRot = 0.12F;

        this.rightLeg.xRot = legSwing * 0.9F;
        this.leftLeg.xRot = -legSwing * 0.9F;
    }

    private void setupHeavyWindup(HumanoidState state) {
        int total = Math.max(1, state.windupTicks);
        float w = Mth.clamp(state.poseAge / total, 0.0F, 1.0F);
        float rise = smooth(w);

        poseTorso(-0.14F - 0.06F * rise, 0.0F);
        this.head.xRot = state.xRot * DEG + 0.08F;

        // 双臂从腰侧举到头顶（-2.7 rad ≈ 越过耳朵的斜上方）。
        this.rightArm.xRot = Mth.lerp(rise, -0.50F, -2.72F);
        this.leftArm.xRot = Mth.lerp(rise, -0.42F, -2.58F);
        this.rightArm.zRot = -0.22F;
        this.leftArm.zRot = 0.22F;
        this.rightArm.yRot = 0.10F;
        this.leftArm.yRot = -0.10F;

        // 扎马步：双脚分开，裤腿向外。
        this.rightLeg.xRot = -0.10F;
        this.leftLeg.xRot = 0.10F;
        this.rightLeg.zRot = 0.09F;
        this.leftLeg.zRot = -0.09F;
    }

    private void setupHeavySlam(HumanoidState state) {
        float p = Mth.clamp(state.poseAge / 4.0F, 0.0F, 1.0F);
        poseTorso(0.10F + 0.36F * p, 0.0F);
        this.head.xRot = state.xRot * DEG - 0.22F;

        this.rightArm.xRot = Mth.lerp(p, -2.72F, -0.55F);
        this.leftArm.xRot = Mth.lerp(p, -2.58F, -0.50F);
        this.rightArm.zRot = -0.05F;
        this.leftArm.zRot = 0.05F;

        this.rightLeg.xRot = -0.10F;
        this.leftLeg.xRot = 0.10F;
        this.rightLeg.zRot = 0.09F;
        this.leftLeg.zRot = -0.09F;
    }

    // ---------------------------------------------------------------- 投机者

    private void setupOpportunistReady(float t, float legSwing) {
        // 武器始终离地斜持：右臂抬在胸前偏外，剑尖斜指斜上方，绝不会拖地。
        poseTorso(0.08F, 0.0F);
        this.rightArm.xRot = -0.88F + 0.05F * Mth.sin(t * 0.25F);
        this.rightArm.zRot = -0.38F;
        this.rightArm.yRot = 0.12F;
        this.leftArm.xRot = 0.22F;
        this.leftArm.zRot = 0.06F;
        this.rightLeg.xRot = legSwing;
        this.leftLeg.xRot = -legSwing;
    }

    private void setupOpportunistSweep(HumanoidState state, float legSwing) {
        // 两段式动画：0..10 tick 明显向右侧蓄力扭腰预警 → 10..16 tick 瞬间横扫并后仰后撤。
        float age = state.poseAge;
        if (age < 10.0F) {
            float wind = smooth(Mth.clamp(age / 10.0F, 0.0F, 1.0F));
            poseTorso(0.12F, -0.58F * wind);
            this.head.yRot = state.yRot * DEG;
            this.rightArm.xRot = Mth.lerp(wind, -0.88F, -1.35F);
            this.rightArm.zRot = Mth.lerp(wind, -0.38F, -1.05F);
            this.rightArm.yRot = Mth.lerp(wind, 0.12F, -0.85F);
            this.leftArm.xRot = -0.35F * wind;
            this.leftArm.zRot = 0.45F * wind;
            this.rightLeg.xRot = -0.12F * wind;
            this.leftLeg.xRot = 0.14F * wind;
        } else {
            float slash = smooth(Mth.clamp((age - 10.0F) / 6.0F, 0.0F, 1.0F));
            poseTorso(Mth.lerp(slash, 0.12F, -0.06F), Mth.lerp(slash, -0.58F, 0.62F));
            this.head.yRot = state.yRot * DEG;
            this.rightArm.xRot = -1.25F;
            this.rightArm.zRot = Mth.lerp(slash, -1.05F, 0.65F);
            this.rightArm.yRot = Mth.lerp(slash, -0.85F, 0.95F);
            this.leftArm.xRot = -0.35F;
            this.leftArm.zRot = 0.50F;
            this.leftArm.yRot = -0.20F;
            this.rightLeg.xRot = -0.15F * slash;
            this.leftLeg.xRot = 0.18F * slash;
        }
        this.rightLeg.zRot = 0.07F;
        this.leftLeg.zRot = -0.07F;
    }

    // ---------------------------------------------------------------- 施法

    private void setupCast(HumanoidState state, boolean overdraft) {
        int total = Math.max(1, state.windupTicks);
        float w = Mth.clamp(state.poseAge / total, 0.0F, 1.0F);
        float rise = smooth(w);
        float t = state.ageInTicks;

        float lean = overdraft ? 0.07F + 0.015F * Mth.sin(t * 1.3F) : -0.03F;
        poseTorso(lean, 0.0F);
        this.head.xRot = state.xRot * DEG - 0.05F;

        float jitter = overdraft ? 0.05F * Mth.sin(t * 2.7F) : 0.0F;
        this.rightArm.xRot = Mth.lerp(rise, -0.25F, -1.95F) + jitter;
        this.rightArm.zRot = -0.18F - 0.10F * rise + jitter * 1.4F;
        this.rightArm.yRot = 0.18F;
        this.leftArm.xRot = Mth.lerp(rise, -0.18F, -1.72F) - jitter;
        this.leftArm.zRot = 0.22F + 0.10F * rise - jitter * 1.4F;
        this.leftArm.yRot = -0.20F;

        if (overdraft) {
            this.head.zRot = 0.06F * Mth.sin(t * 3.1F);
            this.body.zRot = 0.015F * Mth.sin(t * 1.9F);
        }

        // 站定蓄力，双脚略分。
        this.rightLeg.xRot = -0.05F;
        this.leftLeg.xRot = 0.05F;
    }

    // ---------------------------------------------------------------- S26.2 圣典辅策体

    private void setupSupport(HumanoidState state, float legSwing, float t) {
        // 持书 + 躯干微仰：必须复用腰部铰链，不能只改 body.xRot。
        poseTorso(-0.10F + 0.015F * Mth.sin(t * 0.07F), 0.0F);
        this.head.xRot = state.xRot * DEG - 0.06F;
        this.head.yRot = state.yRot * DEG;

        // 右手托起发光圣典，左手从下方护持；轻微呼吸浮动与飘浮的 0.5 格叠加。
        this.rightArm.xRot = -1.18F + 0.04F * Mth.sin(t * 0.11F);
        this.rightArm.yRot = 0.28F;
        this.rightArm.zRot = -0.16F;
        this.leftArm.xRot = -1.02F + 0.03F * Mth.sin(t * 0.13F + 1.0F);
        this.leftArm.yRot = -0.32F;
        this.leftArm.zRot = 0.30F;

        this.rightLeg.xRot = legSwing * 0.85F;
        this.leftLeg.xRot = -legSwing * 0.85F;
    }

    // ---------------------------------------------------------------- S26.2 观测长弓手

    private void setupArcher(HumanoidState state, float legSwing) {
        // 锁定 / 拉弓：身体静止后倾，严格复用腰部铰链 poseTorso(-0.18F, 0.0F)。
        if (state.pose == CombatPose.ARCHER_AIM_UPRIGHT) {
            poseTorso(0.0F, 0.22F);
        } else {
            poseTorso(-0.18F, 0.0F);
        }
        this.head.xRot = state.xRot * DEG - 0.02F;
        this.head.yRot = state.yRot * DEG;

        float draw = switch (state.lockStage) {
            case DETECT -> 0.25F;
            case LOCKING -> smooth(state.lockProgress);
            case CONFIRMED -> 1.0F;
            default -> 0.0F;
        };

        // 右臂（持弓）前伸；左臂把弓弦从 0.25 拉到满弓位置。
        this.rightArm.xRot = -1.42F - 0.08F * draw;
        this.rightArm.yRot = 0.10F;
        this.rightArm.zRot = -0.06F;
        this.leftArm.xRot = Mth.lerp(draw, -1.22F, -1.50F);
        this.leftArm.yRot = Mth.lerp(draw, -0.25F, -0.52F);
        this.leftArm.zRot = Mth.lerp(draw, 0.10F, 0.30F);

        this.rightLeg.xRot = legSwing * 0.70F - 0.04F;
        this.leftLeg.xRot = -legSwing * 0.70F + 0.04F;
    }

    // ---------------------------------------------------------------- 数学

    private static float smooth(float x) {
        float c = Mth.clamp(x, 0.0F, 1.0F);
        return c * c * (3.0F - 2.0F * c);
    }
}
