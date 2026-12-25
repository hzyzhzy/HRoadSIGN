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

@Mixin(RedstoneLampBlock.class)
public abstract class RoadLampSignalMixin {
    @Inject(method="neighborChanged(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;Lnet/minecraft/core/BlockPos;Z)V",at=@At("HEAD"),cancellable=true)
    private void lupai$neighbor(BlockState state,Level level,BlockPos pos,Block changed,BlockPos from,boolean moving,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if(level instanceof ServerLevel server && RoadGeometry.support(level,pos)!=null) {
            RoadWire.lamp(server,pos,state,false);ci.cancel();
        }
    }
    @Inject(method="tick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",at=@At("HEAD"),cancellable=true)
    private void lupai$tick(BlockState state,ServerLevel level,BlockPos pos,net.minecraft.util.RandomSource random,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if(RoadGeometry.support(level,pos)!=null) {RoadWire.lamp(level,pos,state,true);ci.cancel();}
    }
}
