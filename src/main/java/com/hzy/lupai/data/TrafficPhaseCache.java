package com.hzy.lupai.data;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 黑山车流的实时相位：<b>客户端算、上报给服务端缓存</b>。
 * <p>
 * <b>为什么需要它</b>：车流的相位是客户端算的（{@code TrafficLanes$Junction.signal(...)} 被动调用），
 * 服务端只有一份静态 JSON 配置，没有运行时相位。于是：
 * <ul>
 *   <li>单人：集成服务器与客户端同进程，{@code TrafficPulseSignals} 的静态表服务端也读得到 —— 看起来正常；</li>
 *   <li><b>专用服 / 局域网跨进程</b>：服务端读不到那张表 ⇒ 灯（服务端 BE）与列车（服务端逻辑）只能退回
 *       本模组四相位，而玩家看到的却是车流相位 ⇒「灯显示绿、列车却在等红」。</li>
 * </ul>
 * 修法：客户端每秒把「路口 + 轴 + 颜色」发给服务端，服务端存这一份，查询时优先用它。
 * <p>
 * <b>零影响原则</b>：没装车流 ⇒ 客户端不上报 ⇒ 缓存永远空 ⇒ 全部走四相位，和以前一模一样。
 * 本类<b>不引用任何 {@code heishan.traffic.*}</b>，专用服务器不装车流也能收包。
 */
public final class TrafficPhaseCache {

    /** 多久没更新就作废（客户端掉线 / 关掉车流 / 换维度后自动退回四相位）。 */
    public static final long TTL_MS = 5000L;

    /** 坐标容差：客户端上报的路口坐标与服务端 {@code nearestJunction} 可能差一两格。 */
    private static final double MATCH_RADIUS = 20.0;

    /** key → 条目。key 由「路口坐标 + 轴」算出，见 {@link #key(double, double, boolean)}。 */
    private static final Map<Long, Entry> CACHE = new ConcurrentHashMap<>();

    private TrafficPhaseCache() {
    }

    private static final class Entry {
        final double x;
        final double z;
        final boolean northSouth;
        final int color;
        final long gameTime;
        volatile long lastSeenMs;

        Entry(double x, double z, boolean northSouth, int color, long gameTime, long lastSeenMs) {
            this.x = x;
            this.z = z;
            this.northSouth = northSouth;
            this.color = color;
            this.gameTime = gameTime;
            this.lastSeenMs = lastSeenMs;
        }
    }

    /**
     * 客户端上报一条。服务端线程调用（由 {@code PhaseReportNet} 的 handler 甩到主线程）。
     *
     * @param color 0=绿 1=黄 2=红
     */
    public static void report(double jx, double jz, boolean northSouth, int color, long gameTime) {
        if (!Double.isFinite(jx) || !Double.isFinite(jz)) return;
        if (color < 0 || color > 2) return;
        long now = System.currentTimeMillis();
        Entry e = new Entry(jx, jz, northSouth, color, gameTime, now);
        Entry old = CACHE.get(key(jx, jz, northSouth));
        // 多客户端 / 多帧：永远保留「最近看到的那一份」
        if (old == null || now >= old.lastSeenMs) {
            CACHE.put(key(jx, jz, northSouth), e);
        }
    }

    /**
     * 服务端查一条相位。
     *
     * @return 0=绿 1=黄 2=红；<b>-1 = 没有可用数据，请退回四相位</b>
     */
    public static int lookup(double jx, double jz, boolean northSouth, long gameTime) {
        if (CACHE.isEmpty()) return -1;
        long now = System.currentTimeMillis();

        Entry hit = fresh(CACHE.get(key(jx, jz, northSouth)), now);
        if (hit == null) {
            // 坐标对不上（服务端算的路口与服务端上报的路口差一两格）：找最近的一个同轴路口
            double best = MATCH_RADIUS * MATCH_RADIUS;
            Entry nearest = null;
            for (Map.Entry<Long, Entry> kv : CACHE.entrySet()) {
                Entry e = fresh(kv.getValue(), now);
                if (e == null) continue;
                // 轴必须一致，否则南北向会拿到东西向的绿灯
                if (e.northSouth != northSouth) continue;
                double dx = e.x - jx;
                double dz = e.z - jz;
                double d2 = dx * dx + dz * dz;
                if (d2 < best) {
                    best = d2;
                    nearest = e;
                }
            }
            hit = nearest;
        }
        return hit == null ? -1 : hit.color;
    }

    /** 缓存里当前有效的条目数（诊断用）。 */
    public static int size() {
        long now = System.currentTimeMillis();
        int n = 0;
        for (Entry e : CACHE.values()) {
            if (fresh(e, now) != null) n++;
        }
        return n;
    }

    /** 退世界 / 换服时清空，避免把上个存档的相位带到新世界。 */
    public static void clear() {
        CACHE.clear();
    }

    /** 诊断：给 {@code /lupai mtr} 用的一行说明。 */
    public static String describe() {
        int n = size();
        if (n == 0) return "四相位（没有客户端上报）";
        return "车流上报（缓存 " + n + " 条，TTL " + (TTL_MS / 1000) + "s）";
    }

    // ------------------------------------------------------------------ 内部

    private static Entry fresh(Entry e, long now) {
        if (e == null) return null;
        if (now - e.lastSeenMs > TTL_MS) return null;
        return e;
    }

    /**
     * 路口坐标 + 轴 → key。末位是轴：南北向 0、东西向 1。
     */
    private static long key(double x, double z, boolean northSouth) {
        long ix = Math.round(x);
        long iz = Math.round(z);
        long h = (ix * 0x9E3779B1L) ^ (iz * 0x85EBCA77L);
        return (h << 1) | (northSouth ? 0L : 1L);
    }
}
