package com.hzy.lupai.road;

import com.hzy.lupai.block.DecorBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import java.util.HashMap;
import java.util.Map;

/** 邻接查询仍使用采样时的世界轴，转到道路轴只做一次。 */
public class RoadTemplateView implements BlockGetter {
    private final RoadData.Template template;
    private final Map<BlockPos, BlockState> states = new HashMap<>();

    public RoadTemplateView(RoadData.Template template) {
        this.template = template;
        for (var c : template.cells()) states.put(pos(c), c.state());
    }
    public BlockPos pos(RoadData.Cell c) {
        Direction f = template.forward(), r = f.getClockWise();
        return new BlockPos(c.x()*r.getStepX() + c.z()*f.getStepX(), c.y(), c.x()*r.getStepZ() + c.z()*f.getStepZ());
    }
    @Override public BlockState getBlockState(BlockPos p) { return states.getOrDefault(p, Blocks.AIR.defaultBlockState()); }
    @Override public BlockEntity getBlockEntity(BlockPos p) { return null; }
    @Override public FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
    @Override public int getHeight() { return template.height(); }
    @Override public int getMinBuildHeight() { return 0; }

    public double supportOffset(RoadData.Cell cell) {
        if (cell.y() == 0) return 0;
        var block = cell.state().getBlock();
        var id = BuiltInRegistries.BLOCK.getKey(block);
        if (!(block instanceof DecorBlock) && !(id.getNamespace().equals("yuushya") &&
                (id.getPath().contains("marking_") || id.getPath().endsWith("road_fence")))) return 0;
        var below = pos(cell).below();
        var state = getBlockState(below);
        if (state.isAir() || state.getBlock() instanceof RoadSurfaceBlock || state.getBlock() instanceof RoadNodeBlock) return 0;
        double h = state.getCollisionShape(this, below).max(Direction.Axis.Y, .5, .5);
        return h > 0 && h < 1 ? h - 1 : 0;
    }
}
