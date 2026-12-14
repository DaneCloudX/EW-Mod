package com.ew.ew.block;

import com.ew.ew.registry.EWBlockEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * 品质检测台。
 *
 * <p>设计文档 §7.5 的原话：「放入物品 → 扫描 30 tick → 输出品质、分数、逐项得分」，
 * 并且「仪式感比功能重要」——所以扫描是一个有进度的过程，而不是右键立刻出结果。
 *
 * <h2>只同步两样东西</h2>
 * 方块实体只保存「台面上是什么」和「什么时候放上去的」。
 * 扫描进度和评分结果**都在客户端算**：
 * <ul>
 *   <li>评分是纯函数（{@code ItemQuality.of}），同样的物品在两端结果一定相同</li>
 *   <li>进度 = 现在时间 − 放置时间，不需要逐 tick 发包</li>
 * </ul>
 * 这样每次操作只发一个包，而不是扫描期间连发 30 个。
 */
public class QualityAnalyzerBlockEntity extends BlockEntity implements Container {

    /** 扫描时长（tick）。文档写的是 30。 */
    public static final int SCAN_TICKS = 30;

    private ItemStack input = ItemStack.EMPTY;

    /** 物品放上来的游戏时间；0 表示台面是空的。 */
    private long startedAt;

    public QualityAnalyzerBlockEntity(BlockPos pos, BlockState state) {
        super(EWBlockEntities.QUALITY_ANALYZER.get(), pos, state);
    }

    // ================================================================ 渲染器读取

    public long startedAt() {
        return startedAt;
    }

    /** 取走台面上的物品（空手右键时调用）。 */
    public ItemStack takeOut() {
        ItemStack out = input;
        input = ItemStack.EMPTY;
        startedAt = 0L;
        sync();
        return out;
    }

    /**
     * 方块实体的内容**不会自动同步到客户端**。
     *
     * <p>光改字段没有用：{@link #getUpdatePacket()} 默认返回 null，
     * 客户端那份 BlockEntity 永远是空的——台面上的物品不显示，玩家就「看不到物品在哪」。
     */
    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), 3);
        }
    }

    // ================================================================ tick

    public static void tick(Level level, BlockPos pos, BlockState state,
                            QualityAnalyzerBlockEntity entity) {
        if (level == null || level.isClientSide()) {
            return;
        }
        entity.revealIfDone();
    }

    /**
     * 扫描走完 30 tick 就把台面上那件物品的判定**揭示**掉。
     *
     * <p>揭示是写组件，所以物品拿回手上之后判定一直显示——
     * 「检测一次，永久知道」比「每次看都要再扫」合理。
     */
    private void revealIfDone() {
        if (input.isEmpty() || startedAt <= 0L || level == null) {
            return;
        }
        if (level.getGameTime() - startedAt < SCAN_TICKS) {
            return;
        }
        if (com.ew.ew.judge.JudgeRoll.get(input).isEmpty()
                || com.ew.ew.judge.JudgeRoll.isRevealed(input)) {
            return;
        }
        com.ew.ew.judge.JudgeRoll.reveal(input);
        sync();
    }

    // ================================================================ Container

    @Override
    public int getContainerSize() {
        return 1;
    }

    @Override
    public boolean isEmpty() {
        return input.isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        return input;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack out = input.split(amount);
        if (out.isEmpty() && input.isEmpty()) {
            startedAt = 0L;
        }
        sync();
        return out;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        ItemStack out = input;
        input = ItemStack.EMPTY;
        startedAt = 0L;
        return out;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        input = stack;
        startedAt = (stack.isEmpty() || level == null) ? 0L : level.getGameTime();
        sync();
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public void clearContent() {
        input = ItemStack.EMPTY;
        startedAt = 0L;
        sync();
    }

    // ================================================================ 存档与同步

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        if (!input.isEmpty()) {
            out.store("Input", ItemStack.CODEC, input);
            out.putLong("StartedAt", startedAt);
        }
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        input = in.read("Input", ItemStack.CODEC).orElse(ItemStack.EMPTY);
        startedAt = in.getLong("StartedAt").orElse(0L);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        // 关键：默认实现返回 null，等于什么也不发
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
