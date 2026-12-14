package com.ew.ew.registry;

import java.util.List;

import com.ew.ew.EWMod;
import com.mojang.serialization.Codec;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 物品上挂的自定义数据组件。 */
public final class EWDataComponents {

    public static final DeferredRegister<DataComponentType<?>> DATA_COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, EWMod.MODID);

    /**
     * 一件物品身上**已经掷出来**的判定 id 列表。
     *
     * <p>为什么必须是组件而不是查表：判定是**随机**的（史诗 30% / 传说 60% / 超传说 100%），
     * 同名的两把剑可能一个带判定一个不带，所以只能记在物品实例上。
     *
     * <p>这条和「品质纯函数」不冲突：品质仍然由基础数据算出、同数据同分；
     * 判定是**另加**的一层，不参与评分，也不写进属性/耐久。
     */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<List<String>>> JUDGES =
            DATA_COMPONENTS.register("judges",
                    () -> DataComponentType.<List<String>>builder()
                            .persistent(Codec.list(Codec.STRING))
                            .networkSynchronized(ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()))
                            .build());

    /**
     * 这件物品**掷过骰**没有（掷空也算掷过）。
     *
     * <p>没有它就分不清「还没掷」和「掷了但没中」——会导致每次进背包都重掷，
     * 等于把概率变成「多拿几次必中」，判定就废了。
     */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> JUDGES_ROLLED =
            DATA_COMPONENTS.register("judges_rolled",
                    () -> DataComponentType.<Boolean>builder()
                            .persistent(Codec.BOOL)
                            .networkSynchronized(ByteBufCodecs.BOOL)
                            .build());

    /**
     * 判定**是否已被检测台揭示**。
     *
     * <p>没揭示时背包里只给一句隐晦提示，具体是哪条要在检测台上扫出来。
     * 揭示是永久的（写组件），拿回手上也不会再藏起来。
     */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> JUDGES_REVEALED =
            DATA_COMPONENTS.register("judges_revealed",
                    () -> DataComponentType.<Boolean>builder()
                            .persistent(Codec.BOOL)
                            .networkSynchronized(ByteBufCodecs.BOOL)
                            .build());

    /**
     * 灵魂武器是否仍处于**封印**状态。
     *
     * <p>灵魂级不参与品质评分（资料：稀有度更低但品质更高），检测台对它一律显示
     * 「传说级 · 最高分」。所以解封时改写属性组件是安全的——
     * 评分不读它，也就不存在「用着用着分变了」的问题。
     */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> SOUL_SEALED =
            DATA_COMPONENTS.register("soul_sealed",
                    () -> DataComponentType.<Boolean>builder()
                            .persistent(Codec.BOOL)
                            .networkSynchronized(ByteBufCodecs.BOOL)
                            .build());

    private EWDataComponents() {
    }
}
