package com.hzy.lupai.mixin;

import com.hzy.lupai.road.RoadSurfaces;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockRenderDispatcher.class)
public abstract class VanillaRoadRenderMixin {
    @Inject(method = "renderBatched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;)V", at = @At("HEAD"), cancellable = true)
    private void lupai$hideRoad(net.minecraft.world.level.block.state.BlockState state, net.minecraft.core.BlockPos pos,
                                net.minecraft.world.level.BlockAndTintGetter level, com.mojang.blaze3d.vertex.PoseStack pose,
                                com.mojang.blaze3d.vertex.VertexConsumer buffer, boolean check, net.minecraft.util.RandomSource random,
                                CallbackInfo ci) {
        if (RoadSurfaces.hideVanillaRender(pos, state)) ci.cancel();
    }
}
