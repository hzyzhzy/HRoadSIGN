package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 施工警示立牌的方块实体。
 * <p>
 * 目前没有需要持久化的数据 —— 朝向直接读 BlockState，画什么完全由贴图决定。
 * 存在它只是为了能挂 {@code BlockEntityRenderer}（BER 必须绑在方块实体类型上）。
 */
public class WarningSignBlockEntity extends BlockEntity {

    public WarningSignBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.WARNING_SIGN_BE.get(), pos, state);
    }
}
