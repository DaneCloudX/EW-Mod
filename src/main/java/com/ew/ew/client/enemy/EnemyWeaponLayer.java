package com.ew.ew.client.enemy;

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
        float scale = switch (kind) {
            case M2_HEAVY, M2_OPPORTUNIST -> 1.5F;   // 巨剑感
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
            }
            poseStack.scale(scale, scale, scale);
        }

        item.submit(poseStack, collector, lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
        poseStack.popPose();
    }
}
