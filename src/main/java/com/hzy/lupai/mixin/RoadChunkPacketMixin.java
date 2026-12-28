package com.hzy.lupai.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.server.level.ServerLevel;
import com.hzy.lupai.road.RoadAttachments;

@Mixin(net.minecraft.client.multiplayer.ClientChunkCache.class)
public abstract class RoadChunkPacketMixin {
    @Inject(method="onLightUpdate(Lnet/minecraft/world/level/LightLayer;Lnet/minecraft/core/SectionPos;)V",at=@At("RETURN"))
    private void lupai$light(net.minecraft.world.level.LightLayer layer, net.minecraft.core.SectionPos section, CallbackInfo ci) {
        com.hzy.lupai.client.road.RoadSurfaceRenderer.lightChanged(section);
    }

    @Inject(method="replaceWithPacketData(IILnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/nbt/CompoundTag;Ljava/util/function/Consumer;)Lnet/minecraft/world/level/chunk/LevelChunk;",at=@At("RETURN"))
    private void lupai$reload(CallbackInfoReturnable<net.minecraft.world.level.chunk.LevelChunk> ci) {
        var chunk = ci.getReturnValue();
        if (chunk != null) {
            com.hzy.lupai.client.road.RoadBeams.reload(chunk);
            com.hzy.lupai.client.road.RoadSurfaceRenderer.chunkChanged(chunk.getPos());
        }
    }
}
