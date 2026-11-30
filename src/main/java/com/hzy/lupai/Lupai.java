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
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ModBlocks.register(bus);
        com.hzy.lupai.net.PosterNet.register();
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                com.hzy.lupai.command.PosterCommand::register);
        LOG.info("[{}] HZY Road Signs loaded", MOD_ID);
    }
}
