package com.hzy.lupai.client.traffic;

/**
 * 从黑山车流（TrafficPulse）读过来的路口放行相位。
 * <p>
 * <b>为什么不能只存「当前绿灯是哪条轴」</b>：它的
 * {@code TrafficLanes$Junction.signal(worldTick, axis)} 是<b>被动调用</b>的 ——
 * 只有车辆要过路口时才有人问「我能不能走」。路口没车就没人问，那个方法根本不跑，
 * 于是「当前相位」这份快照会过期。实测表现就是：灯退回本模组四相位（左转又有保护了）。
 * <p>
 * <b>所以改存「算相位所需的输入」</b>：{@code phases} + {@code offset} + {@code phaseEnds[]}
 * + 每个轴的进入方向。这些只在周期边界（{@code allocateGreen}）变化，
 * 拿一次就能自己按 {@code worldTick} 复算出任何时刻的颜色 —— 不管有没有车在跑。
 * <p>
 * 复刻的是 0.8.0 字节码里那几行（和 0.7.5 公开源码一致）：
 * <pre>
 *   duration = phases * 400;
 *   beat     = floorMod(worldTick + offset, duration);
 *   activeAxis 从 0 开始累加到 beat 落在的那一格;
 *   remaining = phaseEnds[activeAxis] - beat;
 *   绿 = remaining &gt; 100, 黄 = remaining &gt; 40, 否则红;
 *   不是 activeAxis 的轴一律红。
 * </pre>
 */
public final class TrafficPulseSignals {

    /** 槽位数量。一个路口 4 个方向 + 邻近几个路口，256 足够且冲突率很低。 */
    public static final int SLOTS = 256;

    /*
     * 槽内布局（每槽 STRIDE 个 double）：
     *   0  x
     *   1  z
     *   2  phases        轴数（0 = 该路口无红绿灯，常绿）
     *   3  offset        相位偏移（按路口坐标哈希，让各路口不同步）
     *   4..7   phaseEnds[0..3]   每个轴在本周期内的结束 tick
     *   8..15  轴方向 (fx, fz) × 4
     *   16 updatedAt     最近一次写入的 worldTick（0 表示空槽）
     */
    public static final int STRIDE = 17;

    /** 与 0.8.0 {@code TrafficLanes.PHASE_TICKS} 一致 */
    private static final int PHASE_TICKS = 400;
    /** 绿→黄 的分界：{@code AMBER_TICKS(60) + 40} */
    private static final int GREEN_CUTOFF = 100;
    /** 黄→红 的分界 */
    private static final int AMBER_CUTOFF = 40;

    private static final double[] DATA = new double[SLOTS * STRIDE];

    /** 最近一次写入的 tick，只用来判「这个模组还在不在跑」 */
    private static volatile long lastTick;

    private TrafficPulseSignals() {
    }

    /** 由 mixin 调用：写入/覆盖某个路口的相位输入。 */
    public static void put(double x, double z, int phases, int offset, int[] phaseEnds,
                           double[] axisFx, double[] axisFz, long worldTick) {
        int base = slotOf(x, z) * STRIDE;
        synchronized (DATA) {
            DATA[base] = x;
            DATA[base + 1] = z;
            DATA[base + 2] = phases;
            DATA[base + 3] = offset;
            for (int i = 0; i < 4; i++) {
                DATA[base + 4 + i] = phaseEnds != null && i < phaseEnds.length ? phaseEnds[i] : 0;
                DATA[base + 8 + i * 2] = axisFx != null && i < axisFx.length ? axisFx[i] : 0;
                DATA[base + 9 + i * 2] = axisFz != null && i < axisFz.length ? axisFz[i] : 0;
            }
            DATA[base + 16] = worldTick == 0 ? 1 : worldTick;
        }
        lastTick = worldTick;

        // 诊断：头两次写入把真实内容打出来，用来判断桥数据到底长什么样
        if (dbgPut < 2) {
            dbgPut++;
            StringBuilder sb = new StringBuilder();
            sb.append("[lupai] 车流桥写入 x=").append(Math.round(x)).append(" z=").append(Math.round(z))
                    .append(" phases=").append(phases).append(" offset=").append(offset)
                    .append(" ends=");
            if (phaseEnds == null) {
                sb.append("null");
            } else {
                for (int v : phaseEnds) sb.append(v).append(',');
            }
            sb.append(" 轴方向=");
            for (int i = 0; i < 4; i++) {
                double vx = axisFx != null && i < axisFx.length ? axisFx[i] : 0;
                double vz = axisFz != null && i < axisFz.length ? axisFz[i] : 0;
                if (vx != 0 || vz != 0) sb.append(i).append(":(").append(vx).append(',').append(vz).append(") ");
            }
            com.hzy.lupai.Lupai.LOG.info(sb.toString());
        }
    }

    private static int dbgPut = 0;
    private static long dbgResolveAt = 0;

    /** 车流模组是否在提供数据（最近 400 tick 内写过；相位可自己复算，所以窗口给得很宽） */
    public static boolean available(long worldTick) {
        long t = lastTick;
        return t > 0 && worldTick > 0 && worldTick - t < 400L;
    }

    /**
     * 按配置决定这盏灯该用什么颜色。
     *
     * @return 0=绿 1=黄 2=红；<b>-1 表示「本模组管不了，请用原版四相位」</b>
     */
    public static int resolve(double x, double z, boolean northSouth, long worldTick) {
        com.hzy.lupai.config.LupaiConfig.SignalSource src;
        try {
            src = com.hzy.lupai.config.LupaiConfig.SIGNAL_SOURCE.get();
        } catch (Throwable t) {
            return -1;      // 配置还没加载（启动早期），先用原版
        }
        if (src == com.hzy.lupai.config.LupaiConfig.SignalSource.VANILLA) return -1;
        if (!available(worldTick)) {
            dbgResolve("available=false lastTick=" + lastTick + " now=" + worldTick);
            return -1;   // 车流没在跑（没装 / 没启用 / 没路网），退回原版
        }
        int r = signalAt(x, z, northSouth, worldTick);
        if (r < 0) {
            dbgResolve("signalAt=-1 灯杆(" + Math.round(x) + "," + Math.round(z)
                    + ") 桥内路口数=" + size() + " ns=" + northSouth);
        }
        return r;
    }

    /** 失败原因限频打印：每 5 秒最多一条，避免刷屏 */
    private static void dbgResolve(String msg) {
        long now = System.currentTimeMillis();
        if (now - dbgResolveAt < 5000L) return;
        dbgResolveAt = now;
        com.hzy.lupai.Lupai.LOG.info("[lupai] 车流相位未采用：" + msg);
    }

    /**
     * 查某个灯杆位置对应的灯色。
     *
     * @param northSouth 灯面朝 ±Z（管南北向车流）传 true；朝 ±X 传 false
     * @return 0=绿 1=黄 2=红；找不到对应路口返回 -1
     */
    public static int signalAt(double x, double z, boolean northSouth, long worldTick) {
        if (lastTick <= 0) return -1;

        // 先按坐标哈希直查，不中就扫全表找最近的路口（哈希冲突时路口可能落在别处）
        int slot = slotOf(x, z);
        if (!usable(slot, x, z)) {
            slot = -1;
            double best = 48.0 * 48.0;      // 灯杆离路口不会太远
            synchronized (DATA) {
                for (int i = 0; i < SLOTS; i++) {
                    int b = i * STRIDE;
                    if (DATA[b + 16] <= 0) continue;
                    double dx = DATA[b] - x;
                    double dz = DATA[b + 1] - z;
                    double d2 = dx * dx + dz * dz;
                    if (d2 < best) {
                        best = d2;
                        slot = i;
                    }
                }
            }
        }
        return slot < 0 ? -1 : compute(slot, northSouth, worldTick);
    }

    private static boolean usable(int slot, double x, double z) {
        synchronized (DATA) {
            int b = slot * STRIDE;
            if (DATA[b + 16] <= 0) return false;
            double dx = DATA[b] - x;
            double dz = DATA[b + 1] - z;
            return dx * dx + dz * dz <= 48.0 * 48.0;
        }
    }

    /** 按导出的输入，复算此刻这条轴的颜色。 */
    private static int compute(int slot, boolean northSouth, long worldTick) {
        int b = slot * STRIDE;
        int phases, offset;
        int[] ends = new int[4];
        double[] fx = new double[4];
        double[] fz = new double[4];
        synchronized (DATA) {
            phases = (int) DATA[b + 2];
            offset = (int) DATA[b + 3];
            for (int i = 0; i < 4; i++) {
                ends[i] = (int) DATA[b + 4 + i];
                fx[i] = DATA[b + 8 + i * 2];
                fz[i] = DATA[b + 9 + i * 2];
            }
        }
        if (phases <= 0) return 0;      // 该路口没有红绿灯：常绿

        // 找与灯管轴线一致的轴：南北向车流的 |fz| 大，东西向的 |fx| 大
        int axis = -1;
        for (int i = 0; i < phases && i < 4; i++) {
            if (fx[i] == 0.0 && fz[i] == 0.0) continue;
            boolean axisNS = Math.abs(fz[i]) >= Math.abs(fx[i]);
            if (axisNS == northSouth) {
                axis = i;
                break;
            }
        }
        if (axis < 0) return -1;        // 这个路口没有这个方向的车道

        // 复刻它自己的那几行
        int duration = phases * PHASE_TICKS;
        int beat = (int) Math.floorMod(worldTick + (long) offset, (long) duration);
        int activeAxis = 0;
        while (activeAxis < phases - 1 && beat >= ends[activeAxis]) activeAxis++;
        int remaining = ends[activeAxis] - beat;
        int sig = remaining > GREEN_CUTOFF ? 0 : remaining > AMBER_CUTOFF ? 1 : 2;

        return axis == activeAxis ? sig : 2;    // 非放行轴一律红
    }

    /** 路口坐标 → 槽位。用整数哈希，坐标不变槽位就不变。 */
    private static int slotOf(double x, double z) {
        int h = (int) Math.floor(x) * 73856093 ^ (int) Math.floor(z) * 19349663;
        return Math.floorMod(h, SLOTS);
    }

    /** 诊断：把桥里最接近 (x,z) 的路口原样 dump 出来，用于排查「灯不跟车流」。 */
    public static String dump(double x, double z, boolean northSouth, long worldTick) {
        StringBuilder sb = new StringBuilder();
        sb.append("桥内有效路口=").append(size())
                .append("  lastTick=").append(lastTick)
                .append("  now=").append(worldTick)
                .append("  available=").append(available(worldTick));

        int slot = -1;
        double best = Double.MAX_VALUE;
        synchronized (DATA) {
            for (int i = 0; i < SLOTS; i++) {
                int b = i * STRIDE;
                if (DATA[b + 16] <= 0) continue;
                double dx = DATA[b] - x;
                double dz = DATA[b + 1] - z;
                double d2 = dx * dx + dz * dz;
                if (d2 < best) { best = d2; slot = i; }
            }
            if (slot < 0) {
                sb.append("  | 桥是空的（mixin 没写进来）");
                return sb.toString();
            }
            int b = slot * STRIDE;
            sb.append("  | 最近路口 (").append(Math.round(DATA[b])).append(',')
                    .append(Math.round(DATA[b + 1])).append(") 距离=")
                    .append(Math.round(Math.sqrt(best)))
                    .append(" phases=").append((int) DATA[b + 2])
                    .append(" offset=").append((int) DATA[b + 3])
                    .append(" ends=[");
            for (int i = 0; i < 4; i++) sb.append((int) DATA[b + 4 + i]).append(i < 3 ? "," : "");
            sb.append("] 轴方向=[");
            for (int i = 0; i < 4; i++) {
                double vx = DATA[b + 8 + i * 2];
                double vz = DATA[b + 9 + i * 2];
                if (vx != 0 || vz != 0) sb.append(i).append(":(").append(vx).append(',').append(vz).append(") ");
            }
            sb.append("]");
        }
        sb.append(" | 判定 ns=").append(northSouth).append(" -> 色=").append(signalAt(x, z, northSouth, worldTick));
        return sb.toString();
    }

    /** 供诊断：当前表里有多少个有效路口 */
    public static int size() {
        int n = 0;
        synchronized (DATA) {
            for (int i = 0; i < SLOTS; i++) {
                if (DATA[i * STRIDE + 16] > 0) n++;
            }
        }
        return n;
    }

    /** 首次写入时打一行，方便事后确认桥到底通不通。 */
    public static void logInstalledOnce() {
        if (logged) return;
        logged = true;
        com.hzy.lupai.Lupai.LOG.info("[lupai] 已接入黑山车流信号：红绿灯将跟随车流的放行相位");
    }

    /** TrafficPulse 类是否在运行时可用（装了车流模组）。 */
    public static boolean present() {
        try {
            Class.forName("heishan.traffic.TrafficLanes$Junction", false,
                    TrafficPulseSignals.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 遍历「最近还在更新」的路口，供客户端上报给服务端用。 */
    public interface SlotVisitor {
        void visit(double x, double z, long updatedAt);
    }

    /**
     * 把最近 {@code maxAgeTicks} 内更新过的路口交给 {@code v}。
     * <p>
     * 车流那张表是「有车要过路口才被动写入」的，所以按时间过滤天然就等于
     * 「只报确实有车在跑的路口」，不会把整座城市的路口每秒推一遍。
     *
     * @return 遍历到的路口数
     */
    public static int forEachActive(long worldTick, long maxAgeTicks, SlotVisitor v) {
        if (v == null) return 0;
        int n = 0;
        synchronized (DATA) {
            for (int i = 0; i < SLOTS; i++) {
                int b = i * STRIDE;
                long at = (long) DATA[b + 16];
                if (at <= 0) continue;
                if (at > worldTick || worldTick - at > maxAgeTicks) continue;
                v.visit(DATA[b], DATA[b + 1], at);
                n++;
            }
        }
        return n;
    }
    private static volatile boolean logged;
}
