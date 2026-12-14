package com.ew.ew.client;

import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.network.chat.Component;

/**
 * 检测台的渲染状态。
 *
 * <p>26.x 的方块实体渲染拆成了「提取状态 / 提交绘制」两段：
 * 逻辑只允许在 {@code extractRenderState} 里读方块实体，绘制阶段只碰这个状态对象。
 */
public class QualityAnalyzerRenderState extends BlockEntityRenderState {

    /** 台面上悬浮的物品。 */
    public final ItemStackRenderState item = new ItemStackRenderState();

    /** 是否已经扫出结果。 */
    public boolean hasResult;

    /** 扫描进度 0..1，用于画进度环。 */
    public float progress;

    /** 台面上是否有物品。 */
    public boolean occupied;

    /** 是否正在扫描（有物品但还没出结果）。 */
    public boolean scanning;

    /** 结果文字（两行）。 */
    public Component line1 = Component.empty();
    public Component line2 = Component.empty();
    public Component line3 = Component.empty();

    /** 用于让物品缓慢旋转、上下浮动。 */
    public float ticks;
}
