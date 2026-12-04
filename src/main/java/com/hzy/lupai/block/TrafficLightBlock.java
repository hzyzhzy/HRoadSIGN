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
 * 交通信号杆（红绿灯）方块。
 * <p>
 * 主杆与横杆都由 {@link com.hzy.lupai.client.TrafficLightRenderer} 自绘，
 * 方块本身只占放下时那一格（跟路牌一样，靠 TER 画超出格子的模型）。
 * <p>
 * 手持扳手右击 → 进横杆编辑界面（长度增减 + 世界内实时 3D 预览）。
 */
public class TrafficLightBlock extends HorizontalDirectionalBlock implements EntityBlock {

    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    public TrafficLightBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        // 横杆朝向与玩家视线方向垂直：面朝玩家站立的方向那一侧
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TrafficLightBlockEntity(pos, state);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    /**
     * 射线命中的轮廓：<b>整根杆 + 横臂</b>，不只是本格。
     * <p>
     * 之前只返回 {@code Shapes.block()}（1 格），而模型有 8.9 米高、横臂伸出好几格 ——
     * 玩家右键「杆子」时射线打在空气上，{@code useOn} 根本不触发，
     * 表现就是复制工具「点了没反应、一直提示先去点灯杆」。
     * 碰撞箱仍然只占本格（不挡路），这里是<b>只用于射线/轮廓</b>的形状。
     */
    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        int len = 3;
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof TrafficLightBlockEntity tbe) {
            len = Math.max(1, tbe.getArmLength());
        }
        Direction d = state.getValue(FACING);
        int f = switch (d) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
        return hitShape(f, len);
    }

    /** (朝向, 长度) → 轮廓；缓存起来，别在每帧的射线上重建 VoxelShape */
    private static final java.util.Map<Integer, VoxelShape> SHAPES = new java.util.concurrent.ConcurrentHashMap<>();

    private static VoxelShape hitShape(int f, int len) {
        int key = (f & 3) | (Math.min(len, 12) << 2);
        return SHAPES.computeIfAbsent(key, k -> {
            int dir = k & 3;
            int n = k >>> 2;
            double reach = 0.5 + n + 1.3;
            VoxelShape pole = Shapes.box(0.28, 0.0, 0.28, 0.72, 9.0, 0.72);
            VoxelShape arm = switch (dir) {
                case 0 -> Shapes.box(0.5, 8.2, 0.32, reach, 8.8, 0.68);
                case 1 -> Shapes.box(0.32, 8.2, 0.5, 0.68, 8.8, reach);
                case 2 -> Shapes.box(1.0 - reach, 8.2, 0.32, 0.5, 8.8, 0.68);
                default -> Shapes.box(0.32, 8.2, 1.0 - reach, 0.68, 8.8, 0.5);
            };
            return Shapes.or(pole, arm);
        });
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext ctx) {
        return Shapes.block();
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        BlockEntity be = level.getBlockEntity(pos);
        TrafficLightBlockEntity tbe = (be instanceof TrafficLightBlockEntity t) ? t : null;
        if (tbe == null) return InteractionResult.PASS;

        ItemStack held = player.getItemInHand(hand);
        boolean holdsTool = held.getItem() instanceof ISignTool || SignBlock.isMtrTool(held);

        if (!holdsTool) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.literal(
                        "§b交通信号杆 §7横杆长度 " + tbe.getArmLength() + " 格"
                                + " §8（手持扳手右击编辑）"), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.isClientSide) {
            if (!player.isShiftKeyDown()) {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                        net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> com.hzy.lupai.client.ClientScreens.openArmEdit(pos));
            }
        } else if (player.isShiftKeyDown()) {
            tbe.setArmLength(TrafficLightBlockEntity.DEFAULT_ARM);
            tbe.clearSlots();
            tbe.sync();
            player.displayClientMessage(Component.literal(
                    "交通信号杆已重置（横杆 " + TrafficLightBlockEntity.DEFAULT_ARM + " 格、无挂载）")
                    .withStyle(ChatFormatting.YELLOW), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
