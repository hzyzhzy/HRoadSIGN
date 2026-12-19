package com.hzy.lupai.mixin;

import com.hzy.lupai.config.LupaiConfig;
import com.hzy.lupai.mtr.MtrSignalRegistry;
import com.hzy.lupai.mtr.MtrStopLine;
import mtr.data.TrainServer;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * 老口径的列车拦停：注入 {@code mtr.data.TrainServer#isRailBlocked(int)}，只在红灯时把
 * {@code false → true}。
 * <p>
 * <b>它现在默认不干活</b>（{@code mtr.precise_stop = true} 时整段直接返回）。原因是这个注入点
 * 天生不准：MTR 调它时传的 index 是 {@code getIndex(0, spacing, true) + 1}，也就是「车头前方
 * <b>一个 spacing</b> 处的那一段轨道」。列车一旦收到 true 就 {@code heldTicks++} 原地不动，
 * 所以它必然停在「前方一个 spacing」的段边界上 —— 段越长、spacing 越大，停得越早。
 * 精确停车交给 {@link TrainStopLineMixin}。
 * <p>
 * 保留它是因为：① 关掉 precise_stop 时的兜底；② 一旦精停那个注入点因为 MTR 改版失效，
 * 打开这个开关至少还能拦车。
 * <p>
 * <b>关于 {@code @Mixin(value = TrainServer.class)}</b>：旧版写的是
 * {@code @Mixin(targets = "mtr.data.TrainServer", remap = false)}，启动日志里会多一条
 * {@code @Mixin target mtr.data.TrainServer is public ... and should be specified in value}
 * （Mixin 的 DEBUG 级提示，不是失败）。改成编译期类常量后这条提示消失，而且注解处理器会在
 * 编译期校验目标类存在 —— {@code libs/MTR-compile-only.jar} 已经挂在 {@code compileOnly} 上。
 * MTR 不属于 MC 映射范围，所以 {@code remap = false} 仍然要留。
 */
@Mixin(value = TrainServer.class, remap = false)
public class TrainServerSignalMixin {

    /** 硬停的沿轨容差（格）。只在 precise_stop=false 时用，越小越贴停止线。 */
    private static final double HARD_STOP_LEAD = 3.0;

    private static Field fPath;
    private static Field fStartingPos;
    private static Method mEndingPos;
    private static boolean resolved;
    private static boolean ok;

    @Inject(method = "isRailBlocked", at = @At("RETURN"), cancellable = true)
    private void lupai$blockAtRedLight(int index, CallbackInfoReturnable<Boolean> cir) {
        if (Boolean.TRUE.equals(cir.getReturnValue())) return;      // MTR 自己已经判成闭塞
        try {
            if (!LupaiConfig.mtrEnable()) return;
            if (LupaiConfig.mtrPrecise()) return;                   // 精停接管，避免叠成「停太早」
            if (MtrSignalRegistry.size() == 0) return;
            if (shouldBlock(this, index)) cir.setReturnValue(Boolean.TRUE);
        } catch (Throwable ignored) {
            // MTR 结构变了就安静放弃，绝不影响列车本身
        }
    }

    private static boolean shouldBlock(Object train, int index) throws Exception {
        resolve(train.getClass());
        if (!ok) return false;

        Object pathObj = fPath.get(train);
        if (!(pathObj instanceof List<?> path)) return false;
        if (index < 0 || index >= path.size()) return false;

        Object pd = path.get(index);
        if (pd == null) return false;

        Object start = fStartingPos.get(pd);
        if (!(start instanceof BlockPos from)) return false;
        Object end = mEndingPos.invoke(pd);
        BlockPos to = end instanceof BlockPos b ? b : null;

        return MtrStopLine.blockAhead(from, to, LupaiConfig.mtrPerp(), HARD_STOP_LEAD,
                LupaiConfig.mtrMaxDy(), train, LupaiConfig.mtrHoldTimeoutMs());
    }

    /** 车厢数；读不到返回 -1（调用方按「放行」处理）。trainCars 是 public final int。 */
    private static int trainCars(Object train) {
        if (train == null) return -1;
        try {
            Field f = train.getClass().getField("trainCars");
            return f.getInt(train);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static void resolve(Class<?> trainClass) {
        if (resolved) return;
        resolved = true;
        try {
            Field f = trainClass.getField("path");      // Train 里的 public List<PathData> path;
            f.setAccessible(true);
            fPath = f;

            Class<?> pdClass = Class.forName("mtr.path.PathData", false, trainClass.getClassLoader());
            Field sp = pdClass.getField("startingPos");  // public final BlockPos
            sp.setAccessible(true);
            fStartingPos = sp;
            mEndingPos = pdClass.getMethod("getEndingPos");
            mEndingPos.setAccessible(true);
            ok = true;
        } catch (Throwable t) {
            ok = false;
        }
    }
}
