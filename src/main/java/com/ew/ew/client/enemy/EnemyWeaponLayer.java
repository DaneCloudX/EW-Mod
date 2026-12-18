package com.ew.ew.client.enemy;

import com.ew.ew.enemy.BossBrain;
import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;

/**
 * 手持武器层。
 *
 * <p>用当前版本的 {@code ItemStackRenderState.submit} 画主手物品；与内层
 * {@code ItemInHandLayer} 的区别只有一个：大剑（HEAVY / OPPORTUNIST）会被
 * 放大到 1.5 倍，读作「巨剑」。手的位置仍来自同一个
 * {@code HumanoidModel.translateToHand}，所以三种动作的前摇 / 下劈都会带着剑走。
 */
public final class EnemyWeaponLayer extends RenderLayer<HumanoidState, HumanoidModel> {

    public EnemyWeaponLayer(RenderLayerParent<HumanoidState, HumanoidModel> parent) {
        super(parent);
    }

    @Override
    public void submit(PoseStack poseStack, SubmitNodeCollector collector, int lightCoords,
                       HumanoidState state, float yRot, float xRot) {
        submitHand(poseStack, collector, lightCoords, state, state.mainArm);
        if (state.kind == EnemyKind.M3_STRIKER) {
            submitHand(poseStack, collector, lightCoords, state, state.mainArm.getOpposite());
        }
    }

    private void submitHand(PoseStack poseStack, SubmitNodeCollector collector, int lightCoords,
                            HumanoidState state, HumanoidArm arm) {
        ItemStack stack = arm == HumanoidArm.LEFT ? state.leftHandItemStack : state.rightHandItemStack;
        if (stack.isEmpty()) {
            return;
        }
        ItemStackRenderState item = arm == HumanoidArm.LEFT
                ? state.leftHandItemState : state.rightHandItemState;

        poseStack.pushPose();
        this.getParentModel().translateToHand(state, arm, poseStack);
        // 与当前版本 ItemInHandLayer 完全相同的持握变换。
        poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
        float side = arm == HumanoidArm.LEFT ? -1.0F : 1.0F;
        poseStack.translate(side / 16.0F, 2.0F / 16.0F, -10.0F / 16.0F);

        EnemyKind kind = state.kind;
        if (kind == EnemyKind.B1_ARBITER) {
            // B1 长弓模块收起巨剑，交由 EnemyEffects 的 3D 机械光弓主导剪影；重刃/速袭按模块变形。
            if (state.arbiterModule == BossBrain.Arbiter.Module.BOW
                    || state.pose == CombatPose.ARBITER_BOW_LOCK) {
                poseStack.popPose();
                return;
            }
            if (state.arbiterModule == BossBrain.Arbiter.Module.STRIKER
                    || state.pose == CombatPose.ARBITER_STRIKER_DASH) {
                if (state.pose == CombatPose.ARBITER_STRIKER_DASH) {
                    poseStack.mulPose(Axis.XP.rotationDegrees(155.0F));
                }
                poseStack.scale(0.65F, 1.18F, 1.18F);
            } else {
                // HEAVY：配合 2.05x 体型构成极具压迫感的终端处刑重刃
                poseStack.scale(1.45F, 1.45F, 1.45F);
            }
            item.submit(poseStack, collector, lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
            poseStack.popPose();
            return;
        }
        if (kind == EnemyKind.M6_ERODER || kind == EnemyKind.M6_HOLLOW) {
            submitScythe(poseStack, collector, lightCoords, state, item);
            poseStack.popPose();
            return;
        }
        float scale = switch (kind) {
            case M2_HEAVY, M2_OPPORTUNIST -> 1.5F;   // 巨剑感
            case M10_BREAKER -> 1.68F;               // 重型破拆巨斧
            case M11_SCAVENGER -> 0.85F;             // 轻捷黄铜短刃
            case M8_ANALYZER -> 0.92F;               // 沉思者几何棱晶魔导具
            case M4_CASTER, M4_OVERDRAFT -> 1.18F;   // 法杖略大
            case M5_SUPPORT -> 1.28F;                // 发光圣典
            case M7_ARCHER, M7_EMPTY_STRING -> 1.12F;
            case M3_STRIKER -> 0.68F;
            case M1_DISGUISED -> 1.05F;
            default -> 1.0F;
        };
        if (kind == EnemyKind.M3_STRIKER) {
            if (state.pose == com.ew.ew.enemy.EnemyProfile.CombatPose.STRIKER_SIDESTEP) {
                poseStack.mulPose(Axis.XP.rotationDegrees(180F));
            }
            poseStack.scale(0.54F, scale, scale);
        } else {
            if (kind == EnemyKind.M13_WARDEN && state.guarding) {
                poseStack.mulPose(Axis.ZP.rotationDegrees(-62F * side));
            } else if (kind == EnemyKind.M11_SCAVENGER
                    && state.pose == com.ew.ew.enemy.EnemyProfile.CombatPose.SCAVENGER_SPRINT) {
                poseStack.mulPose(Axis.XP.rotationDegrees(165.0F));
            }
            poseStack.scale(scale, scale, scale);
        }

        item.submit(poseStack, collector, lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
        poseStack.popPose();
    }

    /**
     * S28 长柄弯月镰刀复合渲染（复用主手铁锄材质，无需新物品注册或改协议）：
     * 拉长握柄 + 巨型横刃基座 + 弯月下钩副刃；
     * M6_ERODER 平时低垂拖行，M6_HOLLOW 平时高举过肩斜扛（32 格一眼可辨的 10% 剪影破绽）。
     */
    private static void submitScythe(PoseStack poseStack, SubmitNodeCollector collector, int lightCoords,
                                     HumanoidState state, ItemStackRenderState item) {
        var pose = state.pose;
        if (pose == com.ew.ew.enemy.EnemyProfile.CombatPose.HOLLOW_CARRY) {
            // 扛肩姿态：反转倾斜让镰刀长柄搭在右肩，巨大弯月刃悬于背后上方。
            poseStack.translate(0.02F, -0.06F, 0.14F);
            poseStack.mulPose(Axis.XP.rotationDegrees(-128.0F));
            poseStack.mulPose(Axis.ZP.rotationDegrees(14.0F));
        } else if (pose == com.ew.ew.enemy.EnemyProfile.CombatPose.ERODER_STALK
                || (state.kind == EnemyKind.M6_ERODER && pose == com.ew.ew.enemy.EnemyProfile.CombatPose.IDLE)) {
            // 低垂斜拖：镰尖朝后下贴近地面，与扛肩形成鲜明剪影反差。
            poseStack.translate(0.0F, -0.10F, 0.08F);
            poseStack.mulPose(Axis.XP.rotationDegrees(52.0F));
            poseStack.mulPose(Axis.ZP.rotationDegrees(-10.0F));
        } else if (pose == com.ew.ew.enemy.EnemyProfile.CombatPose.HOLLOW_CLEAVE) {
            // 广域重斩：刀面略横转展平，视觉挥扫弧度极宽。
            poseStack.translate(0.0F, 0.04F, -0.06F);
            poseStack.mulPose(Axis.YP.rotationDegrees(26.0F));
        }

        // 1. 拉长长柄（底段延伸握杆）
        poseStack.pushPose();
        poseStack.translate(0.0F, -0.44F, 0.02F);
        poseStack.scale(0.62F, 1.85F, 0.72F);
        item.submit(poseStack, collector, lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
        poseStack.popPose();

        // 2. 主横镰刃基座（放大 1.5x 形成长柄镰头）
        poseStack.pushPose();
        poseStack.translate(0.0F, 0.28F, -0.04F);
        poseStack.scale(1.48F, 1.38F, 1.05F);
        item.submit(poseStack, collector, lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
        poseStack.popPose();

        // 3. 弯月钩尖延伸刃（微斜接出下弯月牙尖）
        poseStack.pushPose();
        poseStack.translate(0.0F, 0.42F, -0.26F);
        poseStack.mulPose(Axis.XP.rotationDegrees(34.0F));
        poseStack.scale(1.12F, 1.05F, 0.96F);
        item.submit(poseStack, collector, lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
        poseStack.popPose();
    }
}
