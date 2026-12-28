package com.hzy.lupai.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
  * 本模组的可配置项。
  * <p>
  * 注册类型是 ModConfig.Type.CLIENT（见 Lupai.java）：专用服务器上这份 toml
  * 根本不会被读，直接 .get() 会抛异常。所以所有取值都必须走本类下面那几个
  * mtrXxx() 静态兜底方法 —— 异常时退回代码里的默认值，绝不能把异常漏给列车逻辑。
 */
public final class LupaiConfig {

    /** 红绿灯的相位从哪儿来。 */
    public enum SignalSource {
        /** 装了黑山车流就用它的放行相位，没装就用本模组的四相位（推荐）。 */
        AUTO,
        /** 始终用本模组的四相位：南北直行 → 南北左转 → 东西直行 → 东西左转。 */
        VANILLA,
        /** 强制跟随黑山车流；没装车流时退回四相位。 */
        TRAFFIC_PULSE
    }

    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.EnumValue<SignalSource> SIGNAL_SOURCE;
    public static final ForgeConfigSpec.BooleanValue MTR_ENABLE;
    /** @deprecated 旧版「以灯杆为圆心 40 格」的判据，2026-12-13 起不再参与判定，只为兼容旧 toml 保留。 */
    @Deprecated
    public static final ForgeConfigSpec.DoubleValue MTR_RADIUS;
    public static final ForgeConfigSpec.BooleanValue MTR_PRECISE;
    public static final ForgeConfigSpec.DoubleValue MTR_PERP;
    public static final ForgeConfigSpec.DoubleValue MTR_LOOKAHEAD;
    public static final ForgeConfigSpec.DoubleValue MTR_BRAKE_TICKS;
    public static final ForgeConfigSpec.IntValue MTR_HOLD_TIMEOUT;
    public static final ForgeConfigSpec.DoubleValue MTR_MAX_DY;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("红绿灯相位来源")
                .push("signal");
        SIGNAL_SOURCE = b
                .comment("AUTO = 检测到黑山车流就跟随它的放行相位，否则用本模组四相位；",
                        "VANILLA = 始终用本模组四相位（72 秒：南北直行 20 → 黄 3 → 南北左转 10 → 黄 3 → 东西…）；",
                        "TRAFFIC_PULSE = 强制跟随黑山车流（未安装时自动退回四相位）。",
                        "注意：黑山车流是两轴轮转、按排队压力重分配绿灯，和本模组四相位完全不同；",
                        "选 AUTO/TRAFFIC_PULSE 时，灯的颜色会以车流的放行为准，视觉与车辆行为才一致。")
                .defineEnum("source", SignalSource.AUTO);
        b.pop();

        b.comment("MTR 列车拦截")
                .push("mtr");
        MTR_ENABLE = b
                .comment("红灯时让 MTR 列车在路口前停车。",
                        "只在装了 MTR 时生效；没装时这一项无作用。")
                .define("enable", true);
        MTR_RADIUS = b
                .comment("【已废弃，不再参与判定】旧版是「轨道段中点到灯杆 40 格内就算这个路口」，",
                        "这就是「车在离道口四十格就停住」的元凶。保留这个键只是为了让旧 toml 不报错。")
                .defineInRange("radius", 40.0, 4.0, 200.0);
        MTR_PRECISE = b
                .comment("道路信号限速；关闭则只保留 MTR 原生停车和闭塞，不再切回旧硬停。")
                .define("precise_stop", true);
        MTR_PERP = b
                .comment("灯杆离轨道中心线多远还算「这条线的停止线」（格，水平垂距）。",
                        "道口的灯杆一般立在路角，离轨道中心 6~14 格；默认 14。",
                        "放太大会把隔壁平行线路的灯也算进来，放太小会漏掉立得远的杆。")
                .defineInRange("stop_perp_tolerance", 14.0, 2.0, 40.0);
        MTR_LOOKAHEAD = b
                .comment("最短前视距离（格），高速时按制动距离扩展。")
                .defineInRange("stop_lookahead", 24.0, 4.0, 96.0);
        MTR_BRAKE_TICKS = b
                .comment("按 MTR 减速度计算停车速度时预留的反应时间（tick）。")
                .defineInRange("brake_ticks", 1.5, 1.05, 4.0);
        MTR_HOLD_TIMEOUT = b
                .comment("旧配置兼容，不再因超时放行红灯。")
                .defineInRange("hold_timeout_seconds", 20, 0, 600);
        MTR_MAX_DY = b
                .comment("轨道与灯杆的**高度差**上限（格），默认 3.0。",
                        "公交在地面（Y 与灯接近），轻轨常在高架上 —— XZ 完全重合时只能靠 Y 分开。",
                        "按轨道与停止线交点的实际高度判断。")
                .defineInRange("max_height_diff", 3.0, 0.5, 16.0);
        b.pop();
        SPEC = b.build();
    }

    private LupaiConfig() {
    }

    // 列车侧的兜底读取
    // 服务器上没有 lupai-client.toml ⇒ .get() 抛异常。所有列车逻辑一律走这层，
    // 取值失败就用代码默认值，绝不把异常抛给 MTR。
    // 必须带缓存：这些方法会被「每列车每 tick」调好几次，
    // 而 .get() 在配置没加载时是「抛异常」，每 tick 造几个异常足以把 tick 拖垮。

    private static volatile long snapAt = 0L;
    private static volatile boolean snapEnable = true;
    private static volatile boolean snapPrecise = true;
    private static volatile double snapPerp = 14.0;
    private static volatile double snapLook = 24.0;
    private static volatile double snapBrake = 1.5;
    private static volatile long snapHoldMs = 20_000L;
    private static volatile double snapMaxDy = 3.0;

    /** 最多每秒重读一次。读失败一律退回代码默认值。 */
    private static void refresh() {
        long now = System.currentTimeMillis();
        if (now - snapAt < 1000L) return;
        snapAt = now;
        boolean en = true, pr = true;
        double pe = 14.0, lo = 24.0, br = 1.5;
        long hold = 20_000L;
        double dy = 3.0;
        try {
            en = MTR_ENABLE.get();
            pr = MTR_PRECISE.get();
            pe = MTR_PERP.get();
            lo = MTR_LOOKAHEAD.get();
            br = MTR_BRAKE_TICKS.get();
            hold = Math.max(0, MTR_HOLD_TIMEOUT.get()) * 1000L;
            dy = MTR_MAX_DY.get();
        } catch (Throwable ignored) {
            // 配置没加载（专用服务器）—— 用上面的默认值
        }
        snapEnable = en;
        snapPrecise = pr;
        snapPerp = pe;
        snapLook = lo;
        snapBrake = br;
        snapHoldMs = hold;
        snapMaxDy = dy;
    }

    public static boolean mtrEnable() {
        refresh();
        return snapEnable;
    }

    public static boolean mtrPrecise() {
        refresh();
        return snapPrecise;
    }

    public static double mtrPerp() {
        refresh();
        return snapPerp;
    }

    public static double mtrLookahead() {
        refresh();
        return snapLook;
    }

    public static double mtrBrakeTicks() {
        refresh();
        return snapBrake;
    }

    public static double mtrMaxDy() {
        refresh();
        return snapMaxDy;
    }

    /** 返回毫秒；≤0 表示关闭兜底。 */
    public static long mtrHoldTimeoutMs() {
        refresh();
        return snapHoldMs;
    }
}
