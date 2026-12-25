package com.hzy.lupai.mtr;

import mtr.path.PathData;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
  * 列车侧「停止线」几何。这里可以出现 mtr.* 类型 —— 只有 mixin 会碰它，
  * 而 mixin 只在装了 MTR 时才存在。
  * <p>
  * 两种口径（互斥，由 mtr.precise_stop 选）：
  * <ul>
  * <li>{@link #stopProgressAhead} —— 精停。注入 mtr.data.Train#simulateTrain，
  * 沿 path 逐段把灯杆投影到轨道上，得到「停止线在弧长坐标上的位置」，再由调用方限速/夹位。</li>
  * <li>{@link #blockAhead} —— 老口径（TrainServer#isRailBlocked）。那个方法拿到的
  * index 天生是「车头前方一个 spacing」的段，所以只能做到「停在那段之前」，
  * 精度受铺轨节点间距限制。它现在只在 precise_stop=false 时启用。</li>
  * </ul>
  * 共同点：都不再用「灯杆为圆心的大圆」。旧版 radius=40 是「车离道口四十格就停」的元凶；
  * 现在改成「灯到轨道中心线的垂距」+「沿轨道方向的区间」，方向判掉「车过了道口还被拦」，
  * 垂距判掉「隔壁平行线路的灯」。
 */
public final class MtrStopLine {

    /** 每线程一块复用缓冲，避免每 tick 每列车都 new 一个 ArrayList。 */
    private static final ThreadLocal<ArrayList<BlockPos>> SCRATCH =
            ThreadLocal.withInitial(ArrayList::new);
    private static final ThreadLocal<ArrayList<Integer>> FACINGS =
            ThreadLocal.withInitial(ArrayList::new);

    private MtrStopLine() {
    }

    // 精停

    /**
      * 沿 path 从 railProgress 往前走，找最近的「红灯停止线」。
      *
      * @param perpTol   灯杆到轨道中心线的水平垂距上限（格）
      * @param lookahead 沿轨道往前看多远（格）
      * @param trainKey  这列车的身份对象（做「一条停止线同时只停一辆车」和超时兜底的键）
      * @param timeoutMs 连续被拦多久就放行一次；≤0 关掉兜底
      * @return 停止线在 distances 那套弧长坐标上的位置；没有则 {@link Double#NaN}
     */
    public static double stopProgressAhead(List<PathData> path, List<Double> distances,
                                           double railProgress, double perpTol, double lookahead,
                                           double maxDy, Object trainKey, long timeoutMs) {
        try {
            MtrSignalRegistry.noteStopCall();
            if (path == null || distances == null) return Double.NaN;
            int n = Math.min(path.size(), distances.size());
            if (n < 2 || railProgress < 0) return Double.NaN;
            if (MtrSignalRegistry.size() == 0) {
                MtrSignalRegistry.noteStopNoLight();
                MtrSignalRegistry.clearHold(trainKey);
                return Double.NaN;
            }
            if (MtrSignalRegistry.holdTimedOut(trainKey, timeoutMs)) {
                // 兜底：已经连拦太久，这一 tick 放行
                MtrSignalRegistry.noteStopTimeout();
                return Double.NaN;
            }

            int i0 = indexAt(distances, railProgress, n);
            if (i0 < 0) return Double.NaN;

            // 第一遍：把 lookahead 窗口内的轨道包围盒算出来（只读 path，不碰灯表）
            double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
            for (int j = i0; j < n; j++) {
                double s0 = distances.get(j);
                if (s0 - railProgress > lookahead) break;
                PathData pd = path.get(j);
                if (pd == null) continue;
                BlockPos a = pd.startingPos;
                BlockPos b = endingPos(pd);
                if (a == null) continue;
                double ax = a.getX() + 0.5, az = a.getZ() + 0.5;
                double bx = b == null ? ax : b.getX() + 0.5;
                double bz = b == null ? az : b.getZ() + 0.5;
                if (ax < minX) minX = ax;
                if (bx < minX) minX = bx;
                if (ax > maxX) maxX = ax;
                if (bx > maxX) maxX = bx;
                if (az < minZ) minZ = az;
                if (bz < minZ) minZ = bz;
                if (az > maxZ) maxZ = az;
                if (bz > maxZ) maxZ = bz;
            }
            if (minX > maxX) {
                MtrSignalRegistry.clearHold(trainKey);
                return Double.NaN;
            }

            ArrayList<BlockPos> lights = SCRATCH.get();
            lights.clear();
            ArrayList<Integer> facings = FACINGS.get();
            facings.clear();
            int found = MtrSignalRegistry.redLightsIn(
                    minX - perpTol, minZ - perpTol, maxX + perpTol, maxZ + perpTol, lights, facings);
            if (found == 0) {
                MtrSignalRegistry.noteStopNoLight();
                MtrSignalRegistry.clearHold(trainKey);
                return Double.NaN;
            }

            // 第二遍：逐段把「与行车方向相反的红绿灯」投影到轨道上（它们正好在停止线位置），取最近的在车头之前的那个点；
            // 找不到朝向匹配的灯时退一步用全部红灯，避免漏拦。
            double bestP = Double.NaN;
            long bestKey = 0L;
            for (int pass = 0; pass < 2 && Double.isNaN(bestP); pass++) {
                boolean useFacing = pass == 0;
                for (int j = i0; j < n; j++) {
                    double s0 = distances.get(j);
                    if (s0 - railProgress > lookahead) break;
                    PathData pd = path.get(j);
                    if (pd == null) continue;
                    BlockPos a = pd.startingPos;
                    if (a == null) continue;
                    BlockPos b = endingPos(pd);
                    double ax = a.getX() + 0.5, az = a.getZ() + 0.5;
                    double bx = b == null ? ax : b.getX() + 0.5;
                    double bz = b == null ? az : b.getZ() + 0.5;
                    double ddx = bx - ax, ddz = bz - az;
                    double len2 = ddx * ddx + ddz * ddz;
                    double segLen = (j + 1 < n) ? distances.get(j + 1) - s0 : 0.0;
                    if (!(segLen > 0.0)) segLen = Math.sqrt(len2);
                    if (!(segLen >= 0.0)) segLen = 0.0;

                    // 停止线 = 行车方向反向那根灯杆（facing = 行进方向 + 2）
                    int opp = -1;
                    if (Math.abs(ddx) > 1.0e-9 || Math.abs(ddz) > 1.0e-9) {
                        int dir = Math.abs(ddx) >= Math.abs(ddz) ? (ddx > 0 ? 1 : 3) : (ddz > 0 ? 2 : 0);
                        opp = (dir + 2) & 3;
                    }

                    for (int k = 0; k < lights.size(); k++) {
                        if (useFacing && opp >= 0 && (facings.get(k) & 3) != opp) continue;
                        BlockPos lp = lights.get(k);
                        double lx = lp.getX() + 0.5, lz = lp.getZ() + 0.5;
                        double t;
                        if (len2 < 1.0e-6) {
                            t = 0.0;
                        } else {
                            t = ((lx - ax) * ddx + (lz - az) * ddz) / len2;
                            if (t < 0.0) t = 0.0;
                            else if (t > 1.0) t = 1.0;
                        }
                        double px = ax + ddx * t, pz = az + ddz * t;
                        double ex = lx - px, ez = lz - pz;
                        if (ex * ex + ez * ez > perpTol * perpTol) continue;
                        double segMidY = (a.getY() + (b == null ? a.getY() : b.getY())) * 0.5;
                        if (Math.abs(lp.getY() - segMidY) > maxDy) {
                            MtrSignalRegistry.noteHeightSkip();
                            continue;
                        }

                        double cand = s0 + segLen * t;
                        if (cand < railProgress - 0.3) continue;
                        if (Double.isNaN(bestP) || cand < bestP) {
                            bestP = cand;
                            bestKey = lp.asLong();
                        }
                    }
                    if (!Double.isNaN(bestP)) break;
                }
            }
            if (Double.isNaN(bestP)) {
                MtrSignalRegistry.noteStopNoGeom();
                MtrSignalRegistry.clearHold(trainKey);
                return Double.NaN;
            }
            if (!MtrSignalRegistry.claimStop(bestKey, trainKey, railProgress)) {
                // 这条停止线已经被更靠前的那列车占了 —— 交给 MTR 自己的闭塞去保车距
                MtrSignalRegistry.noteStopClaimRejected();
                MtrSignalRegistry.clearHold(trainKey);
                return Double.NaN;
            }
            MtrSignalRegistry.touchHold(trainKey);
            MtrSignalRegistry.noteStopFound();
            return bestP;
        } catch (Throwable ignored) {
            // 结构变了就安静放行，绝不影响列车本身
            return Double.NaN;
        }
    }

    // 老口径（isRailBlocked）

    /**
      * TrainServer#isRailBlocked(int) 的口径：给定「车头前方一个 spacing」那一段轨道的
      * 起终点，判断该不该在这里硬停。
      * <p>
      * index 天生早一个 spacing，所以这里做不到精确；它的作用只是 precise_stop=false 时的兜底。
     */
    public static boolean blockAhead(BlockPos from, BlockPos to, double perpTol, double lead,
                                     double maxDy, Object trainKey, long timeoutMs) {
        try {
            if (from == null) return false;
            if (MtrSignalRegistry.size() == 0) {
                MtrSignalRegistry.clearHold(trainKey);
                return false;
            }
            if (MtrSignalRegistry.holdTimedOut(trainKey, timeoutMs)) return false;

            double fx = from.getX() + 0.5, fz = from.getZ() + 0.5;
            double tx = fx, tz = fz;
            if (to != null) {
                tx = to.getX() + 0.5;
                tz = to.getZ() + 0.5;
            }
            double ddx = tx - fx, ddz = tz - fz;
            double len = Math.sqrt(ddx * ddx + ddz * ddz);
            double ux = 0.0, uz = 0.0;
            if (len > 1.0e-6) {
                ux = ddx / len;
                uz = ddz / len;
            }

            double pad = perpTol + lead;
            ArrayList<BlockPos> lights = SCRATCH.get();
            lights.clear();
            int found = MtrSignalRegistry.redLightsIn(
                    Math.min(fx, tx) - pad, Math.min(fz, tz) - pad,
                    Math.max(fx, tx) + pad, Math.max(fz, tz) + pad, lights);
            if (found == 0) {
                MtrSignalRegistry.clearHold(trainKey);
                return false;
            }

            long bestKey = 0L;
            double bestAlong = Double.MAX_VALUE;
            boolean hit = false;
            for (int k = 0; k < lights.size(); k++) {
                BlockPos lp = lights.get(k);
                double vx = lp.getX() + 0.5 - fx;
                double vz = lp.getZ() + 0.5 - fz;
                double along;
                double perp;
                if (ux == 0.0 && uz == 0.0) {
                    // 段长为 0（单节点段）：没有方向可用，退化成距离判定
                    along = 0.0;
                    perp = Math.sqrt(vx * vx + vz * vz);
                } else {
                    along = vx * ux + vz * uz;
                    perp = Math.abs(vx * uz - vz * ux);
                }
                if (perp > perpTol) continue;
                // ② 高度差兜底：判断这段轨道是不是「这个路口的高度」
                double segMidY = (from.getY() + (to == null ? from.getY() : to.getY())) * 0.5;
                if (Math.abs(lp.getY() - segMidY) > maxDy) {
                    MtrSignalRegistry.noteHeightSkip();
                    continue;
                }
                if (along < -lead || along > lead) continue;
                double abs = Math.abs(along);
                if (!hit || abs < bestAlong) {
                    hit = true;
                    bestAlong = abs;
                    bestKey = lp.asLong();
                }
            }
            if (!hit) {
                MtrSignalRegistry.clearHold(trainKey);
                return false;
            }
            if (!MtrSignalRegistry.claimStop(bestKey, trainKey, -bestAlong)) {
                MtrSignalRegistry.clearHold(trainKey);
                return false;
            }
            MtrSignalRegistry.touchHold(trainKey);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // 小工具

    /** 最后一个满足 {@code distances[i] <= railProgress} 的 i；找不到返回 0。 */
    private static int indexAt(List<Double> distances, double railProgress, int n) {
        int lo = 0, hi = n - 1, ans = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            Double d = distances.get(mid);
            double v = d == null ? 0.0 : d;
            if (v <= railProgress) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }

    private static BlockPos endingPos(PathData pd) {
        try {
            return pd.getEndingPos();
        } catch (Throwable t) {
            return null;
        }
    }
}
