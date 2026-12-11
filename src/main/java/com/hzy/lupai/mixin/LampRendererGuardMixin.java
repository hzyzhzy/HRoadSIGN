package com.hzy.lupai.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.awt.image.BufferedImage;

/**
 * 防崩溃护栏：黑山车流 0.8.0 的 {@code LampRenderer} 会在
 * {@code texture()} 里把一张 BufferedImage 交给 {@code glTexImage2D}，
 * 参数非法时 NVIDIA 驱动直接访存越界，JVM 报 {@code EXCEPTION_ACCESS_VIOLATION}
 * （hs_err_pid*.log 里 problematic frame = nvoglv64.dll）。
 * <p>
 * 这是在 native 层崩的，Java 的 try/catch 完全接不住，只能在调用前拦住。
 * <p>
 * <b>0.8.1 没有修这个问题</b>：实测它的 {@code LampRenderer.texture} 字节码
 * 和 0.8.0 逐行一致，更新日志只有「开放联机界面」。
 */
@Pseudo
@Mixin(targets = "heishan.traffic.LampRenderer", remap = false)
public class LampRendererGuardMixin {

    /** 兜底一：图片为 null 或宽高 ≤ 0 时不交给 GL。 */
    @Inject(method = "texture(Ljava/awt/image/BufferedImage;Z)I", at = @At("HEAD"), cancellable = true)
    private static void lupai$guardBadImage(BufferedImage img, boolean flag,
                                            CallbackInfoReturnable<Integer> cir) {
        if (img == null || img.getWidth() <= 0 || img.getHeight() <= 0) {
            cir.setReturnValue(0);
        }
    }

    /**
     * 兜底二：整个跳过路灯 / 车灯光斑绘制。
     * <p>
     * 上面那条注入确实生效了（字节码 108 → 142 bytes），但 2026-12-10 仍连续崩在同一行，
     * 说明宽高正常、坏的是像素数据本身，参数层判断不出来 —— 只能不让它走到那儿。
     * <p>
     * ⚠ <b>必须写完整描述符</b>：{@code LampRenderer} 里有一堆 {@code lambda$draw$0(...)}
     * 之类的方法，只给 {@code method = "draw"} 时 Mixin 解析失败且<b>静默跳过</b>
     * （debug.log 里连 Inject 记录都不产生），护栏等于没加。
     * <p>
     * 代价：夜间车灯 / 路灯地面光斑不再绘制。
     */
    @Inject(
            method = "draw(Lheishan/traffic/TrafficNetwork;Lheishan/traffic/LodDepth;"
                    + "Lcom/mojang/blaze3d/pipeline/RenderTarget;Lorg/joml/Matrix4f;"
                    + "Lheishan/traffic/TrafficNetwork$Point;FFDD"
                    + "Lheishan/traffic/LampRenderer$GroundLight;"
                    + "Lheishan/traffic/WorldVehicleRenderer;)V",
            at = @At("HEAD"), cancellable = true)
    private void lupai$skipLampDraw(CallbackInfo ci) {
        ci.cancel();
    }
}
