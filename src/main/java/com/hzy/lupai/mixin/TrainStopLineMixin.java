package com.hzy.lupai.mixin;

import com.hzy.lupai.config.LupaiConfig;
import com.hzy.lupai.mtr.MtrSignalRegistry;
import com.hzy.lupai.mtr.MtrStopLine;
import mtr.data.Depot;
import mtr.data.Train;
import mtr.data.TransportMode;
import mtr.path.PathData;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.List;

@Mixin(value = Train.class, remap = false)
public abstract class TrainStopLineMixin {
    @Shadow protected double railProgress;
    @Shadow protected float speed;
    @Shadow protected List<Double> distances;
    @Shadow public List<PathData> path;
    @Shadow protected int nextStoppingIndex;
    @Shadow protected abstract float getModelZOffset();

    // MTR 3.6.7.1：原生限速、站停及闭塞判定之后，唯一的 railProgress += speed * delta 之前。
    @Inject(method = "simulateTrain(Lnet/minecraft/world/level/Level;FLmtr/data/Depot;)V",
            slice = @Slice(from = @At(value = "INVOKE", target = "Lmtr/data/Train;openDoors()Z", ordinal = 2)),
            at = @At(value = "FIELD", target = "Lmtr/data/Train;railProgress:D", opcode = 180, ordinal = 0), require = 1, allow = 1)
    private void lupai$limitRoadStep(Level level, float delta, Depot depot, CallbackInfo ci) {
        if (level == null || level.isClientSide || !(delta > 0) || !(speed > 0)
                || !LupaiConfig.mtrEnable() || !LupaiConfig.mtrPrecise()) return;
        Train train = (Train)(Object)this;
        if (train.transportMode != TransportMode.TRAIN || !train.isOnRoute() || train.isShunting()
                || train.isCurrentlyManual() || train.getDoorValue() > 0 || path == null || distances == null
                || nextStoppingIndex < 0 || nextStoppingIndex >= distances.size()) return;
        try {
            double limit = MtrStopLine.speedLimit(level, train, path, distances, railProgress,
                    getModelZOffset(), speed, delta, train.getDecelerationConstant(),
                    distances.get(nextStoppingIndex), train.spacing * (double)train.trainCars);
            // 精确的 0 会让下一步进入 MTR 的站台停靠分支。此值加到正常线路里程上不改变双精度位置。
            if (limit >= 0 && limit < speed) speed = Math.max(Float.MIN_NORMAL, (float)limit);
        } catch (RuntimeException e) {
            MtrSignalRegistry.failure(e);
        }
    }
}
