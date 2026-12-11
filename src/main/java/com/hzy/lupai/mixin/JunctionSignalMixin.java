package com.hzy.lupai.mixin;

import com.hzy.lupai.client.traffic.TrafficPulseSignals;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * 把黑山车流（TrafficPulse）路口的<b>相位输入</b>导出到 {@link TrafficPulseSignals}。
 * <p>
 * 目标是 {@code TrafficLanes$Junction.signal(long worldTick, int axis)}。它是<b>被动调用</b>的：
 * 只有车要过路口时才有人问一句「我能不能走」，所以不能只导出「当前哪条轴是绿」——
 * 路口一没车，那份快照就过期了，灯会退回本模组四相位（左转又冒出保护相位）。
 * <p>
 * 这里导出的是算相位需要的输入：{@code phases} + {@code offset} + {@code phaseEnds[]} + 轴方向。
 * 这些只在周期边界（{@code allocateGreen}）变化，对面拿一次就能自己用 worldTick 复算，
 * 有没有车都不影响。
 * <p>
 * 同 tick 内用 {@code @Unique} 字段限频：它自己的 {@code lastTick} 判断保证重算每 tick 至多一次，
 * 我们跟着同样节奏就对。
 * <p>
 * <b>为什么全用反射</b>：{@code node}/{@code incoming} 是包私有类型，
 * 跨 mod 既不能引用也不能 {@code @Shadow}（@Shadow 要求类型精确匹配）。
 */
@org.spongepowered.asm.mixin.Pseudo
@Mixin(targets = "heishan.traffic.TrafficLanes$Junction", remap = false)
public class JunctionSignalMixin {

    /** 本路口上一次导出的 worldTick，用来限频。 */
    @Unique
    private long lupai$writtenTick;

    @Inject(method = "signal", at = @At("RETURN"))
    private void lupai$captureSignal(long worldTick, int axis, CallbackInfoReturnable<Object> cir) {
        if (worldTick == this.lupai$writtenTick) return;
        this.lupai$writtenTick = worldTick;
        try {
            capture(this, worldTick);
        } catch (Throwable ignored) {
            // 车流内部结构变了就安静放弃，绝不影响车流本身
        }
    }

    // ------------------------------------------------------------------ 反射

    private static Field fNode, fPhases, fOffset, fPhaseEnds, fIncoming;
    private static Field fLaneAxis, fLaneInX, fLaneInZ;
    private static Method mX, mY, mZ;
    private static boolean resolved;
    private static boolean ok;

    private static void resolve(Class<?> junctionClass) {
        if (resolved) return;
        resolved = true;
        try {
            fNode = decl(junctionClass, "node");
            fPhases = decl(junctionClass, "phases");
            fOffset = decl(junctionClass, "offset");
            fPhaseEnds = decl(junctionClass, "phaseEnds");
            fIncoming = decl(junctionClass, "incoming");

            Class<?> laneClass = Class.forName("heishan.traffic.TrafficLanes$Lane", false,
                    junctionClass.getClassLoader());
            fLaneAxis = decl(laneClass, "axis");
            fLaneInX = decl(laneClass, "inX");
            fLaneInZ = decl(laneClass, "inZ");

            Class<?> nodeClass = Class.forName("heishan.traffic.TrafficNetwork$Node", false,
                    junctionClass.getClassLoader());
            mX = nodeClass.getMethod("x");
            mY = nodeClass.getMethod("y");
            mZ = nodeClass.getMethod("z");
            ok = true;
        } catch (Throwable t) {
            ok = false;
        }
    }

    private static Field decl(Class<?> owner, String name) throws NoSuchFieldException {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static void capture(Object junction, long worldTick) throws Exception {
        Class<?> cls = junction.getClass();
        resolve(cls);
        if (!ok) return;

        Object node = fNode.get(junction);
        if (node == null) return;
        // ⚠ TrafficNetwork.Node 存的是<b>真实坐标 × 2</b>（半格精度）：
        //     static Node of(Point p) { return new Node(round(p.x*2), round(p.y*2), round(p.z*2)); }
        //   直接拿 node.x() 当世界坐标用会放大一倍，导致桥里的路口位置全部错位、
        //   灯杆永远匹配不到（自检里表现为「最近路口距离 390 格、色=-1」）。
        double x = ((Number) mX.invoke(node)).doubleValue() / 2.0;
        double z = ((Number) mZ.invoke(node)).doubleValue() / 2.0;

        int phases = fPhases.getInt(junction);
        int offset = fOffset.getInt(junction);
        int[] ends = (int[]) fPhaseEnds.get(junction);
        if (phases <= 0) return;        // 这个路口没有红绿灯，不用管

        // 每个轴取一条进入车道的方向，让对面能判断「这条轴是不是南北向」
        double[] fx = new double[4];
        double[] fz = new double[4];
        Object incoming = fIncoming.get(junction);
        if (incoming instanceof List<?> list) {
            boolean[] seen = new boolean[4];
            for (Object lane : list) {
                if (lane == null) continue;
                int a = fLaneAxis.getInt(lane);
                if (a < 0 || a > 3 || seen[a]) continue;
                double vx = fLaneInX.getDouble(lane);
                double vz = fLaneInZ.getDouble(lane);
                if (vx == 0.0 && vz == 0.0) continue;
                fx[a] = vx;
                fz[a] = vz;
                seen[a] = true;
            }
        }

        TrafficPulseSignals.put(x, z, phases, offset, ends, fx, fz, worldTick);
        TrafficPulseSignals.logInstalledOnce();
    }
}
