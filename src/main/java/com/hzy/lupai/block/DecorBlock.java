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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
  * 通用道路装饰方块（护栏 / 隔离栏 / 隔离带 / 轮廓桩 / 鱼骨线）。
  * <p>
  * 几何完全来自 OBJ（渲染在 DecorRenderer），方块本身只占放下那一格。
  * 「鱼骨线」是贴地标线：没有碰撞体积（只保留一个很薄的选中框，方便准星指到后拆掉）。
 */
public class DecorBlock extends HorizontalDirectionalBlock implements EntityBlock {

    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    /** 各模型在本地坐标（facing=north）下的半宽 X、半长 Z、高度（格），来自 OBJ 顶点包围盒 */
    private static final java.util.Map<String, float[]> DIMS = java.util.Map.ofEntries(
            java.util.Map.entry("delineator_post", new float[]{0.09f, 0.09f, 1.69f}),
            java.util.Map.entry("guardrail_double_wave", new float[]{0.24f, 1.69f, 1.00f}),
            java.util.Map.entry("guardrail_triple_wave", new float[]{0.24f, 1.69f, 1.18f}),
            java.util.Map.entry("highway_median", new float[]{0.91f, 1.69f, 2.50f}),
            java.util.Map.entry("divider_barrier_1", new float[]{0.183f, 1.715f, 1.806f}),
            java.util.Map.entry("divider_barrier_2", new float[]{0.136f, 1.703f, 1.453f}),
            java.util.Map.entry("divider_barrier_3", new float[]{0.170f, 1.737f, 1.453f}),
            java.util.Map.entry("guardrail_concrete_side", new float[]{0.51f, 1.55f, 1.39f}),
            java.util.Map.entry("guardrail_concrete_center", new float[]{0.23f, 1.55f, 1.39f}),
            java.util.Map.entry("guardrail_bridge_1", new float[]{0.50f, 1.50f, 1.78f}),
            java.util.Map.entry("guardrail_bridge_2", new float[]{0.30f, 1.50f, 1.45f}),
            java.util.Map.entry("divider_barrier_miku", new float[]{0.170f, 1.737f, 1.601f}),
            java.util.Map.entry("street_lamp", new float[]{0.35f, 0.35f, 3.0f}),
            java.util.Map.entry("road_stud", new float[]{0.09375f, 0.09375f, 0.0625f}),
            java.util.Map.entry("chevron_bent_left", new float[]{0.93f, 0.11f, 3.43f}),
            java.util.Map.entry("chevron_bent_right", new float[]{0.99f, 0.11f, 2.43f}),
            java.util.Map.entry("chevron_straight_right", new float[]{0.48f, 0.11f, 4.38f}),
            java.util.Map.entry("chevron_straight_left", new float[]{0.48f, 0.11f, 4.38f}),
            java.util.Map.entry("chevron_bent_right_rev", new float[]{0.93f, 0.11f, 3.43f}),
            java.util.Map.entry("chevron_straight_left_s", new float[]{0.35f, 0.11f, 3.26f}),
            java.util.Map.entry("chevron_straight_right_s", new float[]{0.35f, 0.11f, 3.26f}));

    private final String modelId;

    public DecorBlock(Properties props, String modelId) {
        super(props);
        this.modelId = modelId;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    public String getModelId() {
        return modelId;
    }

    public boolean isMarking() {
        return modelId.startsWith("fishbone");
    }

    public boolean isChevron() {
        return modelId.startsWith("chevron");
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction d = ctx.getHorizontalDirection().getOpposite();
        // 鱼骨线与所有栏杆类（波形护栏/隔离栏/隔离带/混凝土护栏/桥梁护栏）：放置朝向转 180°
        if (isMarking() || isRail()) d = d.getOpposite();
        return defaultBlockState().setValue(FACING, d);
    }

    /** 栏杆类：所有 guardrail_* / divider_barrier_* / highway_median（放置朝向需转 180°） */
    public boolean isRail() {
        return modelId.startsWith("guardrail_") || modelId.startsWith("divider_barrier_")
                || "highway_median".equals(modelId);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;   // 由 BER 画 OBJ
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DecorBlockEntity(pos, state);
    }

    // 路灯：灯头位置的光源

    /**
      * 路灯光源方块的放置点（模型局部坐标，y=0 即灯所在那一层的地面）。
      * 4 个四处散开：沿灯臂方向 x = -3.4 / -1.15 / +1.15 / +3.4，把地面照亮得更均匀。
     */
    private static final float[][] LAMP_HEADS = {
            {-3.4f, 0f, 0.5f}, {-1.15f, 0f, 0.5f}, {1.15f, 0f, 0.5f}, {3.4f, 0f, 0.5f}};

    /** 由路灯位置 + 朝向算出两个灯头所在的方块坐标 */
    public static BlockPos[] lampLightPositions(BlockPos pos, Direction facing) {
        BlockPos[] out = new BlockPos[LAMP_HEADS.length];
        for (int i = 0; i < LAMP_HEADS.length; i++) {
            float lx = LAMP_HEADS[i][0], ly = LAMP_HEADS[i][1], lz = LAMP_HEADS[i][2] - 0.5f;
            float wx, wz;
            switch (facing) {
                case NORTH -> { wx = lx; wz = lz; }
                case EAST -> { wx = -lz; wz = lx; }
                case SOUTH -> { wx = -lx; wz = -lz; }
                default -> { wx = lz; wz = -lx; }   // WEST
            }
            out[i] = new BlockPos(pos.getX() + (int) Math.floor(0.5f + wx),
                    pos.getY() + (int) Math.floor(ly),
                    pos.getZ() + (int) Math.floor(0.5f + wz));
        }
        return out;
    }

    private void placeLampLights(net.minecraft.world.level.Level level, BlockPos pos, BlockState state) {
        for (BlockPos lp : lampLightPositions(pos, state.getValue(FACING))) {
            if (level.getBlockState(lp).isAir()) {
                level.setBlock(lp, ModBlocks.LAMP_LIGHT.get().defaultBlockState(), 3);
            }
        }
    }

    private void removeLampLights(net.minecraft.world.level.Level level, BlockPos pos, BlockState state) {
        for (BlockPos lp : lampLightPositions(pos, state.getValue(FACING))) {
            if (level.getBlockState(lp).is(ModBlocks.LAMP_LIGHT.get()) && !CityLampBlock.isClaimedByNeighbor(level, lp, pos)) {
                level.setBlock(lp, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
        }
    }

    @Override
    public void setPlacedBy(net.minecraft.world.level.Level level, BlockPos pos, BlockState state,
                            @Nullable net.minecraft.world.entity.LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && "street_lamp".equals(modelId)) placeLampLights(level, pos, state);
    }

    @Override
    public void onRemove(BlockState state, net.minecraft.world.level.Level level, BlockPos pos,
                         BlockState newState, boolean movedByPiston) {
        if (level.isClientSide && !state.is(newState.getBlock())) com.hzy.lupai.client.DecorLodIndex.forget(pos);
        if (!state.is(newState.getBlock()) && !level.isClientSide && "street_lamp".equals(modelId)) {
            removeLampLights(level, pos, state);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (isMarking()) {
            // 鱼骨线：贴地薄片，仅用于选中/拆除
            return Shapes.box(0.0, 0.0, 0.0, 1.0, 0.03, 1.0);
        }
        if ("street_lamp".equals(modelId)) {
            // 路灯：只给中间主杆一个碰撞柱（灯头/悬臂在高处，不挡路）
            return Shapes.box(0.5 - 0.3, 0.0, 0.5 - 0.3, 0.5 + 0.3, 3.0, 0.5 + 0.3);
        }
        float[] d = DIMS.get(modelId);
        if (d == null) return Shapes.block();
        Direction f = state.getValue(FACING);
        boolean ns = f.getAxis() == Direction.Axis.Z;
        double hx = ns ? d[0] : d[1];
        double hz = ns ? d[1] : d[0];
        return Shapes.box(0.5 - hx, 0.0, 0.5 - hz, 0.5 + hx, d[2], 0.5 + hz);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (isMarking()) {
            return Shapes.empty();   // 鱼骨线没有碰撞体积
        }
        return getShape(state, level, pos, ctx);
    }

    // 线形诱导标：扳手调节旋转角度

    @Override
    public net.minecraft.world.InteractionResult use(BlockState state, net.minecraft.world.level.Level level, BlockPos pos,
                                                    net.minecraft.world.entity.player.Player player,
                                                    net.minecraft.world.InteractionHand hand,
                                                    net.minecraft.world.phys.BlockHitResult hit) {
        if (!modelId.startsWith("chevron")) return super.use(state, level, pos, player, hand, hit);
        net.minecraft.world.item.ItemStack held = player.getItemInHand(hand);
        boolean holdsTool = held.getItem() instanceof ISignTool || SignBlock.isMtrTool(held);
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof DecorBlockEntity dbe)) return net.minecraft.world.InteractionResult.PASS;
        if (!holdsTool) {
            if (!level.isClientSide) {
                player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                        "§b线形诱导标 §7角度 " + Math.round(dbe.getAngle()) + "° §8（手持扳手右击调节角度）"), true);
            }
            return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.isClientSide) {
            if (!player.isShiftKeyDown()) {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                        net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> com.hzy.lupai.client.ClientScreens.openChevronEdit(pos));
            }
        } else if (player.isShiftKeyDown()) {
            dbe.setAngle(0f);
            dbe.sync();
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("线形诱导标角度已重置为 0°")
                    .withStyle(net.minecraft.ChatFormatting.YELLOW), true);
        }
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }
}
