package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** 中国结灯杆的方块实体；模型与装饰全部在客户端渲染器中绘制。 */
public class FestivalPoleBlockEntity extends BlockEntity {
    public FestivalPoleBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.FESTIVAL_POLE_BE.get(), pos, state);
    }

    private AABB renderBounds;

    @Override
    public AABB getRenderBoundingBox() {
        if (renderBounds == null) {
            renderBounds = computeRenderBounds();
        }
        return renderBounds;
    }

    private AABB computeRenderBounds() {
        return new AABB(worldPosition).inflate(4.5, 17.0, 4.5);
    }
}
