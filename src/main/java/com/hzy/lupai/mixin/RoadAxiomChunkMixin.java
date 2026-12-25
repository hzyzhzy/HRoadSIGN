package com.hzy.lupai.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.server.level.ServerLevel;
import com.hzy.lupai.road.RoadAttachments;

@Mixin(value=ServerLevel.class,priority=900)
public abstract class RoadAxiomChunkMixin {
    @Dynamic
    @Inject(method="axiom$markChunkDirty(II)V",at=@At("RETURN"),require=0,remap=false)
    private void lupai$batch(int x,int z,CallbackInfo ci) {
        RoadAttachments.chunkChanged((ServerLevel)(Object)this,x,z);
    }
}
