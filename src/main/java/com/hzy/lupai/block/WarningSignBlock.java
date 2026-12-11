package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * 施工警示立牌：方块只占放下那一格，<b>画面由 {@code WarningSignRenderer} 画成 2 格高</b>。
 * <p>
 * 贴图是抠过背景的透明 PNG（角色 + 橙色警示板），所以渲染必须用 {@code cutout}
 * —— 否则透明区域会变成黑块，看起来就是"一整块矩形板"。
 * <p>
 * 碰撞箱只做到 1 格高、很薄的一片：既足够挡住玩家，又不会让人被"看不见的 2 格空气"卡住。
 */
public class WarningSignBlock extends HorizontalDirectionalBlock implements EntityBlock {

    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    /** 板厚（格）—— 视觉上是一块薄立牌 */
    private static final float THICK = 0.22f;
    /** 板宽（格）：贴图 128×370、高 2 格 ⇒ 宽 = 2 × 128/370 ≈ 0.69 */
    private static final float WIDTH = 0.69f;

    public WarningSignBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> b) {
        b.add(FACING);
    }

    /**
     * 放置时让<b>牌面正对玩家</b>。
     * <p>
     * {@code getHorizontalDirection()} 是玩家朝向，取反才等于「从玩家看向方块」的方向 ——
     * 也就是牌面该朝的方向。不写这个方法的话方块只会用 defaultState 的 NORTH，
     * 摆出来永远朝北，和玩家站哪边无关。
     */
    @Override
    public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;   // 完全由 BER 渲染
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WarningSignBlockEntity(pos, state);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        // 板子立在方块中心，按朝向转 90°
        Direction dir = state.getValue(FACING);
        double halfW = WIDTH / 2.0;
        double halfT = THICK / 2.0;
        boolean ns = dir.getAxis() == Direction.Axis.Z;
        double x0 = 0.5 - (ns ? halfW : halfT);
        double x1 = 0.5 + (ns ? halfW : halfT);
        double z0 = 0.5 - (ns ? halfT : halfW);
        double z1 = 0.5 + (ns ? halfT : halfW);
        return Shapes.box(x0, 0.0, z0, x1, 1.0, z1);
    }
}
