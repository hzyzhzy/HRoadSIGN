package heishan.traffic;

/**
 * 红灯拦车的实际判断，跑在远景车流自己的包里。
 * <p>
 * 看到 {@link LupaiBridge} 就知道分工：灯杆快照由 lupai 写，这里只负责「这辆车该不该停」。
 * 因为是同一个 mod、同一个包，{@code TrafficNetwork.Vehicles} 可以直接实现，
 * 不需要动态代理，也没有任何跨模块的可见性问题。
 */
public final class LupaiStopFilter {

    /** 车头离灯杆横截线留的距离（格） */
    private static final double STOP_BACK = 4.0;
    /** 只处理这个半径内的灯杆（格） */
    private static final double SEARCH_RADIUS = 64.0;

    private LupaiStopFilter() {
    }

    /**
     * 车流生成入口的替身。
     * <p>
     * {@code WorldVehicleRenderer.draw()} 里原来那句
     * {@code network.vehicles(time, center, r1, r2, callback)} 会被字节码补丁改成调用这里 ——
     * 指令从 {@code INVOKEINTERFACE} 换成 {@code INVOKESTATIC}，
     * 栈上的 receiver 正好落成本方法的第一个参数，所以栈完全不用动。
     */
    public static void vehicles(TrafficNetwork network, double time, TrafficNetwork.Point center,
                                double r1, double r2, TrafficNetwork.Vehicles callback) {
        network.vehicles(time, center, r1, r2, wrap(callback));
    }

    /**
     * 把真实回调包一层；任何一个环节出错都原样放行，绝不让车流消失。
     */
    public static TrafficNetwork.Vehicles wrap(TrafficNetwork.Vehicles original) {
        if (original == null) return null;
        try {
            if (!LupaiBridge.attached) return original;
            if (LupaiBridge.lightCount <= 0) return original;
            if (original instanceof Filter) return original;
            return new Filter(original);
        } catch (Throwable t) {
            return original;
        }
    }

    /** 逐车过一遍：红灯且已到停止线就压回去 */
    private static final class Filter implements TrafficNetwork.Vehicles {
        private final TrafficNetwork.Vehicles inner;

        Filter(TrafficNetwork.Vehicles inner) {
            this.inner = inner;
        }

        @Override
        public void car(double x, double y, double z, double forwardX, double forwardZ,
                        double slope, double distance, float strength, TrafficVehicle vehicle, boolean warm) {
            try {
                double[] moved = adjust(x, y, z, forwardX, forwardZ);
                if (moved != null) {
                    x = moved[0];
                    z = moved[1];
                }
            } catch (Throwable ignored) {
            }
            inner.car(x, y, z, forwardX, forwardZ, slope, distance, strength, vehicle, warm);
        }
    }

    /**
     * 该停就返回调整后的 {x, z}，不用停就返回 null。
     * <p>
     * 只会把「已经走到停止线附近」的车往回压一点（每帧最多几十分之一格），
     * 远处车不会瞬移；车停在 {@code STOP_BACK} 这条线上。
     */
    private static double[] adjust(double x, double y, double z, double fx, double fz) {
        double[] table = LupaiBridge.lights;
        int n = LupaiBridge.lightCount;
        if (table == null || n <= 0) return null;

        boolean carNorthSouth = Math.abs(fz) >= Math.abs(fx);
        long time = LupaiBridge.gameTime;

        double bestD2 = Double.MAX_VALUE;
        double[] best = null;

        for (int i = 0; i < n; i++) {
            int base = i * LupaiBridge.STRIDE;
            if (base + 2 >= table.length) break;
            double lx = table[base] + 0.5;
            double lz = table[base + 1] + 0.5;
            int facing = ((int) table[base + 2]) & 3;

            // 横杆沿 X（facing 0/2）的灯管南北向；沿 Z（facing 1/3）管东西向
            boolean lightNorthSouth = (facing == 0 || facing == 2);
            if (lightNorthSouth != carNorthSouth) continue;

            double dx = x - lx, dz = z - lz;
            double d2 = dx * dx + dz * dz;
            if (d2 > SEARCH_RADIUS * SEARCH_RADIUS) continue;

            // 灯杆在行驶方向上的前进距离：>0 表示还没过线
            double ahead = -(dx * fx + dz * fz);
            if (ahead <= 0) continue;          // 已经过线，放行
            if (ahead > STOP_BACK) continue;   // 还没到停止线，正常开
            if (!isRed(time, lightNorthSouth)) continue;

            if (d2 < bestD2) {
                bestD2 = d2;
                double back = STOP_BACK - ahead;
                best = new double[]{x - fx * back, z - fz * back};
            }
        }
        return best;
    }

    /**
     * 这个方向现在是不是红/黄。四相位，和 lupai 的 {@code TrafficLightBlockEntity.activeColorFor}
     * 同一套：南北直行 → 南北左转 → 东西直行 → 东西左转，每段之间插黄灯。
     */
    private static boolean isRed(long gameTime, boolean northSouth) {
        int cycle = LupaiBridge.cycleSeconds;
        if (cycle <= 0) return false;
        long sec = Math.floorMod(gameTime / 20L, (long) cycle);

        long tg = LupaiBridge.throughGreen;
        long lg = LupaiBridge.leftGreen;
        long y = LupaiBridge.yellowSeconds;

        long nsThroughStart = 0, nsThroughEnd = nsThroughStart + tg;
        long nsLeftStart = nsThroughEnd + y, nsLeftEnd = nsLeftStart + lg;
        long ewThroughStart = nsLeftEnd + y, ewThroughEnd = ewThroughStart + tg;

        long greenStart = northSouth ? nsThroughStart : ewThroughStart;
        long greenEnd = northSouth ? nsThroughEnd : ewThroughEnd;
        return !(sec >= greenStart && sec < greenEnd);
    }
}
