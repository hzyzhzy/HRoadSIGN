package com.hzy.lupai.client.traffic;

import com.hzy.lupai.Lupai;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 给 TrafficPulse（远景车流）提供每帧的时机 —— 用它本来那两个注入点做的事，但走 Forge 官方事件。
 * <p>
 * 原来它靠两个 mixin 挂在 DH 的世界渲染上：
 * <pre>
 *   LevelRenderer.renderLevel @HEAD  → TrafficClient.beginWorldFrame(pose, projection)
 *   GameRenderer.renderLevel  @TAIL  → TrafficClient.drawAfterWorldComposite()
 * </pre>
 * Forge 这两个事件就是同样的位置（{@code AFTER_SKY} 早于地形，{@code AFTER_LEVEL} 在世界画完之后），
 * 而且不依赖任何 LOD 模组 —— voxy 走的是同一条 {@code renderLevel} 路径，所以照常生效。
 * <p>
 * 全部经反射调用，没装 TrafficPulse 时这里就是空转。
 */
@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT)
public final class TrafficPulseRenderHook {

    private TrafficPulseRenderHook() {
    }

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage == RenderLevelStageEvent.Stage.AFTER_SKY) {
            // ⚠ AFTER_SKY 的时候 LevelRenderer 已经把 pose 平移过 (-camPos) 了，
            //    而 TrafficPulse 要的是「未平移」的世界矩阵 —— 相机位置它自己减
            //    （原来的 WorldFrameMixin 挂在 renderLevel 的 HEAD，那时还没平移）。
            //    不把平移补回去，所有车就会被压到同一个点上、并且跟着视角转，
            //    表现就是一坨跟着转的车辆虚影。
            org.joml.Matrix4f world = new org.joml.Matrix4f(event.getPoseStack().last().pose());
            var camPos = event.getCamera().getPosition();
            world.translate((float) camPos.x, (float) camPos.y, (float) camPos.z);

            // 每帧开始：把姿态矩阵和投影矩阵递给它，它自己算相机/视锥
            LupaiTrafficStop.beginFrame(world, event.getProjectionMatrix());
            // 同时把这一帧的灯杆快照推过去（红灯拦车靠它）
            LupaiTrafficStop.pushBridge();
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            // 世界（含 voxy 的远景 LOD）全部画完，深度还在 —— 该车出场了
            LupaiTrafficStop.afterComposite();
        }
    }
}
