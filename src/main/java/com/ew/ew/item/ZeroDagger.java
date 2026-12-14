package com.ew.ew.item;

import java.util.List;

import com.ew.ew.registry.EWDataComponents;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;

/**
 * Zero —— 灵魂级匕首。
 *
 * <h2>和 Cloud 是镜像</h2>
 * <table border="1">
 *   <tr><th></th><th>Cloud（镰刀）</th><th>Zero（匕首）</th></tr>
 *   <tr><td>解封条件</td><td>理智归零</td><td><b>变成怪物</b></td></tr>
 *   <tr><td>解封后名字</td><td>血红</td><td><b>天蓝</b></td></tr>
 *   <tr><td>解封后作用</td><td>越疯越强</td><td><b>让你不再变疯</b></td></tr>
 * </table>
 *
 * <p>两把武器合起来是一条完整的弧：Cloud 把你推向怪物化，Zero 把你拉回来。
 */
public class ZeroDagger extends Item {

    public static final ToolMaterial MATERIAL = new ToolMaterial(
            BlockTags.INCORRECT_FOR_NETHERITE_TOOL,
            1200,
            8.0F,
            0.0F,
            22,
            ItemTags.NETHERITE_TOOL_MATERIALS);

    /** 封印态：面板伤害 4（基础 1 + 3）。 */
    private static final float SEALED_DAMAGE = 3.0F;
    /** 攻速是剑的两倍：剑 1.6，这里 3.2，所以加成是 3.2 − 4.0 = −0.8。 */
    private static final float SEALED_SPEED = -0.8F;

    /** 解封后追加的两条判定。 */
    public static final String JUDGE_CALM = "ew:calm";
    public static final String JUDGE_WAKE = "ew:wake";

    public ZeroDagger(Properties properties) {
        super(properties);
    }

    public static Properties createProperties(Properties properties) {
        return properties
                .sword(MATERIAL, SEALED_DAMAGE, SEALED_SPEED)
                .component(DataComponents.CUSTOM_NAME, sealedName())
                .component(DataComponents.LORE, sealedLore())
                .component(EWDataComponents.SOUL_SEALED.get(), true)
                // 默认**无词条**
                .component(EWDataComponents.JUDGES.get(), List.of())
                .component(EWDataComponents.JUDGES_ROLLED.get(), true)
                .component(EWDataComponents.JUDGES_REVEALED.get(), true);
    }

    private static Component sealedName() {
        return Component.translatable("item.ew.zero").withStyle(ChatFormatting.WHITE);
    }

    private static Component awakenedName() {
        return Component.translatable("item.ew.zero")
                .withStyle(ChatFormatting.AQUA);
    }

    private static ItemLore sealedLore() {
        return new ItemLore(List.of(
                Component.translatable("item.ew.zero.sealed_hint")
                        .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC)));
    }

    private static ItemLore awakenedLore() {
        return new ItemLore(List.of(
                Component.translatable("item.ew.zero.wake")
                        .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD),
                Component.translatable("item.ew.zero.sealed_hint")
                        .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC)));
    }

    /**
     * 解封：改为天蓝名字、加「醒过来」、挂两条判定。
     *
     * <p>和 Cloud 一样是**单向**的：这个判断就是闸门，不要加任何"重新封印"的分支。
     */
    public static void awaken(ItemStack stack, Player player) {
        if (stack.isEmpty() || !(stack.getItem() instanceof ZeroDagger)) {
            return;
        }
        if (!stack.getOrDefault(EWDataComponents.SOUL_SEALED.get(), true)) {
            return;
        }
        stack.set(EWDataComponents.SOUL_SEALED.get(), false);
        stack.set(DataComponents.CUSTOM_NAME, awakenedName());
        stack.set(DataComponents.LORE, awakenedLore());
        stack.set(EWDataComponents.JUDGES.get(), List.of(JUDGE_CALM, JUDGE_WAKE));
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, awakenedModifiers());
        // 解封态的模型切换：custom_model_data 的**字符串**通道 = "awakened"。
        // 注意这个选择器读的是 strings，不是 floats——写 floats 会解析失败。
        stack.set(DataComponents.CUSTOM_MODEL_DATA,
                new net.minecraft.world.item.component.CustomModelData(
                        java.util.List.of(), java.util.List.of(),
                        java.util.List.of("awakened"), java.util.List.of()));
        player.sendSystemMessage(Component.translatable("item.ew.zero.awakened")
                .withStyle(ChatFormatting.AQUA));
    }

    /** 解封后伤害提到 6（基础 1 + 5），攻速不变——它靠的不是伤害，是「你还清醒」。 */
    private static ItemAttributeModifiers awakenedModifiers() {
        return ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE,
                        new AttributeModifier(Identifier.fromNamespaceAndPath("ew", "zero_awakened_damage"),
                                5.0F, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND)
                .add(Attributes.ATTACK_SPEED,
                        new AttributeModifier(Identifier.fromNamespaceAndPath("ew", "zero_awakened_speed"),
                                SEALED_SPEED, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND)
                .build();
    }

    public static boolean isSealed(ItemStack stack) {
        return stack.getOrDefault(EWDataComponents.SOUL_SEALED.get(), true);
    }

    /**
     * 玩家背包里有没有**已解封**的 Zero。
     *
     * <p>这条被判定 {@code ew:calm} 用来阻止怪物化——见 {@code MonsterSystem}。
     */
    public static boolean hasAwakened(Player player) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty() && stack.getItem() instanceof ZeroDagger && !isSealed(stack)) {
                return true;
            }
        }
        return false;
    }
}
