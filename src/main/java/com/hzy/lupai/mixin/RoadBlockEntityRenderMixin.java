package com.hzy.lupai.mixin;

import com.hzy.lupai.road.RoadSurfaces;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import com.mojang.blaze3d.vertex.PoseStack;
import com.hzy.lupai.block.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class RoadBlockEntityRenderMixin {
    @ModifyVariable(method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private PoseStack lupai$curvedPose(PoseStack input, BlockEntity be, float tick, PoseStack pose,
                                       net.minecraft.client.renderer.MultiBufferSource buffers) {
        return com.hzy.lupai.client.road.RoadAttachmentView.pose(input, be.getBlockPos(), be.getBlockState());
    }

    @Inject(method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V", at = @At("HEAD"), cancellable = true)
    private <E extends BlockEntity> void lupai$hideRoad(E be, float partialTick, com.mojang.blaze3d.vertex.PoseStack pose,
                                                       net.minecraft.client.renderer.MultiBufferSource buffer, CallbackInfo ci) {
        var block = be.getBlockState().getBlock();
        if ((block instanceof DecorBlock || block instanceof RoadStudBlock || block instanceof CityLampBlock || block instanceof FestivalPoleBlock)
                && RoadSurfaces.hideVanillaRender(be.getBlockPos(), be.getBlockState())) ci.cancel();
    }
}
