package com.hzy.lupai.block;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
  * 高速公路信息屏方块。
  * <p>
  * 主杆 + 横杆 + 横杆上方的 LED 点阵屏，全部由 HighwayInfoScreenRenderer 自绘。
  * 手持扳手右击 → 打开编辑界面（横杆长度 / 每页文字 / 增删页 / 翻页动画 / 颜色）。
 */
public class HighwayInfoScreenBlock extends HorizontalDirectionalBlock implements EntityBlock {
    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (level.isClientSide && !state.is(newState.getBlock()) && newState.getBlock() != state.getBlock()) {
            com.hzy.lupai.client.SignLodIndex.forget(pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    public HighwayInfoScreenBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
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
        return new HighwayInfoScreenBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                            net.minecraft.world.entity.LivingEntity placer,
                            net.minecraft.world.item.ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        // 新放下的信息屏沿用上次设置的横杆长度
        if (level instanceof net.minecraft.server.level.ServerLevel sl
                && level.getBlockEntity(pos) instanceof HighwayInfoScreenBlockEntity sbe) {
            int last = com.hzy.lupai.data.LastArm.pick(sl, com.hzy.lupai.data.LastArm.INFO);
            if (last > 0) { sbe.setArmLength(last); sbe.sync(); }
        }
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    /** 射线轮廓：主杆 + 横臂 + 屏幕，保证右键能点到杆和屏 */
    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        int len = 3;
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof HighwayInfoScreenBlockEntity sbe) len = Math.max(1, sbe.getArmLength());
        return hitShape(facingOf(state), len);
    }

    public static int facingOf(BlockState state) {
        Direction d = state.hasProperty(FACING) ? state.getValue(FACING) : Direction.NORTH;
        return switch (d) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }

    private static final java.util.Map<Integer, VoxelShape> SHAPES = new java.util.concurrent.ConcurrentHashMap<>();

    private static VoxelShape hitShape(int f, int len) {
        int key = (f & 3) | (Math.min(len, 24) << 2);
        return SHAPES.computeIfAbsent(key, k -> {
            int dir = k & 3;
            int n = k >>> 2;
            double reach = 0.5 + n + 1.3;
            VoxelShape pole = Shapes.box(0.3, 0.0, 0.3, 0.7, 9.5, 0.7);
            VoxelShape arm = switch (dir) {
                case 0 -> Shapes.box(0.5, 8.2, 0.32, reach, 8.9, 0.68);
                case 1 -> Shapes.box(0.32, 8.2, 0.5, 0.68, 8.9, reach);
                case 2 -> Shapes.box(1.0 - reach, 8.2, 0.32, 0.5, 8.9, 0.68);
                default -> Shapes.box(0.32, 8.2, 1.0 - reach, 0.68, 8.9, 0.5);
            };
            // 屏幕（横杆上方）
            VoxelShape screen = switch (dir) {
                case 0 -> Shapes.box(0.5, 8.7, 0.28, reach - 0.4, 10.3, 0.72);
                case 1 -> Shapes.box(0.28, 8.7, 0.5, 0.72, 10.3, reach - 0.4);
                case 2 -> Shapes.box(1.0 - reach + 0.4, 8.7, 0.28, 0.5, 10.3, 0.72);
                default -> Shapes.box(0.28, 8.7, 1.0 - reach + 0.4, 0.72, 10.3, 0.5);
            };
            return Shapes.or(Shapes.or(pole, arm), screen);
        });
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.block();
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        ItemStack held = player.getItemInHand(hand);
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof HighwayInfoScreenBlockEntity sbe)) return InteractionResult.PASS;
        if (held.getItem() instanceof com.hzy.lupai.item.TrafficLightCopierItem
                || held.getItem() instanceof com.hzy.lupai.item.RoadSignItem) return InteractionResult.PASS;

        boolean holdsTool = held.getItem() instanceof ISignTool || SignBlock.isMtrTool(held);

        if (!holdsTool) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.literal(
                        "§b高速公路信息屏 §7横杆长度 " + sbe.getArmLength() + " 格 共 " + sbe.getPages().size()
                                + " 页 §8（手持扳手右击编辑）"), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.isClientSide) {
            if (!player.isShiftKeyDown()) {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                        net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> com.hzy.lupai.client.ClientScreens.openInfoScreenEdit(pos));
            }
        } else if (player.isShiftKeyDown()) {
            sbe.setArmLength(HighwayInfoScreenBlockEntity.DEFAULT_ARM);
            sbe.setAnim(HighwayInfoScreenBlockEntity.ANIM_FADE);
            sbe.sync();
            player.displayClientMessage(
                    Component.literal("高速公路信息屏已重置").withStyle(ChatFormatting.YELLOW), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
