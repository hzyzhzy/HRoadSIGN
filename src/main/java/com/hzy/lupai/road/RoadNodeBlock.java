package com.hzy.lupai.road;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
  * 道路测绘节点：一块低矮的深色测绘基座，顶面的琥珀方向标精确指向 24 个 15° 方位之一。
  *
  * <p>无方块实体、无 ticker、无动态渲染。24 个方向由 blockstate 的 direction 变体
  * 分别选取原生烘焙模型（同一低矮几何 + 对应角度的顶面贴图），服务端与客户端只同步一个属性。
  * 朝向约定同 {@link RoadCurve#snap(float)}：0 朝南(+Z)，6 朝西(-X)，12 朝北(-Z)，18 朝东(+X)，
  * 即放置时指向玩家当时的水平视线方向。</p>
  *
  * <p>选取轮廓给整格、碰撞为空：用鼠标指向节点时容易命中（不会被相邻方块抢走），
  * 玩家和车辆都能直接穿过，不产生实体碰撞或寻路障碍。基座外观只有 2/16 格高。</p>
 */
public class RoadNodeBlock extends Block {

    /** 全周 24 等分，每档 15°。 */
    public static final int DIRECTION_COUNT = 24;
    /** 公开方向属性：0..23，值即 {@link RoadCurve#snap(float)} 的档位。 */
    public static final IntegerProperty DIRECTION = IntegerProperty.create("direction", 0, DIRECTION_COUNT - 1);

    /** 稳定点选用整格外廓；外观模型远低于这一范围。 */
    private static final VoxelShape OUTLINE = Shapes.block();
    private static final VoxelShape NO_CLIP = Shapes.empty();

    public RoadNodeBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(DIRECTION, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(DIRECTION);
    }

    /** 放置时按玩家水平 yaw 吸附到最近 15° 档；没有玩家的自动来源取 yaw=0（朝南）。 */
    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        float yaw = context.getPlayer() != null ? context.getPlayer().getYRot() : 0.0F;
        return defaultBlockState().setValue(DIRECTION, RoadCurve.snap(yaw));
    }

    /**
      * 结构方块旋转。Rotation.CLOCKWISE_90 把方向向量绕 Y 轴顺时针转 90°（南→西），
      * 对 yaw 档位就是 +6 档；另外两档分别是 +12、+18。始终规范到 0..23。
     */
    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        int shift = switch (rotation) {
            case NONE -> 0;
            case CLOCKWISE_90 -> 6;
            case CLOCKWISE_180 -> 12;
            case COUNTERCLOCKWISE_90 -> 18;
        };
        int dir = Math.floorMod(state.getValue(DIRECTION) + shift, DIRECTION_COUNT);
        return state.setValue(DIRECTION, dir);
    }

    /**
      * 结构方块镜像。按原版 direction 的映射核对后换算成 yaw 档位：
      * LEFT_RIGHT 翻转 Z 轴（北↔南）即 yaw' = 180° - yaw ⇒ k' = 12 - k；
      * FRONT_BACK 翻转 X 轴（东↔西）即 yaw' = -yaw ⇒ k' = -k。
     */
    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        int dir = state.getValue(DIRECTION);
        int mapped = switch (mirror) {
            case NONE -> dir;
            case LEFT_RIGHT -> 12 - dir;
            case FRONT_BACK -> -dir;
        };
        return state.setValue(DIRECTION, Math.floorMod(mapped, DIRECTION_COUNT));
    }

    /**
      * 只有方块类型真的变了才算移除（例如被挖掉、被别的方块替换、/setblock 换成空气或其他方块）；
      * 仅改方向属性时新旧是同一种方块，不通知路网。客户端 / 属性同步不碰服务端数据。
     */
    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel) {
            RoadNet.removed(serverLevel, pos);
        }
        super.onRemove(state, level, pos, newState, isMoving);
    }

    /** 鼠标拾取 / 准星选取用完整方块轮廓，保证低矮模型也稳定可点。 */
    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return OUTLINE;
    }

    /** 不影响车辆、玩家或实体移动。 */
    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return NO_CLIP;
    }

    /** 不参与环境光遮蔽 / 相邻面剔除，避免低矮贴地模型把路面压暗。 */
    @Override
    public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return NO_CLIP;
    }
}
