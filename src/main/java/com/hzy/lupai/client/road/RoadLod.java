package com.hzy.lupai.client.road;

import com.hzy.lupai.client.SignRenderer;
import com.hzy.lupai.client.road.RoadModelCapture.Quad;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.ModList;
import java.util.*;

final class RoadLod {
    private static long refreshAt;
    private static double range;

    static double range(Minecraft mc) {
        long now = System.nanoTime();
        if (now >= refreshAt) {
            refreshAt = now + 5_000_000_000L;
            range = Math.max(180, SignRenderer.viewDistanceBlocks());
            if (ModList.get().isLoaded("voxy")) {
                try {
                    var type = Class.forName("me.cortex.voxy.client.config.VoxyConfig");
                    Object config = type.getField("CONFIG").get(null);
                    if ((boolean) type.getMethod("isRenderingEnabled").invoke(config)) {
                        // 该版本以 32 区块为一单位；最终不能超过当前投影的远裁面。
                        range = Math.max(range, type.getField("sectionRenderDistance").getFloat(config) * 512.0);
                    }
                } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                    range = Math.max(range, SignRenderer.lodDistanceBlocks());
                }
            } else if (ModList.get().isLoaded("distanthorizons")) range = Math.max(range, SignRenderer.lodDistanceBlocks());
        }
        return Math.min(range, mc.gameRenderer.getDepthFar());
    }

    static List<Quad> reduce(List<Quad> source) {
        // 远景只减少沿路细分；保留正常放置时同一套材质/模型轮廓，避免退化成灰色盒子。
        return source;
    }
}
