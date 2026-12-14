package com.ew.ew.item;

import java.util.List;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.component.ItemLore;

/**
 * 斩恶之剑（ew:evil_slaying_sword）
 *
 * <p>26.1.2 已经没有 {@code SwordItem} 了：剑 = 普通 Item + {@code Item.Properties.sword(...)}
 * 写入的 TOOL / WEAPON / ATTRIBUTE_MODIFIERS 组件。
 *
 * <p>数值：
 * <ul>
 *   <li>攻击伤害 5 —— 属性修饰符 = attackDamageBaseline(4.0) + MATERIAL.attackDamageBonus(0.0) = 4.0，
 *       玩家自带基础攻击力 1.0，所以物品栏里显示 5 点。</li>
 *   <li>攻击速度 1.6 —— 玩家基础攻速 4.0 + (-2.4) = 1.6，和原版剑完全一致。</li>
 * </ul>
 *
 * <p>特殊效果：用这把剑打到名为 {@value #TARGET_PLAYER_NAME} 的玩家时，
 * 直接以控制台身份执行原版 {@code /kill} 指令。
 * 判断用的是 {@link Player#getScoreboardName()}（账号名 / 指令里用的那个名字），
 * 这样“判定命中的人”和“指令要杀的人”永远是同一个。
 */
public class EvilSlayingSword extends Item {

    /** 特效针对的玩家名（Minecraft 账号名，区分大小写）。 */
    public static final String TARGET_PLAYER_NAME = "Shao_Tian";

    /**
     * 本剑的“工具材质”。把 attackDamageBonus 设为 0，
     * 攻击力就完全由 {@link #createProperties} 里传入的 4.0F 决定，改伤害只需要改一个数字。
     */
    public static final ToolMaterial MATERIAL = new ToolMaterial(
            BlockTags.INCORRECT_FOR_NETHERITE_TOOL, // 挖不动的方块（剑基本用不到）
            1500,                                   // 耐久
            8.0F,                                   // 挖掘速度
            0.0F,                                   // 伤害加成：0，伤害交给 baseline
            15,                                     // 附魔能力
            ItemTags.NETHERITE_TOOL_MATERIALS       // 用下界合金锭修复
    );

    public EvilSlayingSword(Item.Properties properties) {
        super(properties);
    }

    /**
     * 一次性组装这把剑的全部属性，注册时直接调用即可。
     *
     * @param properties DeferredRegister 传进来的物品属性
     */
    public static Item.Properties createProperties(Item.Properties properties) {
        return properties
                // 4.0F = 攻击力加成（+ 玩家基础 1.0 = 面板 5 点）
                // -2.4F = 攻速加成（+ 玩家基础 4.0 = 1.6，原版剑速）
                .sword(MATERIAL, 4.0F, -2.4F)
                // 26.1.2 里 appendHoverText 已过时，说明文字改用 LORE 组件
                .component(DataComponents.LORE, new ItemLore(List.of(
                        Component.translatable("item.ew.evil_slaying_sword.desc"))));
    }

    /**
     * 攻击命中后的回调（原版在 {@code Player#attack} 里调用，只在服务端触发）。
     */
    @Override
    public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        super.postHurtEnemy(stack, target, attacker);

        if (!(target instanceof Player player)) {
            return;
        }
        // 再兜一层：只在逻辑服务端干活，避免任何客户端副作用
        if (!(player.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!TARGET_PLAYER_NAME.equals(player.getScoreboardName())) {
            return;
        }

        MinecraftServer server = serverLevel.getServer();
        // 用控制台命令源执行，普通玩家没有 op 也能生效
        server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack().withSuppressedOutput(),
                "kill " + TARGET_PLAYER_NAME);
    }
}
