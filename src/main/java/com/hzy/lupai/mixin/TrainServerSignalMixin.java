package com.hzy.lupai.mixin;

import com.hzy.lupai.mtr.MtrSignalRegistry;
import mtr.data.TrainServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = TrainServer.class, remap = false)
public abstract class TrainServerSignalMixin {
    // 只统计原生闭塞命中，不改返回值，也不再用轨道段边界代替道路停止线。
    @Inject(method = "isRailBlocked(I)Z", at = @At("RETURN"))
    private void lupai$observeBlock(int index, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ()) MtrSignalRegistry.nativeBlock();
    }
}
