package heishan.traffic;

/**
 * lupai ⇄ TrafficPulse 的数据桥。
 * <p>
 * 这一类<b>打包进远景车流自己的 jar</b>，不打包进 lupai —— 因为 {@code TrafficNetwork.Vehicles}
 * 这类接口是包私有的，跨 mod 根本引不到（实测 JPMS 会直接拒绝：
 * {@code Modules heishan_traffic and lupai export package heishan.traffic}）。
 * <p>
 * 于是分工变成：
 * <ul>
 *   <li>lupai 每帧把灯杆快照写进这里的静态字段（反射，字段都是 public static volatile）；</li>
 *   <li>远景车流这边读快照做判断，自己一个 mod 内闭环，互不依赖。</li>
 * </ul>
 */
public final class LupaiBridge {

    /** 灯杆快照，每 {@link #STRIDE} 个 double 一根：x、z、facing、保留 */
    public static volatile double[] lights = new double[0];
    public static final int STRIDE = 4;

    /** 快照里有效灯杆数量 */
    public static volatile int lightCount;

    /** 当前世界时间（tick），用来算相位 */
    public static volatile long gameTime;

    /** 信号周期参数（秒），由 lupai 写入，避免两边常量写歪 */
    public static volatile int cycleSeconds = 72;
    public static volatile int throughGreen = 20;
    public static volatile int leftGreen = 10;
    public static volatile int yellowSeconds = 3;

    /** lupai 接上之后置 true；为 false 时这里完全不干预 */
    public static volatile boolean attached;

    private LupaiBridge() {
    }
}
