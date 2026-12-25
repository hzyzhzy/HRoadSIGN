package com.hzy.lupai.mixin;

import com.hzy.lupai.road.RoadAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
public abstract class RoadChunkChangeMixin {
    @Inject(method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("RETURN"))
    private void lupai$observe(BlockPos pos, BlockState state, boolean moving, CallbackInfoReturnable<BlockState> ci) {
        var old = ci.getReturnValue();
        if (old == null || old == state) return;
        var world=((LevelChunk)(Object)this).getLevel();
        com.hzy.lupai.road.RoadGeometry.written(world,pos,state);
        if(world instanceof ServerLevel server && server.getServer().isSameThread()) com.hzy.lupai.road.RoadWire.schedule(server,pos,old,state);
        if (world.isClientSide || old.getBlock()==state.getBlock()) {
            com.hzy.lupai.road.RoadGeometry.changed(world,pos);
            return;
        }
        if (((LevelChunk)(Object)this).getLevel() instanceof ServerLevel level && level.getServer().isSameThread())
            RoadAttachments.changed(level, pos);
    }
}
