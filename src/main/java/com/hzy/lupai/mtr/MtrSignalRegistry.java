package com.hzy.lupai.mtr;

import com.hzy.lupai.block.TrafficLightBlockEntity;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 服务端的红绿灯登记表，给 MTR 列车用。
 * <p>
 * <b>为什么不能复用客户端那张表</b>：MTR 的列车逻辑（{@code Train.simulateTrain} →
 * {@code isRailBlocked}）跑在<b>服务端线程</b>；而 {@code TrafficLightLodRenderer} 那套索引
 * 只在客户端有数据。单人存档两边同进程也能侥幸跑通，但专用服务器上服务端根本没有那些对象，
 * 所以这里另建一份：方块实体加载时登记、卸载时注销。
 * <p>
 * 灯色直接问 {@link TrafficLightBlockEntity#activeColorFor(int)} —— 它只用
 * {@code level.getGameTime()} 算相位，服务端同样成立；装了黑山车流时客户端会跟着车流走，
 * 服务端拿不到那份数据就会退回本模组四相位（这是有意的：列车不该按汽车车流的相位走）。
 */
public final class MtrSignalRegistry {

    /** 参与拦车的灯，CopyOnWriteArrayList：读多写少，且要被服务端线程安全遍历。 */
    private static final List<TrafficLightBlockEntity> LIGHTS = new CopyOnWriteArrayList<>();

    private MtrSignalRegistry() {
    }

    public static void register(TrafficLightBlockEntity be) {
        if (!LIGHTS.contains(be)) LIGHTS.add(be);
    }

    public static void unregister(TrafficLightBlockEntity be) {
        LIGHTS.remove(be);
    }

    /** 诊断：当前登记了多少盏灯 */
    public static int size() {
        return LIGHTS.size();
    }

    /**
     * 一段轨道（起终点）是否被红灯挡住。
     *
     * @param radius 水平判定半径（格）
     */
    public static boolean blocked(BlockPos from, BlockPos to, double radius) {
        if (from == null) return false;
        double mx = from.getX() + 0.5;
        double mz = from.getZ() + 0.5;
        if (to != null) {          // 取中点，长轨道段更稳
            mx = (mx + to.getX() + 0.5) * 0.5;
            mz = (mz + to.getZ() + 0.5) * 0.5;
        }
        double r2 = radius * radius;
        for (TrafficLightBlockEntity be : LIGHTS) {
            if (be == null || be.isRemoved()) continue;
            BlockPos p = be.getBlockPos();
            double dx = p.getX() + 0.5 - mx;
            double dz = p.getZ() + 0.5 - mz;
            if (dx * dx + dz * dz > r2) continue;
            // 任一方向的灯是红的就拦住（道口场景：列车方向通常与灯管方向交叉）
            if ("r".equals(be.activeColorFor(TrafficLightBlockEntity.SLOT_LIGHT_FULL))) {
                return true;
            }
        }
        return false;
    }
}
