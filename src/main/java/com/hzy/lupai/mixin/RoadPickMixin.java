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

@Mixin(net.minecraft.world.entity.Entity.class)
public abstract class RoadPickMixin {
    @Inject(method="pick(DFZ)Lnet/minecraft/world/phys/HitResult;",at=@At("RETURN"),cancellable=true)
    private void lupai$pick(double reach,float partial,boolean fluids,CallbackInfoReturnable<HitResult> ci) {
        if (!(ci.getReturnValue() instanceof BlockHitResult original)) return;
        var entity=(net.minecraft.world.entity.Entity)(Object)this;
        var eye=entity.getEyePosition(partial);
        var ray=new ClipContext(eye,eye.add(entity.getViewVector(partial).scale(reach)),ClipContext.Block.OUTLINE,
                fluids ? ClipContext.Fluid.ANY : ClipContext.Fluid.NONE,entity);
        var value=RoadGeometry.pick(entity.level(),ray,original);
        if(value!=original) ci.setReturnValue(value);
    }
}
