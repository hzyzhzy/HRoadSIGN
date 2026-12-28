package com.hzy.lupai.client;

import net.minecraft.core.BlockPos;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 记录近景渲染器最近实际画过的方块位置。
 * 方块实体在本帧 AFTER_ENTITIES 之后才提交，LOD 看到的最新记录是上一帧；
 * 只保留一帧余量，近景一停（或只走了阴影 pass）下一帧粗模立即接管。
 */
final class NearLodTracker {
    enum Kind { SIGN, GANTRY, SCREEN, SIGNAL, DECOR, FESTIVAL, CITY_LAMP }

    private static final Map<Long, Integer>[] LAST = new Map[Kind.values().length];
    static {
        for (int i = 0; i < LAST.length; i++) LAST[i] = new ConcurrentHashMap<>();
    }
    private static int frame;

    private NearLodTracker() {}

    /** 每帧渲染 LOD 前推进一次；阴影 pass 不走这里。 */
    static void nextFrame() {
        frame++;
    }

    static void mark(Kind kind, BlockPos pos) {
        if (TrafficLightRenderer.shadowPassNow()) return;
        LAST[kind.ordinal()].put(pos.asLong(), frame);
    }

    static boolean active(Kind kind, BlockPos pos) {
        Integer stamp = LAST[kind.ordinal()].get(pos.asLong());
        return stamp != null && frame - stamp <= 1;
    }

    static void clear() {
        for (Map<Long, Integer> m : LAST) m.clear();
        frame = 0;
    }
}
