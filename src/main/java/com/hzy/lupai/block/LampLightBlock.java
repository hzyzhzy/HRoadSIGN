package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 路灯用的不可见光源方块：由路灯 {@code DecorBlock} 在地面位置自动放置/清除，
 * 本身不渲染、不碰撞、不刷物品，只为把路灯下面的地面照亮（地面上就会出现光斑）。
 */
public class LampLightBlock extends Block {

    public LampLightBlock(Properties props) {
        super(props);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    /** 不会被玩家准星选中（避免误拆），也无需形状 */
    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.empty();
    }
}
