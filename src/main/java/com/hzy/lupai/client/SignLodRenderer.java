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

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (SignLodIndex.size() == 0) return;

        Camera cam = event.getCamera();
        if (cam == null) return;
        var camPos = cam.getPosition();

        // 近处（视距以内）已经由 SignRenderer 正常画了，这里只补视距外的
        double vd = Math.max(2, mc.options.getEffectiveRenderDistance()) * 16.0;
        double from = vd * 1.05;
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
        double to = Math.max(vd * 6.0, lod * 0.95);

        if (to <= from) return;

        // 1.20.1 的 RenderLevelStageEvent 不提供 BufferSource，用渲染器自己那份
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        PoseStack pose = event.getPoseStack();
        VertexConsumer vc = buf.getBuffer(RenderType.debugFilledBox());

        int drawn = 0;
        for (SignLodIndex.Entry e : SignLodIndex.all()) {
            double dx = (e.x() + 0.5) - camPos.x;
            double dy = (e.y() + 6.0) - camPos.y;
            double dz = (e.z() + 0.5) - camPos.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist < from || dist > to) continue;

            pose.pushPose();
            pose.translate(e.x() + 0.5, e.y(), e.z() + 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(180f - e.facing() * 90f));
            org.joml.Matrix4f m = pose.last().pose();

            if (e.big()) {
                box(m, vc, -6.75f, 7.0f, 0.12f, -0.75f, 11.0f, 0.20f, 27, 78, 169, 255);
                box(m, vc, -0.22f, -0.5f, -0.22f, 0.22f, 8.0f, 0.22f, 150, 152, 158, 255);
            } else {
                box(m, vc, -0.9f, 0.0f, 0.0f, 0.9f, 2.7f, 0.12f, 27, 78, 169, 255);
                box(m, vc, -0.09f, -0.5f, -0.09f, 0.09f, 2.7f, 0.09f, 150, 152, 158, 255);
            }
            pose.popPose();
            if (++drawn > 2000) break;    // 兜底上限
        }
        if (drawn > 0) buf.endBatch();
    }

    private static void box(org.joml.Matrix4f m, VertexConsumer vc,
                            float x0, float y0, float z0, float x1, float y1, float z1,
                            int r, int g, int b, int a) {
        quad(m, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, b, a);
        quad(m, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, r, g, b, a);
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
