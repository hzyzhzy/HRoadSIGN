package com.hzy.lupai.mixin;

import com.hzy.lupai.Lupai;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 掐掉 TrafficPulse 客户端初始化里唯一一处对 Distant Horizons 的硬引用。
 * <p>
 * {@code TrafficClient.initialize()} 的顺序是：
 * <pre>
 *   TrafficClient.active = this;      ← 必须先跑，后面每帧都要用它
 *   settings.load();                  ← 读配置（enabled / percent），也要保留
 *   DhApi.events.bind(DhApiBeforeRenderCleanupEvent, ...)   ← 这一行没有 DH 就 NoClassDefFoundError
 * </pre>
 * 我们正好在 {@code settings.load()} 之后取消，于是保留了前两步、跳过 DH 注册。
 * 那个回调原本只做「把 DH 的深度塞进缓冲」，在非 DH 环境里本来也没有意义；
 * 车的绘制由 {@link LevelRendererTrafficMixin} / {@link GameRendererTrafficMixin} 驱动。
 */
@Pseudo
@Mixin(targets = "heishan.traffic.TrafficClient", remap = false)
public class TrafficClientInitMixin {

    @Inject(
            method = "initialize",
            at = @At(value = "INVOKE",
                    target = "Lheishan/traffic/TrafficFiles$Settings;load()V",
                    shift = At.Shift.AFTER),
            cancellable = true,
            remap = false)
    private void lupai$skipDhBinding(CallbackInfo ci) {
        ci.cancel();
        Lupai.LOG.info("[lupai] TrafficPulse：已跳过 Distant Horizons 深度回调注册（走原版/voxy 渲染路径）");
    }
}
