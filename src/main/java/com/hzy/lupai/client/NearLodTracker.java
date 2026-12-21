package com.hzy.lupai.client;

import net.minecraft.core.BlockPos;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 记录近景渲染器最近实际绘制过的方块位置；近景一停（或被剔除），远景 LOD 立即接管。 */
final class NearLodTracker {
    enum Kind { SIGN, GANTRY, SCREEN, SIGNAL, DECOR, FESTIVAL, CITY_LAMP }

    private static final Map<Long, Long>[] LAST = new Map[Kind.values().length];
    static {
        for (int i = 0; i < LAST.length; i++) LAST[i] = new ConcurrentHashMap<>();
    }
    /** 超过这个时间没被近景真正绘制，就交给 LOD（约 4-5 帧）。 */
    private static final long TIMEOUT_NS = 80_000_000L;

    private NearLodTracker() {}

    static void mark(Kind kind, BlockPos pos) {
        LAST[kind.ordinal()].put(pos.asLong(), System.nanoTime());
    }

    static boolean active(Kind kind, BlockPos pos) {
        Long t = LAST[kind.ordinal()].get(pos.asLong());
        return t != null && System.nanoTime() - t < TIMEOUT_NS;
    }

    static void clear() {
        for (Map<Long, Long> m : LAST) m.clear();
    }
}
