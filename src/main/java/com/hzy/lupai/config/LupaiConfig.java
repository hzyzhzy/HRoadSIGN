package com.hzy.lupai.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * 本模组的可配置项。用 {@code ForgeConfigSpec.CLIENT}，
 * 所以在「模组」列表里点 lupai 的 Config 按钮就能直接改，不用手编 toml。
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
    public static final ForgeConfigSpec.DoubleValue MTR_RADIUS;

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
                        "做法是让 MTR 自己的信号检查（TrainServer.isRailBlocked）在红灯时返回「轨道阻塞」，",
                        "列车会用 MTR 原生的制动曲线停下，不改速度、不瞬移。",
                        "只在装了 MTR 时生效；没装时这一项无作用。")
                .define("enable", true);
        MTR_RADIUS = b
                .comment("轨道离灯杆多近才算「这个路口」（格，水平距离）。",
                        "取轨道段中点与灯杆的水平距离比较。道口一般 20~40 就够；",
                        "放太大会把隔壁平行线路的列车也拦下来。")
                .defineInRange("radius", 40.0, 4.0, 200.0);
        b.pop();
        SPEC = b.build();
    }

    private LupaiConfig() {
    }
}
