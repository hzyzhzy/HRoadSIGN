package com.hzy.lupai;

import com.hzy.lupai.block.ModBlocks;
import com.mojang.logging.LogUtils;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

/**
 * HZY Road Signs —— 根据 howtogo 路网数据自动填内容的路名牌模组。
 * <p>
 * 小牌 = 两块牌式路名牌（东西/南北）；大牌 = 门架式路口指路牌（6×4 格）。
 * 牌面在首次生成（或 howtogo 数据变化）时动态绘制，之后读磁盘缓存。
 */
@Mod(Lupai.MOD_ID)
public class Lupai {
    public static final String MOD_ID = "lupai";
    public static final Logger LOG = LogUtils.getLogger();

    public Lupai() {
        // ⚠ 必须在任何 ImageIO 读写之前关掉磁盘缓存。
        //   默认 useCache=true 时，ImageIO.write(img, "png", file) 会先在系统临时目录
        //   建一个 FileCacheImageOutputStream，也就是 C:\Temp\+~JF*.tmp 那堆文件。
        //   一块大牌牌面 2268×1512，一个就是 27 MB；牌多了、尤其是崩溃退出（JVM 来不及清），
        //   实测在 C:\Temp 里堆到过 45 GB。
        try {
            javax.imageio.ImageIO.setUseCache(false);
        } catch (Throwable t) {
            LOG.warn("[{}] 关闭 ImageIO 磁盘缓存失败: {}", MOD_ID, t.toString());
        }

        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ModBlocks.register(bus);
        com.hzy.lupai.net.PosterNet.register();
        com.hzy.lupai.net.ArmNet.register();
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                com.hzy.lupai.command.PosterCommand::register);
        // 性能基准场景（只有 -Dlupai.bench=true 时才会启动，见 BenchHarness）
        if (com.hzy.lupai.debug.BenchHarness.ENABLED || com.hzy.lupai.debug.BenchHarness.CLEAN_ONLY) {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                    com.hzy.lupai.debug.BenchHarness::onServerTick);
        }
        LOG.info("[{}] HZY Road Signs loaded", MOD_ID);
    }
}
