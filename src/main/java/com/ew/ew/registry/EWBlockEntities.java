package com.ew.ew.registry;

import com.ew.ew.EWMod;
import com.ew.ew.block.QualityAnalyzerBlockEntity;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 方块实体类型。 */
public final class EWBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, EWMod.MODID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<QualityAnalyzerBlockEntity>>
            QUALITY_ANALYZER = BLOCK_ENTITIES.register("quality_analyzer",
                    // 26.x 的构造器直接接可变参数方块，没有 Builder 了
                    () -> new BlockEntityType<>(QualityAnalyzerBlockEntity::new,
                            EWMod.QUALITY_ANALYZER.get()));

    private EWBlockEntities() {
    }
}
