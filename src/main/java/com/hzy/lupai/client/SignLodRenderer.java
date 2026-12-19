package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 远景路牌渲染（走 {@code afterEntities}，绕开方块实体的视距检查）。
 * <p>
 * <b>为什么需要它</b>：{@code BlockEntityRenderer} 只在已加载区块里、且在
 * {@code getViewDistance()} 之内才会被调用；超出视距后区块一卸载，牌子就整个没了。
 * {@link RenderLevelStageEvent} 的 AFTER_ENTITIES 阶段不受那个限制 —— 只要我还记得
 * 这块牌在哪（{@link SignLodIndex}），就能在这里继续画一个极简低模。
 * <p>
 * 画的东西：牌面薄板 + 立柱，顶点色、无贴图，一个牌子 12 个面。
 */
@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SignLodRenderer {

    private SignLodRenderer() {
    }

    /** 进世界：把上次存盘的牌子位置读回来，之后远处的牌子不用再走近一次 */
    @SubscribeEvent
    public static void onLogin(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingIn event) {
        SignLodIndex.load();
        // 视距诊断：把没被砍半的证据/被砍半的证据直接写进日志
        try {
            Minecraft mc = Minecraft.getInstance();
            int rd = mc.options.renderDistance().get();
            int eff = mc.options.getEffectiveRenderDistance();
            int serverRd = -1;
            try {
                var f = net.minecraftforge.fml.util.ObfuscationReflectionHelper
                        .findField(net.minecraft.client.Options.class, "f_193765_");
                f.setAccessible(true);
                serverRd = f.getInt(mc.options);
            } catch (Throwable ignored) {
            }
            Lupai.LOG.info("[lupai] 视距诊断: renderDistance={} effective={} serverRenderDistance={} "
                            + "(effective 低于 renderDistance 就是被服务端视距或别的模组夹小了)",
                    rd, eff, serverRd);
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 视距诊断失败", t);
        }
    }

    /** 退世界：把这次新看到的存下来 */
    @SubscribeEvent
    public static void onLogout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        SignLodIndex.saveIfDirty();
    }

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        SignLodIndex.tickAutoSave();
        // 视距一变就立刻打一行：这是判断「实体可见距离是不是只有区块一半」的唯一硬证据
        diagDistance(mc);
        if (SignLodIndex.size() == 0) return;

        Camera cam = event.getCamera();
        if (cam == null) return;
        var camPos = cam.getPosition();

        // ⚠ 视距口径必须和 SignRenderer 一致：用玩家设置值 renderDistance()，
        //   不要 getEffectiveRenderDistance() —— 后者会被 Embeddium/光影砍掉一半。
        double vd = Math.max(2, mc.options.getEffectiveRenderDistance()) * 16.0;
        // 上限跟随 voxy / DH 的 LOD 半径（没装就是视距×6）
        double lod = 0.0;
        try {
            java.nio.file.Path v = net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get()
                    .resolve("config").resolve("voxy-config.json");
            if (java.nio.file.Files.isRegularFile(v)) {
                String txt = new String(java.nio.file.Files.readAllBytes(v),
                        java.nio.charset.StandardCharsets.UTF_8);
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("\"section_render_distance\"\\s*:\\s*([0-9.]+)").matcher(txt);
                if (m.find()) lod = Double.parseDouble(m.group(1)) * 32.0;
            }
        } catch (Throwable ignored) {
        }
        // 起点 = 视距边缘，不是 512：
        //   区块一卸载，方块实体对象就不存在了，SignRenderer 的 getViewDistance()=512 只是上限，
        //   实际画不到视距以外去。
        //   所以粗模从「视距」这个断点起接管，正好补上「区块卸载 → 牌子消失」那一刀。
        double from = vd;
        double to = Math.max(Math.max(vd * 6.0, 512.0), lod * 0.95);

        if (to <= from) return;

        // 1.20.1 的 RenderLevelStageEvent 不提供 BufferSource，用渲染器自己那份
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        PoseStack pose = event.getPoseStack();
        // ⚠ 关键：这个 PoseStack 只含相机旋转，**不含相机平移**
        //   （反汇编 LevelRenderer.renderLevel：从方法入口到 AFTER_ENTITIES 分发之间
        //    对传入的 PoseStack 没有任何 translate，第一个 translate 在 offset 1354，
        //    已经属于后面画云的独立 pushPose 块）。
        //   所以必须自己减一次相机位置，下面才能直接用世界绝对坐标 ——
        //   之前没减，顶点落在相机旋转空间里几百上千格外，画了但整块飞出视锥。
        pose.pushPose();
        pose.translate(-camPos.x, -camPos.y, -camPos.z);
        // debugQuads = QUADS 模式、NO_CULL；debugFilledBox 是 TRIANGLE_STRIP，
        // 每个四边形 4 个顶点会被配成 (0,1,2)+(2,1,3)，第二个三角形绕序是反的
        VertexConsumer vc = buf.getBuffer(RenderType.debugQuads());

        int drawn = 0;
        String curDim = mc.level.dimension().location().toString();
        for (SignLodIndex.Entry e : SignLodIndex.all()) {
            if (!curDim.equals(e.dim())) continue;
            // 小牌不做超视距：尺寸小，远了本来也只是一两个像素，
            // 留着粗模反而在「小牌位置画出一个大蓝块」，看起来像是大牌粗模串了过来。
            if (!e.big()) continue;
            double dx = (e.x() + 0.5) - camPos.x;
            double dz = (e.z() + 0.5) - camPos.z;
            // 同样只算水平距离，否则站得高时粗模会提前顶掉实体牌、出现重影
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist < from || dist > to) continue;

            pose.pushPose();
            pose.translate(e.x() + 0.5, e.y(), e.z() + 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(180f - e.facing() * 90f));
            org.joml.Matrix4f m = pose.last().pose();

            // 尺寸<b>完全按 big.obj 实测</b>（逐顶点统计，不是估的）：
            //   全部顶点 Y 取值只有两簇：-1.5 ~ -0.08 和 6.5 ~ 10.54
            //     → 中间 Y 0 ~ 6.5 <b>一个顶点都没有</b>，模型本来就没有立柱
            //       （eyecandies 风格：牌面靠别的杆件挂着，底座是独立支撑块）
            //   底座主体 Y -1.5 ~ -0.5（精确 XZ ±0.4232；上方 -0.43~-0.08 是几片小装饰，
            //   粗模不必画），牌面 Y 6.5 ~ 10.54（X -6.75~0.58，Z ±0.32）
            box(m, vc, -6.75f, 6.5f, -0.32f, 0.58f, 10.54f, 0.32f,
                    27, 78, 169, 255, 138, 141, 146);
            box(m, vc, -0.4232f, -1.5f, -0.4232f, 0.4232f, -0.5f, 0.4232f, 150, 152, 158, 255);
            pose.popPose();
            if (++drawn > 2000) break;    // 兜底上限
        }
        pose.popPose();
        if (drawn > 0) buf.endBatch();
        // 每 5 秒一行：索引多少条、这一帧画了几个、起止距离 —— 远处没粗模时看这行就够
        long now = System.currentTimeMillis();
        if (now - lastDiagMs > 5000L) {
            lastDiagMs = now;
            // 顺手清理「牌已经被拆掉」的幽灵条目（只清已加载区块，远处不动）。
            // 没有这一步，拆掉的牌子会永远留在索引里 → 远处画出一大堆重影粗模。
            int purged = 0;
            try {
                purged = SignLodIndex.purgeDead(mc.level);
            } catch (Throwable ignored) {
            }
            Lupai.LOG.info("[lupai] LOD: 索引={} 本帧画={} from={} to={} 清理幽灵={} 相机=({},{},{})",
                    SignLodIndex.size(), drawn, (int) from, (int) to, purged,
                    (int) camPos.x, (int) camPos.y, (int) camPos.z);
        }
    }

    private static long lastDiagMs = 0L;
    private static int lastRd = -1;
    private static int lastEff = -1;

    /**
     * 视距一变就打一行。
     * <p>
     * 判据：{@code effective} 才是 {@code LevelRenderer} 真正用来决定渲染半径的值
     * （{@code viewArea} 的半径、{@code visibleSections} 的范围都由它算）。
     * 如果 {@code effective < renderDistance}，那么「实体只到区块一半」就不再是实体渲染器的问题，
     * 而是区块半径本身被夹小了。
     */
    private static void diagDistance(Minecraft mc) {
        int rd = mc.options.renderDistance().get();
        int eff = mc.options.getEffectiveRenderDistance();
        if (rd == lastRd && eff == lastEff) return;
        lastRd = rd;
        lastEff = eff;
        int srd = -1;
        try {
            var f = net.minecraftforge.fml.util.ObfuscationReflectionHelper
                    .findField(net.minecraft.client.Options.class, "f_193765_");
            f.setAccessible(true);
            srd = f.getInt(mc.options);
        } catch (Throwable ignored) {
        }
        Lupai.LOG.info("[lupai] 视距变化: renderDistance={} effective={} serverRenderDistance={} "
                        + "→ LevelRenderer 半径 {} 区块 = {} 格",
                rd, eff, srd, eff, eff * 16);
    }

    private static void box(org.joml.Matrix4f m, VertexConsumer vc,
                            float x0, float y0, float z0, float x1, float y1, float z1,
                            int r, int g, int b, int a) {
        box(m, vc, x0, y0, z0, x1, y1, z1, r, g, b, a, r, g, b);
    }

    /**
     * 带「背面色」的盒子：-Z 那一面用 {@code br/bg/bb}。
     * <p>
     * 路牌粗模用它把<b>背面画成灰背板</b>—— 真实路牌背面是铝板/灰背板，
     * 正反都刷成蓝色一眼就假。
     */
    private static void box(org.joml.Matrix4f m, VertexConsumer vc,
                            float x0, float y0, float z0, float x1, float y1, float z1,
                            int r, int g, int b, int a, int br, int bg, int bb) {
        quad(m, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, b, a);
        // -Z 面 = 背面
        quad(m, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, br, bg, bb, a);
        quad(m, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r, g, b, a);
        quad(m, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, r, g, b, a);
        quad(m, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, r, g, b, a);
        quad(m, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r, g, b, a);
    }

    private static void quad(org.joml.Matrix4f m, VertexConsumer vc,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             int r, int g, int b, int a) {
        vc.vertex(m, ax, ay, az).color(r, g, b, a).endVertex();
        vc.vertex(m, bx, by, bz).color(r, g, b, a).endVertex();
        vc.vertex(m, cx, cy, cz).color(r, g, b, a).endVertex();
        vc.vertex(m, dx, dy, dz).color(r, g, b, a).endVertex();
    }
}
