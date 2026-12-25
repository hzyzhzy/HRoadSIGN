package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 进世界后后台预热首次打开编辑器/选图才会用到的数据，避免第一次使用卡顿。 */
@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientWarmup {
    private static boolean started;

    private ClientWarmup() {}

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || started) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        started = true;
        Thread t = new Thread(() -> {
            try { SignDataProvider.ensureLoaded(); } catch (Throwable ignored) { }
            try {
                GantryIconLibrary.ensure();
                int n = Math.min(64, GantryIconLibrary.visibleSize());
                for (int i = 0; i < n; i++) GantryIconLibrary.image(GantryIconLibrary.visibleAt(i));
            } catch (Throwable ignored) { }
            try { SignFlagLibrary.ensure(); } catch (Throwable ignored) { }
        }, "lupai-client-warmup");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        t.start();
    }
}
