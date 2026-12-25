package com.hzy.lupai.mixin;

import com.hzy.lupai.road.*;
import net.minecraft.core.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DiodeBlock.class)
public abstract class RoadDiodeMixin {
    @Inject(method="canSurvive(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z",at=@At("HEAD"),cancellable=true)
    private void lupai$base(BlockState state,LevelReader world,BlockPos pos,CallbackInfoReturnable<Boolean> ci) {
        if(!state.is(Blocks.REPEATER) || !(world instanceof Level level)) return;
        var p=RoadGeometry.support(level,pos);
        if(p!=null)ci.setReturnValue(level.getBlockState(p).isFaceSturdy(level,p,Direction.UP));
    }
    @Inject(method="getInputSignal(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)I",at=@At("HEAD"),cancellable=true)
    private void lupai$input(Level level,BlockPos pos,BlockState state,CallbackInfoReturnable<Integer> ci) {
        if(state.is(Blocks.REPEATER) && RoadGeometry.support(level,pos)!=null)
            ci.setReturnValue(RoadWire.input(level,pos,state.getValue(DiodeBlock.FACING)));
    }
}
