package com.ew.ew.registry;

import com.ew.ew.EWMod;
import com.ew.ew.enemy.TrialHumanoid;
import com.ew.ew.entity.SpellBolt;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 实体注册。阶段 1 只有一个：施法弹丸。 */
public final class EWEntities {

    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, EWMod.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<SpellBolt>> SPELL_BOLT =
            ENTITIES.register("spell_bolt", () -> EntityType.Builder
                    .<SpellBolt>of(SpellBolt::new, MobCategory.MISC)
                    .sized(0.35F, 0.35F)
                    .clientTrackingRange(6)
                    .updateInterval(10)
                    .build(ResourceKey.create(Registries.ENTITY_TYPE,
                            Identifier.fromNamespaceAndPath(EWMod.MODID, "spell_bolt"))));

    /**
     * S26.1 试手小怪：一个实体类型 + 六个 {@code EnemyKind}。
     * 用 {@code Monster} 分类的人形尺寸；六只怪仅靠同步的 kind 区分外观与数值。
     */
    public static final DeferredHolder<EntityType<?>, EntityType<TrialHumanoid>> TRIAL_HUMANOID =
            ENTITIES.register("trial_humanoid", () -> EntityType.Builder
                    .<TrialHumanoid>of(TrialHumanoid::new, MobCategory.MONSTER)
                    .sized(0.68F, 1.95F)
                    .eyeHeight(1.70F)
                    .clientTrackingRange(10)
                    .updateInterval(2)
                    .build(ResourceKey.create(Registries.ENTITY_TYPE,
                            Identifier.fromNamespaceAndPath(EWMod.MODID, "trial_humanoid"))));

    private EWEntities() {
    }
}
