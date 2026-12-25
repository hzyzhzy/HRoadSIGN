package com.hzy.lupai.mixin;

import com.hzy.lupai.road.RoadGeometry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class RoadShapeMixin {
    @Inject(method="getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;", at=@At("RETURN"), cancellable=true)
    private void lupai$getShape(BlockGetter world, BlockPos pos, CollisionContext ctx, CallbackInfoReturnable<VoxelShape> ci) {
        var value=RoadGeometry.shape(world,pos,(BlockState)(Object)this,true,ci.getReturnValue());
        if(value!=null) ci.setReturnValue(value);
    }
    @Inject(method="getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;", at=@At("RETURN"), cancellable=true)
    private void lupai$getCollisionShape(BlockGetter world, BlockPos pos, CollisionContext ctx, CallbackInfoReturnable<VoxelShape> ci) {
        var value=RoadGeometry.shape(world,pos,(BlockState)(Object)this,false,ci.getReturnValue());
        if(value!=null) ci.setReturnValue(value);
    }
}
