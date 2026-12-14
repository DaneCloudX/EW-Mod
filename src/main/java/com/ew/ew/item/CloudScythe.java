package com.ew.ew.item;

import java.util.List;

import com.ew.ew.judge.JudgeDefinition;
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
 * Cloud (クラウド) —— 灵魂级镰刀。
 *
 * <h2>两个状态</h2>
 * <table border="1">
 *   <tr><th></th><th>封印</th><th>解封</th></tr>
 *   <tr><td>名字</td><td>白色</td><td>血红</td></tr>
 *   <tr><td>面板伤害</td><td>8</td><td>15</td></tr>
 *   <tr><td>LORE</td><td>只有提示</td><td>名字下面多一行「绝望」</td></tr>
 *   <tr><td>判定</td><td>强化的狂乱</td><td>狂乱 + 绝望 + 代价</td></tr>
 * </table>
 *
 * <p>解封条件：**玩家理智归零**。
 *
 * <p>检测台对它的读数在两个状态下都是「传说级 · 最高分」——
 * 灵魂级不参与评分，这是资料里的规定（「灵魂级稀有度更低但品质更高」）。
 */
public class CloudScythe extends Item {

    public static final ToolMaterial MATERIAL = new ToolMaterial(
            BlockTags.INCORRECT_FOR_NETHERITE_TOOL,
            2000,
            8.0F,
            0.0F,
            18,
            ItemTags.NETHERITE_TOOL_MATERIALS);

    /** 封印态：面板伤害 8（基础 1 + 7），攻速 1.7（剑是 1.6，稍快）。 */
    private static final float SEALED_DAMAGE = 7.0F;
    private static final float SEALED_SPEED = -2.3F;

    /** 解封态：面板伤害 15（基础 1 + 14）。 */
    private static final float AWAKENED_DAMAGE = 14.0F;

    /** 封印态唯一判定：强化狂乱（每 10 点理智 +3）。 */
    public static final String JUDGE_FRENZY = "ew:frenzy_cloud";
    /** 解封后追加：理智为 0 时伤害翻倍。 */
    public static final String JUDGE_DESPAIR = "ew:despair";
    /** 解封后追加：每次攻击扣 1 点理智。 */
    public static final String JUDGE_TOLL = "ew:toll";

    public CloudScythe(Properties properties) {
        super(properties);
    }

    public static Properties createProperties(Properties properties) {
        return properties
                .sword(MATERIAL, SEALED_DAMAGE, SEALED_SPEED)
                .component(DataComponents.CUSTOM_NAME, sealedName())
                .component(DataComponents.LORE, sealedLore())
                .component(EWDataComponents.SOUL_SEALED.get(), true)
                // 默认词条：不参与掷骰，掷骰标记直接置真
                .component(EWDataComponents.JUDGES.get(), List.of(JUDGE_FRENZY))
                .component(EWDataComponents.JUDGES_ROLLED.get(), true)
                .component(EWDataComponents.JUDGES_REVEALED.get(), true);
    }

    private static Component sealedName() {
        return Component.translatable("item.ew.cloud").withStyle(ChatFormatting.WHITE);
    }

    private static Component awakenedName() {
        return Component.translatable("item.ew.cloud").withStyle(ChatFormatting.DARK_RED);
    }

    private static ItemLore sealedLore() {
        return new ItemLore(List.of(
                Component.translatable("item.ew.cloud.sealed_hint")
                        .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC)));
    }

    private static ItemLore awakenedLore() {
        // 「绝望」排在 LORE 第一行 —— 背包里它正好在名字下面一行
        return new ItemLore(List.of(
                Component.translatable("item.ew.cloud.despair")
                        .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD),
                Component.translatable("item.ew.cloud.sealed_hint")
                        .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC)));
    }

    /** 解封：换名字、换 LORE、换伤害、加两条判定。 */
    public static void awaken(ItemStack stack, Player player) {
        if (stack.isEmpty() || !(stack.getItem() instanceof CloudScythe)) {
            return;
        }
        // 解封是**单向**的：封印标记一旦置 false，此后无论在什么条件下
        // （理智回升、死亡重生、换维度）都不会再变回 true。
        // 这个判断就是那道闸门，不要在这里加任何"重新封印"的分支。
        if (!stack.getOrDefault(EWDataComponents.SOUL_SEALED.get(), true)) {
            return;
        }
        stack.set(EWDataComponents.SOUL_SEALED.get(), false);
        stack.set(DataComponents.CUSTOM_NAME, awakenedName());
        stack.set(DataComponents.LORE, awakenedLore());
        stack.set(EWDataComponents.JUDGES.get(),
                List.of(JUDGE_FRENZY, JUDGE_DESPAIR, JUDGE_TOLL));
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, awakenedModifiers());
        // 解封态的模型切换：custom_model_data 的**字符串**通道 = "awakened"。
        // 注意这个选择器读的是 strings，不是 floats——写 floats 会解析失败。
        stack.set(DataComponents.CUSTOM_MODEL_DATA,
                new net.minecraft.world.item.component.CustomModelData(
                        java.util.List.of(), java.util.List.of(),
                        java.util.List.of("awakened"), java.util.List.of()));
        player.sendSystemMessage(Component.translatable("item.ew.cloud.awakened")
                .withStyle(ChatFormatting.DARK_RED));
    }

    /** 解封后的属性表：伤害 15、攻速不变。 */
    private static ItemAttributeModifiers awakenedModifiers() {
        return ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE,
                        new AttributeModifier(Identifier.fromNamespaceAndPath("ew", "cloud_awakened_damage"),
                                AWAKENED_DAMAGE, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND)
                .add(Attributes.ATTACK_SPEED,
                        new AttributeModifier(Identifier.fromNamespaceAndPath("ew", "cloud_awakened_speed"),
                                SEALED_SPEED, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND)
                .build();
    }

    /** 解封与否（没这个组件的老物品一律当封印态）。 */
    public static boolean isSealed(ItemStack stack) {
        return stack.getOrDefault(EWDataComponents.SOUL_SEALED.get(), true);
    }

    /** 这条判定是不是灵魂武器自带的（这些不参与掷骰）。 */
    public static boolean isSoulJudge(String id) {
        return JUDGE_FRENZY.equals(id) || JUDGE_DESPAIR.equals(id) || JUDGE_TOLL.equals(id);
    }
}
