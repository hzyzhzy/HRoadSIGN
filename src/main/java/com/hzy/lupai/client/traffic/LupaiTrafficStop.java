package com.hzy.lupai.client.traffic;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.TrafficLightBlockEntity;
import com.hzy.lupai.client.TrafficLightLodRenderer;
import net.minecraft.client.Minecraft;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * 让 TrafficPulse 的车停在红灯前。
 * <p>
 * 只做两件事：
 * <ol>
 *   <li>把它的 {@code Vehicles} 回调包一层（动态代理），拦到每辆车的坐标；</li>
 *   <li>判断这辆车是不是正驶向一个红灯路口、还没过停止线 —— 是就把坐标推回停止线。</li>
 * </ol>
 * <b>停止线直接用灯杆所在的横截线</b>：真实路口里停止线和对面那根信号灯杆基本在一条线上，
 * 所以不用算车道几何，只看车相对灯杆的距离和行驶方向就够了。
 * <p>
 * 灯色不读方块实体：远景车流离玩家几百米，那片区块根本没加载。用世界时间直接算相位，
 * 和 {@code TrafficLightBlockEntity.activeColorFor} 完全同一套公式。
 */
public final class LupaiTrafficStop {

    private LupaiTrafficStop() {
    }

    /** 车辆等待时的停靠距离（格）：车头离灯杆横截线留这么远 */
    private static final double STOP_BACK = 4.0;
    /** 只处理这个半径内的灯杆（格） */
    private static final double SEARCH_RADIUS = 64.0;

    /** 记录上次报错，避免刷屏 */
    private static String lastError = "";
    private static boolean installedLogged = false;

    // ------------------------------------------------------------------ 回调包装

    /**
     * 用动态代理包一层 Vehicles 回调。
     * <p>
     * 拿不到接口 / 代理失败时<b>原样返回</b>，绝不能把车流搞崩。
     */
    public static Object wrap(Object original) {
        if (original == null) return null;
        try {
            Class<?> iface = Class.forName("heishan.traffic.TrafficNetwork$Vehicles");
            Object proxy = Proxy.newProxyInstance(
                    iface.getClassLoader(),
                    new Class<?>[]{iface},
                    new Handler(original));
            if (!installedLogged) {
                installedLogged = true;
                Lupai.LOG.info("[lupai] 已接入 TrafficPulse 车流：红绿灯会让车停下");
            }
            return proxy;
        } catch (Throwable t) {
            String msg = t.getClass().getSimpleName() + ": " + t.getMessage();
            if (!msg.equals(lastError)) {
                lastError = msg;
                Lupai.LOG.warn("[lupai] 包装 TrafficPulse 回调失败（车流保持原样）: {}", msg);
            }
            return original;
        }
    }

    private record Handler(Object original) implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (args != null && args.length >= 5 && "car".equals(method.getName())) {
                try {
                    double x = ((Number) args[0]).doubleValue();
                    double y = ((Number) args[1]).doubleValue();
                    double z = ((Number) args[2]).doubleValue();
                    double fx = ((Number) args[3]).doubleValue();
                    double fz = ((Number) args[4]).doubleValue();
                    double[] p = adjust(x, y, z, fx, fz);
                    if (p != null) {
                        args[0] = p[0];
                        args[2] = p[2];
                    }
                } catch (Throwable ignored) {
                    // 单个车辆算错就让它原样走，不影响其它车
                }
            }
            return method.invoke(original, args);
        }
    }

    // ------------------------------------------------------------------ 停止判定

    /**
     * 车要停就返回调整后的坐标，不用停就返回 null。
     *
     * @param fx/fz 行驶方向单位向量
     */
    private static double[] adjust(double x, double y, double z, double fx, double fz) {
        if (TrafficLightLodRenderer.size() == 0) return null;
        var lv = Minecraft.getInstance().level;
        if (lv == null) return null;

        boolean carNorthSouth = Math.abs(fz) >= Math.abs(fx);
        double bestD2 = Double.MAX_VALUE;
        double[] best = null;

        for (TrafficLightLodRenderer.Entry e : TrafficLightLodRenderer.all()) {
            int facing = e.facing() & 3;
            // 横杆沿 X（facing 0/2）的灯管南北向车流；沿 Z（facing 1/3）管东西向
            boolean lightNorthSouth = (facing == 0 || facing == 2);
            if (lightNorthSouth != carNorthSouth) continue;

            double lx = e.x() + 0.5, lz = e.z() + 0.5;
            double dx = x - lx, dz = z - lz;
            double d2 = dx * dx + dz * dz;
            if (d2 > SEARCH_RADIUS * SEARCH_RADIUS) continue;

            // ahead = 车到灯杆在【行驶方向】上的投影距离：>0 表示灯杆还在前方（车没过线）
            double ahead = -(dx * fx + dz * fz);
            if (ahead <= 0) continue;          // 已经越过停止线，放它走
            if (ahead > STOP_BACK) continue;   // 离停止线还有距离，正常行驶
            if (!isRed(lv.getGameTime(), lightNorthSouth)) continue;

            // 红灯：把车沿行驶方向压回停止线。因为只在 ahead≤STOP_BACK 时才动，
            // 每帧最多回退一点点，视线上就是「停住」，不会从远处瞬移过来。
            double back = STOP_BACK - ahead;
            if (d2 < bestD2) {
                bestD2 = d2;
                best = new double[]{x - fx * back, y, z - fz * back};
                lastStopMillis = System.currentTimeMillis();
                if (++stopCount % 200 == 0) {
                    Lupai.LOG.info("[lupai] 红灯拦下车流 {} 辆次（最近一次 at {},{}, ahead={}）",
                            stopCount, String.format("%.1f", x), String.format("%.1f", z),
                            String.format("%.2f", ahead));
                }
            }
        }
        return best;
    }

    /** 累计拦停次数，用于确认接入是否真的生效 */
    private static long stopCount = 0;
    private static long lastStopMillis = 0;

    /**
     * 该方向当前是不是红/黄（不能通行）。
     * <p>
     * 和 {@code TrafficLightBlockEntity.activeColorFor} 同一套四相位公式，
     * 只按「直行灯」判定 —— 远景车流不区分左转车。
     */
    private static boolean isRed(long gameTime, boolean northSouth) {
        long cycle = TrafficLightBlockEntity.CYCLE_SECONDS;
        long sec = Math.floorMod(gameTime / 20L, cycle);
        long tg = TrafficLightBlockEntity.THROUGH_GREEN;
        long lg = TrafficLightBlockEntity.LEFT_GREEN;
        long y = TrafficLightBlockEntity.YELLOW_SECONDS;

        long nsThroughStart = 0, nsThroughEnd = nsThroughStart + tg;
        long nsLeftStart = nsThroughEnd + y, nsLeftEnd = nsLeftStart + lg;
        long ewThroughStart = nsLeftEnd + y, ewThroughEnd = ewThroughStart + tg;

        long greenStart = northSouth ? nsThroughStart : ewThroughStart;
        long greenEnd = northSouth ? nsThroughEnd : ewThroughEnd;
        // 绿灯区间可通行，其余（黄灯 + 红灯）都算不能走
        return !(sec >= greenStart && sec < greenEnd);
    }

    // ------------------------------------------------------------------ 渲染驱动

    private static Method hookBeginFrame;
    private static Method hookAfterComposite;
    private static boolean hookResolved;

    /**
     * 解析 TrafficPulse 的两个 public static 渲染入口。
     * <p>
     * 用反射而不是直接引用，是为了「没装 TrafficPulse 时这个类也能加载」——
     * 否则 {@code LevelRendererTrafficMixin} 一被应用就会 NoClassDefFoundError。
     */
    private static void resolveHooks() {
        if (hookResolved) return;
        hookResolved = true;
        try {
            Class<?> c = Class.forName("heishan.traffic.TrafficClient", false,
                    LupaiTrafficStop.class.getClassLoader());
            hookBeginFrame = c.getMethod("beginWorldFrame",
                    org.joml.Matrix4f.class, org.joml.Matrix4f.class);
            hookAfterComposite = c.getMethod("drawAfterWorldComposite");
            Lupai.LOG.info("[lupai] TrafficPulse 渲染入口已接管：beginWorldFrame / drawAfterWorldComposite");
        } catch (Throwable t) {
            hookBeginFrame = null;
            hookAfterComposite = null;
            Lupai.LOG.info("[lupai] 无 TrafficPulse，车流渲染钩子空转（{}）", t.getClass().getSimpleName());
        }
    }

    /** 每帧开始：把当前姿态矩阵与投影矩阵递给它（原来是 DH 的 WorldFrameMixin 干的活） */
    public static void beginFrame(org.joml.Matrix4f poseMatrix, org.joml.Matrix4f projection) {
        resolveHooks();
        if (hookBeginFrame == null) return;
        try {
            hookBeginFrame.invoke(null, poseMatrix, projection);
        } catch (Throwable ignored) {
        }
    }

    /** 世界画完之后：让它把车画上去（原来是 DH 的 WorldCompositeMixin 干的活） */
    public static void afterComposite() {
        resolveHooks();
        if (hookAfterComposite == null) return;
        try {
            hookAfterComposite.invoke(null);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ 灯杆快照桥

    private static Field fLights;
    private static Field fCount;
    private static Field fTime;
    private static Field fAttached;
    private static Field fCycle;
    private static Field fThrough;
    private static Field fLeft;
    private static Field fYellow;
    private static boolean bridgeResolved;
    private static boolean bridgeOk;
    private static double[] lightBuffer = new double[64];

    /**
     * 解析远景车流 jar 里的 {@code heishan.traffic.LupaiBridge}。
     * <p>
     * 那个类<b>在别人的 jar 里</b>（包私有类型的可见性决定的，见 LupaiBridge 的注释），
     * 所以只能反射；字段全是 {@code public static volatile}，直接 set 即可。
     */
    private static void resolveBridge() {
        if (bridgeResolved) return;
        bridgeResolved = true;
        try {
            Class<?> c = Class.forName("heishan.traffic.LupaiBridge", true,
                    LupaiTrafficStop.class.getClassLoader());
            fLights = c.getField("lights");
            fCount = c.getField("lightCount");
            fTime = c.getField("gameTime");
            fAttached = c.getField("attached");
            fCycle = c.getField("cycleSeconds");
            fThrough = c.getField("throughGreen");
            fLeft = c.getField("leftGreen");
            fYellow = c.getField("yellowSeconds");
            fCycle.setInt(null, TrafficLightBlockEntity.CYCLE_SECONDS);
            fThrough.setInt(null, TrafficLightBlockEntity.THROUGH_GREEN);
            fLeft.setInt(null, TrafficLightBlockEntity.LEFT_GREEN);
            fYellow.setInt(null, TrafficLightBlockEntity.YELLOW_SECONDS);
            bridgeOk = true;
            Lupai.LOG.info("[lupai] 已把信号灯数据桥接到远景车流：红灯时会拦车");
        } catch (Throwable t) {
            bridgeOk = false;
            Lupai.LOG.info("[lupai] 未找到远景车流的桥接类（{}），车流不做拦截", t.getClass().getSimpleName());
        }
    }

    /**
     * 每帧把「灯杆位置 + 当前时间」推给远景车流。
     * <p>
     * 只推位置和朝向，相位公式两边各算各的（参数从这边同步过去，不会写歪）。
     */
    public static void pushBridge() {
        resolveBridge();
        if (!bridgeOk) return;
        try {
            var level = Minecraft.getInstance().level;
            if (level == null) return;

            var entries = TrafficLightLodRenderer.all();
            int n = entries.size();
            if (n * 4 > lightBuffer.length) {
                lightBuffer = new double[Math.max(64, n * 8)];
            }
            int i = 0;
            for (TrafficLightLodRenderer.Entry e : entries) {
                lightBuffer[i++] = e.x();
                lightBuffer[i++] = e.z();
                lightBuffer[i++] = e.facing() & 3;
                lightBuffer[i++] = 0.0;
            }
            fLights.set(null, lightBuffer);
            fCount.setInt(null, n);
            fTime.setLong(null, level.getGameTime());
            if (!fAttached.getBoolean(null)) {
                fAttached.setBoolean(null, true);
            }
            // 诊断：前几帧 + 灯数变化时打一行，能看出桥到底通不通
            if (debugFrames < 3 || n != debugLastCount) {
                debugFrames++;
                debugLastCount = n;
                Lupai.LOG.info("[lupai] 车流桥推送：灯杆 {} 根, gameTime={}, attached={}",
                        n, level.getGameTime(), fAttached.getBoolean(null));
            }
        } catch (Throwable t) {
            if (!debugErrLogged) {
                debugErrLogged = true;
                Lupai.LOG.warn("[lupai] 车流桥推送失败: {}", t.toString());
            }
        }
    }

    private static int debugFrames = 0;
    private static int debugLastCount = -1;
    private static boolean debugErrLogged = false;
}
