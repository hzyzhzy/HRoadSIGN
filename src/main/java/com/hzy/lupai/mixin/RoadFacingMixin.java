package com.hzy.lupai.mixin;

import com.hzy.lupai.road.RoadGeometry;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(UseOnContext.class)
public abstract class RoadFacingMixin {
    @Inject(method="getHorizontalDirection()Lnet/minecraft/core/Direction;",at=@At("RETURN"),cancellable=true)
    private void lupai$horizontal(CallbackInfoReturnable<Direction> ci) {
        if(!((Object)this instanceof BlockPlaceContext ctx))return;
        var v=RoadGeometry.localLook(ctx,true);
        if(v!=null)ci.setReturnValue(Direction.getNearest(v.x,0,v.z));
    }
    @Inject(method="getRotation()F",at=@At("RETURN"),cancellable=true)
    private void lupai$rotation(CallbackInfoReturnable<Float> ci) {
        if(!((Object)this instanceof BlockPlaceContext ctx))return;
        var v=RoadGeometry.localLook(ctx,true);
        if(v!=null)ci.setReturnValue((float)Math.toDegrees(Math.atan2(-v.x,v.z)));
    }
}
