package com.ew.ew.block;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 品质检测台。
 *
 * <p>没有界面。它是一个**看得见的东西**：台座上方悬浮着待检测的物品，
 * 扫描 30 tick 之后，物品上方浮出品名与分数。
 *
 * <p>交互：手里拿着物品右键 → 放上去；空手右键 → 取下来。
 */
public class QualityAnalyzerBlock extends BaseEntityBlock {

    public static final MapCodec<QualityAnalyzerBlock> CODEC = simpleCodec(QualityAnalyzerBlock::new);

    /** 台座的碰撞箱：比整块矮，方便看清结构。 */
    private static final VoxelShape SHAPE = box(0.0D, 0.0D, 0.0D, 16.0D, 12.0D, 16.0D);

    public QualityAnalyzerBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                                  CollisionContext context) {
        return SHAPE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new QualityAnalyzerBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                 BlockEntityType<T> type) {
        if (level.isClientSide()) {
            return null;
        }
        return (lvl, pos, st, entity) -> {
            if (entity instanceof QualityAnalyzerBlockEntity analyzer) {
                QualityAnalyzerBlockEntity.tick(lvl, pos, st, analyzer);
            }
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        BlockEntity entity = level.getBlockEntity(pos);
        if (!(entity instanceof QualityAnalyzerBlockEntity analyzer)) {
            return InteractionResult.PASS;
        }
        ItemStack taken = analyzer.takeOut();
        if (!taken.isEmpty()) {
            if (!player.addItem(taken)) {
                ItemEntity drop = new ItemEntity(level,
                        pos.getX() + 0.5D, pos.getY() + 1.2D, pos.getZ() + 0.5D, taken);
                level.addFreshEntity(drop);
            }
            level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.6F, 1.2F);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level,
                                          BlockPos pos, Player player, InteractionHand hand,
                                          BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        BlockEntity entity = level.getBlockEntity(pos);
        if (!(entity instanceof QualityAnalyzerBlockEntity analyzer)) {
            return InteractionResult.PASS;
        }
        if (!analyzer.getItem(0).isEmpty()) {
            // 台面上已经有东西了 → 把这次交互**交给空手逻辑**去取。
            // 返回 PASS 会直接终止，useWithoutItem 永远不会被调用——
            // 这就是「空手拿不下来」的原因。
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }
        if (stack.isEmpty()) {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }
        ItemStack placed = stack.copyWithCount(1);
        analyzer.setItem(0, placed);
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.7F, 1.0F);
        return InteractionResult.CONSUME;
    }
}
