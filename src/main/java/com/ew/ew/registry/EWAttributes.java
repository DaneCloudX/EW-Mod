package com.ew.ew.registry;

import com.ew.ew.EWMod;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.neoforged.neoforge.event.entity.EntityAttributeModificationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 自定义属性。
 *
 * <p>精神力上限走属性是为了让「装备 / 天命 / 古职业」都能用标准的属性修饰符来加成，
 * 而不需要在代码里为每种来源写特判。
 */
public final class EWAttributes {

    public static final DeferredRegister<Attribute> ATTRIBUTES =
            DeferredRegister.create(Registries.ATTRIBUTE, EWMod.MODID);

    /** 精神力上限的基准值（默认 100，范围 0 ~ 1024）。 */
    public static final DeferredHolder<Attribute, Attribute> MAX_MANA = ATTRIBUTES.register(
            "max_mana",
            () -> new RangedAttribute("attribute.ew.max_mana", 100.0D, 0.0D, 1024.0D).setSyncable(true));

    /** 把属性挂到玩家身上（不挂的话 {@code getAttributeValue} 永远返回 0）。 */
    public static void onEntityAttributeModification(EntityAttributeModificationEvent event) {
        event.add(EntityType.PLAYER, MAX_MANA);
    }

    private EWAttributes() {
    }
}
