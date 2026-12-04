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

    /**
     * 复制工具的图标状态：取到灯杆后换成另一张图。
     * <p>
     * 注册一个 {@code lupai:loaded} 谓词，物品模型的 overrides 指向「已装入」那张贴图，
     * 这样「工具里有没有货」看一眼图标就知道。
     */
    @SubscribeEvent
    public static void clientSetup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> net.minecraft.client.renderer.item.ItemProperties.register(
                ModBlocks.TRAFFIC_LIGHT_COPIER.get(),
                new net.minecraft.resources.ResourceLocation(Lupai.MOD_ID, "loaded"),
                (stack, level, entity, seed) ->
                        com.hzy.lupai.item.TrafficLightCopierItem.hasCopied(stack) ? 1.0F : 0.0F));

        // ⚠ 必须 AFTER_BLOCK_ENTITIES：AFTER_CUTOUT_BLOCKS 和 AFTER_ENTITIES 都<b>早于</b> BER，
        //   在它们里 flush 画的是上一帧的矩阵 —— 静止时看不出、一移动就重影、队列为空就"外壳消失"。
        //   BER 在 renderLevel 里排在 AFTER_ENTITIES 之后 614 字节处，AFTER_BLOCK_ENTITIES 才是它之后。
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.client.event.RenderLevelStageEvent e) -> {
                    if (e.getStage()
                            == net.minecraftforge.client.event.RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
                        LampShaderRenderer.flush(TrafficLightRenderer.lampBodyTex());
                        TrafficLightRenderer.drawStaticPool();
                        TrafficLightRenderer.drawPendingBodies();
                    }
                });
    }
}
