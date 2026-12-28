package com.hzy.lupai.road;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.client.road.RoadClient;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
  * 道路网络的客户端专用桥。RoadNet 在专用服务器上也会加载，因此那里绝不直接触达本类；
  * 所有调用都经 DistExecutor 的客户端分支惰性进入。
 */
@OnlyIn(Dist.CLIENT)
final class RoadNetClient {

    private RoadNetClient() {
    }

    /** 当前客户端所在维度；尚未进入世界时返回 null，请求不发送。 */
    static ResourceLocation currentDimension() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.level == null) {
            return null;
        }
        return minecraft.level.dimension().location();
    }

    /** 建造被 MTR 轨道节点拦下：交给客户端道路状态记录 30 秒世界高亮。 */
    static void highlight(RoadNet.HighlightMsg msg) {
        try {
            RoadClient.highlightRailNodes(msg.dimension, msg.nodes);
        } catch (RuntimeException e) {
            Lupai.LOG.warn("[lupai:road] 处理轨道节点高亮失败: {}", e.toString());
        }
    }

    /** 客户端主线程收到回执：解码权威快照并交给客户端道路状态。 */
    static void deliver(RoadNet.ReplyMsg msg) {
        try {
            if ("attachedFull".equals(msg.action) || "attached".equals(msg.action)) {
                if (msg.dimension.equals(currentDimension())) com.hzy.lupai.client.road.RoadAttachmentView.receive(
                        msg.snapshotTag, "attachedFull".equals(msg.action));
                return;
            }
            if ("invalidate".equals(msg.action)) {
                RoadClient.invalidateSurface(msg.dimension);
                return;
            }
            if (msg.snapshotTag == null) {
                Lupai.LOG.warn("[lupai:road] 回执缺少快照，已忽略（action={}）", msg.action);
                return;
            }
            RoadData.Snapshot snapshot = RoadData.decode(msg.snapshotTag);
            RoadClient.receive(msg.dimension, snapshot, msg.action, msg.value);
        } catch (RuntimeException e) {
            Lupai.LOG.warn("[lupai:road] 解码/处理道路回执失败: {}", e.toString());
        }
    }
}
