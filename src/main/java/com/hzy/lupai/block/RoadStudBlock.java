package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * 发光道钉：可以放在方块顶面、侧面或底面（6 向 FACING = 贴着的那一面的外法线方向）。
 * 尺寸 3/16 × 3/16 格、凸起 1/16 格。几何由 {@code DecorRenderer} 的 road_stud 分支绘制。
 */
public class RoadStudBlock extends Block implements EntityBlock {

    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    /** 绕所贴面的法线旋转（每档 90°），放置时按玩家朝向选，让灯面朝玩家 */
    public static final net.minecraft.world.level.block.state.properties.IntegerProperty ROT =
            net.minecraft.world.level.block.state.properties.IntegerProperty.create("rot", 0, 3);
    private static final double H = 0.09375;    // 3/16 的一半
    private static final double T = 0.0625;     // 1/16 凸起

    public RoadStudBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP).setValue(ROT, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING);
        b.add(ROT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction face = ctx.getClickedFace();
        int r;
        if (face.getAxis().isVertical()) {
            // 顶面 / 底面：灯面朝玩家（水平方向任意，按玩家 yaw 选）
            float yaw = ctx.getPlayer() != null ? ctx.getPlayer().getYRot() : 0f;
            r = Math.floorMod(Math.round(yaw / 90f), 4);
        } else {
            // 侧面：只允许灯面朝前后（水平），不允许朝上/下：
            //   朝北/朝南的墙：只有 rot=1(灯面朝东) / rot=3(灯面朝西) 是水平的
            //   朝东/朝西的墙：只有 rot=0(灯面朝南) / rot=2(灯面朝北) 是水平的
            double bx = ctx.getClickedPos().getX() + 0.5, bz = ctx.getClickedPos().getZ() + 0.5;
            net.minecraft.world.entity.player.Player pl = ctx.getPlayer();
            double px = pl != null ? pl.getX() : bx, pz = pl != null ? pl.getZ() : bz;
            if (face == Direction.NORTH || face == Direction.SOUTH) {
                r = (px >= bx) ? 1 : 3;      // 玩家在东侧 → 灯面朝东；西侧 → 朝西
            } else {
                r = (pz >= bz) ? 0 : 2;      // 玩家在南侧 → 灯面朝南；北侧 → 朝北
            }
        }
        return defaultBlockState().setValue(FACING, face).setValue(ROT, r);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DecorBlockEntity(pos, state);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return switch (state.getValue(FACING)) {
            case UP -> Shapes.box(0.5 - H, 0.0, 0.5 - H, 0.5 + H, T, 0.5 + H);
            case DOWN -> Shapes.box(0.5 - H, 1.0 - T, 0.5 - H, 0.5 + H, 1.0, 0.5 + H);
            case NORTH -> Shapes.box(0.5 - H, 0.5 - H, 1.0 - T, 0.5 + H, 0.5 + H, 1.0);
            case SOUTH -> Shapes.box(0.5 - H, 0.5 - H, 0.0, 0.5 + H, 0.5 + H, T);
            case EAST -> Shapes.box(1.0 - T, 0.5 - H, 0.5 - H, 1.0, 0.5 + H, 0.5 + H);
            case WEST -> Shapes.box(0.0, 0.5 - H, 0.5 - H, T, 0.5 + H, 0.5 + H);
        };
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return getShape(state, level, pos, ctx);
    }
}
