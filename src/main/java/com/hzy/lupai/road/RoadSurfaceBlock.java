package com.hzy.lupai.road;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
  * 裁剪路面承重方块：无方块实体、无 ticker、无原版模型渲染。
  * 碰撞形状来自 {@link RoadSurfaces} 按当前路段与模板计算的每格裁剪形状；
  * 外观看 client.road.RoadSurfaceRenderer 根据同一路段快照绘制的连续曲面网格。
 */
public class RoadSurfaceBlock extends Block {

    public RoadSurfaceBlock(Properties properties) {
        super(properties);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext ctx) {
        VoxelShape shape = RoadSurfaces.shape(world, pos);
        return shape == null ? Shapes.empty() : shape;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext ctx) {
        VoxelShape shape = RoadSurfaces.shape(world, pos);
        return shape == null ? Shapes.empty() : shape;
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        if (level != null && level.isClientSide && state.getBlock() != newState.getBlock())
            com.hzy.lupai.client.road.RoadSurfaceRenderer.invalidateAt(pos);
        super.onRemove(state, level, pos, newState, isMoving);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }
}
