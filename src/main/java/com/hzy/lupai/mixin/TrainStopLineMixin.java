package com.hzy.lupai.mixin;

import com.hzy.lupai.config.LupaiConfig;
import com.hzy.lupai.mtr.MtrSignalRegistry;
import com.hzy.lupai.mtr.MtrStopLine;
import mtr.data.Depot;
import mtr.data.Train;
import mtr.path.PathData;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * 精确停在停止线：注入 {@code mtr.data.Train#simulateTrain(Level, float, Depot)}。
 * <p>
 * <b>为什么不走 TrainServer#isRailBlocked</b>（见 {@link TrainServerSignalMixin} 的类注释）：
 * 那个入口拿到的 index 是「车头前方一个 spacing」，MTR 收到 true 就直接 {@code heldTicks++}
 * 原地不动，所以只能停在段边界上，且必然早一个车距。想停在灯下必须自己动手。
 * <p>
 * <b>为什么注入 {@code Train#simulateTrain} 而不是 {@code TrainServer#tick}</b>：MTR 3.6.7.1
 * 里<b>没有</b> {@code tick()}，也没有 {@code stopped} 字段。{@code Train} 的字段是
 * {@code speed}（格/tick）、{@code railProgress}（沿 path 的弧长）、{@code heldTicks}；
 * 每 tick 唯一入口就是 {@code simulateTrain}。所以这里按 HEAD 限速 + RETURN 夹位。
 * <p>
 * <b>限速而不是瞬移</b>：HEAD 里把 {@code speed} 压到 {@code 剩余距离 / brake_ticks} 以内，
 * 列车会在 3 格左右开始平顺收速；RETURN 只在最后 0.5 格内把 {@code railProgress} 夹到停止线。
 * <p>
 * <b>① 只拦单节公交（2026-12-14 用户反馈）</b>：{@code Train.trainCars == 1} 才拦；
 * 多节（轻轨 / 重轨列车）一律不碰 —— 它们不该被路口的汽车红绿灯拦下。
 * 读不到车厢数时同样放行，绝不让一次反射异常变成「全拦」。
 */
@Mixin(value = Train.class, remap = false)
public abstract class TrainStopLineMixin {

    @Shadow
    protected double railProgress;

    @Shadow
    protected float speed;

    @Shadow
    public List<PathData> path;

    @Shadow
    protected List<Double> distances;

    /** MTR 的车辆节数（public final int，定义在 Train 上）—— 直接 @Shadow 读，比反射稳 */
    @Shadow
    public int trainCars;

    /** 本 tick 算出来的停止线弧长；NaN = 本 tick 不管这列车。 */
    @Unique
    private double lupai$stopAt = Double.NaN;

    // ------------------------------------------------------------------ 只拦「单节公交」

    @Unique
    private static boolean lupai$carsResolved;
    @Unique
    private static java.lang.reflect.Field lupai$fTrainCars;

    /**
     * 读这列车的车厢数（{@code mtr.data.Train#trainCars}，public final int）。
     *
     * @return 车厢数；<b>读不到返回 -1</b>（调用方必须按「放行」处理）
     */
    @Unique
    private static int lupai$trainCars(Object train) {
        if (train == null) return -1;
        try {
            if (!lupai$carsResolved) {
                lupai$carsResolved = true;
                java.lang.reflect.Field f = train.getClass().getField("trainCars");
                f.setAccessible(true);
                lupai$fTrainCars = f;
            }
            if (lupai$fTrainCars == null) return -1;
            return lupai$fTrainCars.getInt(train);
        } catch (Throwable t) {
            return -1;
        }
    }

    @Inject(method = "simulateTrain", at = @At("HEAD"))
    private void lupai$planStopAtSignal(Level level, float delta, Depot depot, CallbackInfo ci) {
        lupai$stopAt = Double.NaN;
        try {
            if (level == null || level.isClientSide) return;
            if (!LupaiConfig.mtrEnable() || !LupaiConfig.mtrPrecise()) return;
            // ① 首选判据：车厢数。多节 = 轻轨/列车，直接放行（不压速、不夹位、不记时刻）。
            //    读不到（-1）时**不直接放行**，落到 ② 的高度差判据去兜底 —— 用户要求的两道判据。
            int cars = trainCars;
            if (cars == 1) MtrSignalRegistry.noteSingleCarSeen();
            // 2026-12-20：不再按 trainCars>1 跳过。服务器实测 144 辆车全被跳过（用户确认有很多单节公交），
            // 说明该字段在服务器数据里不能区分「地面公交 vs 多节列车」；改为只靠层高判据（|轨道Y-灯Y| > maxDy 才跳过）。
            if (path == null || distances == null || path.isEmpty()) return;

            double stop = MtrStopLine.stopProgressAhead(path, distances, railProgress,
                    LupaiConfig.mtrPerp(), LupaiConfig.mtrLookahead(), LupaiConfig.mtrMaxDy(),
                    this, LupaiConfig.mtrHoldTimeoutMs());
            if (Double.isNaN(stop)) return;
            lupai$stopAt = stop;

            double remain = stop - railProgress;
            if (remain <= 0.0) return;                       // 已经压线了，交给 RETURN 夹位
            double brake = LupaiConfig.mtrBrakeTicks();
            float allowed = (float) (remain / brake);
            if (allowed < 0.02f) allowed = 0.02f;
            if (speed > allowed) speed = allowed;
        } catch (Throwable ignored) {
            lupai$stopAt = Double.NaN;
        }
    }

    @Inject(method = "simulateTrain", at = @At("RETURN"))
    private void lupai$clampAtSignal(Level level, float delta, Depot depot, CallbackInfo ci) {
        try {
            if (Double.isNaN(lupai$stopAt)) return;
            double stop = lupai$stopAt;
            if (railProgress > stop) {
                // 只允许回夹一点点（一个 tick 的余量），绝不把车往后拖回去
                if (railProgress - stop <= 2.0) railProgress = stop;
                else return;
            }
            if (stop - railProgress <= 0.05) speed = 0.0f;
        } catch (Throwable ignored) {
            // 算错了也绝不影响列车
        }
    }
}
