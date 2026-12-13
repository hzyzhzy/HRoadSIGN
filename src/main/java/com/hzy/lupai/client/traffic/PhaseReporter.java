package com.hzy.lupai.client.traffic;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.net.PhaseReportNet;
import net.minecraft.world.level.Level;

/**
 * 客户端：每秒把车流相位报给服务端（C2S）。
 * <p>
 * <b>只在客户端存在</b>：调用方是客户端的 tick 钩子（Forge 的 {@code TickEvent.ClientTickEvent}
 * / Fabric 的 {@code ClientTickEvents.END_CLIENT_TICK}）。专用服务器上没有这条路，类也不会被加载。
 * <p>
 * <b>零影响</b>：没装车流 ⇒ {@link TrafficPulseSignals#available} 为 false ⇒ 直接返回，一个包都不发。
 * <p>
 * <b>为什么只报「最近有车流在跑」的路口</b>：车流的相位表本身是「被动写入」的 —— 只有车辆要过路口
 * 才有人写那一格。所以按 {@code maxAgeTicks=40}（2 秒）过滤，天然只报「确实有车在跑的路口」，
 * 不会把整座城市几百个路口每秒都推一遍。
 */
public final class PhaseReporter {

    /** 每 20 tick（1 秒）上报一次，别每帧都发包。 */
    private static final int PERIOD_TICKS = 20;

    /** 只报「2 秒内还在更新」的路口。 */
    private static final long MAX_AGE_TICKS = 40L;

    private static int counter;
    private static int dbgSent;

    private PhaseReporter() {
    }

    /** 客户端 tick 调一次（END_CLIENT_TICK）。 */
    public static void tick(Level level) {
        try {
            if (level == null || !level.isClientSide) return;
            if (++counter < PERIOD_TICKS) return;
            counter = 0;

            long now = level.getGameTime();
            if (!TrafficPulseSignals.available(now)) return;      // 没装车流 / 车流没跑：不发包

            TrafficPulseSignals.forEachActive(now, MAX_AGE_TICKS, (x, z, at) -> {
                for (int a = 0; a < 2; a++) {
                    boolean ns = a == 0;
                    int color = TrafficPulseSignals.signalAt(x, z, ns, now);
                    if (color < 0) continue;                       // 该路口没有这条轴
                    PhaseReportNet.send(x, z, ns, color, now);
                    if (dbgSent < 3) {
                        dbgSent++;
                        Lupai.LOG.info("[lupai] 相位上报: 路口(" + Math.round(x) + "," + Math.round(z)
                                + ") 轴=" + (ns ? "南北" : "东西") + " 色=" + color + " tick=" + now);
                    }
                }
            });
        } catch (Throwable t) {
            // 上报失败绝不影响客户端
            if (dbgSent >= 0) {
                dbgSent = -1;
                Lupai.LOG.warn("[lupai] 相位上报失败（只打一次）", t);
            }
        }
    }

    /** 退世界时清掉节流计数与日志闸门。 */
    public static void reset() {
        counter = 0;
        dbgSent = 0;
    }
}
