package com.hzy.lupai.debug;

/**
 * 基准用的渲染耗时统计（只在 {@code -Dlupai.bench=true} 时累加，正常游玩零开销）。
 * <p>
 * 帧率会被垂直同步和光影压成固定档位，看不出我们这套模型真实吃多少 CPU；
 * 这里直接量 BER 渲染函数的墙钟时间，才是「渲染方式优化」的有效指标。
 */
public final class BenchStats {

    public static long renderNs;
    public static int renderCalls;
    /** 分段的墙钟时间，用来定位到底哪一段慢 */
    public static long poleNs;
    public static long bodyNs;
    public static long lampNs;
    public static long rectNs;
    public static long vboDraws;
    public static long vboSize;
    public static long flushCalls;

    private BenchStats() {
    }

    public static void reset() {
        renderNs = 0;
        renderCalls = 0;
        poleNs = 0;
        bodyNs = 0;
        lampNs = 0;
        rectNs = 0;
        vboDraws = 0;
        vboSize = 0;
        flushCalls = 0;
    }
}
