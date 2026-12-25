package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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
import org.jetbrains.annotations.Nullable;

/**
 * 七款城市路灯的方块壳。造型、广告面板与交互都由客户端渲染器和方块实体承担，这里只管朝向、
 * 杆身选区以及灯头处 {@code lamp_light} 光源方块的摆放。
 */
public class CityLampBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    /** 杆身选区：大多数款式 16 格高；玉兰约 19.7 格（给到 20），宫灯 12.41 格。 */
    private static final VoxelShape SHAPE_16 = Shapes.box(0.24, 0.0, 0.24, 0.76, 16.0, 0.76);
    private static final VoxelShape SHAPE_MAGNOLIA = Shapes.box(0.24, 0.0, 0.24, 0.76, 20.0, 0.76);
    private static final VoxelShape SHAPE_INK = Shapes.box(0.24, 0.0, 0.24, 0.76, 12.41, 0.76);

    private final String lampId;
    private final VoxelShape shape;

    public CityLampBlock(Properties props, String lampId) {
        super(props);
        this.lampId = lampId;
        this.shape = switch (lampId) {
            case "lamp_magnolia" -> SHAPE_MAGNOLIA;
            case "lamp_ink" -> SHAPE_INK;
            default -> SHAPE_16;
        };
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    public String lampId() {
        return lampId;
    }

    /**
     * 把 {@link CityLampSpec#lightOffsets(String)} 的南向局部偏移转到世界坐标。
     * 局部坐标系与“灯朝南放置”时的世界系重合：+X 东、+Z 南；其余朝向绕 Y 轴旋转。
     */
    public static BlockPos lightPos(BlockPos pos, Direction facing, int[] offset) {
        int[] r = rotateHorizontal(offset[0], offset[2], facing);
        return pos.offset(r[0], offset[1], r[1]);
    }

    private static int[] rotateHorizontal(int lx, int lz, Direction facing) {
        return switch (facing) {
            case SOUTH -> new int[]{lx, lz};
            case EAST -> new int[]{lz, -lx};
            case WEST -> new int[]{-lz, lx};
            default -> new int[]{-lx, -lz};   // NORTH
        };
    }

    private static void placeLampLights(Level level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof CityLampBlock lamp)) return;
        Direction facing = state.getValue(FACING);
        for (int[] off : CityLampSpec.lightOffsets(lamp.lampId)) {
            if (off == null || off.length < 3) continue;
            BlockPos lp = lightPos(pos, facing, off);
            // 目标区块尚未加载时先不写，等它加载后由 ticker 补齐，避免放置时连带生成邻区块。
            if (!level.isInWorldBounds(lp) || !level.isLoaded(lp)) continue;
            if (level.getBlockState(lp).isAir()) {
                level.setBlock(lp, ModBlocks.LAMP_LIGHT.get().defaultBlockState(), 3);
            }
        }
    }

    private static void removeLampLights(Level level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof CityLampBlock lamp)) return;
        Direction facing = state.getValue(FACING);
        for (int[] off : CityLampSpec.lightOffsets(lamp.lampId)) {
            if (off == null || off.length < 3) continue;
            BlockPos lp = lightPos(pos, facing, off);
            if (!level.isInWorldBounds(lp) || !level.isLoaded(lp)) continue;
            if (!level.getBlockState(lp).is(ModBlocks.LAMP_LIGHT.get())) continue;
            if (isClaimedByNeighbor(level, lp, pos)) continue;
            level.setBlock(lp, Blocks.AIR.defaultBlockState(), 3);
        }
    }

    /**
     * {@code lamp_light} 不记录归属，拆除前反查周围所有款式、所有朝向、所有偏移组合，
     * 只要还有另一盏灯把同一格算作自己的光点就保留它。
     */
    static boolean isClaimedByNeighbor(Level level, BlockPos light, BlockPos self) {
        // 旧灯两个灯臂对称，反查灯座与正向找光点是同一组偏移。
        for (Direction axis : new Direction[]{Direction.NORTH, Direction.EAST}) {
            for (BlockPos cand : DecorBlock.lampLightPositions(light, axis)) {
                if (cand.equals(self) || !level.isInWorldBounds(cand)) continue;
                if (!level.isLoaded(cand)) return true;
                BlockState cs = level.getBlockState(cand);
                if ((cs.getBlock() instanceof FestivalPoleBlock || cs.getBlock() instanceof DecorBlock decor
                        && "street_lamp".equals(decor.getModelId())) && cs.getValue(FACING).getAxis() == axis.getAxis()) return true;
            }
        }
        for (String id : ModBlocks.CITY_LAMP_IDS) {
            int[][] offsets = CityLampSpec.lightOffsets(id);
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                for (int[] off : offsets) {
                    if (off == null || off.length < 3) continue;
                    int[] r = rotateHorizontal(off[0], off[2], dir);
                    BlockPos cand = light.offset(-r[0], -off[1], -r[1]);
                    if (cand.equals(self) || !level.isInWorldBounds(cand)) continue;
                    // 邻灯所在区块还没加载，无法确认它是否共用这一格，宁可保留光源。
                    if (!level.isLoaded(cand)) return true;
                    BlockState cs = level.getBlockState(cand);
                    if (cs.getBlock() instanceof CityLampBlock other && other.lampId.equals(id)
                            && cs.getValue(FACING) == dir) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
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
        if (level.isClientSide || type != ModBlocks.CITY_LAMP_BE.get()) return null;
        return (BlockEntityTicker<T>) (BlockEntityTicker<CityLampBlockEntity>) (lvl, pos, st, be) -> {
            // 与节庆灯杆同拍：放置时被占、跨区块或经命令摆放的灯只补空气位。
            if ((lvl.getGameTime() & 31L) == 0L) placeLampLights(lvl, pos, st);
        };
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING,
                CityLampSpec.defaultFacing(lampId, ctx.getHorizontalDirection()));
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CityLampBlockEntity(pos, state);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return shape;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.block();
    }
}
