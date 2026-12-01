package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.ModBlocks;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 客户端初始化：注册路牌渲染器。
 */
@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {

    private ClientSetup() {
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlocks.SIGN_BE.get(), SignRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.TRAFFIC_LIGHT_BE.get(), TrafficLightRenderer::new);
        Lupai.LOG.info("路牌渲染器已注册");
        // IVR 会给所有方块实体做一次按 8 格估算的剔除，路牌模型远大于这个尺寸，
        // 不注册真实包围盒就会被它误判成视野外直接 cancel。
        IvrCompat.install();
    }
}
