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
        event.registerBlockEntityRenderer(ModBlocks.HIGHWAY_INFO_SCREEN_BE.get(), HighwayInfoScreenRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.WARNING_SIGN_BE.get(), WarningSignRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.ROAD_SIGN_BE.get(), RoadSignRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.COPPER_TEXT_BE.get(), CopperTextRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.DECOR_BE.get(), DecorRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.GANTRY_BE.get(), GantryRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.FESTIVAL_POLE_BE.get(), FestivalPoleRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.CITY_LAMP_BE.get(), CityLampRenderer::new);
        Lupai.LOG.info("路牌渲染器已注册");
        // IVR 会给所有方块实体做一次按 8 格估算的剔除，路牌模型远大于这个尺寸，
        // 不注册真实包围盒就会被它误判成视野外直接 cancel。
        IvrCompat.install();
    }

    @SubscribeEvent
    public static void addPackFinders(net.minecraftforge.event.AddPackFindersEvent event) {
        CopperTextTextures.addPackFinder(event);
    }

    /**
      * 复制工具的图标状态：取到灯杆后换成另一张图。
      * <p>
      * 注册一个 lupai:loaded 谓词，物品模型的 overrides 指向「已装入」那张贴图，
      * 这样「工具里有没有货」看一眼图标就知道。
     */
    @SubscribeEvent
    public static void reloadPlateTextures(net.minecraftforge.client.event.RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager -> PlateFinish.reset());
    }

    @SubscribeEvent
    public static void clientSetup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
        SignDataProvider.ensureAssets();
        event.enqueueWork(() -> net.minecraft.client.renderer.item.ItemProperties.register(
                ModBlocks.TRAFFIC_LIGHT_COPIER.get(),
                new net.minecraft.resources.ResourceLocation(Lupai.MOD_ID, "loaded"),
                (stack, level, entity, seed) ->
                        com.hzy.lupai.item.TrafficLightCopierItem.hasCopied(stack) ? 1.0F : 0.0F));

        // 诊断：确认 RightClickBlock 事件有没有到达、有没有被别的模组改成 DENY。
        // 只对「手持复制工具」这一种情况打印，平时右键不会刷日志。
        // 排查时的判读方法：
        // · 有这条 + 有 [copier] useOn 入口 → 事件层正常，问题在方块/物品的返回值和顺序；
        // · 有这条但没有 useOn 入口 → 被 PlayerInteractEvent 层拦住了（别的模组 setUseBlock(DENY)）；
        // · 两条都没有 → 根本没点到该方块（射线没命中），或更前面一层就被吃掉。
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock e) -> {
                    if (!(e.getItemStack().getItem()
                            instanceof com.hzy.lupai.item.TrafficLightCopierItem)) {
                        return;
                    }
                    Lupai.LOG.info("[copier] RightClickBlock side={} pos={} result={} useBlock={} useItem={}",
                            e.getSide(), e.getPos().toShortString(), e.getResult(),
                            e.getUseBlock(), e.getUseItem());
                });

        // 必须 AFTER_BLOCK_ENTITIES：AFTER_CUTOUT_BLOCKS 和 AFTER_ENTITIES 都早于 BER，
        // 在它们里 flush 画的是上一帧的矩阵 —— 静止时看不出、一移动就重影、队列为空就"外壳消失"。
        // BER 在 renderLevel 里排在 AFTER_ENTITIES 之后 614 字节处，AFTER_BLOCK_ENTITIES 才是它之后。
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.client.event.RenderLevelStageEvent e) -> {
                    if (e.getStage()
                            == net.minecraftforge.client.event.RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
                        LampShaderRenderer.flush(TrafficLightRenderer.lampBodyTex());
                        TrafficLightRenderer.drawStaticPool();
                        TrafficLightRenderer.drawPendingBodies();
                        // 道路护栏与标线（整栏装饰方块）的静态 VBO
                        DecorVbo.drawPending();
                        // 所有路牌（small/big/poster/poster2 + 出口编号牌）的静态 VBO
                        SignVbo.drawPending();
                        // 龙门架（骨架 + 槽位标牌）的静态 VBO
                        GantryVbo.drawPending();
        // 高速信息屏（外壳/横杆/主杆）的静态 VBO
        InfoScreenVbo.drawPending();
                    }
                });

        // 每 60 秒重设一次 ImageIO 的磁盘缓存开关。
        // 这是个 JVM 全局静态：实测 MTR 的 mtr/Patreon 会在别处把它
        // setUseCache(true) 覆盖回去 —— 于是 ImageIO.write / Font.createFont(InputStream)
        // 又开始往系统临时目录写 +~JF*.tmp（本机实测 C:\Temp 里那 26.82 MB 的文件
        // 正好等于 MTR 自带字体的字节数，lupai 自己在 Lupai.init() 设的那一次被盖掉了）。
        // 只设一次不够，靠这个 tick 周期性夺回；成本只是一次静态字段赋值。
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.event.TickEvent.ClientTickEvent e) -> {
                    if (e.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
                    try { CopperTextTextures.tick(net.minecraft.client.Minecraft.getInstance()); } catch (Throwable ignored) { }
                    if (++useCacheGuardTicks < USE_CACHE_GUARD_TICKS) return;
                    useCacheGuardTicks = 0;
                    try {
                        javax.imageio.ImageIO.setUseCache(false);
                    } catch (Throwable ignored) {
                        // 关不掉也不能影响渲染
                    }
                });
    }

    // 车流相位上报
    // 客户端每秒把黑山车流的实时相位报给服务端（见 com.hzy.lupai.net.PhaseReportNet）。
    // 没装车流时 PhaseReporter 内部直接 return，一个包都不发 —— 对原行为零影响。

    static {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.event.TickEvent.ClientTickEvent e) -> {
                    if (e.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
                    try {
                        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                        com.hzy.lupai.client.traffic.PhaseReporter.tick(mc.level);
                    } catch (Throwable ignored) {
                        // 上报失败绝不影响客户端
                    }
                });
        // 退世界 / 换服：别把上个存档的相位带进新世界（缓存有 5 秒 TTL，这里主动清更干脆）
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut e) -> {
                    try {
                        com.hzy.lupai.data.TrafficPhaseCache.clear();
                        com.hzy.lupai.client.traffic.PhaseReporter.reset();
                    } catch (Throwable ignored) {
                    }
                });
    }

    /** tick 计数：60 秒 = 20 tick/s × 60 */
    private static final int USE_CACHE_GUARD_TICKS = 20 * 60;
    private static int useCacheGuardTicks;
}
