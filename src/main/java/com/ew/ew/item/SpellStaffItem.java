package com.ew.ew.item;

import java.util.List;

import com.ew.ew.spell.SpellTier;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemLore;

/**
 * 法杖：魔法系统的**容器**。
 *
 * <p>设定里「装备是容器，魔法是出口」落在这一件物品上有两个数：
 * <ul>
 *   <li>{@code tierCap} —— 这根杖最高能承受到哪一档，换根杖同一个人能放的档位就不同；</li>
 *   <li>{@code slots} —— 能装填几个法术槽（阶段 1 固定 1，阶段 2 接品质公式）。</li>
 * </ul>
 *
 * <p>阶段 1 只有一根「学徒法杖」，上限紫档。
 */
public class SpellStaffItem extends Item {

    private final int tierCap;
    private final int slots;

    public SpellStaffItem(Item.Properties properties, int tierCap, int slots) {
        super(properties.component(DataComponents.LORE, new ItemLore(List.of(
                Component.translatable("item.ew.apprentice_staff.desc"),
                Component.translatable("item.ew.staff.tier_cap",
                        Component.translatable(SpellTier.byIndex(tierCap).translationKey()))))));
        this.tierCap = tierCap;
        this.slots = slots;
    }

    /** 最高可施放的阶级序号（0 = 白）。 */
    public int tierCap() {
        return tierCap;
    }

    /** 装填槽数量。 */
    public int slots() {
        return slots;
    }

    /** 注册用：学徒法杖，紫档上限，1 个槽。 */
    public static Item.Properties createProperties(Item.Properties properties) {
        return properties.stacksTo(1).durability(250);
    }
}
