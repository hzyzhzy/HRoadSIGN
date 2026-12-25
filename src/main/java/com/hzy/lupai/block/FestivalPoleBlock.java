package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** 节庆装饰灯杆：沿用交通灯杆的杆体，两侧挂中国结灯箱与灯臂。 */
public class FestivalPoleBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    private static final VoxelShape SHAPE = Shapes.box(0.24, 0.0, 0.24, 0.76, 16.0, 0.76);

    public FestivalPoleBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    private static void placeLampLights(Level level, BlockPos pos, BlockState state) {
        for (BlockPos lp : DecorBlock.lampLightPositions(pos, state.getValue(FACING))) {
            if (level.getBlockState(lp).isAir()) {
                level.setBlock(lp, ModBlocks.LAMP_LIGHT.get().defaultBlockState(), 3);
            }
        }
    }

    private static void removeLampLights(Level level, BlockPos pos, BlockState state) {
        for (BlockPos lp : DecorBlock.lampLightPositions(pos, state.getValue(FACING))) {
            if (level.getBlockState(lp).is(ModBlocks.LAMP_LIGHT.get()) && !CityLampBlock.isClaimedByNeighbor(level, lp, pos)) {
                level.setBlock(lp, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
        }
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide) placeLampLights(level, pos, state);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (level.isClientSide && !state.is(newState.getBlock())) com.hzy.lupai.client.DecorLodIndex.forget(pos);
        if (!state.is(newState.getBlock()) && !level.isClientSide) removeLampLights(level, pos, state);
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != ModBlocks.FESTIVAL_POLE_BE.get()) return null;
        return (BlockEntityTicker<T>) (BlockEntityTicker<FestivalPoleBlockEntity>) (lvl, pos, st, be) -> {
            // 已放置的老灯杆升级后也会自动补齐光照块（每 2 秒检查一次，只填空位）。
            if ((lvl.getGameTime() & 31L) == 0) placeLampLights(lvl, pos, st);
        };
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FestivalPoleBlockEntity(pos, state);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.block();
    }
}
