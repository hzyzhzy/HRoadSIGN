package com.hzy.lupai.mixin;

import com.hzy.lupai.road.RoadGeometry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockPlaceContext.class)
public abstract class RoadPlaceMixin {
    @Inject(method="getClickedPos()Lnet/minecraft/core/BlockPos;",at=@At("RETURN"),cancellable=true)
    private void lupai$target(CallbackInfoReturnable<BlockPos> ci) {
        var ctx=(BlockPlaceContext)(Object)this;
        if(ctx.replacingClickedOnBlock()) return;
        var slot=RoadGeometry.placement(ctx.getLevel(),ci.getReturnValue().relative(ctx.getClickedFace().getOpposite()),ctx.getClickedFace());
        if(slot!=null) ci.setReturnValue(slot);
    }
    @Inject(method="getNearestLookingDirection()Lnet/minecraft/core/Direction;",at=@At("RETURN"),cancellable=true)
    private void lupai$nearest(CallbackInfoReturnable<Direction> ci) {
        var v=RoadGeometry.localLook((BlockPlaceContext)(Object)this,false);
        if(v!=null)ci.setReturnValue(Direction.getNearest(v.x,v.y,v.z));
    }
}
