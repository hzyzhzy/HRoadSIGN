package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.TrafficLightBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * 红绿灯的远景粗模渲染器 —— 结构和 {@link SignLodRenderer} 完全一样。
 * <p>
 * 分工：
 * <ul>
 *   <li>视距以内（{@link SignRenderer#viewDistanceBlocks()}）：{@link TrafficLightRenderer} 画完整模型</li>
 *   <li>视距以外、voxy 的 LOD 半径以内：这里画几块盒子当粗模，避免「区块一卸载灯就消失」那一刀</li>
 *   <li>再远：交给 voxy 自己的地形 LOD</li>
 * </ul>
 * 为什么不能只在 {@code TrafficLightRenderer.render()} 里简化：区块卸载后方块实体对象就不存在了，
 * 渲染器根本不会被调用，所以必须有一份不依赖区块的索引（这里用 MAP + 维度字符串）。
 */
@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class TrafficLightLodRenderer {

    private TrafficLightLodRenderer() {
    }

    /**
     * 索引项：位置、朝向、横杆长度、维度、槽位快照。
     * <p>
     * {@code slotMask} 每格占 8 位（{@code kind} 最大 10，8 位绰绰有余），最多记 8 格。
     * 必须记它：横杆长度只是「有几格」，真正挂了灯的是槽位；
     * 只按长度画灯箱的话，空横杆在远处看着有灯、凑近却是光杆，就成了幽灵。
     */
    public record Entry(int x, int y, int z, int facing, int len, String dim, long slotMask) {
        public BlockPos pos() {
            return new BlockPos(x, y, z);
        }

        public int slotKind(int i) {
            if (i < 0 || i > 7) return 0;
            return (int) ((slotMask >>> (i * 8)) & 0xFFL);
        }
    }

    private static final Map<Long, Entry> MAP = new HashMap<>();
    /** 每帧最多画这么多，兜底防卡 */
    private static final int MAX_DRAW = 2000;

    private static long key(BlockPos p) {
        return ((long) (p.getX() & 0x3FFFFFF) << 38)
                | ((long) (p.getZ() & 0x3FFFFFF) << 12)
                | (p.getY() & 0xFFF);
    }

    /** 完整模型渲染时顺手登记，供超视距时使用 */
    public static void remember(TrafficLightBlockEntity be) {
        var lv = be.getLevel();
        if (lv == null) return;
        BlockPos p = be.getBlockPos();
        String dim = lv.dimension().location().toString();
        int len = be.getArmLength();
        long mask = 0L;
        for (int i = 0; i < Math.min(len, 8); i++) {
            mask |= ((long) (be.getSlot(i) & 0xFF)) << (i * 8);
        }
        Entry old = MAP.get(key(p));
        if (old != null && old.facing() == be.getFacing() && old.len() == len
                && old.slotMask() == mask && old.dim().equals(dim)) {
            return;
        }
        MAP.put(key(p), new Entry(p.getX(), p.getY(), p.getZ(),
                be.getFacing(), len, dim, mask));
    }

    public static void forget(BlockPos p) {
        MAP.remove(key(p));
    }

    public static Collection<Entry> all() {
        return MAP.values();
    }

    public static int size() {
        return MAP.size();
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        MAP.clear();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        MAP.clear();
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            if (!MAP.isEmpty()) MAP.clear();
        }
    }

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (MAP.isEmpty()) return;

        Camera cam = event.getCamera();
        if (cam == null) return;
        var camPos = cam.getPosition();

        // 口径必须和 TrafficLightRenderer 一致：用玩家设置的 renderDistance，不是 effective
        double vd = Math.max(2, mc.options.getEffectiveRenderDistance()) * 16.0;
        double lod = SignRenderer.lodDistanceBlocks();
        // 起点 = 视距边缘（完整模型到这里为止）
        double from = vd;
        // 终点 = 至少视距×6 / 512，装了 voxy 就跟它的 LOD 半径
        double to = Math.max(Math.max(vd * 6.0, 512.0), lod > 0 ? lod * 0.95 : 0.0);
        if (to <= from) return;

        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        PoseStack pose = event.getPoseStack();
        // ⚠ 这个 PoseStack 只含相机旋转、不含平移，必须自己减一次相机位置
        pose.pushPose();
        pose.translate(-camPos.x, -camPos.y, -camPos.z);
        VertexConsumer vc = buf.getBuffer(RenderType.debugQuads());

        int drawn = 0;
        String curDim = mc.level.dimension().location().toString();
        long gameTime = mc.level.getGameTime();
        for (Entry e : MAP.values()) {
            if (!curDim.equals(e.dim())) continue;
            double dx = (e.x() + 0.5) - camPos.x;
            double dz = (e.z() + 0.5) - camPos.z;
            // 只算水平距离，否则站高时粗模会提前顶掉实体、出现重影
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist < from || dist > to) continue;

            pose.pushPose();
            pose.translate(e.x() + 0.5, e.y(), e.z() + 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(180f - e.facing() * 90f));
            Matrix4f m = pose.last().pose();

            // 主杆：八角柱（半径 0.42），从 -1.5 到 8.9（尺寸取自 pole.obj 实测包围盒）
            box(m, vc, -0.42f, -1.5f, -0.42f, 0.42f, 8.9f, 0.42f, 96, 100, 108, 255);
            // 横杆：从 +0.58 到 -(len+1.31)，中心高度 8.5
            float xEnd = -(e.len() + 1.31f);
            box(m, vc, xEnd, 8.5f - 0.20f, -0.20f, 0.58f, 8.5f + 0.20f, 0.20f,
                    96, 100, 108, 255);
            // 灯箱：只画真挂了灯的那几格 —— 和完整模型保持一致，
            // 否则空横杆在远处看着有灯、走近却是光杆（"幽灵"）。
            int[] rgb = signalRgb(gameTime, e.x() + 0.5, e.z() + 0.5,
                    e.facing() == 0 || e.facing() == 2);
            for (int i = 0; i < e.len(); i++) {
                int kind = e.slotKind(i);
                if (kind == 0) continue;
                float cx = -(1.5f + i);
                // ⚠ 灯箱<b>外壳是黑的</b>，信号色只出现在正面那一小块灯面上。
                //   以前整个箱子都刷成信号色（红灯时整块红），远处看就像一排红盒子 ——
                //   真实灯箱是深色外壳 + 一点亮着的灯面。
                box(m, vc, cx - 0.35f, 8.5f - 0.55f, 0.20f, cx + 0.35f, 8.5f + 0.55f, 0.75f,
                        26, 28, 31, 255);
                // 灯面：稍微凸出一点，避免和外壳共面闪烁
                box(m, vc, cx - 0.22f, 8.5f - 0.22f, 0.75f, cx + 0.22f, 8.5f + 0.22f, 0.79f,
                        rgb[0], rgb[1], rgb[2], 255);
            }
            pose.popPose();
            if (++drawn > MAX_DRAW) break;
        }
        pose.popPose();
        if (drawn > 0) buf.endBatch();
    }

    /**
     * 这一方向当前该亮的颜色，和 {@code TrafficLightBlockEntity.activeColorFor} 同一套四相位。
     * <p>
     * 粗模不区分左转/直行（远景看不出车道），一律按直行相位上色。
     */
    private static int[] signalRgb(long gameTime, double x, double z, boolean northSouth) {
        // 装了黑山车流就跟随它的放行相位，保证远景粗模和实际车流一致
        int tp = com.hzy.lupai.client.traffic.TrafficPulseSignals.resolve(x, z, northSouth, gameTime);
        if (tp >= 0) {
            return tp == 0 ? new int[]{110, 255, 160}
                    : tp == 1 ? new int[]{255, 232, 120}
                    : new int[]{255, 96, 72};
        }

        long sec = Math.floorMod(gameTime / 20L, (long) TrafficLightBlockEntity.CYCLE_SECONDS);
        long tg = TrafficLightBlockEntity.THROUGH_GREEN;
        long lg = TrafficLightBlockEntity.LEFT_GREEN;
        long y = TrafficLightBlockEntity.YELLOW_SECONDS;

        long nsThroughEnd = tg;
        long nsLeftEnd = nsThroughEnd + y + lg;
        long ewThroughStart = nsLeftEnd + y;
        long ewThroughEnd = ewThroughStart + tg;

        long greenStart = northSouth ? 0 : ewThroughStart;
        long greenEnd = northSouth ? nsThroughEnd : ewThroughEnd;

        if (sec >= greenStart && sec < greenEnd) return new int[]{110, 255, 160};
        if (sec >= greenEnd && sec < greenEnd + y) return new int[]{255, 232, 120};
        return new int[]{255, 96, 72};
    }

    /**
     * 一个盒子。六个面给不同亮度（顶亮、侧中、底暗），远处才有立体感，
     * 不然几百格外看就是一坨纯色片。
     */
    private static void box(Matrix4f m, VertexConsumer vc,
                            float x0, float y0, float z0, float x1, float y1, float z1,
                            int r, int g, int b, int a) {
        quad(m, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, b, a, 0.78f); // +Z
        quad(m, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, r, g, b, a, 0.78f); // -Z
        quad(m, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r, g, b, a, 0.70f); // -X
        quad(m, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, r, g, b, a, 0.86f); // +X
        quad(m, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, r, g, b, a, 1.00f); // 顶
        quad(m, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r, g, b, a, 0.55f); // 底
    }

    private static void quad(Matrix4f m, VertexConsumer vc,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             int r, int g, int b, int a, float shade) {
        int rr = Math.min(255, Math.round(r * shade));
        int gg = Math.min(255, Math.round(g * shade));
        int bb = Math.min(255, Math.round(b * shade));
        vc.vertex(m, ax, ay, az).color(rr, gg, bb, a).endVertex();
        vc.vertex(m, bx, by, bz).color(rr, gg, bb, a).endVertex();
        vc.vertex(m, cx, cy, cz).color(rr, gg, bb, a).endVertex();
        vc.vertex(m, dx, dy, dz).color(rr, gg, bb, a).endVertex();
    }
}
