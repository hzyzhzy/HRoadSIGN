package com.hzy.lupai.mixin;

import com.hzy.lupai.road.*;
import net.minecraft.core.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RedStoneWireBlock.class)
public abstract class RoadWireMixin {
    @Inject(method="calculateTargetStrength(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)I",at=@At("HEAD"),cancellable=true)
    private void lupai$power(Level level, BlockPos pos, CallbackInfoReturnable<Integer> ci) {
        if(RoadGeometry.support(level,pos)!=null) ci.setReturnValue(RoadWire.strength(level,pos));
    }
    @Inject(method="canSurvive(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z",at=@At("HEAD"),cancellable=true)
    private void lupai$base(BlockState state, LevelReader world, BlockPos pos, CallbackInfoReturnable<Boolean> ci) {
        if(!(world instanceof Level level))return;
        var base=RoadGeometry.support(level,pos);
        if(base!=null)ci.setReturnValue(level.getBlockState(base).isFaceSturdy(level,base,Direction.UP));
    }
}
