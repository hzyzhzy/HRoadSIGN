package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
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
import org.jetbrains.annotations.Nullable;

/**
  * 龙门架：双主杆 + 桁架横梁，横梁上每个槽位可单独挂标志牌（渲染在 GantryRenderer）。
  * 手持扳手右击 → 编辑界面（臂长 / 每槽类型 / 尺寸 / 图片）。
 */
public class GantryBlock extends HorizontalDirectionalBlock implements EntityBlock {
    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (level.isClientSide && !state.is(newState.getBlock()) && newState.getBlock() != state.getBlock()) {
            com.hzy.lupai.client.SignLodIndex.forget(pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    public GantryBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING); }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public RenderShape getRenderShape(BlockState state) { return RenderShape.ENTITYBLOCK_ANIMATED; }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new GantryBlockEntity(pos, state); }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                            net.minecraft.world.entity.LivingEntity placer,
                            net.minecraft.world.item.ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        // 新放下的龙门架沿用上次设置的横杆长度
        if (level instanceof net.minecraft.server.level.ServerLevel sl
                && level.getBlockEntity(pos) instanceof GantryBlockEntity gbe) {
            int last = com.hzy.lupai.data.LastArm.pick(sl, com.hzy.lupai.data.LastArm.GANTRY);
            if (last > 0) { gbe.setArmLength(last); gbe.sync(); }
        }
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        ItemStack held = player.getItemInHand(hand);
        // 复制工具必须在最前面让路（返回 PASS），否则它右键龙门架会被这里消费掉、走不到 useOn
        if (held.getItem() instanceof com.hzy.lupai.item.TrafficLightCopierItem
                || held.getItem() instanceof com.hzy.lupai.item.RoadSignItem) {
            return InteractionResult.PASS;
        }
        boolean holdsTool = held.getItem() instanceof ISignTool || SignBlock.isMtrTool(held);
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof GantryBlockEntity gbe)) return InteractionResult.PASS;
        if (!holdsTool) {
            if (!level.isClientSide) {
                player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                        "§b龙门架 §7臂长 " + gbe.getArmLength() + " 格 §8（手持扳手右击编辑）"), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.isClientSide) {
            if (!player.isShiftKeyDown()) {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                        net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> com.hzy.lupai.client.ClientScreens.openGantryEdit(pos));
            }
        } else if (player.isShiftKeyDown()) {
            gbe.setArmLength(GantryBlockEntity.DEFAULT_ARM);
            for (int i = 0; i < GantryBlockEntity.MAX_SLOTS; i++) { gbe.setKind(i, 0); gbe.setSize(i, 0); gbe.setPosterName(i, ""); }
            gbe.sync();
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("龙门架已重置")
                    .withStyle(net.minecraft.ChatFormatting.YELLOW), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
