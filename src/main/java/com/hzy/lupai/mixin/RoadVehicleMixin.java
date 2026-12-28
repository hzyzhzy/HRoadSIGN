package com.hzy.lupai.mixin;

import com.hzy.lupai.road.RoadGeometry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets="mcinterface1201.WrapperWorld", remap=false)
public abstract class RoadVehicleMixin {
    @Unique private static final ThreadLocal<AABB> lupai$query = new ThreadLocal<>();

    @ModifyVariable(method={"updateBoundingBoxCollisions", "checkForCollisions"}, at=@At("STORE"), ordinal=0, require=0)
    private AABB lupai$queryBox(AABB box) {
        lupai$query.set(box);
        return box;
    }

    @Redirect(method={"updateBoundingBoxCollisions", "checkForCollisions"}, at=@At(value="INVOKE", remap=false,
            target="Lnet/minecraft/world/level/block/state/BlockState;m_60812_(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;"), require=0)
    private VoxelShape lupai$shape(net.minecraft.world.level.block.state.BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        return RoadGeometry.vehicleShape(state,level,pos,lupai$query.get());
    }

    @Redirect(method="updateBoundingBoxCollisions", at=@At(value="INVOKE", remap=false, target="Lnet/minecraft/world/level/Level;m_46859_(Lnet/minecraft/core/BlockPos;)Z"), require=0)
    private boolean lupai$air(Level level, BlockPos pos) {
        return RoadGeometry.vehicleAir(level, pos);
    }
}
