package com.hzy.lupai.mtr;

import com.hzy.lupai.block.TrafficLightBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 服务端的红绿灯登记表 + 列车拦停用的三张运行时表。
 * <p>
 * <b>为什么不能复用客户端那张表</b>：MTR 的列车逻辑（{@code Train.simulateTrain} →
 * {@code isRailBlocked}）跑在<b>服务端线程</b>；而 {@code TrafficLightLodRenderer} 那套索引
 * 只在客户端有数据。单人存档两边同进程也能侥幸跑通，但专用服务器上服务端根本没有那些对象，
 * 所以这里另建一份：方块实体加载时登记、卸载时注销。
 * <p>
 * <b>本类刻意不引用任何 {@code mtr.*} 类型</b>：{@link TrafficLightBlockEntity#onLoad()} 会无条件
 * 调 {@link #register}，如果签名里出现 MTR 的类，没装 MTR 的整合包会在类加载阶段就炸。
 * 所有需要 MTR 类型的几何运算放在 {@link MtrStopLine}，那个类只有 mixin 会碰。
 * <p>
 * 灯色直接问 {@link TrafficLightBlockEntity#activeColorFor(int)} —— 它只用
 * {@code level.getGameTime()} 算相位，服务端同样成立；装了黑山车流时客户端会跟着车流走，
 * 服务端拿不到那份数据就会退回本模组四相位（这是有意的：列车不该按汽车车流的相位走）。
 */
public final class MtrSignalRegistry {

    /** 参与拦车的灯，CopyOnWriteArrayList：读多写少，且要被服务端线程安全遍历。 */
    private static final List<TrafficLightBlockEntity> LIGHTS = new CopyOnWriteArrayList<>();

    /** 每盏灯每 tick 的红/绿缓存：key = 灯，value = {gameTime, red?1:0}。 */
    private static final Map<TrafficLightBlockEntity, long[]> COLOR = new IdentityHashMap<>();

    /**
     * 同一条停止线在极短时间窗内只让「离它最近的那列车」占位。
     * <p>
     * 没有这一层，两列车同时驶向同一个道口时会各自被夹到同一个点上（视觉直接穿模）；
     * 有了它，靠前那辆占住停止线，后车拿到 false 就不夹，交给 MTR 自己的闭塞
     * （{@code TrainServer.isRailBlocked} 里那套 trainPositions）去保证车距。
     */
    private static final Map<Long, Claim> CLAIM = new HashMap<>();

    /** 每列车「从什么时候开始一直被拦」（毫秒）。超时后放行一次，防「永远红灯 → 永远不走」。 */
    private static final Map<Object, long[]> HOLD = new WeakHashMap<>();

    /** 超时兜底放行的通行窗口（毫秒）——太短会变成一抖一抖地蹭过红灯。 */
    private static final long HOLD_GRACE_MS = 2500L;

    private static final class Claim {
        final Object owner;
        final double progress;
        final long expireMs;

        Claim(Object owner, double progress, long expireMs) {
            this.owner = owner;
            this.progress = progress;
            this.expireMs = expireMs;
        }
    }

    private MtrSignalRegistry() {
    }

    public static void register(TrafficLightBlockEntity be) {
        if (be != null && !LIGHTS.contains(be)) LIGHTS.add(be);
    }

    public static void unregister(TrafficLightBlockEntity be) {
        LIGHTS.remove(be);
        synchronized (COLOR) {
            COLOR.remove(be);
        }
    }

    /** 诊断：当前登记了多少盏灯 */
    public static int size() {
        return LIGHTS.size();
    }

    /** 诊断：当前登记里有几盏是红的（会把每盏灯的相位算一遍，只在手动自检时调）。 */
    public static int redCount() {
        int n = 0;
        for (TrafficLightBlockEntity be : LIGHTS) {
            if (isRed(be)) n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ 灯色

    /**
     * 这盏灯此刻是不是红的。
     * <p>
     * 三个关键修点（对应「绿灯后不自己走」）：
     * <ol>
     *   <li>{@code getLevel() == null} 的灯<b>一律当绿的</b>（跳过）。旧代码只判 {@code isRemoved()}，
     *       而区块卸载后 {@code isRemoved()} 不一定及时、{@code level} 也可能还挂着，
     *       于是「幽灵灯」按一个冻结的 gameTime 永远返回红 —— 车永远不走。</li>
     *   <li>同一盏灯同一 tick 只算一次。{@code activeColorFor} 内部要查路口（{@code nearestJunction}
     *       扫整张路网）并复查车流相位，几十盏灯 × 几十列车 × 每 tick 两次调用会直接把 tick 拖垮。</li>
     *   <li>任何异常都当「绿的」：宁可放车走，也不要因为灯算错把整条线卡死。</li>
     * </ol>
     */
    public static boolean isRed(TrafficLightBlockEntity be) {
        if (be == null || be.isRemoved()) return false;
        Level lv = be.getLevel();
        if (lv == null) return false;
        long t = lv.getGameTime();
        synchronized (COLOR) {
            long[] c = COLOR.get(be);
            if (c != null && c[0] == t) return c[1] != 0;
            boolean red;
            try {
                red = "r".equals(be.activeColorFor(TrafficLightBlockEntity.SLOT_LIGHT_FULL));
            } catch (Throwable e) {
                red = false;
            }
            if (c == null) {
                c = new long[2];
                COLOR.put(be, c);
            }
            c[0] = t;
            c[1] = red ? 1L : 0L;
            return red;
        }
    }

    /** 清掉已移除的灯（惰性，随判定顺手做，避免每 tick 全量扫描）。 */
    public static void prune() {
        for (TrafficLightBlockEntity be : LIGHTS) {
            if (be == null || be.isRemoved()) {
                LIGHTS.remove(be);
                synchronized (COLOR) {
                    COLOR.remove(be);
                }
            }
        }
    }

    /**
     * 把落在水平矩形里的<b>红灯</b>的位置塞进 {@code out}（不清空，由调用方决定）。
     * <p>
     * 只做几何粗筛，不分配对象：{@link BlockPos} 是不可变的，直接拿方块实体自己那份。
     *
     * @return 塞进去的盏数
     */
    public static int redLightsIn(double minX, double minZ, double maxX, double maxZ, List<BlockPos> out) {
        if (out == null) return 0;
        int n = 0;
        for (TrafficLightBlockEntity be : LIGHTS) {
            if (be == null || be.isRemoved()) continue;
            BlockPos p = be.getBlockPos();
            if (p.getX() + 0.5 < minX || p.getX() + 0.5 > maxX) continue;
            if (p.getZ() + 0.5 < minZ || p.getZ() + 0.5 > maxZ) continue;
            if (!isRed(be)) continue;
            out.add(p);
            n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ 停止线占位（防多车挤一点）

    /**
     * 试让 {@code train} 占据 {@code lightKey} 这条停止线。
     *
     * @param progress 本车沿轨道走到了多远（越大越靠近停止线）。后来者只有「更靠近」才能抢走，
     *                 这样两车排队时停下的一定是前面那辆。
     */
    public static boolean claimStop(long lightKey, Object train, double progress) {
        if (train == null) return true;
        long now = System.currentTimeMillis();
        synchronized (CLAIM) {
            Claim cur = CLAIM.get(lightKey);
            if (cur == null || cur.expireMs < now || cur.owner == train || cur.progress < progress - 0.5) {
                CLAIM.put(lightKey, new Claim(train, progress, now + 3000L));
                return true;
            }
            return false;
        }
    }

    // ------------------------------------------------------------------ 防卡死兜底

    /** 记一笔「本车这一 tick 被拦了」。第一次调用开始计时。 */
    public static void touchHold(Object train) {
        if (train == null) return;
        long now = System.currentTimeMillis();
        synchronized (HOLD) {
            long[] h = HOLD.get(train);
            if (h == null) HOLD.put(train, new long[]{now, 0L});
        }
    }

    /** 本车这一 tick 没被拦（绿灯 / 没找到停止线）—— 计时清零。 */
    public static void clearHold(Object train) {
        if (train == null) return;
        synchronized (HOLD) {
            HOLD.remove(train);
        }
    }

    /**
     * 连续被拦是否该放行一次。
     * <p>
     * 超时后<b>给它 {@value #HOLD_GRACE_MS} 毫秒的通行窗口</b>（这几 tick 一律不拦），再重新计时。
     * 只放一个 tick 是不够的：列车刚起步就又被拦，看着像一抖一抖地蹭过红灯。
     */
    public static boolean holdTimedOut(Object train, long timeoutMs) {
        if (train == null || timeoutMs <= 0L) return false;
        long now = System.currentTimeMillis();
        synchronized (HOLD) {
            long[] h = HOLD.get(train);
            if (h == null) {
                HOLD.put(train, new long[]{now, 0L});
                return false;
            }
            if (h.length > 1 && h[1] > now) return true;     // 还在放行窗口里
            if (now - h[0] < timeoutMs) return false;
            h[0] = now;
            if (h.length > 1) h[1] = now + HOLD_GRACE_MS;
            return true;
        }
    }

    /** 诊断：当前有多少列车正被拦着 */
    public static int holdingCount() {
        synchronized (HOLD) {
            return HOLD.size();
        }
    }
}
