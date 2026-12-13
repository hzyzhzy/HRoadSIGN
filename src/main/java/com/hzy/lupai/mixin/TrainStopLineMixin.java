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
 * <b>为什么不注入 {@code TrainServer#tick}</b>：MTR 3.6.7.1（{@code libs/MTR-compile-only.jar}）
 * 里<b>没有</b> {@code tick()}，也没有 {@code stopped} 字段。{@code Train} 的字段是
 * {@code speed}（格/tick）、{@code railProgress}（沿 path 的弧长）、{@code heldTicks}（被闭塞
 * 拦住的累计时长）；每 tick 唯一入口就是 {@code simulateTrain}。所以这里按 HEAD 限速 + RETURN
 * 夹位，两个注入点共享本类的一个 {@code @Unique} 字段。
 * <p>
 * <b>限速而不是瞬移</b>：HEAD 里把 {@code speed} 压到 {@code 剩余距离 / brake_ticks} 以内，
 * 列车会在 3 格左右开始平顺收速；RETURN 只在最后 0.5 格内把 {@code railProgress} 夹到停止线，
 * 保证不会因为一个 tick 的余量冲过去。绝不直接把位置往回调一大截。
 * <p>
 * <b>红灯恢复</b>：绿灯时 {@link MtrStopLine#stopProgressAhead} 返回 NaN，本 mixin 整段不干预，
 * 列车按 MTR 自己的加速度起步 —— 这就是「绿灯后自己走」。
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

    /** 本 tick 算出来的停止线弧长；NaN = 本 tick 不管这列车。 */
    @Unique
    private double lupai$stopAt = Double.NaN;

    @Inject(method = "simulateTrain", at = @At("HEAD"))
    private void lupai$planStopAtSignal(Level level, float delta, Depot depot, CallbackInfo ci) {
        lupai$stopAt = Double.NaN;
        try {
            if (level == null || level.isClientSide) return;
            if (!LupaiConfig.mtrEnable() || !LupaiConfig.mtrPrecise()) return;
            if (path == null || distances == null || path.isEmpty()) return;

            double stop = MtrStopLine.stopProgressAhead(path, distances, railProgress,
                    LupaiConfig.mtrPerp(), LupaiConfig.mtrLookahead(),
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
