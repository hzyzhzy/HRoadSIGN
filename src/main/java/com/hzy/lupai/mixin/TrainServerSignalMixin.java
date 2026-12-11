package com.hzy.lupai.mixin;

import com.hzy.lupai.config.LupaiConfig;
import com.hzy.lupai.mtr.MtrSignalRegistry;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * 让 MTR 的列车遵守本模组的红绿灯。
 * <p>
 * 注入点选 {@code TrainServer.isRailBlocked(int)}：这是 MTR 判断「前方这段轨道能不能走」的
 * 唯一入口（原本用于闭塞：别的车占着就返回 true）。我们只把结果<b>从 false 改成 true</b>，
 * 剩下的交给 MTR 自己的制动曲线 —— 不碰速度、不改位置，所以不会穿模也不会瞬移。
 * <p>
 * <b>粒度说明</b>：MTR 调用时传的是 {@code getIndex(0, spacing, true) + 1}，
 * 也就是「列车前方一个车距处的那一段轨道」。因此列车会停在那段轨道之前，
 * 精度由 MTR 的 path 分段决定，不是逐格。
 * <p>
 * <b>为什么不加 {@code @Pseudo}</b>：{@code mtr.data.TrainServer} 是进世界、有列车之后
 * 才加载的类，带 {@code @Pseudo} 会被 Mixin 永久跳过。改为单独一份
 * {@code required:false} 的 mixin 配置来兜「没装 MTR」的情况。
 */
@Mixin(targets = "mtr.data.TrainServer", remap = false)
public class TrainServerSignalMixin {

    private static Field fPath;
    private static Field fStartingPos;
    private static Method mEndingPos;
    private static boolean resolved;
    private static boolean ok;

    @Inject(method = "isRailBlocked", at = @At("RETURN"), cancellable = true)
    private void lupai$blockAtRedLight(int index, CallbackInfoReturnable<Boolean> cir) {
        if (Boolean.TRUE.equals(cir.getReturnValue())) return;   // 已被别的列车占用
        try {
            if (LupaiConfig.MTR_ENABLE == null || !LupaiConfig.MTR_ENABLE.get()) return;
            double radius = LupaiConfig.MTR_RADIUS == null ? 40.0 : LupaiConfig.MTR_RADIUS.get();
            if (MtrSignalRegistry.size() == 0) return;
            if (shouldBlock(this, index, radius)) cir.setReturnValue(Boolean.TRUE);
        } catch (Throwable ignored) {
            // MTR 结构变了就安静放弃，绝不影响列车本身
        }
    }

    private static boolean shouldBlock(Object train, int index, double radius) throws Exception {
        resolve(train.getClass());
        if (!ok) return false;

        Object pathObj = fPath.get(train);
        if (!(pathObj instanceof List<?> path)) return false;
        if (index < 0 || index >= path.size()) return false;

        Object pd = path.get(index);
        if (pd == null) return false;

        Object start = fStartingPos.get(pd);
        Object end = mEndingPos.invoke(pd);
        if (!(start instanceof BlockPos from)) return false;
        BlockPos to = end instanceof BlockPos b ? b : null;
        return MtrSignalRegistry.blocked(from, to, radius);
    }

    private static void resolve(Class<?> trainClass) {
        if (resolved) return;
        resolved = true;
        try {
            Field f = trainClass.getField("path");      // public List<PathData> path;
            f.setAccessible(true);
            fPath = f;

            Class<?> pdClass = Class.forName("mtr.path.PathData", false, trainClass.getClassLoader());
            Field sp = pdClass.getField("startingPos"); // public final BlockPos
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
