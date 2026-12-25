package com.hzy.lupai.mixin;

import com.hzy.lupai.client.road.RoadSurfaceRenderer;
import com.hzy.lupai.road.RoadSurfaces;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class RoadClientLevelMixin {
    @Inject(method = "setBlocksDirty(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V", at = @At("HEAD"))
    private void lupai$roadStateChanged(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
        if(oldState.getBlock() instanceof com.hzy.lupai.road.RoadNodeBlock || newState.getBlock() instanceof com.hzy.lupai.road.RoadNodeBlock)
            com.hzy.lupai.client.road.RoadBeams.changed((ClientLevel)(Object)this,pos,newState);
        if(oldState.getBlock()!=newState.getBlock())com.hzy.lupai.client.road.RoadAttachmentView.rollback(pos,newState);
        if (RoadSurfaces.isAttached(pos)) com.hzy.lupai.client.road.RoadAttachmentView.changed(pos);
        if (RoadSurfaces.needsCurvedRefresh(oldState, newState)
                && RoadSurfaces.originalState((Level) (Object) this, pos) != null)
            RoadSurfaceRenderer.invalidateAt(pos);
    }
}
